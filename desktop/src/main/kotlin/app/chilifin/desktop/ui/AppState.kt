package app.chilifin.desktop.ui

import app.chilifin.desktop.discover.DiscoverPageState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import app.chilifin.desktop.player.PlayerController
import app.chilifin.desktop.player.PlayerOptions
import app.chilifin.player.browse.LibraryFilterOptions
import app.chilifin.shared.auth.Session
import app.chilifin.shared.auth.SessionManager
import app.chilifin.desktop.ui.screens.StartChoiceState
import app.chilifin.shared.browse.BrowseService
import app.chilifin.shared.browse.LibraryQuery
import app.chilifin.shared.browse.PersonRef
import app.chilifin.shared.browse.PlayQueue
import app.chilifin.shared.browse.scope
import app.chilifin.shared.desktop.DesktopBrowseSettings
import app.chilifin.shared.desktop.DesktopPlaybackSettings
import app.chilifin.shared.browse.SeriesRequests
import app.chilifin.shared.desktop.DesktopThemeSettings
import app.chilifin.shared.model.ImageUrls
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.Library
import app.chilifin.shared.model.LibraryType
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.playback.PlayerPrefs
import app.chilifin.shared.playback.syncFallback
import app.chilifin.shared.runCatchingCancellable
import app.chilifin.shared.offline.OfflineDownloads
import app.chilifin.shared.store.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Result of loading something for a page. */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(val error: Throwable) : Load<Nothing>
}

/**
 * Loads data for a page and keeps it while the page is in the back stack. A refresh keeps
 * showing the old data until the new data is there.
 */
class Loader<T>(private val block: suspend () -> T) {
    var state by mutableStateOf<Load<T>>(Load.Loading)
        private set
    private var revision = 0

    val value: T? get() = (state as? Load.Ready<T>)?.value

    /** Returns whether this load's answer is shown now (false after a failure or a newer edit). */
    suspend fun refresh(): Boolean {
        val request = ++revision
        if (state !is Load.Ready) state = Load.Loading
        val result = try {
            Load.Ready(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (state is Load.Ready) return false
            Load.Failed(e)
        }
        currentCoroutineContext().ensureActive()
        if (request != revision) return false
        state = result
        return result is Load.Ready
    }

    suspend fun reload() {
        state = Load.Loading
        refresh()
    }

    /** Ignore a read that started before the item changed. */
    internal fun invalidate() {
        revision++
    }

    /** Publish a confirmed edit without letting an earlier read replace it. */
    internal fun updateValue(transform: (T) -> T) {
        invalidate()
        val ready = state as? Load.Ready<T> ?: return
        state = Load.Ready(transform(ready.value))
    }
}

/** Page data survives Back but belongs only to the session that loaded it. */
internal class AccountBound<T : Any> {
    private var owner: Session? = null
    private var value: T? = null

    fun of(session: Session, create: (Session) -> T): T =
        value?.takeIf { owner === session } ?: create(session).also {
            owner = session
            value = it
        }
}

enum class Tab { HOME, SEARCH, LIBRARY, FAVORITES, HISTORY, DOWNLOADS, ACCOUNT }

internal enum class FavoriteSave { SAVING, FAILED }

/** A page in the back stack. It keeps its scroll position and data while the user goes deeper. */
sealed class Page(val tab: Tab) {
    class Home(browse: BrowseService) : Page(Tab.HOME) {
        val rows = Loader { browse.home() }
        val list = LazyListState()
    }

    class Libraries(browse: BrowseService) : Page(Tab.LIBRARY) {
        val libraries = Loader { browse.libraries() }
        val grid = LazyGridState()
    }

    /** A library, collection or folder as a grid with paging. */
    class Grid(
        val id: String,
        val title: String,
        val type: LibraryType,
        tab: Tab,
        initial: LibraryQuery = LibraryQuery(),
        val collection: Boolean = false,
        private val rememberFilter: (LibraryQuery) -> Unit = {},
    ) : Page(tab) {
        internal var results by mutableStateOf(LibraryGridResults(initial))
            private set

        /** Genres, tags and languages for the filter menus; null until loaded (menus hidden). */
        internal var filterOptions by mutableStateOf<LibraryFilterOptions?>(null)

        internal fun changeQuery(transform: (LibraryQuery) -> LibraryQuery) {
            val query = transform(results.query)
            if (query != results.query) {
                results = LibraryGridResults(query)
                rememberFilter(query)
            }
        }
    }

