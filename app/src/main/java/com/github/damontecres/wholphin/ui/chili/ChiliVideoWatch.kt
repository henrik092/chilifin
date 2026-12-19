package com.github.damontecres.wholphin.ui.chili

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.github.damontecres.wholphin.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.concurrent.atomic.AtomicReference

// One instance per on-demand TV video. All calls, including the final report, run on the player thread.
@OptIn(UnstableApi::class)
internal class ChiliVideoWatch(
    private val player: ExoPlayer,
    scope: CoroutineScope,
    startMs: Long,
    private val openedItem: MediaItem? = player.currentMediaItem,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) : Player.Listener, AnalyticsListener {
    private val started = now()
    private var frames = frameCount()
    private var lastPicture = started
    private var lastData = started
    private var bufferEnd = 0L
    private var lastLog = started
    private var waitingSince: Long? = null
    private var retried = false
    private var correctedDrift = false
    private var checkGap = false
    private var bandwidth = -1L
    private var decoder = "none"
    private var discardedAtFrame = 0
    private var videoEnded: AtomicReference<Boolean?>? = null
    private var lastEndCheck = 0L
    private var cleanEnd = false
    // The current open must render a frame. hasPicture also includes an earlier attempt.
    private var firstFrame = false
    private var closed = false

    var positionMs = startMs.coerceAtLeast(0)
        private set
    var hasPicture = false
        private set
    var message by mutableStateOf<Int?>(null)
        private set

    val stalled get() = !firstFrame || now() - lastPicture >= 1_000

    // A genuine end can reset the player clock to zero. A drifting audio clock cannot finish a video.
    fun confirmedEnd(): Boolean {
        if (!hasPicture) return false
        if (player.duration > 0 && positionMs >= player.duration - 2_000) return true
        // At EOS every renderer has finished. A longer audio/subtitle track or an imprecise
        // container duration is normal if no video frames went missing after the last picture.
        if (player.playbackState == Player.STATE_ENDED && discardedAtFrame >= 0 && discarded() == discardedAtFrame) cleanEnd = true
        return cleanEnd
    }

    private fun discarded(): Int {
        val counters = player.videoDecoderCounters ?: return -1
        counters.ensureUpdated()
        return counters.droppedBufferCount + counters.skippedOutputBufferCount
    }

    // Only query a renderer on the playback thread. Late answers belong to the old wait
    // and cannot mark a new seek or a new episode as finished.
    private fun checkVideoEnd(time: Long) {
        // The last frame can precede the end-of-stream marker. Retry a negative answer
        // once a second, keeping at most one outstanding query for this picture.
        val previous = videoEnded
        if (previous != null && (previous.get() != false || time - lastEndCheck < 1_000)) return
        if (discardedAtFrame < 0 || discarded() != discardedAtFrame) return
        val ended = AtomicReference<Boolean?>()
        videoEnded = ended
        lastEndCheck = time
        val renderers = (0 until player.rendererCount)
            .filter { player.getRendererType(it) == C.TRACK_TYPE_VIDEO }
            .map { player.getRenderer(it) }
        if (renderers.isNotEmpty()) {
            player.createMessage { _, _ ->
                ended.set(renderers.any { it.state != Renderer.STATE_DISABLED && it.isEnded })
            }.send()
        }
    }

    private val job = scope.launch {
        while (isActive) {
            delay(250)
            sample()
        }
    }

    init {
        player.addListener(this)
        player.addAnalyticsListener(this)
        log("open")
    }

    private fun frameCount(): Int {
        val counters = player.videoDecoderCounters ?: return 0
        counters.ensureUpdated()
        return counters.renderedOutputBufferCount
    }

    override fun onRenderedFirstFrame() {
        if (closed) return
        firstFrame = true
        hasPicture = true
        recordPicture(now())
        log("first-frame")
    }

    private fun recordPicture(time: Long) {
        frames = frameCount()
        discardedAtFrame = discarded()
        videoEnded = null
        cleanEnd = false
        // If audio ran ahead during a visible freeze, the first returning frame can already
        // be seconds beyond the last watched scene. Replay the gap once, without a seek loop.
        val current = player.currentPosition.coerceAtLeast(0)
        if (!correctedDrift && checkGap &&
            current > positionMs + 2_000 && player.isCurrentMediaItemSeekable &&
            !player.isCurrentMediaItemLive && !player.isCurrentMediaItemDynamic
        ) {
            correctedDrift = true
            checkGap = false
            reset("restore-gap")
            player.seekTo(positionMs)
            return
        }
        lastPicture = time
        lastData = time
        checkGap = false
        positionMs = current
        finishWait("picture")
    }

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK) {
            // An explicit seek (including a paused seek to zero) is an intentional new anchor.
            checkGap = false
            videoEnded = null
            cleanEnd = false
            positionMs = newPosition.positionMs.coerceAtLeast(0)
            frames = frameCount()
            reset("seek")
        }
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        reset(if (playWhenReady) "play" else "pause")
    }

    override fun onBandwidthEstimate(
        eventTime: AnalyticsListener.EventTime,
        totalLoadTimeMs: Int,
        totalBytesLoaded: Long,
        bitrateEstimate: Long,
    ) {
        if (totalLoadTimeMs > 0) bandwidth = totalBytesLoaded * 8 / totalLoadTimeMs
        // A progressive resume can fetch the index and seek before bufferedPosition moves.
        // Bandwidth samples can include unrelated reads. Allow at most one extra timeout
        // from those samples alone, without shortening an actual buffer extension.
        if (!hasPicture && positionMs > 0 && player.playbackState == Player.STATE_BUFFERING && totalBytesLoaded > 0) {
            lastData = maxOf(lastData, minOf(now(), lastPicture + STALL_TIMEOUT_MS))
        }
    }

    override fun onVideoDecoderInitialized(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) {
        decoder = codecLabel(decoderName)
        log("decoder-ready initMs=$initializationDurationMs")
    }

    private fun codecLabel(name: String) = name.take(96).filter { it.isLetterOrDigit() || it in "._-" }

    override fun onVideoInputFormatChanged(
        eventTime: AnalyticsListener.EventTime,
        format: Format,
        decoderReuseEvaluation: DecoderReuseEvaluation?,
    ) {
        if (decoderReuseEvaluation != null && decoderReuseEvaluation.result != DecoderReuseEvaluation.REUSE_RESULT_NO) {
            decoder = codecLabel(decoderReuseEvaluation.decoderName)
            log("decoder-reused")
        }
    }

    override fun onVideoDisabled(eventTime: AnalyticsListener.EventTime, decoderCounters: DecoderCounters) {
        decoder = "none"
    }

    private fun reset(event: String) {
        lastPicture = now()
        lastData = lastPicture
        bufferEnd = player.bufferedPosition
        finishWait(event)
    }

    private fun finishWait(event: String) {
        if (waitingSince != null) log(event)
        waitingSince = null
        message = null
    }

    private fun canReopen(): Boolean {
        if (player.isCurrentMediaItemLive) return false
        // Before the first bytes of a progressive VOD arrive, Media3's placeholder
        // window has no seek map. Repeating the original open is safe at this point.
        if (!hasPicture && !player.isCurrentMediaItemSeekable) {
            val timeline = player.currentTimeline
            if (timeline.isEmpty) return true
            val index = player.currentMediaItemIndex
            if (index in 0 until timeline.windowCount &&
                timeline.getWindow(index, Timeline.Window()).isPlaceholder
            ) return true
        }
        return !player.isCurrentMediaItemDynamic && (positionMs == 0L || player.isCurrentMediaItemSeekable)
    }

    private fun sample() {
        val time = now()
        val state = player.playbackState
        if (!player.playWhenReady || player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE ||
            (state != Player.STATE_READY && state != Player.STATE_BUFFERING) || player.playerError != null
        ) {
            reset("inactive")
            return
        }
        val count = frameCount()
        if (firstFrame && count > 0 && count != frames) {
            recordPicture(time)
        } else if (state == Player.STATE_BUFFERING || !firstFrame || time - lastPicture >= 1_000) {
            if (firstFrame && state == Player.STATE_READY && time - lastPicture >= 1_000) {
                checkVideoEnd(time)
                if (videoEnded?.get() == true && discarded() == discardedAtFrame) {
                    positionMs = player.currentPosition.coerceAtLeast(0)
                    lastPicture = time
                    finishWait("audio-tail")
                    return
                }
            }
            if (waitingSince == null) {
                waitingSince = lastPicture
                log("waiting")
            }
            if (player.bufferedPosition > bufferEnd) lastData = time
            val elapsed = time - lastPicture
            if (elapsed >= 5_000) {
                checkGap = true
                message = when {
                    retried && !firstFrame -> R.string.chili_retry_wait
                    state == Player.STATE_BUFFERING -> R.string.chili_buffering
                    else -> R.string.chili_wait_picture
                }
            }
            if (!retried && elapsed >= STALL_TIMEOUT_MS && (state == Player.STATE_READY || time - lastData >= STALL_TIMEOUT_MS) &&
                canReopen()
            ) {
                val item = player.currentMediaItem ?: openedItem ?: return
                retried = true
                log("restart")
                firstFrame = false
                videoEnded = null
                reset("reopening")
                message = R.string.chili_reopening
                // Reopen the same source, preserving track preferences, session, speed and play intent.
                player.stop()
                player.setMediaItem(item, positionMs)
                player.prepare()
                return
            }
        }
        bufferEnd = player.bufferedPosition
        if (time - lastLog >= (if (waitingSince != null) 5_000 else 30_000)) log("sample")
    }

    private fun log(event: String) {
        val time = now()
        lastLog = time
        val line = "TV video $event elapsedMs=${time - started} state=${player.playbackState} " +
            "clockMs=${player.currentPosition} confirmedMs=$positionMs bufferMs=${player.totalBufferedDuration} " +
            "lastKbps=$bandwidth decoder=$decoder frames=$frames discarded=${discarded()} waitMs=${waitingSince?.let { time - it } ?: 0}"
        history.hinzufuegen(line)
        Timber.i(line)
    }

    fun close() {
        if (closed) return
        closed = true
        job.cancel()
        player.removeListener(this)
        player.removeAnalyticsListener(this)
        log("close")
    }

    companion object {
        private const val STALL_TIMEOUT_MS = 20_000L

        // Fire OS can filter debug logs and overwrite logcat before the user reaches Settings.
        private val history = ChiliLogSpeicher()
        fun diagnostics() = history.text()
    }
}
