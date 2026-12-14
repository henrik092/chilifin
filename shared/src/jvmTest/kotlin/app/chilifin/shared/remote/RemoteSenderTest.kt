package app.chilifin.shared.remote

import app.chilifin.shared.Fixtures
import app.chilifin.shared.Ids
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.model.api.PlayCommand
import org.jellyfin.sdk.model.api.PlaystateCommand
import org.jellyfin.sdk.model.serializer.toUUID
import java.io.IOException
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RemoteSenderTest {
    private val api = RemoteFakeApi()
    private val tv = RemoteTarget("s1", "tv", "ChiliFin – Fire TV")
    private val playingPath = "/Sessions/{sessionId}/Playing"
    private val playstatePath = "/Sessions/{sessionId}/Playing/{command}"

    init {
        api.sessions = { sessionsJson(sessionJson("s1", "tv")) }
    }

    private fun TestScope.sender() =
        RemoteSender(remoteSession(api), backgroundScope, now = { testScheduler.currentTime }, io = EmptyCoroutineContext)

    private fun sent() = api.posts(playstatePath).map { it.pathParameters["sessionId"] to it.pathParameters["command"] }

    @Test
    fun `targets are loaded for the own account and keep the old list on a failure`() = runTest {
        val s = sender()
        api.sessions = { sessionsJson(sessionJson("s1", "tv"), sessionJson("s2", "x", user = OTHER_USER)) }
        s.refreshTargets()
        assertTrue(s.targets.value.loading)
        idle()
        assertEquals(RemoteTargetList(targets = listOf(tv)), s.targets.value)
        assertEquals(Ids.USER.toUUID().toString(), api.gets("/Sessions").last().query["controllableByUserId"].toString())
        api.answer = { if (it.method == HttpMethod.GET) 403 else null }
        s.refreshTargets(quiet = true)
        idle()
        assertEquals(RemoteTargetList(targets = listOf(tv), error = RemoteError.NOT_ALLOWED), s.targets.value)
    }

    @Test
    fun `quick commands are all sent in order with the position they showed`() = runTest {
        val s = sender()
        s.select(tv)
        s.togglePause() // paused until the first status read, so this resumes
        s.seekBy(30.0)
        s.seekBy(30.0)
        s.seekBy(30.0)
        s.next()
        s.stop()
        assertEquals(6, s.pending.value)
        idle()
        assertEquals(
            listOf(
                PlaystateCommand.UNPAUSE, PlaystateCommand.SEEK, PlaystateCommand.SEEK, PlaystateCommand.SEEK,
                PlaystateCommand.NEXT_TRACK, PlaystateCommand.STOP,
            ).map { "s1" to it },
            sent(),
        )
        assertEquals(
            listOf(300_000_000L, 600_000_000L, 900_000_000L),
            api.posts(playstatePath).mapNotNull { it.query["seekPositionTicks"] as Long? },
        )
        assertTrue(api.posts(playstatePath).all { it.query["controllingUserId"] == Ids.USER })
        // The session id is looked up once and then reused.
        assertEquals(1, api.gets("/Sessions").size)
        assertEquals(0, s.pending.value)
        assertNull(s.error.value)
    }

    @Test
    fun `play starts the item now at the given position`() = runTest {
        val s = sender()
        assertFalse(s.play(Ids.MOVIE, 10.0), "nothing is sent without a target")
        s.select(tv)
        assertFalse(s.play("not-an-id", 0.0))
        assertTrue(s.play(Ids.MOVIE, 12.5))
        idle()
        val call = api.posts(playingPath).single()
        assertEquals("s1", call.pathParameters["sessionId"])
        assertEquals(PlayCommand.PLAY_NOW, call.query["playCommand"])
        assertEquals(listOf(Ids.MOVIE.toUUID()), (call.query["itemIds"] as Collection<*>).toList())
        assertEquals(125_000_000L, call.query["startPositionTicks"])
    }

    // Replaces "a session the server no longer knows is looked up again and sent once more": a
    // 404 must not lead to a command on another session of the device (it may be another app or
    // another account there). Stricter: exactly one attempt, no other session, checked again next time.
    @Test
    fun `a 404 is never retried on another session of the device`() = runTest {
        val s = sender()
        api.sessions = { sessionsJson(sessionJson("s1", "tv"), sessionJson("s2", "tv", client = "Wholphin")) }
        api.answer = { if (it.method == HttpMethod.POST && it.pathParameters["sessionId"] == "s1") 404 else null }
        s.select(tv)
        s.stop()
        idle()
        assertEquals(listOf("s1" to PlaystateCommand.STOP), sent())
        assertEquals(RemoteError.TARGET_GONE, s.error.value)
        assertEquals(1, api.gets("/Sessions").size)
        // The next command checks the session again instead of trusting the old confirmation.
        s.stop()
        idle()
        assertEquals(2, api.gets("/Sessions").size)
        assertEquals(listOf("s1", "s1"), sent().map { it.first })
        assertEquals(tv, s.selected.value, "the selection never moves to another session")
    }

    @Test
    fun `commands stay with the chosen session when another session of the device becomes newer`() = runTest {
        val s = sender()
        val older = "2026-12-13T09:00:00.0000000Z"
        val newer = "2026-12-13T10:00:00.0000000Z"
        val newest = "2026-12-13T11:00:00.0000000Z"
        api.sessions = { sessionsJson(sessionJson("sA", "tv", lastActivity = older), sessionJson("sB", "tv", lastActivity = newer)) }
        s.refreshTargets()
        idle()
        val shown = s.targets.value.targets.single()
        assertEquals("sB", shown.sessionId)
        s.select(shown)
        // A becomes active again: B stays the target.
        api.sessions = { sessionsJson(sessionJson("sA", "tv", lastActivity = newest), sessionJson("sB", "tv", lastActivity = newer)) }
        assertTrue(s.play(Ids.MOVIE, 0.0))
        s.togglePause()
        idle()
        assertEquals(listOf("sB"), api.posts(playingPath).map { it.pathParameters["sessionId"] })
        assertEquals(listOf("sB"), sent().map { it.first })
        assertNull(s.error.value)
    }

    @Test
    fun `nothing is sent after the chosen session switched account, signed out or went away`() = runTest {
        val s = sender()
        s.select(tv)
        s.stop()
        idle()
        assertEquals(1, sent().size)
        // Another account signs in on that app; the own account is still on another app there.
        api.sessions = { sessionsJson(sessionJson("s1", "tv", user = OTHER_USER), sessionJson("s2", "tv", client = "Wholphin")) }
        // "Play" checks right before sending, even right after a confirmed command.
        assertTrue(s.play(Ids.MOVIE, 0.0))
        idle()
        assertEquals(RemoteError.TARGET_GONE, s.error.value)
        // After a failed check the next command checks again, also within the burst window.
        s.stop()
        idle()
        assertEquals(RemoteError.TARGET_GONE, s.error.value)
        // Signed out (empty user) and gone.
        api.sessions = { sessionsJson(sessionJson("s1", "tv", user = "00000000-0000-0000-0000-000000000000")) }
        s.stop()
        idle()
        api.sessions = { "[]" }
        s.togglePause()
        idle()
        assertEquals(RemoteError.TARGET_GONE, s.error.value)
        assertEquals(listOf("s1" to PlaystateCommand.STOP), sent(), "only the first command was sent")
        assertTrue(api.posts(playingPath).isEmpty())
        assertEquals(5, api.gets("/Sessions").size)
        // The own account is back in that session: it works again, still only there.
        api.sessions = { sessionsJson(sessionJson("s1", "tv"), sessionJson("s2", "tv", client = "Wholphin")) }
        s.stop()
        idle()
        assertNull(s.error.value)
        assertEquals(listOf("s1", "s1"), sent().map { it.first })
    }

    @Test
    fun `the account check runs once per burst and again after a pause`() = runTest {
        val s = sender()
        s.select(tv)
        s.stop()
        idle()
        assertEquals(1, api.gets("/Sessions").size)
        advanceTimeBy(999)
        s.stop()
        idle()
        assertEquals(1, api.gets("/Sessions").size, "within a second the confirmation holds")
        advanceTimeBy(1)
        s.stop()
        idle()
        assertEquals(2, api.gets("/Sessions").size)
        assertTrue(s.play(Ids.MOVIE, 0.0))
        idle()
        assertEquals(3, api.gets("/Sessions").size, "play is always checked")
        assertEquals(3, sent().size)
        assertEquals(1, api.posts(playingPath).size)
    }

    @Test
    fun `failures are reported per kind and do not stop later commands`() = runTest {
        val s = sender()
        s.select(tv)
        api.answer = { if (it.method == HttpMethod.POST) 403 else null }
        s.stop()
        idle()
        assertEquals(RemoteError.NOT_ALLOWED, s.error.value)
        api.answer = { if (it.method == HttpMethod.POST) IOException("offline") else null }
        s.stop()
        idle()
        assertEquals(RemoteError.UNREACHABLE, s.error.value)
        api.answer = { null }
        s.stop()
        idle()
        assertNull(s.error.value)
        // The device went away.
        val gone = sender()
        api.sessions = { "[]" }
        gone.select(tv)
        gone.stop()
        idle()
        assertEquals(RemoteError.TARGET_GONE, gone.error.value)
    }

    @Test
    fun `a status answer requested before a command is dropped`() = runTest {
        val s = sender()
        val release = CompletableDeferred<Unit>()
        var reads = 0
        api.sessions = {
            sessionsJson(sessionJson("s1", "tv", nowPlaying = Fixtures.episode(Ids.EP1, 3, season = 2), positionTicks = 1_000_000_000, paused = false))
        }
        api.answer = { call ->
            if (call.method == HttpMethod.GET && ++reads == 2) release.await()
            null
        }
        s.select(tv)
        backgroundScope.launch { s.follow() }
        runCurrent()
        assertEquals(100.0, s.positionSeconds())
        advanceTimeBy(2_000) // the second status read hangs
        assertEquals(2, reads)
        s.seekTo(500.0)
        release.complete(Unit)
        runCurrent()
        // The hanging answer (position 100 s) must not undo the seek.
        assertEquals(500.0, s.positionSeconds())
        assertEquals(PlaystateCommand.SEEK, sent().single().second)
        // The next read after the command shows the server's state again.
        advanceTimeBy(100)
        val status = s.status.value!!
        assertEquals("Test Show", status.title)
        assertEquals("Episode 3", status.episode)
        assertEquals(2, status.season)
        assertEquals(3, status.episodeNumber)
        assertEquals(1440.0, status.durationSeconds)
    }

    @Test
    fun `a new selection drops the old status and closing drops queued commands`() = runTest {
        val s = sender()
        s.select(tv)
        backgroundScope.launch { s.follow() }
        advanceTimeBy(100)
        assertTrue(s.status.value!!.reachable)
        s.select(RemoteTarget("w1", "web", "Web"))
        assertNull(s.status.value)
        advanceTimeBy(100)
        assertFalse(s.status.value!!.reachable, "web is not connected")
        s.select(tv)
        s.stop()
        s.close()
        idle()
        assertEquals(emptyList(), sent())
        assertNull(s.selected.value)
        assertFalse(s.play(Ids.MOVIE, 0.0))
    }

    // The sender works in backgroundScope, which advanceUntilIdle leaves out; without a status
    // follower nothing waits for time, so running the current tasks finishes everything.
    private fun TestScope.idle() = runCurrent()

    private fun TestScope.advanceTimeBy(ms: Long) {
        testScheduler.advanceTimeBy(ms)
        runCurrent()
    }
}