    /** The user's favorites across all libraries as a grid with paging (BrowseService.favoritesPage). */
    class Favorites : Page(Tab.FAVORITES) {
        internal var results by mutableStateOf(LibraryGridResults())
            private set

        internal fun changeQuery(transform: (LibraryQuery) -> LibraryQuery) {
            val query = transform(results.query)
            if (query != results.query) results = LibraryGridResults(query)
        }
    }

    sealed class Detail(val itemId: String, browse: BrowseService, tab: Tab) : Page(tab) {
        internal val cast = AccountBound<Loader<List<PersonRef>>>()
        val extras = Loader { browse.detailExtras(itemId) }
        private var loadedFor: Int? = null

        /** Retry incomplete rows, otherwise reuse them until playback or a related edit. */
        internal suspend fun refreshExtras(playbackTick: Int) {
            if (loadedFor == playbackTick && extras.value?.anyFailed == false) return
            if (extras.refresh()) loadedFor = playbackTick
        }

        /** Only the server knows whether a watched episode completed its series. */
        internal fun relatedItemChanged(item: MediaItem, confirmed: Boolean) {
            val rows = extras.value ?: return
            if ((!confirmed && rows.holds(item.id)) || item.seriesId?.let(rows::holds) == true) {
                extras.invalidate()
                loadedFor = null
            }
        }
    }

    class Movie(itemId: String, browse: BrowseService, tab: Tab, val kind: ItemKind? = null) : Detail(itemId, browse, tab) {
        val item = Loader { browse.item(itemId) }
        val scroll = ScrollState(0)
        internal val startChoice = AccountBound<StartChoiceState>()
    }

    class Series(itemId: String, initialSeasonId: String?, private val browse: BrowseService, tab: Tab) :
        Detail(itemId, browse, tab) {
        /** Seasons and episodes shared by the loaders below within one refresh. */
        private var requests = SeriesRequests(browse, itemId)
        private var requestsInUse = false
        val series = Loader { browse.item(itemId) }
        val seasons = Loader { requests.seasons() }
        val toPlay = Loader { requests.episodeToPlay() }
        var seasonId by mutableStateOf(initialSeasonId)
        val episodes = mutableStateMapOf<String, Loader<List<MediaItem>>>()
        val list = LazyListState()

        fun episodesOf(seasonId: String): Loader<List<MediaItem>> =
            episodes.getOrPut(seasonId) { Loader { requests.episodes(seasonId) } }

        /**
         * Called before each refresh and retry: loads after it ask Jellyfin again instead of
         * reusing answers of an earlier refresh. The first refresh keeps the initial requests,
         * which an episode list loading before it may already use.
         */
        fun startRefresh() {
            if (requestsInUse) requests = SeriesRequests(browse, itemId)
            requestsInUse = true
        }
    }

    class Search(val browse: BrowseService) : Page(Tab.SEARCH) {
        var query by mutableStateOf("")
        var results by mutableStateOf<Load<List<MediaItem>>?>(null)
        /** People matching [query], searched next to the titles (PersonPage.kt). */
        val people = PersonSearch()
        val list = LazyListState()
    }

    /** Everything played, also finished items, the last played first (BrowseService.history). */
    class History(browse: BrowseService) : Page(Tab.HISTORY) {
        val items = Loader { browse.history() }
        val list = LazyListState()
    }

    class Downloads : Page(Tab.DOWNLOADS)
    class Discover(tab: Tab) : Page(tab) {
        val state = DiscoverPageState()
    }

