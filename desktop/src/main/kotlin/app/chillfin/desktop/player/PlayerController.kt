package app.chillfin.desktop.player

import app.chillfin.desktop.mpv.GlContextKind
import app.chillfin.desktop.mpv.MpvPlayer
import app.chillfin.desktop.mpv.OpenGlRenderer
import app.chillfin.desktop.mpv.SoftwareRenderer
import app.chillfin.desktop.mpv.VideoRenderer
import app.chillfin.shared.auth.Session
import app.chillfin.shared.browse.BrowseService
import app.chillfin.shared.model.ItemKind
import app.chillfin.shared.model.MediaItem
import app.chillfin.shared.playback.PlaybackPlan
import app.chillfin.shared.playback.PlaybackService
import app.chillfin.shared.playback.TrackPreference
import app.chillfin.shared.playback.PlayerSnapshot
import app.chillfin.shared.playback.ProgressReporter
import app.chillfin.shared.playback.Segment
import app.chillfin.shared.playback.StreamTrack
import app.chillfin.shared.playback.activeAt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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
    private val episodeTitle: (MediaItem) -> String?,
) {
    private val _ui = MutableStateFlow(PlayerUi())
    val ui: StateFlow<PlayerUi> = _ui.asStateFlow()

    /** Increases with every new video frame; the video canvas redraws on change. */
    val frames = MutableStateFlow(0L)

    val mpv = MpvPlayer(hwdec = options.hwdec, audio = options.audio, extraOptions = options.extraMpvOptions)
    val renderer: VideoRenderer = createRenderer(options.renderer)

    private val playback = session?.let { PlaybackService(it) }
    private val browse = session?.let { BrowseService(it) }
    private var reporter: ProgressReporter? = null
    private var ticker: Job? = null
    private var loadJob: Job? = null
    private var pendingExternalSubtitle: StreamTrack? = null
    private val addedExternal = mutableMapOf<Int, Int>()
    private var lastPosition = 0.0
    private var lastVolume = initialVolume
    private var autoNextCancelled = false

    init {
        mpv.setVolume(initialVolume.toDouble())
        ticker = scope.launch { tickLoop() }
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
                val ok = runCatching { gl.start() }.onFailure { println("OpenGL renderer unavailable ($it), using software") }.isSuccess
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
    fun play(item: MediaItem, startSeconds: Double? = null, tracks: TrackPreference? = null) {
        autoNextCancelled = false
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
        loadJob = scope.launch {
            reporter?.stop(lastPosition)
            reporter = null
            val plan = try {
                val first = service.prepare(item, startSeconds, audio, subtitle)
                // The next episode keeps the languages chosen in the previous one.
                val (a, sub) = tracks?.pick(first) ?: (first.audioIndex to first.subtitleIndex)
                when {
                    a == first.audioIndex && sub == first.subtitleIndex -> first
                    first.trackChangeNeedsReload -> service.prepare(item, startSeconds, a, sub ?: PlaybackService.SUBTITLES_OFF)
                    else -> first.copy(audioIndex = a, subtitleIndex = sub)
                }
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = e.message ?: e.toString()) }
                return@launch
            }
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
            reporter = r
            r.start(snapshot(plan.startSeconds))
            if (item.kind == ItemKind.EPISODE) {
                val next = runCatching { browse?.nextEpisode(item) }.getOrNull()
                _ui.update { if (it.item?.id == item.id) it.copy(nextEpisode = next) else it }
            }
        }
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

    private suspend fun tickLoop() {
        var countdownStep = 0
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
                    mpv.addSubtitle(t.externalUrl!!, t.title, t.language)?.let { addedExternal[t.index] = it }
                }
            }
            if (s.volume.toInt() != lastVolume) {
                lastVolume = s.volume.toInt()
                onVolumeChanged(lastVolume)
            }
            reporter?.tick(snapshot())
            val plan = u.plan
            val pos = s.timePos
            val skippable = plan?.segments?.let { it.activeAt(pos, MediaSegmentType.INTRO) ?: it.activeAt(pos, MediaSegmentType.RECAP) }
            val nearEnd = s.duration > 0 && s.duration - pos < 30
            val inOutro = plan?.segments?.activeAt(pos, MediaSegmentType.OUTRO) != null
            val showNext = u.nextEpisode != null && s.loaded && (nearEnd || inOutro || s.ended)
            var countdown = u.nextCountdown
            if (s.ended && u.nextEpisode != null && !autoNextCancelled) {
                if (countdown == null) { countdown = AUTO_NEXT_SECONDS; countdownStep = 0 }
                if (++countdownStep % 2 == 0) countdown -= 1
                if (countdown <= 0) {
                    playNext()
                    continue
                }
            } else {
                countdown = null
            }
            if (skippable != u.skippable || showNext != u.showNext || countdown != u.nextCountdown) {
                _ui.update { it.copy(skippable = skippable, showNext = showNext, nextCountdown = countdown) }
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
        if (plan.trackChangeNeedsReload && (track == null || track.externalUrl == null)) {
            u.item?.let { start(it, lastPosition, u.audioIndex, track?.index ?: PlaybackService.SUBTITLES_OFF) }
            _ui.update { it.copy(loading = true) }
            return
        }
        when {
            track == null -> mpv.setSubtitleTrack(null)
            track.mpvId != null -> mpv.setSubtitleTrack(track.mpvId)
            track.externalUrl != null -> {
                val known = addedExternal[track.index]
                if (known != null) mpv.setSubtitleTrack(known)
                else mpv.addSubtitle(track.externalUrl!!, track.title, track.language)?.let { addedExternal[track.index] = it }
            }
        }
        _ui.update { it.copy(subtitleIndex = track?.index) }
    }

    fun skipSegment() {
        val seg = _ui.value.skippable ?: return
        mpv.seekTo(seg.end)
    }

    fun playNext() {
        val u = _ui.value
        val next = u.nextEpisode ?: return
        val tracks = u.plan?.let { TrackPreference.of(it, u.audioIndex, u.subtitleIndex) }
        scope.launch { reporter?.stop(lastPosition) }
        play(next, startSeconds = null, tracks = tracks)
    }

    fun cancelAutoNext() {
        autoNextCancelled = true
        _ui.update { it.copy(nextCountdown = null) }
    }

    /** Reports the stop to the server. Call before [close]. */
    suspend fun finish() {
        loadJob?.cancel()
        reporter?.stop(lastPosition)
        reporter = null
    }

    /** Frees the renderer and mpv. */
    fun close() {
        ticker?.cancel()
        loadJob?.cancel()
        renderer.close()
        mpv.close()
    }

    companion object {
        const val AUTO_NEXT_SECONDS = 10

        fun titleOf(item: MediaItem): String =
            if (item.kind == ItemKind.EPISODE) item.seriesName ?: item.name else item.name
    }
}
