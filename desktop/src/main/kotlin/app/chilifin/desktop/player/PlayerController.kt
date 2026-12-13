package app.chilifin.desktop.player

import app.chilifin.desktop.mpv.GlContextKind
import app.chilifin.desktop.mpv.MpvPlayer
import app.chilifin.desktop.mpv.NativeMemory
import app.chilifin.desktop.mpv.OpenGlRenderer
import app.chilifin.desktop.mpv.SoftwareRenderer
import app.chilifin.desktop.mpv.VideoRenderer
import app.chilifin.shared.auth.Session
import app.chilifin.shared.browse.BrowseService
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.playback.PlaybackPlan
import app.chilifin.shared.playback.PlaybackService
import app.chilifin.shared.playback.TrackPreference
import app.chilifin.shared.playback.PlayerSnapshot
import app.chilifin.shared.playback.ProgressReporter
import app.chilifin.shared.playback.Segment
import app.chilifin.shared.playback.StreamTrack
import app.chilifin.shared.playback.activeAt
import app.chilifin.shared.runCatchingCancellable
import app.chilifin.shared.store.PlaybackSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.sdk.model.api.MediaSegmentType

/** How mpv's frames get into the window (docs/decisions.md, "PC player: mpv render API"). */
enum class RendererChoice { AUTO, GL, EGL, SW }

/** Player settings that come from the command line. */
data class PlayerOptions(
    val renderer: RendererChoice = RendererChoice.AUTO,
    val hwdec: String = "auto-copy",
    /** false: mpv gets no audio output at all (`--mute`, for tests on shared machines). */
    val audio: Boolean = true,
    val showStats: Boolean = false,
    val extraMpvOptions: Map<String, String> = emptyMap(),
)

/** What the player page shows besides the video. */
data class PlayerUi(
    val item: MediaItem? = null,
    val title: String = "",
    val subtitle: String? = null,
    val plan: PlaybackPlan? = null,
    val loading: Boolean = true,
    val error: String? = null,
    val audioIndex: Int? = null,
    val subtitleIndex: Int? = null,
    /** Intro or recap the user can skip right now. */
    val skippable: Segment? = null,
    val nextEpisode: MediaItem? = null,
    val showNext: Boolean = false,
    /** Seconds until the next episode starts by itself (after the end), null = not counting. */
    val nextCountdown: Int? = null,
    val stillWatching: Boolean = false,
)

/**
 * One playback session: mpv, the renderer, the server's playback plan, progress reports,
 * track changes, skip intro and the next episode. Created when the player opens, closed when it
 * closes. [session] is null for a local file (`--play`), then nothing is reported.
 */
