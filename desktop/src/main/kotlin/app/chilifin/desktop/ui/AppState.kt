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
import app.chilifin.shared.browse.BrowseService
import app.chilifin.shared.browse.LibraryQuery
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
    private var valueRevision = 0

    val value: T? get() = (state as? Load.Ready<T>)?.value

    suspend fun refresh() {
        val revision = valueRevision
        if (state !is Load.Ready) state = Load.Loading
        val result = try {
            Load.Ready(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (state is Load.Ready) return
            Load.Failed(e)
        }
        if (revision == valueRevision) state = result
    }

    suspend fun reload() {
        state = Load.Loading
        refresh()
    }

    /** Publish a confirmed edit without letting an earlier read replace it. */
    internal fun updateValue(transform: (T) -> T) {
        valueRevision++
        val ready = state as? Load.Ready<T> ?: return
        state = Load.Ready(transform(ready.value))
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

    class Movie(val itemId: String, browse: BrowseService, tab: Tab) : Page(tab) {
        val item = Loader { browse.item(itemId) }
        val extras = Loader { browse.detailExtras(itemId) }
        val scroll = ScrollState(0)
    }

    class Series(val itemId: String, initialSeasonId: String?, private val browse: BrowseService, tab: Tab) : Page(tab) {
        /** Seasons and episodes shared by the loaders below within one refresh. */
        private var requests = SeriesRequests(browse, itemId)
        private var requestsInUse = false
        val series = Loader { browse.item(itemId) }
        val seasons = Loader { requests.seasons() }
        val toPlay = Loader { requests.episodeToPlay() }
        val extras = Loader { browse.detailExtras(itemId) }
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
                        stack.forEach { page ->
                            val detail = when (page) {
                                is Page.Movie -> page.item.takeIf { page.itemId == item.id }
                                is Page.Series -> page.series.takeIf { page.itemId == item.id }
                                else -> null
                            }
                            detail?.updateValue { it.copy(isFavorite = favorite) }
                            if (page is PersonPage && page.personId == item.id) page.person.updateValue { it.copy(isFavorite = favorite) }
                        }
                    }
                    // Reconcile visible and back-stack data, including an uncertain write after a connection loss.
                    refreshTick++
                }
            }
        }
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
            onSettled = { refreshTick++ },
        ).also { watched = it }
    }

    internal fun watchedSave(itemId: String): WatchedSave? = watchedActions()?.state(itemId)

    /** Mark [item] watched or unwatched, the opposite of what it shows. Only from a click. */
    internal fun toggleWatched(item: MediaItem) {
        watchedActions()?.toggle(item)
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
    fun open(item: MediaItem) {
        val b = browse ?: return
        val tab = currentTab
        when (item.kind) {
            ItemKind.SERIES -> push(Page.Series(item.id, null, b, tab))
            ItemKind.SEASON, ItemKind.EPISODE -> item.seriesId?.let { push(Page.Series(it, item.seasonId ?: item.id.takeIf { item.kind == ItemKind.SEASON }, b, tab)) }
            ItemKind.PLAYLIST -> openPlaylist(item)
            ItemKind.COLLECTION, ItemKind.FOLDER -> push(Page.Grid(item.id, item.name, LibraryType.MIXED, tab, collection = item.kind == ItemKind.COLLECTION))
            else -> push(Page.Movie(item.id, b, tab))
        }
    }

    /** The episode row still plays in one click. Its options open the single-video page. */
    fun openEpisodeDetails(episode: MediaItem) {
        val service = browse ?: return
        if (episode.kind == ItemKind.EPISODE) push(Page.Movie(episode.id, service, currentTab))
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
    fun playbackReported() = javax.swing.SwingUtilities.invokeLater { refreshTick++ }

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

    /** Signs out of the current account only; other saved accounts stay on the account picker. */
    suspend fun signOut() {
        sessions.signOut()
        onSession(null)
    }

    /** To the account picker without signing out (switch or add an account). */
    fun leaveAccount() {
        sessions.leave()
        onSession(null)
    }
}
