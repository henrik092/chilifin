package com.github.damontecres.wholphin.util

// chillfin: regression tests for remote progress reporting, not from Wholphin.

import androidx.media3.common.Player
import com.github.damontecres.wholphin.ui.handy.FernUhr
import com.github.damontecres.wholphin.ui.successResponse
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.hlsSegmentApi
import org.jellyfin.sdk.api.client.extensions.mediaInfoApi
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.api.operations.PlayStateApi
import org.jellyfin.sdk.api.operations.HlsSegmentApi
import org.jellyfin.sdk.api.operations.MediaInfoApi
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaybackProgressInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class TrackActivityPlaybackListenerTest {
    private val dispatcher = StandardTestDispatcher()
    private val player = mockk<Player>(relaxed = true)
    private val api = mockk<ApiClient>()
    private val playStateApi = mockk<PlayStateApi>()
    private val itemId = UUID.randomUUID()
    private var currentItem = itemId
    private lateinit var listener: TrackActivityPlaybackListener

    @Before
    fun setUp() {
        WholphinDispatchers.configure(dispatcher)
        every { api.baseUrl } returns "https://example.invalid"
        every { api.accessToken } returns "first-account"
        every { api.playStateApi } returns playStateApi
        coEvery { playStateApi.reportPlaybackStart(any()) } returns successResponse(Unit)
        coEvery { playStateApi.reportPlaybackProgress(any()) } returns successResponse(Unit)
        coEvery { playStateApi.reportPlaybackStopped(any()) } returns successResponse(Unit)
        listener = TrackActivityPlaybackListener(api, player) { PlaybackItemState(currentItem, PlayMethod.DIRECT_PLAY) }
    }

    @After
    fun tearDown() {
        WholphinDispatchers.reset()
    }

    // Stop repeating virtual-time work before runTest drains the scheduler, also on failure.
    private fun testPlayback(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        try {
            block()
        } finally {
            listener.release()
            testScheduler.runCurrent()
        }
    }

    @Test
    fun `paused seek to zero reaches the phone and keeps the next skip relative to zero`() = testPlayback {
        every { player.currentPosition } returns 60_000L
        every { player.isPlaying } returns true
        listener.onIsPlayingChanged(true)
        testScheduler.runCurrent()
        every { player.isPlaying } returns false
        listener.onIsPlayingChanged(false)
        testScheduler.runCurrent()
        coVerify(exactly = 1) { playStateApi.reportPlaybackProgress(match { it.positionTicks == 600_000_000L }) }
        clearMocks(playStateApi, answers = false)

        val clock = FernUhr()
        clock.meldung(itemId, 60_000, istPausiert = true, laufzeit = null, jetzt = 0)
        clock.gesucht(0, 1_000)
        clock.meldung(itemId, 60_000, istPausiert = true, laufzeit = null, jetzt = 2_000)
        every { player.currentPosition } returns 0L
        // Exercise the same current-position sampling used by the periodic timer. No seek
        // event is sent: the MPV backend does not emit one while paused.
        listener.onIsPlayingChanged(false)
        testScheduler.runCurrent()

        val report = slot<PlaybackProgressInfo>()
        coVerify(exactly = 1) { playStateApi.reportPlaybackProgress(capture(report)) }
        assertEquals(0L, report.captured.positionTicks)
        assertTrue(report.captured.isPaused == true)
        clock.meldung(itemId, report.captured.positionTicks!! / 10_000, true, null, 6_000)
        clock.meldung(itemId, report.captured.positionTicks!! / 10_000, true, null, 8_000)
        assertEquals(0L, clock.position(8_000))
        clock.gesucht(clock.position(8_000) + 10_000, 8_000)
        assertEquals(10_000L, clock.position(8_000))
    }

    @Test
    fun `startup zero samples do not overwrite a saved resume position`() = testPlayback {
        every { player.currentPosition } returns 0L
        every { player.isPlaying } returns true
        listener.onIsPlayingChanged(false)
        testScheduler.runCurrent()
        coVerify(exactly = 0) { playStateApi.reportPlaybackProgress(any()) }

        listener.onIsPlayingChanged(true)
        testScheduler.runCurrent()
        listener.onIsPlayingChanged(false)
        testScheduler.runCurrent()
        coVerify(exactly = 1) { playStateApi.reportPlaybackStart(any()) }
        coVerify(exactly = 0) { playStateApi.reportPlaybackProgress(any()) }
    }

    @Test
    fun `positive progress for one item does not enable startup zeroes for another`() = testPlayback {
        every { player.isPlaying } returns true
        listener.onIsPlayingChanged(true)
        testScheduler.runCurrent()
        every { player.currentPosition } returns 60_000L
        listener.onIsPlayingChanged(false)
        testScheduler.runCurrent()
        coVerify(exactly = 1) { playStateApi.reportPlaybackProgress(any()) }

        currentItem = UUID.randomUUID()
        every { player.currentPosition } returns 0L
        listener.onIsPlayingChanged(false)
        testScheduler.runCurrent()
        coVerify(exactly = 0) { playStateApi.reportPlaybackProgress(match { it.itemId == currentItem }) }
    }

    @Test
    fun `replacing a video must not report the next videos position for the old item`() = testPlayback {
        every { player.currentPosition } returns 353_000L
        listener.onIsPlayingChanged(true)
        testScheduler.runCurrent()
        listener.onIsPlayingChanged(false)
        // The player is reused before the IO dispatcher gets a chance to run.
        listener.release()
        every { player.currentPosition } returns 150L
        testScheduler.runCurrent()
        coVerify(exactly = 0) { playStateApi.reportPlaybackProgress(match { it.positionTicks == 1_500_000L }) }
        coVerify(exactly = 1) { playStateApi.reportPlaybackStopped(match { it.positionTicks == 3_530_000_000L }) }
    }

    @Test
    fun `direct track selection is reported immediately and persists across timer samples`() = testPlayback {
        every { player.currentPosition } returns 120_000L
        listener.onIsPlayingChanged(true)
        testScheduler.runCurrent()
        listener.streamsChanged(2, 3)
        testScheduler.runCurrent()
        testScheduler.advanceTimeBy(5_001)
        coVerify(exactly = 2) {
            playStateApi.reportPlaybackProgress(match { it.audioStreamIndex == 2 && it.subtitleStreamIndex == 3 })
        }
        listener.streamsChanged(1, -1)
        testScheduler.runCurrent()
        coVerify(exactly = 1) {
            playStateApi.reportPlaybackProgress(match { it.audioStreamIndex == 1 && it.subtitleStreamIndex == null })
        }
        every { player.currentPosition } returns androidx.media3.common.C.TIME_UNSET
        listener.release()
        testScheduler.runCurrent()
        coVerify(exactly = 1) {
            playStateApi.reportPlaybackStopped(match { it.failed == false && it.positionTicks == 1_200_000_000L })
        }
    }

    @Test
    fun `closing before the first frame does not erase the existing resume point`() = testPlayback {
        every { player.currentPosition } returns 0L
        listener.release()
        testScheduler.runCurrent()
        coVerify(exactly = 0) { playStateApi.reportPlaybackStopped(any()) }
    }

    @Test
    fun `a player that never provides a position cannot mark an episode as watched`() = testPlayback {
        every { player.currentPosition } throws IllegalStateException("Backend unavailable")
        listener.onIsPlayingChanged(true)
        testScheduler.runCurrent()
        listener.release()
        testScheduler.runCurrent()
        coVerify(exactly = 1) { playStateApi.reportPlaybackStopped(match { it.failed == true && it.positionTicks == null }) }
    }

    @Test
    fun `a stop at startup zero keeps the resume point`() = testPlayback {
        every { player.currentPosition } returns 0L
        listener.onIsPlayingChanged(true)
        testScheduler.runCurrent()
        listener.release()
        testScheduler.runCurrent()
        coVerify(exactly = 1) { playStateApi.reportPlaybackStopped(match { it.failed == true && it.positionTicks == 0L }) }
    }

    @Test
    fun `a deliberate seek back to zero can be saved on exit`() = testPlayback {
        every { player.currentPosition } returns 60_000L
        listener.onIsPlayingChanged(true)
        testScheduler.runCurrent()
        every { player.currentPosition } returns 0L
        listener.release()
        testScheduler.runCurrent()
        coVerify(exactly = 1) { playStateApi.reportPlaybackStopped(match { it.failed == false && it.positionTicks == 0L }) }
    }

    @Test
    fun `closing before playback releases only the requested transcode and live stream`() = testPlayback {
        val hls = mockk<HlsSegmentApi>()
        val mediaInfo = mockk<MediaInfoApi>()
        every { api.deviceInfo } returns DeviceInfo("test-device", "TV")
        every { api.hlsSegmentApi } returns hls
        every { api.mediaInfoApi } returns mediaInfo
        coEvery { hls.stopEncodingProcess("test-device", "session-a") } returns successResponse(Unit)
        coEvery { mediaInfo.closeLiveStream("stream-a") } returns successResponse(Unit)
        val opening = TrackActivityPlaybackListener(api, player) {
            PlaybackItemState(currentItem, PlayMethod.TRANSCODE, playSessionId = "session-a", liveStreamId = "stream-a")
        }
        opening.release()
        opening.release()
        testScheduler.runCurrent()
        coVerify(exactly = 1) { hls.stopEncodingProcess("test-device", "session-a") }
        coVerify(exactly = 1) { mediaInfo.closeLiveStream("stream-a") }
        coVerify(exactly = 0) { playStateApi.reportPlaybackStopped(any()) }
    }

    @Test
    fun `a late zero after the end event cannot reset a completed episode`() = testPlayback {
        every { player.currentPosition } returns 60_000L
        listener.onIsPlayingChanged(true)
        testScheduler.runCurrent()
        every { player.currentPosition } returns 0L
        every { player.duration } returns 1_800_000L
        every { player.playbackState } returns Player.STATE_ENDED
        listener.onPlaybackStateChanged(Player.STATE_ENDED)
        listener.onIsPlayingChanged(false)
        testScheduler.runCurrent()
        listener.release()
        testScheduler.runCurrent()
        coVerify(exactly = 1) { playStateApi.reportPlaybackProgress(match { it.positionTicks == 18_000_000_000L }) }
        coVerify(exactly = 1) { playStateApi.reportPlaybackStopped(match { it.failed == false && it.positionTicks == 18_000_000_000L }) }
    }

    @Test
    fun `closing before the first frame cancels a remux but leaves direct play alone`() = testPlayback {
        val hls = mockk<HlsSegmentApi>()
        every { api.deviceInfo } returns DeviceInfo("test-device", "TV")
        every { api.hlsSegmentApi } returns hls
        coEvery { hls.stopEncodingProcess("test-device", "remux") } returns successResponse(Unit)
        TrackActivityPlaybackListener(api, player) {
            PlaybackItemState(currentItem, PlayMethod.DIRECT_STREAM, playSessionId = "remux")
        }.release()
        TrackActivityPlaybackListener(api, player) {
            PlaybackItemState(currentItem, PlayMethod.DIRECT_PLAY, playSessionId = "direct")
        }.release()
        testScheduler.runCurrent()
        coVerify(exactly = 1) { hls.stopEncodingProcess("test-device", "remux") }
        coVerify(exactly = 0) { hls.stopEncodingProcess("test-device", "direct") }
        coVerify(exactly = 0) { playStateApi.reportPlaybackStopped(any()) }
    }

    @Test
    fun `a player read failure leaves the timer alive and the last position available for stop`() = testPlayback {
        every { player.currentPosition } returns 320_000L
        listener.onIsPlayingChanged(true)
        testScheduler.runCurrent()
        every { player.currentPosition } throws IllegalStateException("Backend unavailable")
        testScheduler.advanceTimeBy(5_001)
        every { player.currentPosition } returns 330_000L
        testScheduler.advanceTimeBy(5_000)
        coVerify(exactly = 1) { playStateApi.reportPlaybackProgress(match { it.positionTicks == 3_300_000_000L }) }
        every { player.currentPosition } throws IllegalStateException("Backend unavailable")
        listener.release()
        testScheduler.runCurrent()
        coVerify(exactly = 1) { playStateApi.reportPlaybackStopped(match { it.positionTicks == 3_300_000_000L }) }
    }

    @Test
    fun `releasing twice cannot report the replacement players position`() = testPlayback {
        every { player.currentPosition } returns 353_000L
        listener.onIsPlayingChanged(true)
        testScheduler.runCurrent()
        listener.release()
        every { player.currentPosition } returns 0L
        listener.release()
        testScheduler.runCurrent()
        coVerify(exactly = 1) { playStateApi.reportPlaybackStopped(any()) }
        coVerify(exactly = 0) { playStateApi.reportPlaybackStopped(match { it.positionTicks == 0L }) }
    }

    @Test
    fun `the final stop follows a slow progress request`() = testPlayback {
        val gate = CompletableDeferred<Unit>()
        val sent = mutableListOf<String>()
        coEvery { playStateApi.reportPlaybackProgress(any()) } coAnswers {
            gate.await()
            sent.add("progress")
            successResponse(Unit)
        }
        coEvery { playStateApi.reportPlaybackStopped(any()) } coAnswers {
            sent.add("stop")
            successResponse(Unit)
        }
        every { player.currentPosition } returns 300_000L
        listener.onIsPlayingChanged(true)
        testScheduler.runCurrent()
        listener.onIsPlayingChanged(false)
        testScheduler.runCurrent()
        every { player.currentPosition } returns 353_000L
        listener.release()
        testScheduler.runCurrent()
        gate.complete(Unit)
        testScheduler.runCurrent()
        assertEquals(listOf("progress", "stop"), sent)
    }

    @Test
    fun `a failed start is retried and does not suppress progress`() = testPlayback {
        var attempts = 0
        coEvery { playStateApi.reportPlaybackStart(any()) } coAnswers {
            if (++attempts < 3) throw IOException("offline")
            successResponse(Unit)
        }
        every { player.currentPosition } returns 310_000L
        listener.onIsPlayingChanged(true)
        testScheduler.advanceTimeBy(5_001)
        assertEquals(2, attempts)
        coVerify(exactly = 1) { playStateApi.reportPlaybackProgress(match { it.positionTicks == 3_100_000_000L }) }
        testScheduler.advanceTimeBy(10_000)
        assertEquals(3, attempts)
        listener.release()
        testScheduler.advanceTimeBy(20_000)
        coVerify(exactly = 3) { playStateApi.reportPlaybackProgress(any()) }
        coVerify(exactly = 1) { playStateApi.reportPlaybackStopped(any()) }
    }

    @Test
    fun `a stalled start cannot hold the next episode hostage or let its start overtake the stop`() = testPlayback {
        val order = Mutex()
        val nextId = UUID.randomUUID()
        val events = mutableListOf<String>()
        coEvery { playStateApi.reportPlaybackStart(match { it.itemId == itemId }) } coAnswers {
            events.add("first start")
            awaitCancellation()
        }
        coEvery { playStateApi.reportPlaybackStopped(match { it.itemId == itemId }) } coAnswers {
            events.add("first stop")
            successResponse(Unit)
        }
        coEvery { playStateApi.reportPlaybackStart(match { it.itemId == nextId }) } coAnswers {
            events.add("next start")
            successResponse(Unit)
        }
        val old = TrackActivityPlaybackListener(api, player, order) { PlaybackItemState(itemId, PlayMethod.DIRECT_PLAY) }
        val next = TrackActivityPlaybackListener(api, player, order) { PlaybackItemState(nextId, PlayMethod.DIRECT_PLAY) }
        every { player.currentPosition } returns 353_000L
        try {
            old.onIsPlayingChanged(true)
            testScheduler.runCurrent()
            old.release()
            next.onIsPlayingChanged(true)
            testScheduler.runCurrent()
            assertEquals(listOf("first start"), events)
            testScheduler.advanceTimeBy(5_001)
        } finally {
            old.release()
            next.release()
        }
        testScheduler.runCurrent()
        assertEquals(listOf("first start", "first stop", "next start"), events)
    }

    @Test
    fun `queued reports cannot use the next accounts credentials`() = testPlayback {
        every { player.currentPosition } returns 300_000L
        listener.onIsPlayingChanged(true)
        testScheduler.runCurrent()
        every { api.accessToken } returns "second-account"
        listener.onIsPlayingChanged(false)
        testScheduler.runCurrent()
        listener.release()
        testScheduler.runCurrent()
        coVerify(exactly = 0) { playStateApi.reportPlaybackProgress(any()) }
        coVerify(exactly = 0) { playStateApi.reportPlaybackStopped(any()) }
    }
}
