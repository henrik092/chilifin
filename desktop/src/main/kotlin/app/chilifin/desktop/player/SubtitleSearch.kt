package app.chilifin.desktop.player

import app.chilifin.shared.playback.DownloadedSubtitle
import app.chilifin.shared.playback.PlaybackPlan
import app.chilifin.shared.playback.RemoteSubtitle
import app.chilifin.shared.playback.RemoteSubtitleSource
import app.chilifin.shared.playback.StreamTrack
import app.chilifin.shared.playback.SubtitleLanguages
import app.chilifin.shared.playback.SubtitleNotVisibleException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Whether this account may download subtitles; asked once per player page, on demand. */
enum class SubtitlePermission { UNKNOWN, CHECKING, ALLOWED, DENIED, FAILED }

enum class SubtitleSearchPhase {
    /** Nothing searched yet for this language. */
    IDLE,
    SEARCHING,
    /** Results (maybe none) are listed; one can be chosen and downloaded. */
    RESULTS,
    /** The server downloads the chosen subtitle and the player waits until the title lists it. */
    DOWNLOADING,
    /** The subtitle was added and switched on. */
    DONE,
}

enum class SubtitleSearchProblem { PERMISSION_FAILED, SEARCH_FAILED, DOWNLOAD_FAILED, NOT_VISIBLE, TITLE_CHANGED }

/** What the subtitle search panel shows. */
data class SubtitleSearchUi(
    val open: Boolean = false,
    val permission: SubtitlePermission = SubtitlePermission.UNKNOWN,
    /** ISO 639-2 search code ([SubtitleLanguages]). */
    val language: String = "eng",
    val phase: SubtitleSearchPhase = SubtitleSearchPhase.IDLE,
    val results: List<RemoteSubtitle> = emptyList(),
    /** The result the viewer chose; nothing is chosen for them. */
    val selectedId: String? = null,
    val problem: SubtitleSearchProblem? = null,
    /** The subtitle that was added and switched on (phase [SubtitleSearchPhase.DONE]). */
    val added: StreamTrack? = null,
) {
    val canSearch: Boolean get() = permission == SubtitlePermission.ALLOWED &&
        phase != SubtitleSearchPhase.SEARCHING && phase != SubtitleSearchPhase.DOWNLOADING
    val canDownload: Boolean get() = permission == SubtitlePermission.ALLOWED && phase == SubtitleSearchPhase.RESULTS &&
        selectedId != null && results.any { it.id == selectedId }
}

/**
 * Search and download of subtitles for the title on screen, one per player page and account.
 * [source] is null for local files and downloads: then nothing is ever sent, not even the
 * permission check, and [available] is false. Nothing is fetched or downloaded by itself: the
 * search runs on the viewer's Search, the download only for the result the viewer chose.
 *
 * A finished download goes to [adopt] together with the plan it started from; [adopt] switches
 * the player to the new subtitle and returns false if that plan is no longer the one on screen.
 * Closing the panel stops a search, not a download the viewer started; a new title ([follow]) or
 * [dispose] stops both. Call everything from the UI thread.
 */
