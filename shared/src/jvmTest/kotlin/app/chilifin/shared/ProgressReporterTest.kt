package app.chilifin.shared

import app.chilifin.shared.model.toMediaItem
import app.chilifin.shared.playback.PlaybackService
import app.chilifin.shared.playback.PlayerSnapshot
import app.chilifin.shared.playback.ProgressReporter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.util.ApiSerializer
import org.jellyfin.sdk.model.api.BaseItemDto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProgressReporterTest {
    private var clock = 0L

    private suspend fun setup(progressDispatcher: CoroutineDispatcher? = null): Pair<FakeApiClient, ProgressReporter> {
        val a = FakeApiClient().apply {
            routes["POST /Items/{itemId}/PlaybackInfo"] = Fixtures.playbackInfoDirect
            routes["GET /MediaSegments/{itemId}"] = Fixtures.segments
            routes["POST /Sessions/Playing"] = 204
            routes["POST /Sessions/Playing/Progress"] = 204
            routes["POST /Sessions/Playing/Stopped"] = 204
        }
        val movie = ApiSerializer.decodeResponseBody<BaseItemDto>(Fixtures.movie).toMediaItem()
        val plan = PlaybackService(testSession(a)).prepare(movie)
        return a to ProgressReporter(
            a, plan, now = { clock },
            progressDispatcher = progressDispatcher ?: currentCoroutineContext()[ContinuationInterceptor] as CoroutineDispatcher,
        )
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
    fun `stop cancels stalled progress within its deadline and remains the final request`() = runTest {
        val (a, r) = setup()
        r.start(PlayerSnapshot(0.0, paused = false))
        val progressStarted = CompletableDeferred<Unit>()
        val releaseProgress = CompletableDeferred<Unit>()
        var progressCancelled = false
        a.beforeRequest = { call ->
            if (call.path == "/Sessions/Playing/Progress") {
                progressStarted.complete(Unit)
                try {
                    releaseProgress.await()
                } finally {
                    progressCancelled = true
                }
            }
        }
        clock = 10_000
        var tickReturned = false
        val progress = launch { r.tick(PlayerSnapshot(10.0, paused = false)); tickReturned = true }
        progressStarted.await()
        // Same deadline as the player uses for a replaced playback session.
        withTimeout(5000) { r.stop(12.0) }
        val cancelledByStop = progressCancelled
        if (cancelledByStop) progress.join() else progress.cancelAndJoin()
        assertTrue(cancelledByStop, "stop must not leave the old progress request running")
        assertTrue(tickReturned, "stop must cancel only the request, not the player's ticker")
        assertEquals(
            listOf("/Sessions/Playing", "/Sessions/Playing/Stopped"),
            a.calls.filter { it.path.startsWith("/Sessions/Playing") }.map { it.path },
        )
        clock = 30_000
        assertFalse(r.tick(PlayerSnapshot(30.0, paused = false)))
    }

    @Test
    fun `window close can send stop while the progress caller thread is blocked`() = runBlocking {
        val (a, r) = setup(progressDispatcher = Dispatchers.Default)
        r.start(PlayerSnapshot(0.0, paused = false))
        val progressStarted = CompletableDeferred<Unit>()
        a.beforeRequest = { call ->
            if (call.path == "/Sessions/Playing/Progress") {
                progressStarted.complete(Unit)
                awaitCancellation()
            }
        }
        clock = 10_000
        val executor = Executors.newSingleThreadExecutor()
        val ui = executor.asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + ui)
        val progress = scope.launch { r.tick(PlayerSnapshot(10.0, paused = false)) }
        try {
            withTimeout(3000) { progressStarted.await() }
            // Like Main.onCloseRequest: runBlocking occupies the executor that launched tick.
            executor.submit(Callable {
                runBlocking {
                    progress.cancel() // PlayerController.shutdown cancels the ticker first.
                    withTimeout(3000) { r.stop(12.0) }
                }
            }).get(5, TimeUnit.SECONDS)
            progress.join()
            val stop = a.callsTo("/Sessions/Playing/Stopped").single().body!!
            assertTrue(stop.contains("\"PositionTicks\":120000000"), stop)
            assertEquals("/Sessions/Playing/Stopped", a.calls.last().path)
        } finally {
            progress.cancelAndJoin()
            scope.cancel()
            ui.close()
        }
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
