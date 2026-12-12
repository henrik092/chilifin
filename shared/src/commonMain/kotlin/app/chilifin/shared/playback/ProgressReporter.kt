package app.chilifin.shared.playback

import app.chilifin.shared.model.secondsToTicks
import app.chilifin.shared.runCatchingCancellable
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.model.api.PlaybackOrder
import org.jellyfin.sdk.model.api.PlaybackProgressInfo
import org.jellyfin.sdk.model.api.PlaybackStartInfo
import org.jellyfin.sdk.model.api.PlaybackStopInfo
import org.jellyfin.sdk.model.api.RepeatMode
import org.jellyfin.sdk.model.serializer.toUUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What the player reports at a moment. */
data class PlayerSnapshot(
    val positionSeconds: Double,
    val paused: Boolean,
    val muted: Boolean = false,
    val volume: Int = 100,
    val audioIndex: Int? = null,
    val subtitleIndex: Int? = null,
)

/**
 * Tells the server about a playback: start, progress every [intervalMillis] and right away on
 * pause/resume or a jump, stop. The server saves the position from these reports and marks the
 * item as played when the stop position is past its threshold (90 % by default).
 * Errors are swallowed: a missing report must never stop the video.
 */
class ProgressReporter(
    private val api: ApiClient,
    private val plan: PlaybackPlan,
    private val now: () -> Long,
    private val intervalMillis: Long = 10_000,
) {
    // Closing the window and advancing to the next episode may race an outstanding request.
    // Check state and send under the same lock so the stop is always the last report.
    private val order = Mutex()
    private var started = false
    private var stopped = false
    private var lastReportAt = Long.MIN_VALUE
    private var lastPaused: Boolean? = null
    private var lastPosition = 0.0

    suspend fun start(s: PlayerSnapshot): Unit = order.withLock {
        // Stopped before it started (the player closed while loading): send nothing at all.
        if (started || stopped) return@withLock
        started = true
        remember(s)
        runCatchingCancellable {
            api.playStateApi.reportPlaybackStart(
                PlaybackStartInfo(
                    canSeek = true,
                    itemId = plan.item.id.toUUID(),
                    mediaSourceId = plan.mediaSourceId,
                    audioStreamIndex = s.audioIndex,
                    subtitleStreamIndex = s.subtitleIndex ?: PlaybackService.SUBTITLES_OFF,
                    isPaused = s.paused,
                    isMuted = s.muted,
                    volumeLevel = s.volume,
                    positionTicks = secondsToTicks(s.positionSeconds),
                    playMethod = plan.playMethod,
                    playSessionId = plan.playSessionId,
                    repeatMode = RepeatMode.REPEAT_NONE,
                    playbackOrder = PlaybackOrder.DEFAULT,
                ),
            )
        }
    }

    /** Call regularly (e.g. every second); sends only when due. Returns true if it sent. */
    suspend fun tick(s: PlayerSnapshot): Boolean = order.withLock {
        if (!started || stopped || !isDue(s)) return@withLock false
        remember(s)
        runCatchingCancellable {
            api.playStateApi.reportPlaybackProgress(
                PlaybackProgressInfo(
                    canSeek = true,
                    itemId = plan.item.id.toUUID(),
                    mediaSourceId = plan.mediaSourceId,
                    audioStreamIndex = s.audioIndex,
                    subtitleStreamIndex = s.subtitleIndex ?: PlaybackService.SUBTITLES_OFF,
                    isPaused = s.paused,
                    isMuted = s.muted,
                    volumeLevel = s.volume,
                    positionTicks = secondsToTicks(s.positionSeconds),
                    playMethod = plan.playMethod,
                    playSessionId = plan.playSessionId,
                    repeatMode = RepeatMode.REPEAT_NONE,
                    playbackOrder = PlaybackOrder.DEFAULT,
                ),
            )
        }
        true
    }

    /** Due after the interval, on a pause change, or after a jump of more than 5 s. */
    private fun isDue(s: PlayerSnapshot): Boolean {
        val t = now()
        if (lastReportAt == Long.MIN_VALUE || t - lastReportAt >= intervalMillis) return true
        if (lastPaused != s.paused) return true
        val elapsed = (t - lastReportAt) / 1000.0
        val expected = if (s.paused) lastPosition else lastPosition + elapsed
        return kotlin.math.abs(s.positionSeconds - expected) > 5.0
    }

    private fun remember(s: PlayerSnapshot) {
        lastReportAt = now()
        lastPaused = s.paused
        lastPosition = s.positionSeconds
    }

    suspend fun stop(positionSeconds: Double, failed: Boolean = false) = order.withLock {
        if (stopped) return@withLock
        stopped = true
        if (!started) return@withLock
        runCatchingCancellable {
            api.playStateApi.reportPlaybackStopped(
                PlaybackStopInfo(
                    itemId = plan.item.id.toUUID(),
                    mediaSourceId = plan.mediaSourceId,
                    positionTicks = secondsToTicks(positionSeconds),
                    playSessionId = plan.playSessionId,
                    failed = failed,
                ),
            )
        }
        Unit
    }
}