class SubtitleSearch(
    private val scope: CoroutineScope,
    private val source: RemoteSubtitleSource?,
    private val adopt: (started: PlaybackPlan, result: DownloadedSubtitle) -> Boolean,
) {
    private val _ui = MutableStateFlow(SubtitleSearchUi())
    val ui: StateFlow<SubtitleSearchUi> = _ui.asStateFlow()

    /** The plan the panel works on; search and download use it, a new title replaces it. */
    private var plan: PlaybackPlan? = null
    private var permissionJob: Job? = null
    private var searchJob: Job? = null
    private var downloadJob: Job? = null
    private var disposed = false
    private var languageSet = false

    /** Whether the search can be offered for [plan]: a server stream of a signed-in account. */
    fun available(plan: PlaybackPlan?): Boolean = source != null && plan != null && !disposed

    /**
     * Asks the server once whether this account may download subtitles; again only after a
     * failure. Meant for opening the subtitle menu, so the entry can show the answer.
     */
    fun checkPermission() {
        val s = source ?: return
        if (disposed || permissionJob?.isActive == true) return
        if (_ui.value.permission != SubtitlePermission.UNKNOWN && _ui.value.permission != SubtitlePermission.FAILED) return
        _ui.update { it.copy(permission = SubtitlePermission.CHECKING, problem = it.problem.takeUnless { p -> p == SubtitleSearchProblem.PERMISSION_FAILED }) }
        permissionJob = scope.launch {
            val allowed = try {
                s.canManage()
            } catch (e: CancellationException) {
                _ui.update { if (it.permission == SubtitlePermission.CHECKING) it.copy(permission = SubtitlePermission.UNKNOWN) else it }
                throw e
            } catch (e: Exception) {
                println("subtitle permission unknown: ${e.message}")
                null
            }
            _ui.update {
                when (allowed) {
                    true -> it.copy(permission = SubtitlePermission.ALLOWED)
                    false -> it.copy(permission = SubtitlePermission.DENIED)
                    null -> it.copy(permission = SubtitlePermission.FAILED, problem = SubtitleSearchProblem.PERMISSION_FAILED)
                }
            }
        }
    }

    /**
     * Opens the panel for [plan]. [initialLanguage] (any 2- or 3-letter code) is the language of
     * the first opening on this player page; afterwards the viewer's last choice stays.
     */
    fun open(plan: PlaybackPlan, initialLanguage: String) {
        if (!available(plan)) return
        follow(plan)
        val language = if (languageSet) null else SubtitleLanguages.searchCode(initialLanguage)
        languageSet = true
        _ui.update {
            val base = if (it.phase == SubtitleSearchPhase.DONE) {
                it.copy(phase = SubtitleSearchPhase.IDLE, results = emptyList(), selectedId = null, added = null, problem = null)
            } else {
                it
            }
            base.copy(open = true, language = language ?: base.language)
        }
        checkPermission()
    }

    /** Hides the panel and stops a running search; a started download continues. */
    fun close() {
        searchJob?.cancel()
        _ui.update {
            it.copy(
                open = false,
                phase = if (it.phase == SubtitleSearchPhase.SEARCHING) SubtitleSearchPhase.IDLE else it.phase,
            )
        }
    }

    /**
     * The player's current plan. Another title or version stops search and download and forgets
     * the results; a reload of the same version (quality, track change) keeps them.
     */
    fun follow(plan: PlaybackPlan?) {
        val old = this.plan
        this.plan = plan
        if (old == null || plan == null || old.item.id != plan.item.id || old.mediaSourceId != plan.mediaSourceId) {
            if (old == null && plan != null) return
            searchJob?.cancel()
            downloadJob?.cancel()
            _ui.update {
                SubtitleSearchUi(open = it.open && plan != null, permission = it.permission, language = it.language)
            }
        }
    }

    fun setLanguage(code: String) {
        val c = SubtitleLanguages.searchCode(code) ?: return
        languageSet = true
        if (_ui.value.phase == SubtitleSearchPhase.DOWNLOADING || c == _ui.value.language) return
        searchJob?.cancel()
        _ui.update { it.copy(language = c, phase = SubtitleSearchPhase.IDLE, results = emptyList(), selectedId = null, problem = null) }
    }

    /** Searches the providers in the chosen language; replaces a search still running. */
    fun search() {
        val s = source ?: return
        val p = plan ?: return
        val state = _ui.value
        if (disposed || !state.canSearch) return
        searchJob?.cancel()
        val language = state.language
        _ui.update { it.copy(phase = SubtitleSearchPhase.SEARCHING, results = emptyList(), selectedId = null, problem = null, added = null) }
        searchJob = scope.launch {
            val found = try {
                s.search(p, language)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("subtitle search failed: ${e.message}")
                null
            }
            // A newer title, language or search replaced this one (their jobs cancel this one too).
            val now = plan
            if (now == null || now.item.id != p.item.id || now.mediaSourceId != p.mediaSourceId || _ui.value.language != language) return@launch
            _ui.update {
                if (found == null) {
                    it.copy(phase = SubtitleSearchPhase.IDLE, problem = SubtitleSearchProblem.SEARCH_FAILED)
                } else {
                    it.copy(phase = SubtitleSearchPhase.RESULTS, results = found)
                }
            }
        }
    }

    /** Chooses a result; choosing it again keeps it chosen. */
    fun select(id: String) {
        val state = _ui.value
        if (state.phase != SubtitleSearchPhase.RESULTS || state.results.none { it.id == id }) return
        _ui.update { it.copy(selectedId = id, problem = null) }
    }

    /** Downloads the chosen result and switches it on; only on the viewer's click. */
    fun download() {
        val s = source ?: return
        val p = plan ?: return
        val state = _ui.value
        if (disposed || !state.canDownload) return
        val chosen = state.results.first { it.id == state.selectedId }
        searchJob?.cancel()
        _ui.update { it.copy(phase = SubtitleSearchPhase.DOWNLOADING, problem = null) }
        downloadJob = scope.launch {
            val result = try {
                Result.success(s.download(p, chosen))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("subtitle download failed: ${e.message}")
                Result.failure(e)
            }
            ensureActive()
            val done = result.getOrNull()
            val adopted = done != null && !disposed && adopt(p, done)
            // The player now plays the refreshed plan; a further download starts from it.
            if (adopted && plan === p) plan = done.plan
            _ui.update {
                when {
                    adopted -> it.copy(phase = SubtitleSearchPhase.DONE, added = done.track, selectedId = null)
                    done != null -> it.copy(phase = SubtitleSearchPhase.RESULTS, problem = SubtitleSearchProblem.TITLE_CHANGED)
                    result.exceptionOrNull() is SubtitleNotVisibleException ->
                        it.copy(phase = SubtitleSearchPhase.RESULTS, problem = SubtitleSearchProblem.NOT_VISIBLE)
                    else -> it.copy(phase = SubtitleSearchPhase.RESULTS, problem = SubtitleSearchProblem.DOWNLOAD_FAILED)
                }
            }
        }
    }

    /** Stops everything for good: the player page closes or the account changes. */
    fun dispose() {
        disposed = true
        permissionJob?.cancel()
        searchJob?.cancel()
        downloadJob?.cancel()
        _ui.value = SubtitleSearchUi()
    }
}
