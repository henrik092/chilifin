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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
    private val progressDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    // start() and stop() run on different threads (UI and the closing thread). [state] makes
    // their check-and-set atomic; [order] serializes start, progress and stop so a slow request
    // cannot overtake the stop when playback is replaced.
    private val state = Mutex()
    private val order = Mutex()
    private var started = false
    private var stopped = false
    private var progressJob: Job? = null
    private var lastReportAt = Long.MIN_VALUE
    private var lastPaused: Boolean? = null
    private var lastPosition = 0.0

    suspend fun start(s: PlayerSnapshot): Unit = order.withLock {
        // Stopped before it started (the player closed while loading): send nothing at all.
        val go = state.withLock { if (started || stopped) false else { started = true; true } }
        if (!go) return@withLock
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
    suspend fun tick(s: PlayerSnapshot): Boolean = withContext(progressDispatcher) {
        // Window close can block the caller's UI dispatcher; release order independently of it.
        order.withLock {
            if (!state.withLock { started && !stopped } || !isDue(s)) return@withLock false
            // A separate child lets stop cancel just the HTTP request, not the player's ticker.
            val request = async(start = CoroutineStart.LAZY) {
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
            }
            val send = state.withLock {
                if (stopped) false else { progressJob = request; true }
            }
            if (!send) {
                request.cancel()
                return@withLock false
            }
            remember(s)
            try {
                request.await()
                true
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                if (!state.withLock { stopped }) throw e
                false
            } finally {
                state.withLock { progressJob = null }
            }
        }
    }

    /** Due after the interval, on a pause change, or after a jump of more than 5 s. */
    internal fun isDue(s: PlayerSnapshot): Boolean {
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

    suspend fun stop(positionSeconds: Double, failed: Boolean = false) {
        val (send, progress) = state.withLock {
            if (stopped) null else { stopped = true; started to progressJob }
        } ?: return
        // Do not spend the bounded stop timeout waiting for a stalled progress request.
        progress?.cancel()
        if (send) order.withLock { sendStop(positionSeconds, failed) }
    }

    private suspend fun sendStop(positionSeconds: Double, failed: Boolean) {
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
    }
}
