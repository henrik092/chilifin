package app.chilifin.shared.offline

import app.chilifin.shared.FakeApiClient
import app.chilifin.shared.Ids
import app.chilifin.shared.browse.PlayedState
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.playback.PlayerSnapshot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.jellyfin.sdk.model.serializer.toUUID
import java.nio.file.Files
import java.time.Instant
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OfflineProgressTest {
    private val root = createTempDirectory("chilifin-progress")
    private val account = "server-1:${Ids.USER}"
    private val clock = FakeClock()
    private val store = OfflineAccountStore(root, account)
    private val journal = OfflineProgressJournal(store, clock)
    private val runtime = 14_400_000_000L

    @Test
    fun `a confirmed group change supersedes pending progress but keeps a newer local stop`() = runBlocking {
        store.update {
            listOf(Ids.EP1, Ids.EP2).map { id ->
                OfflineEntry(id = id, itemId = id, kind = OfflineKind.EPISODE, name = "Episode",
                    variant = OfflineVariant.ORIGINAL, state = OfflineState.DONE, seriesId = Ids.SERIES)
            }
        }
        journal.record(Ids.EP1, runtime / 2, runtime, false)
        journal.record(Ids.EP2, runtime / 2, runtime, false)
        journal.setGroupPlayed(Ids.SERIES, true) {
            journal.record(Ids.EP2, runtime / 3, runtime, false)
            PlayedState(true, 0, null)
        }
        assertFalse(journal.point(Ids.EP1)!!.pending)
        assertTrue(journal.point(Ids.EP2)!!.pending)
        assertEquals(runtime / 3, journal.point(Ids.EP2)!!.positionTicks)
    }

    @AfterTest
    fun cleanUp() {
        root.toFile().deleteRecursively()
    }

    private fun userData(ticks: Long, played: Boolean, lastPlayed: String?) =
        """{"PlaybackPositionTicks":$ticks,"PlayCount":1,"IsFavorite":false,"Played":$played,"Key":"k","ItemId":"${Ids.EP1}"${lastPlayed?.let { ",\"LastPlayedDate\":\"$it\"" } ?: ""}}"""

    @Test
    fun `local change newer than the server is sent with its time`() = runBlocking<Unit> {
        assertTrue(journal.record(Ids.EP1, runtime / 2, runtime, ended = false))
        val api = FakeApiClient()
        api.routes["GET /UserItems/{itemId}/UserData"] = userData(0, false, "2020-01-01T00:00:00.0000000Z")
        api.routes["GET /GetUtcTime"] = 404
        api.routes["POST /UserItems/{itemId}/UserData"] = userData(0, false, null)

        assertEquals(0, journal.sync(api, Ids.USER.toUUID()))
        val body = api.callsTo("/UserItems/{itemId}/UserData").last { it.method.name == "POST" }.body!!
        assertTrue(body.contains("\"PlaybackPositionTicks\":${runtime / 2}"), body)
        val sent = Regex("\"LastPlayedDate\":\"([^\"]+)\"").find(body)!!.groupValues[1]
        assertEquals(clock.now, java.time.OffsetDateTime.parse(sent).toInstant().toEpochMilli())
        assertFalse(journal.point(Ids.EP1)!!.pending)
    }

    @Test
    fun `a newer server state is taken over and never overwritten`() = runBlocking<Unit> {
        journal.record(Ids.EP1, runtime / 2, runtime, ended = false)
        val newer = Instant.ofEpochMilli(clock.now + 60_000).toString()
        val api = FakeApiClient()
        api.routes["GET /UserItems/{itemId}/UserData"] = userData(runtime / 4, false, newer)
        api.routes["GET /GetUtcTime"] = 404

        journal.sync(api, Ids.USER.toUUID())
        assertTrue(api.calls.none { it.method.name == "POST" })
        val point = journal.point(Ids.EP1)!!
        assertEquals(runtime / 4, point.positionTicks)
        assertFalse(point.pending)
        assertEquals(runtime / 4 / 10_000_000.0, journal.resumeSeconds(Ids.EP1, null))
    }

    @Test
    fun `watched is sent as played, a removed item drops its state, offline keeps it`() = runBlocking<Unit> {
        journal.record(Ids.EP1, runtime, runtime, ended = true)
        val api = FakeApiClient()
        api.routes["GET /UserItems/{itemId}/UserData"] = userData(0, false, null)
        api.routes["POST /UserPlayedItems/{itemId}"] = userData(0, true, null)
        journal.sync(api, Ids.USER.toUUID())
        assertEquals(1, api.callsTo("/UserPlayedItems/{itemId}").size)

        journal.record(Ids.EP2, runtime / 2, runtime, ended = false)
        val gone = FakeApiClient() // every route answers 404
        journal.sync(gone, Ids.USER.toUUID())
        assertNull(journal.point(Ids.EP2))

        journal.record(Ids.EP3, runtime / 2, runtime, ended = false)
        val offline = FakeApiClient().apply { beforeResponse = { throw java.io.IOException("offline") } }
        assertEquals(1, journal.sync(offline, Ids.USER.toUUID()))
        assertTrue(journal.point(Ids.EP3)!!.pending)
    }

    @Test
    fun `a change during the request stays pending`() = runBlocking<Unit> {
        journal.record(Ids.EP1, runtime / 2, runtime, ended = false)
        val api = FakeApiClient()
        api.routes["GET /UserItems/{itemId}/UserData"] = userData(0, false, null)
        api.routes["POST /UserItems/{itemId}/UserData"] = userData(0, false, null)
        api.beforeResponse = { call ->
            if (call.method.name == "POST") {
                clock.now += 1_000
                journal.record(Ids.EP1, runtime / 3, runtime, ended = false)
            }
        }
        journal.sync(api, Ids.USER.toUUID())
        val point = journal.point(Ids.EP1)!!
        assertEquals(runtime / 3, point.positionTicks)
        assertTrue(point.pending)
    }

    @Test
    fun `the recorder writes nothing for a playback that never moved or failed`() = runBlocking<Unit> {
        var stops = 0
        val r = OfflineProgressRecorder(journal, Ids.EP1, runtime, startSeconds = 300.0, nowMs = { clock.now }, onStopped = { stops++ })
        r.start(PlayerSnapshot(300.0, paused = true))
        assertFalse(r.tick(PlayerSnapshot(300.2, paused = true)))
        r.stop(300.4)
        assertNull(journal.point(Ids.EP1))
        assertEquals(0, stops)

        val failed = OfflineProgressRecorder(journal, Ids.EP2, runtime, startSeconds = 0.0, nowMs = { clock.now })
        failed.start(PlayerSnapshot(0.0, paused = false))
        failed.stop(500.0, failed = true)
        assertNull(journal.point(Ids.EP2))
    }

    @Test
    fun `the recorder saves on pause and periodically while playing`() = runBlocking<Unit> {
        val r = OfflineProgressRecorder(journal, Ids.EP1, runtime, startSeconds = 100.0, nowMs = { clock.now }, intervalMillis = 10_000)
        r.start(PlayerSnapshot(100.0, paused = false))
        clock.now += 5_000
        assertFalse(r.tick(PlayerSnapshot(105.0, paused = false)))
        assertTrue(r.tick(PlayerSnapshot(106.0, paused = true)))
        assertEquals(1_060_000_000, journal.point(Ids.EP1)!!.positionTicks)
        clock.now += 11_000
        assertTrue(r.tick(PlayerSnapshot(200.0, paused = false)))
        assertEquals(2_000_000_000, journal.point(Ids.EP1)!!.positionTicks)
    }

    @Test
    fun `returning to the same account during a delayed sync keeps the latest stop on disk`() = runBlocking<Unit> {
        val api = FakeApiClient()
        val restarted = OfflineProgressJournal(OfflineAccountStore(root, account), clock)
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        api.routes["GET /UserItems/{itemId}/UserData"] = userData(0, false, null)
        api.routes["POST /UserItems/{itemId}/UserData"] = userData(runtime / 4, false, null)
        api.beforeResponse = { call ->
            if (call.method.name == "POST") {
                entered.complete(Unit)
                release.await()
            }
        }
        journal.record(Ids.EP1, runtime / 4, runtime, false)
        val old = async { journal.sync(api, Ids.USER.toUUID()) }
        withTimeout(3_000) { entered.await() }
        restarted.record(Ids.EP1, runtime / 2, runtime, false)
        restarted.record(Ids.EP2, runtime / 3, runtime, false)
        release.complete(Unit)
        old.await()
        val fromDisk = OfflineProgressJournal(OfflineAccountStore(root, account), clock)
        assertEquals(2, fromDisk.pending().size)
        assertEquals(runtime / 2, fromDisk.point(Ids.EP1)!!.positionTicks)
        assertEquals(fromDisk.pending(), journal.pending())
    }

    @Test
    fun `resuming a download sees progress from the other player and a later unwatched reset`() = runBlocking<Unit> {
        val api = FakeApiClient()
        val server = "GET /UserItems/{itemId}/UserData"
        val id = Ids.EP1
        val user = Ids.USER.toUUID()
        api.routes[server] = userData(3_000_000_000, false, Instant.ofEpochMilli(clock.now).toString())
        journal.refreshForPlayback(api, user, id)
        assertEquals(300.0, journal.resumeSeconds(id, null))
        api.routes[server] = userData(9_000_000_000, false, Instant.ofEpochMilli(clock.now + 1_000).toString())
        journal.refreshForPlayback(api, user, id)
        assertEquals(900.0, journal.resumeSeconds(id, null))
        api.routes[server] = userData(0, false, null)
        journal.sync(api, user, listOf(id))
        assertEquals(0.0, journal.resumeSeconds(id, null))
        assertTrue(api.calls.all { it.method.name == "GET" })
    }

    @Test
    fun `an unreported stop survives removing the download and resuming a stream`() {
        val item = MediaItem(Ids.EP1, "Follow", ItemKind.EPISODE, positionTicks = 3_000_000_000)
        journal.record(Ids.EP1, 8_000_000_000, runtime, false)
        journal.prune(emptySet())
        assertEquals(8_000_000_000L, journal.forStream(item).positionTicks)
        val newer = java.time.LocalDateTime.ofInstant(Instant.ofEpochMilli(clock.now + 10_000), java.time.ZoneId.systemDefault())
        val continued = item.copy(lastPlayed = newer.toString(), positionTicks = 9_000_000_000)
        assertEquals(continued, journal.forStream(continued))
    }

    @Test
    fun `an explicit mark unwatched overrides unsent completion and cannot be undone by the next sync`() = runBlocking<Unit> {
        val api = FakeApiClient()
        api.routes["GET /UserItems/{itemId}/UserData"] = userData(0, false, null)
        journal.record(Ids.EP1, runtime, runtime, ended = true)
        journal.setPlayed(Ids.EP1) { PlayedState(false, 0, null) }
        assertEquals(0, journal.sync(api, Ids.USER.toUUID(), listOf(Ids.EP1)))
        assertFalse(journal.point(Ids.EP1)!!.played)
        assertTrue(api.calls.none { it.method.name == "POST" })
    }

    @Test
    fun `a failed explicit change leaves the local stop ready for upload`() = runBlocking<Unit> {
        journal.record(Ids.EP1, runtime, runtime, ended = true)
        kotlin.test.assertFailsWith<java.io.IOException> {
            journal.setPlayed(Ids.EP1) { throw java.io.IOException("offline") }
        }
        assertTrue(journal.pending().single().played)
    }

    @Test
    fun `opening a download while the first checkpoint is unavailable preserves a later server position`() = runBlocking<Unit> {
        val api = FakeApiClient()
        api.beforeResponse = { awaitCancellation() }
        withTimeout(2_000) { journal.refreshForPlayback(api, Ids.USER.toUUID(), Ids.EP1, timeoutMs = 50) }
        assertNull(journal.point(Ids.EP1))
        val playback = OfflineProgressRecorder(journal, Ids.EP1, runtime, 0.0, startedWithoutCheckpoint = true)
        playback.start(PlayerSnapshot(0.0, paused = false))
        playback.stop(10.0)
        api.beforeResponse = {}
        api.routes["GET /UserItems/{itemId}/UserData"] =
            userData(3_000_000_000, false, Instant.ofEpochMilli(clock.now - 10_000).toString())
        journal.sync(api, Ids.USER.toUUID(), listOf(Ids.EP1))
        assertTrue(api.calls.none { it.method.name == "POST" })
        assertEquals(300.0, journal.resumeSeconds(Ids.EP1, null))
    }

    @Test
    fun `a batch refresh keeps prior offline copies fresh and skips a simultaneous stop`() = runBlocking<Unit> {
        val api = FakeApiClient()
        val user = Ids.USER.toUUID()
        val first = Instant.ofEpochMilli(clock.now - 200_000).toString()
        val later = Instant.ofEpochMilli(clock.now - 10_000).toString()
        api.routes["GET /UserItems/{itemId}/UserData"] = userData(1_000_000_000L, false, first)
        journal.refreshForPlayback(api, user, Ids.EP1)
        val data = userData(7_200_000_000L, false, later)
        val item = """{"Name":"Episode","Id":"${Ids.EP1}","Type":"Episode","UserData":$data}"""
        api.routes["GET /Items"] = app.chilifin.shared.Fixtures.result(item)
        journal.refreshDownloaded(api, user, listOf(Ids.EP1))
        assertEquals(720.0, journal.resumeSeconds(Ids.EP1, null))
        api.beforeResponse = { journal.record(Ids.EP1, 8_100_000_000L, runtime, false) }
        journal.refreshDownloaded(api, user, listOf(Ids.EP1))
        assertEquals(8_100_000_000L, journal.pending().single().positionTicks)
        assertTrue(api.calls.none { it.method.name == "POST" })
    }

    @Test
    fun `a stale offline start cannot send minute five over minute twelve after restart`() = runBlocking<Unit> {
        val api = FakeApiClient()
        val path = "GET /UserItems/{itemId}/UserData"
        val uid = Ids.USER.toUUID()
        api.routes[path] = userData(0, false, null)
        journal.refreshForPlayback(api, uid, Ids.EP1)
        assertEquals(0L, journal.point(Ids.EP1)!!.positionTicks)
        // The PC went offline, then a different device reached minute twelve.
        api.routes[path] = userData(7_200_000_000L, false, Instant.ofEpochMilli(clock.now - 10_000).toString())
        journal.record(Ids.EP1, 2_000_000_000L, runtime, false)
        journal.record(Ids.EP1, 3_000_000_000L, runtime, false)
        val later = OfflineProgressJournal(OfflineAccountStore(root, account), clock)
        assertEquals(0, later.sync(api, uid))
        assertEquals(720.0, later.resumeSeconds(Ids.EP1, null))
        assertTrue(api.calls.none { it.method.name == "POST" })
    }

    @Test
    fun `after confirming a first local checkpoint a rewind is sent normally`() = runBlocking<Unit> {
        val api = FakeApiClient()
        val path = "/UserItems/{itemId}/UserData"
        val uid = Ids.USER.toUUID()
        api.routes["GET $path"] = userData(0, false, null)
        api.routes["POST $path"] = userData(0, false, null)
        val playback = OfflineProgressRecorder(journal, Ids.EP1, runtime, 0.0, startedWithoutCheckpoint = true)
        playback.start(PlayerSnapshot(0.0, paused = false))
        assertTrue(playback.tick(PlayerSnapshot(600.0, paused = true)))
        assertEquals(0, journal.sync(api, uid))
        val confirmed = journal.point(Ids.EP1)!!
        assertFalse(confirmed.pending)
        api.routes["GET $path"] = userData(confirmed.positionTicks, false, Instant.ofEpochMilli(confirmed.at).toString())
        playback.stop(360.0)
        assertEquals(360.0, journal.resumeSeconds(Ids.EP1, null))
        assertEquals(0, journal.sync(api, uid))
        assertEquals(2, api.calls.count { it.method.name == "POST" })
        assertEquals(360.0, journal.resumeSeconds(Ids.EP1, null))
    }

    @Test
    fun `an unseen reset on a second device overrides an offline stop from a dated checkpoint`() = runBlocking<Unit> {
        val api = FakeApiClient()
        val path = "GET /UserItems/{itemId}/UserData"
        val uid = Ids.USER.toUUID()
        api.routes[path] = userData(2_000_000_000L, false, Instant.ofEpochMilli(clock.now - 10_000).toString())
        journal.refreshForPlayback(api, uid, Ids.EP1)
        journal.record(Ids.EP1, runtime, runtime, true)
        api.routes[path] = userData(0, false, null)
        assertEquals(0, journal.sync(api, uid))
        assertFalse(journal.point(Ids.EP1)!!.played)
        assertTrue(api.calls.none { it.method.name == "POST" })
    }

    @Test
    fun `a confirmed copy follows the server even when one viewing session keeps its original date`() = runBlocking<Unit> {
        val api = FakeApiClient()
        val path = "GET /UserItems/{itemId}/UserData"
        val uid = Ids.USER.toUUID()
        val date = Instant.ofEpochMilli(clock.now).toString()
        api.routes[path] = userData(3_000_000_000L, false, date)
        journal.refreshForPlayback(api, uid, Ids.EP1)
        api.routes[path] = userData(7_200_000_000L, false, date)
        journal.refreshForPlayback(api, uid, Ids.EP1)
        assertEquals(720.0, journal.resumeSeconds(Ids.EP1, null))
        api.routes[path] = userData(0L, true, date)
        journal.sync(api, uid, listOf(Ids.EP1))
        assertTrue(journal.point(Ids.EP1)!!.played)
        val earlier = userData(9_000_000_000L, true, Instant.ofEpochMilli(clock.now - 120_000L).toString())
        api.routes["GET /Items"] = app.chilifin.shared.Fixtures.result(
            """{"Id":"${Ids.EP1}","Type":"Episode","Name":"Title","UserData":$earlier}""",
        )
        journal.refreshDownloaded(api, uid, listOf(Ids.EP1))
        assertEquals(900.0, journal.resumeSeconds(Ids.EP1, null))
        assertTrue(api.calls.none { it.method.name == "POST" })
    }

    @Test
    fun `a rewind survives a restart and a lost reply to the previous stop`() = runBlocking<Unit> {
        val api = FakeApiClient()
        val path = "/UserItems/{itemId}/UserData"
        val uid = Ids.USER.toUUID()
        api.routes["GET $path"] = userData(1_000_000_000L, false, Instant.ofEpochMilli(clock.now - 20_000).toString())
        journal.refreshForPlayback(api, uid, Ids.EP1)
        journal.record(Ids.EP1, 7_200_000_000L, runtime, false)
        val sent = journal.point(Ids.EP1)!!
        api.beforeResponse = { call ->
            if (call.method.name == "POST") {
                api.routes["GET $path"] = userData(sent.positionTicks, false, Instant.ofEpochMilli(sent.at).toString())
                throw java.io.IOException("reply lost")
            }
        }
        assertEquals(1, journal.sync(api, uid))
        assertEquals(1, api.calls.count { it.method.name == "POST" })
        clock.now += 60_000
        journal.record(Ids.EP1, 2_500_000_000L, runtime, false)
        api.beforeResponse = {}
        api.routes["POST $path"] = userData(2_500_000_000L, false, null)
        val reopened = OfflineProgressJournal(OfflineAccountStore(root, account), clock)
        assertEquals(0, reopened.sync(api, uid))
        assertEquals(250.0, reopened.resumeSeconds(Ids.EP1, null))
        assertEquals(2, api.calls.count { it.method.name == "POST" })
        assertNull(reopened.point(Ids.EP1)!!.sent)
    }

    @Test
    fun `an unconfirmed stop which already reached Jellyfin does not need a second post`() = runBlocking<Unit> {
        val api = FakeApiClient()
        val path = "/UserItems/{itemId}/UserData"
        val uid = Ids.USER.toUUID()
        api.routes["GET $path"] = userData(0, false, null)
        api.routes["POST $path"] = 503
        journal.record(Ids.EP1, runtime / 2, runtime, false)
        assertEquals(1, journal.sync(api, uid))
        val sent = journal.point(Ids.EP1)!!
        api.routes["GET $path"] = userData(sent.positionTicks, false, Instant.ofEpochMilli(sent.at).toString())
        assertEquals(0, journal.sync(api, uid))
        assertEquals(1, api.calls.count { it.method.name == "POST" })
    }

    @Test
    fun `an old batch cannot invalidate a watched action in flight`() = runBlocking<Unit> {
        val api = FakeApiClient()
        val uid = Ids.USER.toUUID()
        val date = Instant.ofEpochMilli(clock.now).toString()
        api.routes["GET /UserItems/{itemId}/UserData"] = userData(runtime / 4, false, date)
        journal.refreshForPlayback(api, uid, Ids.EP1)
        val paused = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val writing = async {
            journal.setPlayed(Ids.EP1) {
                paused.complete(Unit)
                resume.await()
                PlayedState(true, 0, null)
            }
        }
        paused.await()
        val old = userData(runtime / 2, false, date)
        api.routes["GET /Items"] = app.chilifin.shared.Fixtures.result(
            """{"Id":"${Ids.EP1}","Type":"Episode","Name":"Title","UserData":$old}""",
        )
        val batch = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            journal.refreshDownloaded(api, uid, listOf(Ids.EP1))
        }
        resume.complete(Unit)
        writing.await()
        batch.await()
        assertTrue(journal.point(Ids.EP1)!!.played)
        assertEquals(0.0, journal.resumeSeconds(Ids.EP1, null))
    }

    @Test
    fun `a late watched flag still allows the viewer to resume a rewatch`() = runBlocking<Unit> {
        val api = FakeApiClient()
        val playback = OfflineProgressRecorder(journal, Ids.EP1, runtime, 0.0, startedWithoutCheckpoint = true)
        playback.start(PlayerSnapshot(0.0, paused = false))
        api.routes["GET /UserItems/{itemId}/UserData"] = userData(0, true, null)
        journal.refreshForPlayback(api, Ids.USER.toUUID(), Ids.EP1)
        playback.stop(300.0)
        assertEquals(300.0, journal.resumeSeconds(Ids.EP1, null))
        assertEquals(1, journal.pending().size)
    }

    @Test
    fun `a journal of another account or a damaged one is not used`() {
        journal.record(Ids.EP1, runtime / 2, runtime, ended = false)
        val file = store.dir.resolve("progress.json")
        Files.writeString(file, Files.readString(file).replace(account, "server-1:other"))
        assertNull(OfflineProgressJournal(OfflineAccountStore(root, account), clock).point(Ids.EP1))

        Files.writeString(file, "{broken")
        assertNull(OfflineProgressJournal(OfflineAccountStore(root, account), clock).point(Ids.EP1))
        assertTrue(Files.exists(store.dir.resolve("progress.json.bad")))
    }
}
