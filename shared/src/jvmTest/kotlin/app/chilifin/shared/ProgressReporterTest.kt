package app.chilifin.shared

import app.chilifin.shared.model.toMediaItem
import app.chilifin.shared.playback.PlaybackService
import app.chilifin.shared.playback.PlayerSnapshot
import app.chilifin.shared.playback.ProgressReporter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.util.ApiSerializer
import org.jellyfin.sdk.model.api.BaseItemDto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProgressReporterTest {
    private var clock = 0L

    private suspend fun setup(): Pair<FakeApiClient, ProgressReporter> {
        val a = FakeApiClient().apply {
            routes["POST /Items/{itemId}/PlaybackInfo"] = Fixtures.playbackInfoDirect
            routes["GET /MediaSegments/{itemId}"] = Fixtures.segments
            routes["POST /Sessions/Playing"] = 204
            routes["POST /Sessions/Playing/Progress"] = 204
            routes["POST /Sessions/Playing/Stopped"] = 204
        }
        val movie = ApiSerializer.decodeResponseBody<BaseItemDto>(Fixtures.movie).toMediaItem()
        val plan = PlaybackService(testSession(a)).prepare(movie)
        return a to ProgressReporter(a, plan, now = { clock })
    }

    @Test
    fun `start, progress every 10 seconds, stop`() = runTest {
        val (a, r) = setup()
        r.start(PlayerSnapshot(1200.0, paused = false, audioIndex = 2))
        val start = a.callsTo("/Sessions/Playing").single().body!!
        assertTrue(start.contains("\"PositionTicks\":12000000000"), start)
        assertTrue(start.contains("\"PlayMethod\":\"DirectPlay\""), start)
        assertTrue(start.contains("\"PlaySessionId\":\"session-1\""), start)
        assertTrue(start.contains("\"SubtitleStreamIndex\":-1"), start)

        clock = 5_000
        assertFalse(r.tick(PlayerSnapshot(1205.0, paused = false)))
        clock = 10_000
        assertTrue(r.tick(PlayerSnapshot(1210.0, paused = false)))
        assertEquals(1, a.callsTo("/Sessions/Playing/Progress").size)

        r.stop(1500.0)
        val stop = a.callsTo("/Sessions/Playing/Stopped").single().body!!
        assertTrue(stop.contains("\"PositionTicks\":15000000000"), stop)
        clock = 60_000
        assertFalse(r.tick(PlayerSnapshot(1600.0, paused = false)), "nothing after stop")
        r.stop(1600.0)
        assertEquals(1, a.callsTo("/Sessions/Playing/Stopped").size)
    }

    @Test
    fun `a pending progress update cannot reach the server after the final stop`() = runTest {
        val (a, r) = setup()
        val gate = CompletableDeferred<Unit>()
        val completed = mutableListOf<String>()
        a.beforeResponse = { request ->
            if (request.path.endsWith("/Progress")) gate.await()
            completed += request.path
        }
        r.start(PlayerSnapshot(1200.0, paused = false))
        val progress = async(start = CoroutineStart.UNDISPATCHED) { r.tick(PlayerSnapshot(1205.0, paused = true)) }
        val stop = async(start = CoroutineStart.UNDISPATCHED) { r.stop(1210.0) }
        gate.complete(Unit)
        assertTrue(progress.await())
        stop.await()
        assertEquals(listOf("/Sessions/Playing", "/Sessions/Playing/Progress", "/Sessions/Playing/Stopped"), completed)
        assertTrue(a.callsTo("/Sessions/Playing/Stopped").single().body!!.contains("\"PositionTicks\":12100000000"))
        assertFalse(r.tick(PlayerSnapshot(1215.0, paused = false)))
    }

    @Test
    fun `closing a stream that never loaded tells Jellyfin to keep the saved position`() = runTest {
        val (a, r) = setup()
        r.start(PlayerSnapshot(0.0, paused = false))
        r.stop(0.0, failed = true)
        val stop = a.callsTo("/Sessions/Playing/Stopped").single().body!!
        assertTrue(stop.contains("\"Failed\":true"), stop)
        assertTrue(stop.contains("\"PlaySessionId\":\"session-1\""), stop)
    }

    @Test
    fun `stopped before it started sends nothing`() = runTest {
        val (a, r) = setup()
        r.stop(10.0)
        r.start(PlayerSnapshot(0.0, paused = false))
        assertEquals(0, a.callsTo("/Sessions/Playing").size)
        assertEquals(0, a.callsTo("/Sessions/Playing/Stopped").size)
    }

    @Test
    fun `pause and jumps are reported right away`() = runTest {
        val (a, r) = setup()
        r.start(PlayerSnapshot(0.0, paused = false))
        clock = 2_000
        assertTrue(r.tick(PlayerSnapshot(2.0, paused = true)), "pause")
        clock = 3_000
        assertFalse(r.tick(PlayerSnapshot(2.0, paused = true)))
        clock = 4_000
        assertTrue(r.tick(PlayerSnapshot(600.0, paused = true)), "seek while paused")
        clock = 5_000
        assertTrue(r.tick(PlayerSnapshot(600.0, paused = false)), "resume")
        assertEquals(3, a.callsTo("/Sessions/Playing/Progress").size)
    }

    @Test
    fun `server errors do not throw`() = runTest {
        val (a, r) = setup()
        a.routes["POST /Sessions/Playing"] = 500
        a.routes["POST /Sessions/Playing/Stopped"] = 500
        r.start(PlayerSnapshot(0.0, paused = false))
        r.stop(10.0)
    }
}
