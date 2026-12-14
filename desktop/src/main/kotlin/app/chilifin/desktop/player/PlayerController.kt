package app.chilifin.desktop.player

import app.chilifin.player.VideoClicks
import app.chilifin.desktop.mpv.GlContextKind
import app.chilifin.desktop.mpv.MpvCaptionStyler
import app.chilifin.desktop.mpv.MpvPlayer
import app.chilifin.desktop.mpv.PlaybackState
import app.chilifin.desktop.mpv.NativeMemory
import app.chilifin.desktop.mpv.OpenGlRenderer
import app.chilifin.desktop.mpv.SoftwareRenderer
import app.chilifin.desktop.mpv.VideoRenderer
import app.chilifin.player.NextUpTiming
import app.chilifin.shared.auth.Session
import app.chilifin.shared.browse.BrowseService
import app.chilifin.shared.browse.PlayQueue
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import androidx.compose.ui.graphics.ImageBitmap
import app.chilifin.shared.playback.Chapter
import app.chilifin.shared.playback.DownloadedSubtitle
import app.chilifin.shared.playback.RemoteSubtitleService
import app.chilifin.shared.playback.PlaybackExtras
import app.chilifin.shared.playback.PlaybackPlan
import app.chilifin.shared.playback.PlaybackService
import app.chilifin.shared.playback.TrickplayTiles
import app.chilifin.shared.playback.jumpable
import app.chilifin.shared.playback.nextStart
import app.chilifin.shared.playback.normalizeSubtitleDelay
import app.chilifin.shared.playback.previousStart
import app.chilifin.shared.playback.ticksToSecondsOrNull
import app.chilifin.shared.playback.PlayerPrefs
import app.chilifin.shared.playback.TrackDefaults
import app.chilifin.shared.playback.TrackPreference
import app.chilifin.shared.playback.PlayerSnapshot
import app.chilifin.shared.offline.OfflineDownloads
import app.chilifin.shared.offline.OfflinePlayback
import app.chilifin.shared.offline.OfflineProgressJournal
import app.chilifin.shared.offline.PlaybackReports
import app.chilifin.shared.offline.ServerPlaybackReports
import app.chilifin.shared.offline.downloadedSeriesQueue
import app.chilifin.shared.offline.playback
import app.chilifin.shared.playback.ProgressReporter
import app.chilifin.shared.playback.Segment
import app.chilifin.shared.playback.StreamTrack
import app.chilifin.shared.playback.seriesEpisodeQueue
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
    val offline: Boolean = false,
    val error: String? = null,
    val audioIndex: Int? = null,
    val subtitleIndex: Int? = null,
    /** Segment the skip button offers right now (mode "ask"). */
    val skippable: Segment? = null,
    val nextResolved: Boolean = false,
    val creditsStart: Double? = null,
    val queue: PlayQueue? = null,
    val showNext: Boolean = false,
    /** Seconds until the next episode starts by itself, null = not counting. */
    val nextCountdown: Int? = null,
    val stillWatching: Boolean = false,
    /** Chapters and trickplay of this title; loaded after the start, empty until then or on failure. */
    val extras: PlaybackExtras = PlaybackExtras.NONE,
    /** Subtitle offset of this title in seconds (positive = later). */
    val subtitleDelay: Double = 0.0,
) {
    val nextEpisode: MediaItem? get() = queue?.nextItem
    val previousEpisode: MediaItem? get() = queue?.previousItem
    val chapters: List<Chapter> get() = extras.chapters

    /** Trickplay layout of the source being played, null when the server has none. */
    val trickplay: TrickplayTiles? get() = plan?.let { extras.trickplayFor(it.mediaSourceId) }
}

/**
 * One playback session: mpv, the renderer, the server's playback plan, progress reports,
 * track changes, segments, the next and previous episode. Created when the player opens, closed
 * when it closes. [session] is null for a local file (`--play`), then nothing is reported.
 * [device] holds the per-device choices (bitrate, ASS space); [prefs] returns the account's
 * current player settings and is read when needed, so a synced change applies without a restart.
 * Track defaults are read once at the start of each title.
 */
