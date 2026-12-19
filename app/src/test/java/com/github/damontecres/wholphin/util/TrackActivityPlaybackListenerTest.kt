package com.github.damontecres.wholphin.util

// chillfin: regression tests for remote progress reporting, not from Wholphin.

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import androidx.media3.exoplayer.Renderer
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.ui.chili.ChiliVideoWatch
import com.github.damontecres.wholphin.ui.handy.FernUhr
import com.github.damontecres.wholphin.ui.successResponse
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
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

    private fun TestScope.withVideo(block: (ExoPlayer, ChiliVideoWatch, DecoderCounters) -> Unit) {
        val exo = mockk<ExoPlayer>(relaxed = true)
        val counters = DecoderCounters()
        every { exo.videoDecoderCounters } returns counters
        every { exo.playbackState } returns Player.STATE_READY
        every { exo.playWhenReady } returns true
        every { exo.isPlaying } returns true
        every { exo.playerError } returns null
        every { exo.isCurrentMediaItemSeekable } returns true
        every { exo.currentMediaItem } returns mockk<MediaItem>()
        every { exo.currentPosition } returns 120_000L
        every { exo.duration } returns 600_000L
        listener = TrackActivityPlaybackListener(api, exo) { PlaybackItemState(currentItem, PlayMethod.DIRECT_PLAY) }
        val watch = ChiliVideoWatch(exo, this, 120_000) { testScheduler.currentTime }
        listener.videoWatch = watch
        try {
            block(exo, watch, counters)
        } finally {
            listener.release()
            watch.close()
        }
    }

    @Test
    fun `a paused reload also restarts reporting for a backend with only a ready event`() = testPlayback {
        every { player.isPlaying } returns false
        every { player.playWhenReady } returns false
        every { player.currentPosition } returns 26_000L
        listener.onPlaybackStateChanged(Player.STATE_READY)
        testScheduler.runCurrent()
        coVerify(exactly = 0) { playStateApi.reportPlaybackStart(any()) }
        listener.pausedReload = true
        listener.onPlaybackStateChanged(Player.STATE_READY)
        listener.onRenderedFirstFrame()
        testScheduler.runCurrent()
        coVerify(exactly = 1) {
            playStateApi.reportPlaybackStart(match { it.isPaused && it.positionTicks == 260_000_000L })
        }
    }

    @Test
    fun `a paused reload keeps the remote session after the replacement frame appears`() = testPlayback {
        every { player.isPlaying } returns false
        every { player.playWhenReady } returns false
        every { player.currentPosition } returns 61_000L
        listener.pausedReload = true
        listener.onIsPlayingChanged(false)
        testScheduler.runCurrent()
        coVerify(exactly = 0) { playStateApi.reportPlaybackStart(any()) }
        listener.onRenderedFirstFrame()
        listener.onRenderedFirstFrame()
        testScheduler.runCurrent()
        coVerify(exactly = 1) {
            playStateApi.reportPlaybackStart(match { it.isPaused && it.positionTicks == 610_000_000L })
        }
        verify(exactly = 0) { player.play() }
    }

    @Test
    fun `start progress and stop describe the playing cut of the same library item`() = testPlayback {
        val alternate = UUID.randomUUID().toString().replace("-", "")
        val playback = mockk<com.github.damontecres.wholphin.ui.playback.CurrentPlayback>(relaxed = true)
        every { playback.item.id } returns itemId
        every { playback.mediaSourceInfo.id } returns alternate
        every { playback.playMethod } returns PlayMethod.DIRECT_PLAY
        val state = PlaybackItemState(playback)
        assertTrue(!state.sameSessionAs(state.copy(mediaSourceId = itemId.toString())))
        listener = TrackActivityPlaybackListener(api, player) { state }
        every { player.currentPosition } returns 64_000L
        listener.onIsPlayingChanged(true)
        testScheduler.runCurrent()
        listener.streamsChanged(1, null)
        testScheduler.runCurrent()
        listener.release()
        testScheduler.runCurrent()

        coVerify(exactly = 1) {
            playStateApi.reportPlaybackStart(match { it.itemId == itemId && it.mediaSourceId == alternate })
        }
        coVerify(exactly = 1) {
            playStateApi.reportPlaybackProgress(
                match { it.itemId == itemId && it.mediaSourceId == alternate && it.audioStreamIndex == 1 },
            )
        }
        coVerify(exactly = 1) {
            playStateApi.reportPlaybackStopped(match { it.itemId == itemId && it.mediaSourceId == alternate })
        }
    }

    @Test
    fun `clock without a first frame cannot start or finish a video and only reopens once`() = testPlayback {
        withVideo { exo, watch, _ ->
            listener.onIsPlayingChanged(true)
            every { exo.currentPosition } returns 155_000
            testScheduler.advanceTimeBy(4_999)
            assertEquals(null, watch.message)
            testScheduler.advanceTimeBy(2)
            assertEquals(R.string.chili_wait_picture, watch.message)
            assertEquals(120_000L, watch.positionMs)
            testScheduler.advanceTimeBy(60_000)
            verify(exactly = 1) { exo.setMediaItem(any(), 120_000L) }
            verify(exactly = 1) { exo.prepare() }
            listener.onPlaybackStateChanged(Player.STATE_ENDED)
        }
        testScheduler.runCurrent()
        coVerify(exactly = 0) { playStateApi.reportPlaybackStart(any()) }
        coVerify(exactly = 0) { playStateApi.reportPlaybackStopped(any()) }
    }

    @Test
    fun `stuck video pins progress and final stop even if audio reaches the end`() = testPlayback {
        withVideo { exo, watch, counters ->
            listener.onIsPlayingChanged(true)
            watch.onRenderedFirstFrame()
            listener.onRenderedFirstFrame()
            testScheduler.runCurrent()
            counters.renderedOutputBufferCount = 6
            every { exo.currentPosition } returns 120_250
            testScheduler.advanceTimeBy(251)
            counters.droppedBufferCount = 100
            every { exo.currentPosition } returns 600_000
            testScheduler.advanceTimeBy(6_000)
            assertEquals(120_250L, watch.positionMs)
            coVerify { playStateApi.reportPlaybackProgress(match { it.positionTicks == 1_202_500_000L && it.isPaused == true }) }
            every { exo.playbackState } returns Player.STATE_ENDED
            listener.onPlaybackStateChanged(Player.STATE_ENDED)
        }
        testScheduler.runCurrent()
        coVerify { playStateApi.reportPlaybackStopped(match { it.positionTicks == 1_202_500_000L }) }
        coVerify(exactly = 0) { playStateApi.reportPlaybackProgress(match { it.positionTicks == 6_000_000_000L }) }
    }

    @Test
    fun `a longer audio track can finish normally without dropped video frames`() = testPlayback {
        withVideo { exo, watch, _ ->
            val renderer = mockk<Renderer>()
            every { exo.rendererCount } returns 1
            every { exo.getRendererType(0) } returns C.TRACK_TYPE_VIDEO
            every { exo.getRenderer(0) } returns renderer
            every { renderer.state } returns Renderer.STATE_STARTED
            every { renderer.isEnded } answers { testScheduler.currentTime >= 2_000 }
            val message = mockk<PlayerMessage>(relaxed = true)
            every { exo.createMessage(any()) } answers {
                firstArg<PlayerMessage.Target>().handleMessage(0, null)
                message
            }
            every { exo.currentPosition } returns 575_000
            watch.onRenderedFirstFrame()
            every { exo.currentPosition } answers { 575_000 + testScheduler.currentTime }
            testScheduler.advanceTimeBy(21_001)
            verify(exactly = 2) { exo.createMessage(any()) }
            verify(exactly = 0) { exo.stop() }
            assertEquals(null, watch.message)
            assertTrue(watch.positionMs >= 595_000)
            every { exo.playbackState } returns Player.STATE_ENDED
            assertTrue(watch.confirmedEnd())
        }
    }

    @Test
    fun `resume retries the placeholder but leaves known nonseekable streams alone`() = testPlayback {
        withVideo { exo, _, _ ->
            val timeline = mockk<Timeline>()
            every { exo.isCurrentMediaItemSeekable } returns false
            every { exo.currentTimeline } returns timeline
            every { exo.currentMediaItemIndex } returns 0
            every { timeline.windowCount } returns 1
            every { timeline.isEmpty } returns false
            val window = mockk<Timeline.Window>()
            every { timeline.getWindow(0, any()) } returns window
            testScheduler.advanceTimeBy(21_000)
            verify(exactly = 0) { exo.stop() }
            window.isPlaceholder = true
            every { exo.isCurrentMediaItemDynamic } returns true
            testScheduler.advanceTimeBy(501)
            verify(exactly = 1) { exo.setMediaItem(any(), 120_000L) }
        }
    }

    @Test
    fun `a pending playlist can reopen even before the timeline exposes a media item`() = testPlayback {
        withVideo { exo, _, _ ->
            every { exo.isCurrentMediaItemSeekable } returns false
            every { exo.currentMediaItem } returns null
            every { exo.currentTimeline.isEmpty } returns true
            testScheduler.advanceTimeBy(20_001)
            verify(exactly = 1) { exo.setMediaItem(any(), 120_000L) }
        }
    }

    @Test
    fun `returning frames after clock drift replay the gap without a loop`() = testPlayback {
        withVideo { exo, watch, counters ->
            watch.onRenderedFirstFrame()
            every { exo.currentPosition } returns 128_000
            testScheduler.advanceTimeBy(8_000)
            every { exo.playWhenReady } returns false
            watch.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            testScheduler.advanceTimeBy(30_000)
            every { exo.playWhenReady } returns true
            watch.onPlayWhenReadyChanged(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            counters.renderedOutputBufferCount = 1
            testScheduler.advanceTimeBy(251)
            verify(exactly = 1) { exo.seekTo(120_000L) }
            assertEquals(120_000L, watch.positionMs)
            assertEquals(null, watch.message)
            verify(exactly = 0) { exo.prepare() }
        }
    }

    @Test
    fun `resume keeps reading the index before the playable buffer grows`() = testPlayback {
        withVideo { exo, watch, _ ->
            every { exo.playbackState } returns Player.STATE_BUFFERING
            testScheduler.advanceTimeBy(14_000)
            watch.onBandwidthEstimate(mockk(), 10, 81_700, 0)
            testScheduler.advanceTimeBy(12_000)
            verify(exactly = 0) { exo.stop() }
            assertEquals(R.string.chili_buffering, watch.message)
            assertEquals(120_000L, watch.positionMs)
            watch.onRenderedFirstFrame()
            every { exo.playbackState } returns Player.STATE_READY
            testScheduler.advanceTimeBy(500)
            assertEquals(null, watch.message)
            verify(exactly = 0) { exo.prepare() }
        }
    }

    @Test
    fun `resume retries after twenty seconds without bytes even with a bitrate estimate`() = testPlayback {
        withVideo { exo, watch, _ ->
            every { exo.playbackState } returns Player.STATE_BUFFERING
            testScheduler.advanceTimeBy(14_000)
            watch.onBandwidthEstimate(mockk(), 100, 8_192, 0)
            testScheduler.advanceTimeBy(19_999)
            watch.onBandwidthEstimate(mockk(), 0, 0, 1_000_000)
            verify(exactly = 0) { exo.stop() }
            testScheduler.advanceTimeBy(2)
            verify(exactly = 1) { exo.setMediaItem(any(), 120_000L) }
        }
    }

    @Test
    fun `repeated transfers alone cannot postpone a resume retry forever`() = testPlayback {
        withVideo { exo, watch, _ ->
            every { exo.playbackState } returns Player.STATE_BUFFERING
            repeat(3) {
                testScheduler.advanceTimeBy(10_000)
                watch.onBandwidthEstimate(mockk(), 100, 8_192, 0)
            }
            testScheduler.advanceTimeBy(9_999)
            verify(exactly = 0) { exo.stop() }
            testScheduler.advanceTimeBy(2)
            verify(exactly = 1) { exo.setMediaItem(any(), 120_000L) }
        }
    }

    @Test
    fun `a transfer cannot delay recovery after the first picture`() = testPlayback {
        withVideo { exo, watch, _ ->
            watch.onRenderedFirstFrame()
            every { exo.playbackState } returns Player.STATE_BUFFERING
            testScheduler.advanceTimeBy(14_000)
            watch.onBandwidthEstimate(mockk(), 100, 8_192, 0)
            testScheduler.advanceTimeBy(6_001)
            verify(exactly = 1) { exo.setMediaItem(any(), 120_000L) }
        }
    }

    @Test
    fun `slow data keeps loading then recovers without restart or stale message`() = testPlayback {
        withVideo { exo, watch, counters ->
            every { exo.playbackState } returns Player.STATE_BUFFERING
            every { exo.bufferedPosition } answers { 120_000 + testScheduler.currentTime / 10 }
            testScheduler.advanceTimeBy(30_001)
            assertEquals(R.string.chili_buffering, watch.message)
            every { exo.playbackState } returns Player.STATE_READY
            watch.onRenderedFirstFrame()
            assertEquals(null, watch.message)
            counters.renderedOutputBufferCount = 120
            every { exo.currentPosition } returns 599_500
            testScheduler.advanceTimeBy(251)
            assertTrue(watch.confirmedEnd())
            verify(exactly = 0) { exo.stop() }
        }
        assertTrue(ChiliVideoWatch.diagnostics().contains("waitMs=30001"))
    }

    @Test
    fun `pause suppression seek and disposal disarm a pending restart`() = testPlayback {
        withVideo { exo, watch, _ ->
            testScheduler.advanceTimeBy(19_999)
            every { exo.playWhenReady } returns false
            testScheduler.advanceTimeBy(30_000)
            assertEquals(null, watch.message)
            every { exo.playWhenReady } returns true
            every { exo.playbackSuppressionReason } returns Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
            testScheduler.advanceTimeBy(30_000)
            every { exo.playbackSuppressionReason } returns Player.PLAYBACK_SUPPRESSION_REASON_NONE
            testScheduler.advanceTimeBy(19_000)
            val target = Player.PositionInfo(null, 0, null, null, 0, 60_000, 60_000, -1, -1)
            watch.onPositionDiscontinuity(target, target, Player.DISCONTINUITY_REASON_SEEK)
            testScheduler.advanceTimeBy(2_000)
            assertEquals(60_000L, watch.positionMs)
            watch.close()
            testScheduler.advanceTimeBy(30_000)
            verify(exactly = 0) { exo.stop() }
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
