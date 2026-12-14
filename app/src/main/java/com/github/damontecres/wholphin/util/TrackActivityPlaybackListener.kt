package com.github.damontecres.wholphin.util

import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.github.damontecres.wholphin.ui.chili.ChiliVideoWatch
import com.github.damontecres.wholphin.ui.playback.CurrentPlayback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.hlsSegmentApi
import org.jellyfin.sdk.api.client.extensions.mediaInfoApi
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaybackOrder
import org.jellyfin.sdk.model.api.PlaybackProgressInfo
import org.jellyfin.sdk.model.api.PlaybackStartInfo
import org.jellyfin.sdk.model.api.PlaybackStopInfo
import org.jellyfin.sdk.model.api.RepeatMode
import org.jellyfin.sdk.model.extensions.inWholeTicks
import timber.log.Timber
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds

/**
 * Listens to playback and periodically saves playback activity to the server
 */
@OptIn(UnstableApi::class)
class TrackActivityPlaybackListener(
    private val api: ApiClient,
    private val player: Player,
    private val reportOrder: Mutex = Mutex(),
    private val getState: () -> PlaybackItemState?,
) : Player.Listener {
    // ChiliFin: sample the item, position and pause state together on the player thread. An
    // IO coroutine reading the player later could save the next episode's position for this one.
    // The tracker outlives the player page just long enough to finish the last stop.
    private val scope = CoroutineScope(WholphinDispatchers.Main.immediate)
    private val server = api.baseUrl
    private val token = api.accessToken
    internal var videoWatch: ChiliVideoWatch? = null
    internal var pausedReload = false
    private var timer: Job? = null
    private var lastSample: Sample? = null
    private var positivePositionItem: UUID? = null
    private var selectedTracks: PlaybackItemState? = null

    /** Direct Play switches tracks without replacing the listener or its playback session. */
    internal fun streamsChanged(audioIndex: Int?, subtitleIndex: Int?) {
        val state = getState() ?: return
        if (released || state.playMethod != PlayMethod.DIRECT_PLAY) return
        selectedTracks =
            state.copy(
                audioStreamIndex = audioIndex?.takeIf { it >= 0 },
                subtitleStreamIndex = subtitleIndex?.takeIf { it >= 0 },
            )
        if (timer != null) sample()?.let(::saveActivity)
    }

    private data class Sample(val state: PlaybackItemState, val position: Long, val paused: Boolean)

    @Volatile
    private var released = false
    @Volatile
    private var startReported = false
    private var reportedProgressItem: UUID? = null
    @Volatile
    private var sampleNumber = 0L

    private fun init() {
        // A failed start must not disable the timer. Retry on the next tick.
        timer = scope.launch {
            while (true) {
                delay(5_000)
                val sample = sample() ?: continue
                reportStart(sample)
                saveActivity(sample)
            }
        }
        sample()?.let(::reportStart)
    }

    // Both backends are queried on the player thread. A temporarily unavailable player must
    // not terminate the periodic job or prevent the final report for the last known position.
    private fun sample(ended: Boolean = false): Sample? {
        val session = getState() ?: return null
        val state = selectedTracks?.takeIf { it.sameSessionAs(session) } ?: session
        return try {
            // Some backends return zero after the end event. A subsequent pause callback
            // or release must keep the actual end until the player leaves STATE_ENDED.
            val watch = videoWatch
            if (watch?.hasPicture == false) return null
            val atEnd = (ended || player.playbackState == Player.STATE_ENDED) && watch?.confirmedEnd() != false
            val duration = if (atEnd) player.duration else 0L
            val position = if (duration > 0) duration else watch?.positionMs ?: player.currentPosition
            Sample(state, position, !player.isPlaying || watch?.stalled == true).also {
                if (position >= 0) lastSample = it
                if (position > 0) positivePositionItem = state.itemId
            }
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: RuntimeException) {
            Timber.w("Playback sample unavailable (%s)", ex.javaClass.simpleName)
            null
        }
    }

    private fun reportStart(sample: Sample) {
        if (released || startReported) return
        val (state, position, paused) = sample
        report("start") {
            if (startReported) return@report
            api.playStateApi.reportPlaybackStart(
                PlaybackStartInfo(
                    canSeek = true,
                    itemId = state.itemId,
                    mediaSourceId = state.mediaSourceId,
                    positionTicks = position.takeIf { it > 0 }?.milliseconds?.inWholeTicks,
                    isPaused = paused,
                    playMethod = state.playMethod,
                    repeatMode = RepeatMode.REPEAT_NONE,
                    playbackOrder = PlaybackOrder.DEFAULT,
                    isMuted = false,
                    audioStreamIndex = state.audioStreamIndex,
                    subtitleStreamIndex = state.subtitleStreamIndex,
                    playSessionId = state.playSessionId,
                    liveStreamId = state.liveStreamId,
                ),
            )
            startReported = true
            Timber.i("Playback started: %s (%s) at %d ms", state.itemId, state.playMethod, position)
        }
    }

    fun release() {
        if (released) return
        released = true
        timer?.cancel()
        val state = getState() ?: return
        if (timer == null) {
            // Opening a stream can start server work before playback starts. Close only this
            // session's resources. A playback stop at zero would erase an existing resume point.
            if (state.playMethod != PlayMethod.DIRECT_PLAY && !state.playSessionId.isNullOrBlank()) {
                report("cancel transcode or remux", final = true) {
                    api.hlsSegmentApi.stopEncodingProcess(api.deviceInfo.id, state.playSessionId)
                }
            }
            if (!state.liveStreamId.isNullOrBlank()) {
                report("close live stream", final = true) { api.mediaInfoApi.closeLiveStream(state.liveStreamId) }
            }
            return
        }
        sample()
        val position = lastSample?.takeIf { it.state.sameSessionAs(state) }?.position
        // Jellyfin treats a successful stop without a position as completion. Until the first
        // positive sample a zero is also ambiguous. Still close the session in either case.
        val failed = position == null || (position == 0L && positivePositionItem != state.itemId)
        report("stop", final = true) {
            api.playStateApi.reportPlaybackStopped(
                PlaybackStopInfo(
                    itemId = state.itemId,
                    mediaSourceId = state.mediaSourceId,
                    positionTicks = position?.milliseconds?.inWholeTicks,
                    failed = failed,
                    playSessionId = state.playSessionId,
                    liveStreamId = state.liveStreamId,
                ),
            )
            Timber.i("Playback stopped: %s (%s) at %s ms, failed=%s", state.itemId, state.playMethod, position, failed)
        }
    }

    override fun onRenderedFirstFrame() {
        // A quality change replaces the server session even while paused. Report the new
        // paused frame once it exists, so the remote still has a session to resume.
        if (released || timer != null || videoWatch?.hasPicture == false) return
        if (player.isPlaying || (pausedReload && !player.playWhenReady)) init()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (released) return
        if (timer != null) {
            sample()?.let(::saveActivity)
        } else if (isPlaying && videoWatch?.hasPicture != false) {
            init()
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        // MPV can be ready and paused without sending onRenderedFirstFrame.
        if (playbackState == Player.STATE_READY && pausedReload && !released && timer == null &&
            !player.playWhenReady && videoWatch?.hasPicture != false
        ) init()
        if (!released && timer != null && playbackState == Player.STATE_ENDED) {
            sample(ended = true)?.let(::saveActivity)
        }
    }

    private fun saveActivity(sample: Sample) {
        val (state, position, paused) = sample
        val number = ++sampleNumber
        report("progress") {
            // Coalesce rapid state changes while the previous report is in flight. A paused
            // seek to zero is intentional; a startup zero for a new item is not.
            if (number != sampleNumber || position < 0 || (position == 0L && reportedProgressItem != state.itemId)) {
                return@report
            }
            api.playStateApi.reportPlaybackProgress(
                PlaybackProgressInfo(
                    itemId = state.itemId,
                    mediaSourceId = state.mediaSourceId,
                    positionTicks = position.milliseconds.inWholeTicks,
                    canSeek = true,
                    isPaused = paused,
                    isMuted = false,
                    playMethod = state.playMethod,
                    repeatMode = RepeatMode.REPEAT_NONE,
                    playbackOrder = PlaybackOrder.DEFAULT,
                    audioStreamIndex = state.audioStreamIndex,
                    subtitleStreamIndex = state.subtitleStreamIndex,
                    playSessionId = state.playSessionId,
                    liveStreamId = state.liveStreamId,
                ),
            )
            reportedProgressItem = state.itemId
        }
    }

    // The view model shares the mutex across stream/episode replacements. Finish an in-flight
    // report before the stop and the next start. A slow server must never block the UI.
    private fun report(
        name: String,
        final: Boolean = false,
        send: suspend () -> Unit,
    ) {
        scope.launch {
            reportOrder.withLock {
                if (released && !final) return@withLock
                try {
                    val sent = withTimeoutOrNull(4_000) {
                        withContext(WholphinDispatchers.IO) {
                            if ((!released || final) && api.baseUrl == server && api.accessToken == token) send()
                        }
                    }
                    if (sent == null) Timber.w("Playback %s report timed out", name)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.w("Playback %s report failed (%s)", name, ex.javaClass.simpleName)
                }
            }
        }
    }
}

data class PlaybackItemState(
    val itemId: UUID,
    val playMethod: PlayMethod,
    val audioStreamIndex: Int? = null,
    val subtitleStreamIndex: Int? = null,
    val playSessionId: String? = null,
    val liveStreamId: String? = null,
    val mediaSourceId: String? = null,
) {
    internal fun sameSessionAs(other: PlaybackItemState): Boolean =
        itemId == other.itemId && mediaSourceId == other.mediaSourceId && playMethod == other.playMethod &&
            playSessionId == other.playSessionId && liveStreamId == other.liveStreamId

    constructor(
        playback: CurrentPlayback,
    ) : this(
        itemId = playback.item.id,
        playMethod = playback.playMethod,
        audioStreamIndex = playback.audioIndex.takeIf { it >= 0 },
        subtitleStreamIndex = playback.subtitleIndex.takeIf { it >= 0 },
        playSessionId = playback.playSessionId,
        liveStreamId = playback.liveStreamId,
        mediaSourceId = playback.mediaSourceInfo.id,
    )
}