class PlayerController(
    private val scope: CoroutineScope,
    private val session: Session?,
    private val options: PlayerOptions,
    initialVolume: Int,
    private val onVolumeChanged: (Int) -> Unit,
    device: PlaybackSettings,
    val prefs: () -> PlayerPrefs,
    private val downloads: OfflineDownloads? = null,
    private val journal: OfflineProgressJournal? = null,
    private val afterStreaming: (Session, String) -> Unit = { _, _ -> },
    private val missingDownload: String = "Download no longer available",
    private val episodeTitle: (MediaItem) -> String?,
) {
    val device: PlaybackSettings = device.normalized()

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

    init {
        MpvCaptionStyler(mpv).apply(this.device.captions.style())
    }

    private val playback = session?.let { PlaybackService(it) }
    private val browse = session?.let { BrowseService(it) }
    val subtitleSearch = SubtitleSearch(
        scope,
        session?.takeIf { downloads == null }?.let { RemoteSubtitleService(it) },
        ::adoptDownloadedSubtitle,
    )
    private var reporter: PlaybackReports? = null
    private val replacing = Mutex()
    private var ticker: Job? = null
    private var loadJob: Job? = null
    private var subtitleJob: Job? = null
    private var extrasJob: Job? = null
    private val episodeLoader = EpisodeQueueLoader(
        scope = scope,
        session = session,
        offline = downloads != null,
        loadOnline = { s, item -> seriesEpisodeQueue(s, item) },
        loadOffline = { s, item -> withContext(Dispatchers.IO) { downloads?.downloadedSeriesQueue(s, item.id) } },
        isActiveSession = { downloads == null || downloads.activeAccount == session?.key },
    )
    private var sheets: Pair<String, TrickplaySheets<ImageBitmap>>? = null
    private var pendingExternalSubtitle: StreamTrack? = null

    private val _fill = MutableStateFlow(false)

    /** Fill (crop to cover) instead of fit; kept for the whole player page, also across episodes. */
    val fill: StateFlow<Boolean> = _fill.asStateFlow()

    private val _maxBitrate = MutableStateFlow(this.device.maxBitrate)

    /**
     * Bitrate limit in bit/s (null = original) for every title of this player page. Starts with
     * the device setting; a change in the player is not saved.
     */
    val maxBitrate: StateFlow<Int?> = _maxBitrate.asStateFlow()

    private val _maxHeight = MutableStateFlow(this.device.maxHeight)

    /**
     * Resolution limit as picture height (0 = none) for every title of this player page. Starts
     * with the device setting; a change in the player is not saved.
     */
    val maxHeight: StateFlow<Int> = _maxHeight.asStateFlow()

    /** This title plays through server transcoding because direct play could not read it. */
    private var forceTranscode = false

    /** The one transcoding fallback of this title has been used. */
    private var fallbackTried = false

    /**
     * The direct play error that started the fallback, until the server confirmed that this
     * account may transcode. Every start in that time checks it; a refusal shows this error.
     */
    private var fallbackError: String? = null

    /** Start position the title was opened with (null = resume), for a retry before any plan. */
    private var titleStart: Double? = null

    /**
     * Each [start] takes a new token; the token is marked done once that load handed mpv its file
     * or failed. In between, an mpv error still belongs to the file being replaced.
     */
    @Volatile private var loadToken = 0L
    @Volatile private var doneToken = 0L

    /** A second input can arrive while a different version of the stream is loading. */
    private var requestedTracks: StartChoice? = null
    private val pendingTracks get() = requestedTracks.takeIf { doneToken != loadToken }
    private val addedExternal = mutableMapOf<Int, Int>()
    private var lastPosition = 0.0
    private var lastVolume = initialVolume
    private val nextUp = NextUp(prefs)
    private val segmentRules = SegmentRules()

    /** Clicks on the picture; a click still waiting for a possible double click is dropped with every new title. */
    internal val clicks = VideoClicks()

    /**
     * The viewer's explicit track choices in this chain of episodes. Only these are carried to
     * the next or previous episode; everything else follows the account's defaults.
     */
    private var chain: TrackPreference = TrackPreference.NONE

    /** Version and tracks picked before playback for the title on screen; see [StartChoice]. */
    private var titleChoice: StartChoice? = null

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

    /**
     * Plays a Jellyfin item; [startSeconds] null resumes at the saved position. [tracks] carries
     * explicit choices from the previous episode; null starts a new chain. [choice] is the
     * version and tracks picked on the detail page, for this title only.
     */
    fun play(
        item: MediaItem,
        startSeconds: Double? = null,
        tracks: TrackPreference? = null,
        automatic: Boolean = false,
        choice: StartChoice? = null,
        queue: PlayQueue? = null,
    ) {
        if (shutDown || (queue != null && !queue.isAcceptedBy(session, item, downloads != null))) return
        if (downloads != null && session != null && downloads.activeAccount != session.key) return
        val playToken = episodeLoader.begin()
        nextUp.startingEpisode(automatic && linkedEpisodes(_ui.value.item, item, queue?.isPlaylist == true))
        segmentRules.reset()
        clicks.cancel()
        chain = tracks ?: TrackPreference.NONE
        titleChoice = choice?.takeUnless { it.isAutomatic }
        forceTranscode = false
        fallbackTried = false
        fallbackError = null
        titleStart = startSeconds
        _ui.value = PlayerUi(
            item = item, title = titleOf(item), subtitle = episodeTitle(item), loading = true, offline = downloads != null,
            queue = queue, nextResolved = queue != null,
        )
        subtitleSearch.follow(null)
        start(item, startSeconds, tracks = chain)
        if (downloads == null) loadExtras(item)
        if (queue == null && item.kind == ItemKind.EPISODE) {
            if (downloads != null || item.seriesId != null) {
                requestEpisodeQueue(item, playToken)
            } else if (startSeconds != null) {
                _ui.update { if (episodeLoader.isCurrent(playToken) && it.item?.id == item.id && it.queue == null) it.copy(nextResolved = true) else it }
            }
        }
    }

    /**
     * Loads the series episode list (online or from local downloads) in parallel without blocking
     * playback start. A late answer after a title, queue or account change is dropped.
     */
    private fun requestEpisodeQueue(item: MediaItem, playToken: Long) {
        episodeLoader.load(item, playToken) { resolved, isCurrent ->
            _ui.update { current ->
                if (shutDown || !isCurrent() || current.item?.id != item.id || current.queue != null) current
                else current.copy(
                    queue = resolved,
                    nextResolved = true,
                )
            }
        }
    }

    /**
     * Chapters and trickplay for [item], in parallel to the start and never blocking it. Applied
     * only while [item] is still the title on screen; a failure leaves the options away.
     */
    private fun loadExtras(item: MediaItem) {
        extrasJob?.cancel()
        sheets = null
        val service = playback ?: return
        extrasJob = scope.launch {
            val extras = runCatchingCancellable { service.extras(item.id, ticksToSecondsOrNull(item.runTimeTicks)) }
                .onFailure { println("chapters and trickplay unavailable: ${it.message}") }
                .getOrNull() ?: return@launch
            if (shutDown) return@launch
            _ui.update { if (it.item?.id == item.id) it.copy(extras = extras) else it }
        }
    }

    /** Plays a local file or URL without a server (developer option `--play`). */
    fun playLocal(url: String) {
        episodeLoader.begin()
        nextUp.startingEpisode(automatic = false)
        segmentRules.reset()
        clicks.cancel()
        _ui.value = PlayerUi(title = url.substringAfterLast('/').substringAfterLast('\\'), loading = true)
        mpv.load(url)
    }

    /** [paused] keeps a reload paused. */
    private fun start(
        item: MediaItem,
        startSeconds: Double?,
        selection: StartChoice? = null,
        tracks: TrackPreference? = null,
        paused: Boolean = false,
    ) {
        // Defaults as they are now; a change during this title applies from the next start.
        val startPrefs = prefs()
        val maxBitrate = _maxBitrate.value
        val maxHeight = _maxHeight.value
        val transcode = forceTranscode
        val choice = titleChoice
        val unconfirmed = if (transcode) fallbackError else null
        val service = playback ?: return
        val api = session!!.api
        val token = ++loadToken
        val playToken = episodeLoader.currentToken
        requestedTracks = selection
        loadJob?.cancel()
        subtitleJob?.cancel()
        pendingExternalSubtitle = null
        loadJob = scope.launch {
            // A second track change may arrive while the first one is still closing the stream.
            replacing.withLock { stopReplaced() }
            if (unconfirmed != null) {
                if (!runCatchingCancellable { service.transcodingAllowed() }.getOrDefault(false)) {
                    forceTranscode = false
                    fallbackError = null
                    doneToken = token
                    _ui.update { it.copy(loading = false, error = unconfirmed) }
                    return@launch
                }
                fallbackError = null
            }
            var saved: OfflinePlayback? = null
            val plan = try {
                if (downloads != null) {
                    // Start from this account's most recent checkpoint. Refresh this one title
                    // with a short deadline, even when the queue has a large backlog to upload.
                    val local = withContext(Dispatchers.IO) {
                        if (startSeconds == null) journal?.refreshForPlayback(api, session.userId, item.id)
                        downloads.playback(session, item, serverItem = null, startSeconds)
                    } ?: error(missingDownload)
                    saved = local
                    val first = local.plan
                    val (a, sub) = if (tracks == null) {
                        selection?.audioIndex to selection?.subtitleIndex?.takeIf { it >= 0 }
                    } else {
                        pickTracks(first, tracks, startPrefs)
                    }
                    first.copy(audioIndex = a, subtitleIndex = sub)
                } else {
                    // Resume from the server's current position, not from the page's cached item:
                    // the title may have been watched further on another device in the meantime.
                    val current = if (startSeconds == null) {
                        val fetched = runCatchingCancellable { browse?.item(item.id) }.getOrNull() ?: item
                        // A file can have been deleted locally before its final stop reached Jellyfin.
                        withContext(Dispatchers.IO) { journal?.forStream(fetched) ?: fetched }
                    } else {
                        item
                    }
                    // The version picked before playback holds for every start of this title; its
                    // tracks only for a fresh start (tracks != null), a reload keeps the requested ones.
                    val manual = selection ?: choice
                    val first = service.prepare(
                        current, startSeconds, manual?.audioIndex, manual?.subtitleIndex,
                        maxBitrate, transcode, mediaSourceId = manual?.sourceId, maxHeight = maxHeight,
                    )
                    // A reload for a track change (tracks == null) keeps exactly the requested tracks.
                    val (a, sub) = when {
                        tracks == null -> first.audioIndex to first.subtitleIndex
                        manual != null -> manual.resolve(first, tracks, startPrefs)
                        else -> pickTracks(first, tracks, startPrefs)
                    }
                    service.selectTracks(first, a, sub, maxBitrate, transcode)
                }
            } catch (e: CancellationException) {
                // Replaced by a newer load or the player closed: not an error to show.
                throw e
            } catch (e: Exception) {
                doneToken = token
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
            // mpv keeps sub-delay across files: a new title starts at 0, a reload keeps the offset.
            mpv.setSubtitleDelay(_ui.value.subtitleDelay)
            mpv.load(plan.url, plan.startSeconds, plan.httpHeaders, aid, sid)
            if (paused) mpv.setPaused(true)
            doneToken = token
            val credits = NextUpTiming.creditsStart(plan.segments.map { it.type.name }, plan.segments.map { it.start })
            _ui.update {
                it.copy(
                    plan = plan, audioIndex = plan.audioIndex, subtitleIndex = plan.subtitleIndex, error = null,
                    creditsStart = credits, nextResolved = it.nextResolved || item.kind != ItemKind.EPISODE,
                )
            }
            subtitleSearch.follow(plan)
            val r = saved?.reports ?: ServerPlaybackReports(ProgressReporter(api, plan, now = System::currentTimeMillis)) {
                afterStreaming(session, item.id)
            }
            synchronized(this@PlayerController) {
                if (shutDown) return@launch
                reporter = r
            }
            val initial = snapshot(plan.startSeconds)
            reportWhilePlaying { r.start(initial) }
            // Normal series episodes already load their list in parallel from play(). Only an
            // online episode opened without a series id waits for the fresh item start() just read.
            if (downloads == null && item.kind == ItemKind.EPISODE && item.seriesId == null &&
                episodeLoader.isCurrent(playToken) && _ui.value.queue == null && !_ui.value.nextResolved
            ) {
                if (plan.item.seriesId != null) {
                    requestEpisodeQueue(plan.item, playToken)
                } else {
                    _ui.update {
                        if (episodeLoader.isCurrent(playToken) && it.item?.id == item.id && it.queue == null) it.copy(nextResolved = true) else it
                    }
                }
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
            if (s.error != null && u.error == null && doneToken == loadToken) onPlaybackError(s, u)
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
            // A load or error update above can already have replaced this UI state.
            if (u !== _ui.value) continue
            // Only once mpv plays this plan's file: a position from the previous title must not
            // skip a segment of the new one.
            val decision = if (plan != null && s.loaded && !u.loading && u.error == null && !s.ended) {
                segmentRules.evaluate(plan.segments, pos, prefs())
            } else {
                SegmentRules.Decision()
            }
            val autoSkip = decision.autoSkip
            if (autoSkip != null) {
                mpv.seekTo(autoSkip.end)
                continue
            }
            val ready = plan != null && s.loaded && !u.loading && u.error == null
            val countdown = nextUp.update(
                ended = s.ended, position = pos, creditsStart = u.creditsStart,
                hasNext = ready && u.nextEpisode != null, nowMs = System.nanoTime() / 1_000_000, paused = s.paused,
                episodeChain = linkedEpisodes(u.item, u.nextEpisode, u.queue?.isPlaylist == true),
            )
            val showNext = nextUp.visible
            val skippable = decision.skippable?.takeIf { NextUpTiming.skipButton(showNext) }
            if (countdown == 0) {
                playNext(automatic = true)
                continue
            }
            if (skippable != u.skippable || showNext != u.showNext || countdown != u.nextCountdown || nextUp.asking != u.stillWatching) {
                _ui.update { it.copy(skippable = skippable, showNext = showNext, nextCountdown = countdown, stillWatching = nextUp.asking) }
            }
        }
    }

    /**
     * mpv could not play the current file. A media error in direct play switches this title once
     * to server transcoding at the same position; everything else shows the error.
     */
    private fun onPlaybackError(s: PlaybackState, u: PlayerUi) {
        val error = s.error ?: return
        val item = u.item
        if (item != null && playback != null && !shutDown && u.plan?.item?.id == item.id &&
            canFallBackToTranscoding(u.plan, s.errorCode, fallbackTried)
        ) {
            println("direct play failed ($error), trying server transcoding once")
            fallbackTried = true
            forceTranscode = true
            fallbackError = error
            start(item, lastPosition, selection = u.reloadSelection(pendingTracks), paused = s.paused)
            _ui.update { it.copy(loading = true) }
            return
        }
        _ui.update { it.copy(loading = false, error = error) }
    }

    /**
     * Reopens the title on screen at the current position with the same tracks, pause state and
     * mode (direct or the transcoding fallback). Speed, subtitle offset and fill stay in mpv.
     */
    private fun reload(item: MediaItem, u: PlayerUi, selection: StartChoice = u.reloadSelection(pendingTracks)) {
        val anchor = position()
        lastPosition = anchor
        start(item, anchor, selection = selection, paused = mpv.state.value.paused)
        _ui.update { it.copy(loading = true, error = null) }
    }

    /**
     * Sets the bitrate limit ([qualityChoices], null = original) for this and the following
     * titles. Reloads only when the stream on screen changes with it.
     */
    fun setMaxBitrate(limit: Int?) {
        if (shutDown || downloads != null || limit !in qualityChoices || limit == _maxBitrate.value) return
        _maxBitrate.value = limit
        val u = _ui.value
        val plan = u.plan ?: return
        val item = u.item ?: return
        if (u.error != null) return
        // A pending reload was planned with the old limit, so it is replaced in any case.
        if (doneToken == loadToken && !qualityChangeNeedsReload(plan, limit)) return
        reload(item, u)
    }

    /**
     * Sets the resolution limit (a picture height of QualityLimits.resolutions, 0 = none) for this
     * and the following titles. Reloads only when the stream on screen changes with it.
     */
    fun setMaxHeight(limit: Int) {
        if (shutDown || downloads != null || limit !in app.chilifin.player.QualityLimits.resolutions || limit == _maxHeight.value) return
        _maxHeight.value = limit
        val u = _ui.value
        val plan = u.plan ?: return
        val item = u.item ?: return
        if (u.error != null) return
        // A pending reload was planned with the old limit, so it is replaced in any case.
        if (doneToken == loadToken && !resolutionChangeNeedsReload(plan, limit)) return
        reload(item, u)
    }

    /** Whether the error on screen can be retried: a server title whose playback failed. */
    fun canRetry(u: PlayerUi = _ui.value): Boolean = playback != null && !shutDown && u.item != null && u.error != null

    /**
     * Tries the failed title again, only on the viewer's request: from the current position in the
     * same mode, or from the original start if the server never answered.
     */
    fun retry() {
        val u = _ui.value
        if (!canRetry(u)) return
        val item = u.item ?: return
        if (u.plan == null) {
            start(item, titleStart, tracks = chain)
            _ui.update { it.copy(loading = true, error = null) }
            if (u.queue == null && item.kind == ItemKind.EPISODE && (downloads != null || item.seriesId != null)) {
                requestEpisodeQueue(item, episodeLoader.currentToken)
            }
        } else {
            reload(item, u)
        }
    }

    // The server can renumber existing streams when it adds an external subtitle.
    private fun adoptDownloadedSubtitle(started: PlaybackPlan, result: DownloadedSubtitle): Boolean {
        val u = _ui.value
        val current = u.plan ?: return false
        if (shutDown || u.item == null || u.item.id != started.item.id || u.error != null) return false
        if (current !== started || doneToken != loadToken) {
            val selection = current.afterSubtitleDownload(result, u.reloadSelection(pendingTracks)) ?: return false
            chain = chain.withSubtitle(result.track)
            reload(u.item, u, selection)
            return true
        }
        fun remap(index: Int?) = index?.let { result.indexMap[it] }
        val added = addedExternal.mapNotNull { (index, sid) -> remap(index)?.let { it to sid } }
        addedExternal.clear()
        addedExternal.putAll(added)
        pendingExternalSubtitle = pendingExternalSubtitle?.let { old ->
            result.plan.subtitleTracks.firstOrNull { it.index == remap(old.index) }
        }
        _ui.update {
            it.copy(plan = result.plan, audioIndex = remap(it.audioIndex), subtitleIndex = remap(it.subtitleIndex))
        }
        selectSubtitle(result.track)
        return true
    }

    fun selectAudio(track: StreamTrack) {
        val u = _ui.value
        val item = u.item ?: return
        if (u.plan == null || shutDown) return
        chain = chain.withAudio(track)
        u.selectionForTrackChange(pendingTracks)?.let { selection ->
            reload(item, u, selection.copy(audioIndex = track.index))
            return
        }
        mpv.setAudioTrack(track.mpvId)
        _ui.update { it.copy(audioIndex = track.index) }
    }

    /** null turns subtitles off. */
    fun selectSubtitle(track: StreamTrack?) {
        val u = _ui.value
        val item = u.item ?: return
        if (u.plan == null || shutDown) return
        chain = chain.withSubtitle(track)
        u.selectionForTrackChange(pendingTracks)?.let { selection ->
            reload(item, u, selection.copy(subtitleIndex = track?.index ?: PlaybackService.SUBTITLES_OFF))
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

    fun seekBack() = mpv.seekBy(-prefs().back.toDouble())

    fun seekForward() = mpv.seekBy(prefs().forward.toDouble())

    fun skipSegment() {
        val seg = _ui.value.skippable ?: return
        mpv.seekTo(seg.end)
    }

    /** Seeking is only meaningful while this title's file plays without an error. */
    private fun seekable(): Boolean {
        val u = _ui.value
        return u.plan != null && u.error == null && mpv.state.value.loaded
    }

    private fun position(): Double = mpv.state.value.let { if (it.loaded) it.timePos else lastPosition }

    fun seekToChapter(chapter: Chapter) {
        if (seekable()) mpv.seekTo(chapter.startSeconds)
    }

    /** Next chapter; false (nothing happens) in the last one or without chapters. */
    fun nextChapter(): Boolean {
        val chapters = _ui.value.chapters
        if (!chapters.jumpable || !seekable()) return false
        val target = chapters.nextStart(position()) ?: return false
        mpv.seekTo(target)
        return true
    }

    /** Start of the current chapter, or the previous one right after a chapter start. */
    fun previousChapter(): Boolean {
        val chapters = _ui.value.chapters
        if (!chapters.jumpable || !seekable()) return false
        val target = chapters.previousStart(position()) ?: return false
        mpv.seekTo(target)
        return true
    }

    /** Sets the subtitle offset of this title, clamped to ±60 s. */
    fun setSubtitleDelay(seconds: Double) {
        val value = normalizeSubtitleDelay(seconds)
        _ui.update { it.copy(subtitleDelay = value) }
        mpv.setSubtitleDelay(value)
    }

    fun shiftSubtitles(deltaSeconds: Double) = setSubtitleDelay(_ui.value.subtitleDelay + deltaSeconds)

    fun setFill(fill: Boolean) {
        _fill.value = fill
        mpv.setVideoFill(fill)
    }

    /**
     * The decoded trickplay sheet [index] of the title on screen, null while unknown or when the
     * server has none. Sheets are cached per title and source; a newer title drops the cache.
     */
    suspend fun trickplaySheet(tiles: TrickplayTiles, index: Int): ImageBitmap? {
        val u = _ui.value
        val itemId = u.item?.id ?: return null
        val sourceId = u.plan?.mediaSourceId ?: return null
        val service = playback ?: return null
        val key = "$itemId|$sourceId|${tiles.width}"
        val cache = sheets?.takeIf { it.first == key }?.second ?: TrickplaySheets(
            fetch = { sheet -> service.trickplaySheet(itemId, sourceId, tiles.width, sheet) },
            decode = ::decodeTrickplaySheet,
        ).also { sheets = key to it }
        return cache.sheet(index)
    }

    fun interaction() = nextUp.interaction()

    /** The next episode with the explicit track choices of this chain; start() stops the current reporter first. */
    fun playNext(automatic: Boolean = false) {
        val next = _ui.value.queue?.next() ?: return
        moveTo(next, automatic)
    }

    /** The previous episode (P), if known; keeps the explicit track choices like [playNext]. */
    fun playPrevious() {
        val previous = _ui.value.queue?.previous() ?: return
        moveTo(previous, automatic = false)
    }

    /** The user's selection belongs to this exact list and position, even for duplicate titles. */
    fun pickFromQueue(shown: PlayQueue, index: Int) {
        if (shutDown || (downloads != null && downloads.activeAccount != session?.key)) return
        val target = pickQueueTarget(_ui.value.queue, shown, index, session, downloads != null) ?: return
        moveTo(target, automatic = false)
    }

    private fun moveTo(queue: PlayQueue, automatic: Boolean) {
        val move = planQueueMove(_ui.value.item, queue.item, queue, automatic)
        play(
            item = move.item,
            startSeconds = move.startSeconds,
            tracks = chain.takeIf { move.carryTracks },
            automatic = automatic,
            queue = move.queue,
        )
    }

    /** Back during credits hides this invitation until the end. Cancel lasts for the title. */
    fun dismissCredits() {
        nextUp.dismiss()
        _ui.update { it.copy(showNext = false, nextCountdown = null, stillWatching = false) }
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
        val r: PlaybackReports?
        synchronized(this) {
            if (shutDown) return
            shutDown = true
            r = reporter
            reporter = null
        }
        val s = mpv.state.value
        val position = if (s.loaded) s.timePos else lastPosition
        subtitleSearch.dispose()
        mpv.beginShutdown()
        subtitleJob?.cancel()
        extrasJob?.cancel()
        episodeLoader.close()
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
        fun titleOf(item: MediaItem): String =
            if (item.kind == ItemKind.EPISODE) item.seriesName ?: item.name else item.name
    }
}

/**
 * Reads live player settings from the active session when available, otherwise caches
 * [loadFallback] once so local-file playback without sign-in does not re-read settings on every
 * tick or frame.
 */
internal fun playerPrefsProvider(
    sessionPrefs: () -> PlayerPrefs?,
    loadFallback: () -> PlayerPrefs,
): () -> PlayerPrefs {
    val fallback = lazy(loadFallback)
    return { sessionPrefs() ?: fallback.value }
}

/**
 * Track indices for a fresh plan: the viewer's explicit choices of this chain where there are
 * some, the account's audio/subtitle defaults for the rest.
 */
internal fun pickTracks(plan: PlaybackPlan, tracks: TrackPreference, p: PlayerPrefs): Pair<Int?, Int?> =
    TrackDefaults.resolve(plan, tracks, p)

/** Keep the local half-second ticker independent of Jellyfin latency. Only periodic
 * samples use this channel. Start and stop stay ordered by the playback reporter. */
internal fun CoroutineScope.progressUpdates(): SendChannel<suspend () -> Unit> {
    val channel = Channel<suspend () -> Unit>(Channel.CONFLATED)
    launch {
        for (send in channel) send()
    }
    return channel
}

/** Only an episode chain should carry manual track choices and unattended episode counts. */
internal fun linkedEpisodes(current: MediaItem?, next: MediaItem?, inQueue: Boolean): Boolean {
    if (current?.kind != ItemKind.EPISODE || next?.kind != ItemKind.EPISODE) return false
    val currentSeries = current.seriesId
    val nextSeries = next.seriesId
    if (currentSeries.isNullOrBlank() || nextSeries.isNullOrBlank()) return !inQueue
    return currentSeries == nextSeries
}