    class Account : Page(Tab.ACCOUNT)
}

/**
 * A request to open the player. [choice] is the version and tracks picked on the detail page,
 * for [item] only.
 */
data class PlayRequest(
    val item: MediaItem?,
    val startSeconds: Double? = null,
    val localUrl: String? = null,
    val choice: app.chilifin.desktop.player.StartChoice? = null,
    /** Explicitly opened from Downloads. A saved file must never turn into a network stream. */
    val offline: Boolean = false,
    val queue: PlayQueue? = null,
)

/**
 * The state of the whole app: session, back stack, player. Lives as long as the window.
 */
class AppState(
    val sessions: SessionManager,
    val store: SettingsStore,
    val playerOptions: PlayerOptions,
    val windowState: WindowState,
    val version: String,
    initialLanguageOverride: UiLanguage? = null,
) {
    /** Installation-local UI language with optional temporary `--lang` startup override. */
    internal val uiLanguage = DesktopUiLanguage(store, initialLanguageOverride)

    /** Active UI strings; reading it in Compose recomposes when the language changes. */
    val strings: Strings get() = uiLanguage.strings

    /** Work that must finish even when the page that started it is gone (e.g. the stop report). */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    internal val browseSettings = DesktopBrowseSettings(store, appScope)

    fun background(block: suspend () -> Unit): Job =
        appScope.launch { runCatchingCancellable { block() }.onFailure { System.err.println("background task failed: $it") } }

    /** Teardown of the last closed player page, still running or done. */
    @Volatile var playerShutdown: Job? = null

    /** Waits for a closed player to finish its teardown and stop report, at most [millis]. */
    suspend fun awaitPlayerShutdown(millis: Long) {
        withTimeoutOrNull(millis) { playerShutdown?.join() }
    }

    var session by mutableStateOf<Session?>(sessions.session.value)
        private set
    internal var themeSettings by mutableStateOf<DesktopThemeSettings?>(null)
        private set

    /** Synced player settings of the signed-in account; a new instance for every session. */
    internal var playbackSettings by mutableStateOf<DesktopPlaybackSettings?>(null)
        private set

    /**
     * Player settings for a new player page: the account's, or without a session (a local file
     * started before sign-in) this device's earlier choices and the defaults.
     */
    fun playerPrefs(): PlayerPrefs = playbackSettings?.current()
        ?: PlayerPrefs.effective(emptyMap(), runCatchingCancellable { store.loadSettings()?.playback?.syncFallback() }.getOrNull().orEmpty())
    var browse: BrowseService? = null
        private set
    var images: ImageUrls? = null
        private set

    val downloads = OfflineDownloads()
    val stack = mutableStateListOf<Page>()
    private val roots = mutableMapOf<Tab, Page>()

    var playRequest by mutableStateOf<PlayRequest?>(null)

    /** The running player, to report the stop when the window closes. */
    var player: PlayerController? = null

    /** Increases when pages should reload their data after changes to the user's items. */
    var refreshTick by mutableIntStateOf(0)
        private set

    /** Last playback change. Favorite and watched toggles only increment [refreshTick]. */
    var playbackTick by mutableIntStateOf(0)
        private set

    private val favoriteSaves = mutableStateMapOf<String, FavoriteSave>()

    internal fun favoriteSave(itemId: String): FavoriteSave? = favoriteSaves[itemId]

    internal fun setFavorite(item: MediaItem) {
        val service = browse ?: return
        if (favoriteSave(item.id) == FavoriteSave.SAVING) return
        favoriteSaves[item.id] = FavoriteSave.SAVING
        background {
            var result: Result<Boolean>? = null
            try {
                result = runCatchingCancellable { service.setFavorite(item.id, !item.isFavorite) }
            } finally {
                val completed = result
                javax.swing.SwingUtilities.invokeLater {
                    if (browse !== service) return@invokeLater
                    if (completed?.isFailure == true) {
                        favoriteSaves[item.id] = FavoriteSave.FAILED
                    } else {
                        favoriteSaves.remove(item.id)
                    }
                    completed?.getOrNull()?.let { favorite ->
                        stack.updateItem(item.id) { it.copy(isFavorite = favorite) }
                        stack.filterIsInstance<PersonPage>().filter { it.personId == item.id }.forEach { page ->
                            page.person.updateValue { it.copy(isFavorite = favorite) }
                        }
                    }
                    if (completed?.isSuccess != true) refreshRelated(item, confirmed = false)
                    refreshTick++
                }
            }
        }
    }

    private fun refreshRelated(item: MediaItem, confirmed: Boolean) {
        stack.filterIsInstance<Page.Detail>().forEach { it.relatedItemChanged(item, confirmed) }
    }

    /** Watched toggles of the current account; replaced on its own when the account changes. */
    private var watched: WatchedActions? = null

    private fun watchedActions(): WatchedActions? {
        val service = browse ?: return null
        watched?.takeIf { it.owner === service }?.let { return it }
        val owner = session
        val journal = owner?.let { downloads.journal(it) }
        return WatchedActions(
            owner = service,
            write = { id, played ->
                if (journal == null) {
                    service.setPlayed(id, played)
                } else {
                    journal.setPlayed(id) { service.setPlayed(id, played) }.also {
                        downloads.requestSync(owner)
                    }
                }
            },
            runInBackground = { block -> background(block) },
            onUiThread = { block -> javax.swing.SwingUtilities.invokeLater(block) },
            isCurrent = { browse === service },
            onConfirmed = { id, state -> stack.applyPlayed(id, state) },
            // Reconcile grids, home, history and next-up, also after an uncertain write.
            onSettled = { item, confirmed ->
                if (item.kind == ItemKind.SERIES || item.kind == ItemKind.SEASON) {
                    // Inactive seasons otherwise stay Ready even after the whole show changed.
                    stack.filterIsInstance<Page.Series>().forEach { page ->
                        if (page.itemId == item.id) page.episodes.clear()
                        else if (item.kind == ItemKind.SEASON) page.episodes.remove(item.id)
                    }
                }
                refreshRelated(item, confirmed)
                refreshTick++
            },
        ).also { watched = it }
    }

    internal val failedHomeRemoval get() = watchedActions()?.failedRemoval
    internal fun dismissRemovalError(item: MediaItem) { watchedActions()?.dismissRemovalError(item) }

    internal fun watchedSave(itemId: String, group: Boolean = false): WatchedSave? = watchedActions()?.state(itemId, group)

    /** Mark [item] watched or unwatched, the opposite of what it shows. Only from a click. */
    internal fun toggleWatched(item: MediaItem) {
        watchedActions()?.toggle(item)
    }

    internal fun markGroup(item: MediaItem) {
        val service = browse ?: return
        val owner = session ?: return
        val journal = downloads.journal(owner)
        watchedActions()?.confirmedGroup(item) {
            val send = suspend { service.setPlayed(item.id, !item.played) }
            journal?.setGroupPlayed(item.id, item.kind == ItemKind.SERIES, send) ?: send()
        }
    }

    internal fun removeFromHome(item: MediaItem, next: Boolean) {
        val service = browse ?: return
        val actions = watchedActions() ?: return
        if (!next) {
            actions.removeFromHome(item, null)
        } else {
            val series = item.seriesId ?: return
            actions.removeFromHome(item) {
                val now = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                service.hideFromNextUp(series, now)
            }
        }
    }

    internal val windowBack = WindowBack()

    /** Key handler of the open player page. */
    var playerKeys: ((androidx.compose.ui.input.key.KeyEvent) -> Boolean)? = null

    /**
     * Takes every key while set, before the player and navigation (shortcut editing on the
     * account page: the next letter is the new key, Esc cancels).
     */
    var keyCapture: ((androidx.compose.ui.input.key.KeyEvent) -> Boolean)? = null

    init {
        onSession(session)
    }

    fun onSession(s: Session?) {
        if (session !== s || themeSettings == null) themeSettings = s?.let { DesktopThemeSettings(it, store) }
        if (session !== s || playbackSettings == null) playbackSettings = s?.let { DesktopPlaybackSettings(it, store) }
        keyCapture = null
        session = s
        downloads.activate(s)
        favoriteSaves.clear()
        watched = null
        roots.clear()
        stack.clear()
        if (s != null) {
            browse = BrowseService(s)
            images = ImageUrls(s.api)
            stack += root(Tab.HOME)
        } else {
            browse = null
            images = null
        }
    }

    private fun root(tab: Tab): Page = roots.getOrPut(tab) {
        val b = browse!!
        when (tab) {
            Tab.HOME -> Page.Home(b)
            Tab.SEARCH -> Page.Search(b)
            Tab.LIBRARY -> Page.Libraries(b)
            Tab.FAVORITES -> Page.Favorites()
            Tab.HISTORY -> Page.History(b)
            Tab.DOWNLOADS -> Page.Downloads()
            Tab.ACCOUNT -> Page.Account()
        }
    }

    val current: Page? get() = stack.lastOrNull()
    val currentTab: Tab get() = current?.tab ?: Tab.HOME

    fun selectTab(tab: Tab) {
        val r = root(tab)
        if (stack.size == 1 && stack.single() === r) return
        stack.clear()
        stack += r
    }

    fun push(page: Page) {
        stack += page
    }

    /** One step back; from the root of another tab back to home. Returns false at the very start. */
    fun back(): Boolean {
        if (windowBack.dismiss()) return true
        if (stack.size > 1) {
            stack.removeAt(stack.lastIndex)
            return true
        }
        if (currentTab != Tab.HOME) {
            selectTab(Tab.HOME)
            return true
        }
        return false
    }

    /** Opens the page that fits [item]. */
    fun open(item: MediaItem, libraryType: LibraryType? = null) {
        val b = browse ?: return
        val tab = currentTab
        when (item.kind) {
            ItemKind.SERIES -> push(Page.Series(item.id, null, b, tab))
            ItemKind.SEASON, ItemKind.EPISODE -> item.seriesId?.let { push(Page.Series(it, item.seasonId ?: item.id.takeIf { item.kind == ItemKind.SEASON }, b, tab)) }
            ItemKind.PLAYLIST -> openPlaylist(item)
            ItemKind.COLLECTION, ItemKind.FOLDER -> {
                val type = folderLibraryType(item.kind, libraryType ?: (current as? Page.Grid)?.type)
                push(Page.Grid(item.id, item.name, type, tab, collection = item.kind == ItemKind.COLLECTION))
            }
            else -> push(Page.Movie(item.id, b, tab, kind = item.kind))
        }
    }

    /** The episode row still plays in one click. Its options open the single-video page. */
    fun openEpisodeDetails(episode: MediaItem) {
        val service = browse ?: return
        if (episode.kind == ItemKind.EPISODE) push(Page.Movie(episode.id, service, currentTab, kind = ItemKind.EPISODE))
    }

    fun openDiscover() {
        if (current !is Page.Discover) push(Page.Discover(currentTab))
    }

    fun openLibrary(library: Library) {
        val owner = session?.key ?: return
        val initial = browseSettings.query(owner, library.id, library.type.scope)
        push(Page.Grid(library.id, library.name, library.type, currentTab, initial) { query ->
            browseSettings.select(owner, library.id, query)
        })
    }

    fun play(item: MediaItem, startSeconds: Double? = null, choice: app.chilifin.desktop.player.StartChoice? = null) {
        playRequest = PlayRequest(item, startSeconds, choice = choice)
    }

    fun playQueue(queue: PlayQueue) {
        playQueueIfCurrent(queue) { playRequest = PlayRequest(item = it.item, startSeconds = 0.0, queue = it) }
    }

    fun playDownload(item: MediaItem) {
        playRequest = PlayRequest(item = item, offline = true)
    }

    fun playLocal(url: String) {
        playRequest = PlayRequest(null, localUrl = url)
    }

    fun closePlayer() {
        playRequest = null
        isFullscreen = false
    }

    /**
     * After the stop report of a closed player: let the pages reload. Called from a background
     * thread; Compose state is changed on the UI (AWT event) thread.
     */
    fun playbackReported(reported: Session?) = javax.swing.SwingUtilities.invokeLater {
        if (session !== reported) return@invokeLater
        playbackTick++
        refreshTick++
    }

    /** Placement and size before fullscreen, restored when leaving it (maximized stays maximized). */
    private var beforeFullscreen: Pair<WindowPlacement, DpSize>? = null

    var isFullscreen: Boolean
        get() = windowState.placement == WindowPlacement.Fullscreen
        set(value) {
            if (value == isFullscreen) return
            if (value) {
                beforeFullscreen = windowState.placement to windowState.size
                windowState.placement = WindowPlacement.Fullscreen
            } else {
                val (placement, size) = beforeFullscreen ?: (WindowPlacement.Floating to windowState.size)
                windowState.placement = placement
                if (placement == WindowPlacement.Floating) windowState.size = size
                beforeFullscreen = null
            }
        }

    /** To the account picker without signing out (switch or add an account). */
    fun leaveAccount() {
        sessions.leave()
        onSession(null)
    }
}

/**
 * Grid type for a subfolder or collection opened from [parentLibraryType]: subfolders inside a
 * home-video library stay in [LibraryType.HOME_VIDEOS] so level-by-level browsing, sorting and
 * recursive filtering keep working at every depth.
 */
internal fun folderLibraryType(kind: ItemKind, parentLibraryType: LibraryType?): LibraryType =
    if (kind == ItemKind.FOLDER && parentLibraryType == LibraryType.HOME_VIDEOS) LibraryType.HOME_VIDEOS else LibraryType.MIXED