class PlayerController(
    private val scope: CoroutineScope,
    private val session: Session?,
    private val options: PlayerOptions,
    initialVolume: Int,
    private val onVolumeChanged: (Int) -> Unit,
    settings: PlaybackSettings,
    private val episodeTitle: (MediaItem) -> String?,
) {
    val settings: PlaybackSettings = settings.normalized()

    private val _ui = MutableStateFlow(PlayerUi())
    val ui: StateFlow<PlayerUi> = _ui.asStateFlow()

    /** Increases with every new video frame; the video canvas redraws on change. */
    val frames = MutableStateFlow(0L)

    val mpv = MpvPlayer(hwdec = options.hwdec, audio = options.audio, extraOptions = options.extraMpvOptions)
    val renderer: VideoRenderer = try {
        createRenderer(options.renderer)
    } catch (t: Throwable) { // not a coroutine: constructor, rethrows
        mpv.close()
        throw t
    }

    private val playback = session?.let { PlaybackService(it) }
    private val browse = session?.let { BrowseService(it) }
    private var reporter: ProgressReporter? = null
    private val replacing = Mutex()
    private var ticker: Job? = null
    private var loadJob: Job? = null
    private var subtitleJob: Job? = null
    private var pendingExternalSubtitle: StreamTrack? = null
    private val addedExternal = mutableMapOf<Int, Int>()
    private var lastPosition = 0.0
    private var lastVolume = initialVolume
    private val nextUp = NextUp(this.settings)

    /** Set once by [shutdown]; a load that finishes later must not start anything. */
    @Volatile private var shutDown = false

    init {
        mpv.setVolume(initialVolume.toDouble())
        ticker = scope.launch { tickLoop(progressUpdates()) }
    }

    private fun createRenderer(choice: RendererChoice): VideoRenderer {
        val onFrame: () -> Unit = { frames.update { it + 1 } }
        fun sw() = SoftwareRenderer(mpv, onFrame).also { it.start() }
        return when (choice) {
            RendererChoice.SW -> sw()
            RendererChoice.GL -> OpenGlRenderer(mpv, onFrame, GlContextKind.GLFW).also { it.start() }
            RendererChoice.EGL -> OpenGlRenderer(mpv, onFrame, GlContextKind.EGL_SURFACELESS).also { it.start() }
            RendererChoice.AUTO -> {
                val gl = OpenGlRenderer(mpv, onFrame, GlContextKind.GLFW)
                val ok = runCatchingCancellable { gl.start() }.onFailure { println("OpenGL renderer unavailable ($it), using software") }.isSuccess
                when {
                    !ok -> { gl.close(); sw() }
                    gl.isSoftwareGl -> {
                        println("OpenGL runs on the CPU (${gl.glRenderer}), using the software renderer instead")
                        gl.close()
                        sw()
                    }
                    else -> gl
                }
            }
        }
    }

    /** Plays a Jellyfin item; [startSeconds] null resumes at the saved position. */
    fun play(item: MediaItem, startSeconds: Double? = null, tracks: TrackPreference? = null, automatic: Boolean = false) {
        nextUp.startingEpisode(automatic)
        _ui.value = PlayerUi(item = item, title = titleOf(item), subtitle = episodeTitle(item), loading = true)
        start(item, startSeconds, null, null, tracks)
    }

    /** Plays a local file or URL without a server (developer option `--play`). */
    fun playLocal(url: String) {
        _ui.value = PlayerUi(title = url.substringAfterLast('/').substringAfterLast('\\'), loading = true)
        mpv.load(url)
    }

    private fun start(item: MediaItem, startSeconds: Double?, audio: Int?, subtitle: Int?, tracks: TrackPreference? = null) {
        val service = playback ?: return
        val api = session!!.api
        loadJob?.cancel()
        subtitleJob?.cancel()
        pendingExternalSubtitle = null
        loadJob = scope.launch {
            // A second track change may arrive while the first one is still closing the stream.
            replacing.withLock { stopReplaced() }
            val plan = try {
                // Resume from the server's current position, not from the page's cached item:
                // the title may have been watched further on another device in the meantime.
                val current = if (startSeconds == null) {
                    runCatchingCancellable { browse?.item(item.id) }.getOrNull() ?: item
                } else {
                    item
                }
                val first = service.prepare(current, startSeconds, audio, subtitle, settings.maxBitrate)
                // The next episode keeps the languages chosen in the previous one.
                val (a, sub) = tracks?.pick(first) ?: (first.audioIndex to first.subtitleIndex)
                when {
                    a == first.audioIndex && sub == first.subtitleIndex -> first
                    first.trackChangeNeedsReload -> service.prepare(current, startSeconds, a, sub ?: PlaybackService.SUBTITLES_OFF, settings.maxBitrate)
                    else -> first.copy(audioIndex = a, subtitleIndex = sub)
                }
            } catch (e: CancellationException) {
                // Replaced by a newer load or the player closed: not an error to show.
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = e.message ?: e.toString()) }
                return@launch
            }
            ensureActive()
            if (shutDown) return@launch
            addedExternal.clear()
            val audioTrack = plan.audioTracks.firstOrNull { it.index == plan.audioIndex }
            val subTrack = plan.subtitleTracks.firstOrNull { it.index == plan.subtitleIndex }
            pendingExternalSubtitle = subTrack?.takeIf { it.mpvId == null && it.externalUrl != null }
            val aid = audioTrack?.mpvId?.toString() ?: "auto"
            val sid = subTrack?.mpvId?.toString() ?: "no"
            lastPosition = plan.startSeconds
            mpv.load(plan.url, plan.startSeconds, plan.httpHeaders, aid, sid)
            _ui.update {
                it.copy(plan = plan, audioIndex = plan.audioIndex, subtitleIndex = plan.subtitleIndex, error = null)
            }
            val r = ProgressReporter(api, plan, now = System::currentTimeMillis)
            synchronized(this@PlayerController) {
                if (shutDown) return@launch
                reporter = r
            }
            val initial = snapshot(plan.startSeconds)
            reportWhilePlaying { r.start(initial) }
            if (item.kind == ItemKind.EPISODE) {
                val next = runCatchingCancellable { browse?.nextEpisode(item) }.getOrNull()
                _ui.update { if (it.item?.id == item.id) it.copy(nextEpisode = next) else it }
            }
        }
    }

    /**
     * Stops the reporter of the playback being replaced (next episode, reload for a track change).
     * Not cancellable and bounded: closing the player right now cancels the load job, and the old
     * play session would never get its stop.
     */
    private suspend fun stopReplaced() {
        val old = synchronized(this) { reporter.also { reporter = null } } ?: return
        val state = mpv.state.value
        val position = if (state.loaded) state.timePos else lastPosition
        // Otherwise mpv can request another HLS segment after Jellyfin has killed the old
        // transcode, restarting the job with no client left to send a second stop.
        mpv.stop()
        withContext(NonCancellable + Dispatchers.IO) {
            withTimeoutOrNull(5000) { old.stop(position, failed = !state.loaded) }
        }
    }

    // Window close waits on the UI thread. Release the reporter lock on IO even if the player
    // page is disposed meanwhile, and leave time for the final stop within the close budget.
    private suspend fun reportWhilePlaying(send: suspend () -> Unit) {
        withContext(NonCancellable + Dispatchers.IO) { withTimeoutOrNull(1_500) { send() } }
    }

    private fun snapshot(position: Double = lastPosition): PlayerSnapshot {
        val s = mpv.state.value
        val u = _ui.value
        return PlayerSnapshot(
            positionSeconds = position,
            paused = s.paused,
            muted = s.muted,
            volume = s.volume.toInt(),
            audioIndex = u.audioIndex,
            subtitleIndex = u.subtitleIndex,
        )
    }

    private suspend fun tickLoop(updates: SendChannel<suspend () -> Unit>) {
        while (scope.isActive) {
            delay(500)
            val s = mpv.state.value
            val u = _ui.value
            if (s.error != null && u.error == null) _ui.update { it.copy(loading = false, error = s.error) }
            if (s.loaded) {
                if (u.loading && (s.videoWidth > 0 || s.timePos > 0)) _ui.update { it.copy(loading = false) }
                lastPosition = s.timePos
                pendingExternalSubtitle?.let { t ->
                    pendingExternalSubtitle = null
                    loadExternalSubtitle(t)
                }
            }
            if (s.volume.toInt() != lastVolume) {
                lastVolume = s.volume.toInt()
                onVolumeChanged(lastVolume)
            }
            reporter?.let { active ->
                val sample = snapshot()
                updates.trySend {
                    if (reporter === active) reportWhilePlaying { active.tick(sample) }
                }
            }
            val plan = u.plan
            val pos = s.timePos
            val skippable = plan?.segments?.let { it.activeAt(pos, MediaSegmentType.INTRO) ?: it.activeAt(pos, MediaSegmentType.RECAP) }
            val nearEnd = s.duration > 0 && s.duration - pos < 30
            val inOutro = plan?.segments?.activeAt(pos, MediaSegmentType.OUTRO) != null
            val showNext = u.nextEpisode != null && s.loaded && (nearEnd || inOutro || s.ended)
            // A load or error update above can already have replaced this UI state.
            if (u !== _ui.value) continue
            val countdown = nextUp.countdown(showNext && s.ended, System.nanoTime() / 1_000_000)
            if (countdown == 0) {
                playNext(automatic = true)
                continue
            }
            if (skippable != u.skippable || showNext != u.showNext || countdown != u.nextCountdown || nextUp.asking != u.stillWatching) {
                _ui.update { it.copy(skippable = skippable, showNext = showNext, nextCountdown = countdown, stillWatching = nextUp.asking) }
            }
        }
    }

    fun selectAudio(track: StreamTrack) {
        val u = _ui.value
        val plan = u.plan ?: return
        if (plan.trackChangeNeedsReload) {
            u.item?.let { start(it, lastPosition, track.index, u.subtitleIndex ?: PlaybackService.SUBTITLES_OFF) }
            _ui.update { it.copy(loading = true) }
            return
        }
        mpv.setAudioTrack(track.mpvId)
        _ui.update { it.copy(audioIndex = track.index) }
    }

    /** null turns subtitles off. */
    fun selectSubtitle(track: StreamTrack?) {
        val u = _ui.value
        val plan = u.plan ?: return
        if (plan.trackChangeNeedsReload) {
            u.item?.let { start(it, lastPosition, u.audioIndex, track?.index ?: PlaybackService.SUBTITLES_OFF) }
            _ui.update { it.copy(loading = true) }
            return
        }
        subtitleJob?.cancel()
        pendingExternalSubtitle = null
        _ui.update { it.copy(subtitleIndex = track?.index) }
        when {
            track == null -> mpv.setSubtitleTrack(null)
            track.mpvId != null -> mpv.setSubtitleTrack(track.mpvId)
            track.externalUrl != null -> {
                val known = addedExternal[track.index]
                if (known != null) mpv.setSubtitleTrack(known)
                else loadExternalSubtitle(track)
            }
        }
    }

    private fun loadExternalSubtitle(track: StreamTrack) {
        val plan = _ui.value.plan
        subtitleJob?.cancel()
        subtitleJob = scope.launch {
            val id = mpv.addSubtitle(track.externalUrl!!, track.title, track.language) ?: return@launch
            ensureActive()
            if (shutDown || _ui.value.plan !== plan) return@launch
            addedExternal[track.index] = id
            if (_ui.value.subtitleIndex == track.index) mpv.setSubtitleTrack(id)
        }
    }

    fun seekBack() = mpv.seekBy(-settings.skipBackSeconds.toDouble())

    fun seekForward() = mpv.seekBy(settings.skipForwardSeconds.toDouble())

    fun skipSegment() {
        val seg = _ui.value.skippable ?: return
        mpv.seekTo(seg.end)
    }

    fun interaction() = nextUp.interaction()

    fun playNext(automatic: Boolean = false) {
        val u = _ui.value
        val next = u.nextEpisode ?: return
        val tracks = u.plan?.let { TrackPreference.of(it, u.audioIndex, u.subtitleIndex) }
        // start() stops the current reporter first.
        play(next, startSeconds = null, tracks = tracks, automatic = automatic)
    }

    fun cancelAutoNext() {
        nextUp.cancel()
        _ui.update { it.copy(nextCountdown = null) }
    }

    /**
     * Ends the session. Pauses at once (nothing keeps playing while the server is slow), frees the
     * renderer and mpv, and only then reports the stop, waiting at most [reportTimeoutMs] for it.
     * Safe to call twice and from any thread (window close and page dispose both call it).
     */
    suspend fun shutdown(reportTimeoutMs: Long = 5000) {
        val r: ProgressReporter?
        synchronized(this) {
            if (shutDown) return
            shutDown = true
            r = reporter
            reporter = null
        }
        val s = mpv.state.value
        val position = if (s.loaded) s.timePos else lastPosition
        mpv.beginShutdown()
        subtitleJob?.cancel()
        ticker?.cancel()
        loadJob?.cancel()
        renderer.close()
        mpv.close()
        withTimeoutOrNull(reportTimeoutMs) { r?.stop(position, failed = !s.loaded) }
        // glibc keeps what mpv freed; give it back (see NativeMemory). After the stop report, so
        // the server hears about the stop without waiting for the trim.
        NativeMemory.trim()
    }

    companion object {
        const val AUTO_NEXT_SECONDS = 10

        fun titleOf(item: MediaItem): String =
            if (item.kind == ItemKind.EPISODE) item.seriesName ?: item.name else item.name
    }
}

/** Keep the local half-second ticker independent of Jellyfin latency. Only periodic
 * samples use this channel. Start and stop stay ordered by the playback reporter. */
internal fun CoroutineScope.progressUpdates(): SendChannel<suspend () -> Unit> {
    val channel = Channel<suspend () -> Unit>(Channel.CONFLATED)
    launch {
        for (send in channel) send()
    }
    return channel
}
