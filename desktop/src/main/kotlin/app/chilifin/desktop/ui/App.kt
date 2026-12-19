package app.chilifin.desktop.ui

import app.chilifin.desktop.ui.screens.PlaylistScreen
import app.chilifin.desktop.ui.screens.PlaylistsScreen
import app.chilifin.desktop.discover.DesktopDiscover
import app.chilifin.desktop.discover.DiscoverDetailHost
import app.chilifin.desktop.discover.DiscoverScreen
import app.chilifin.desktop.discover.LocalDesktopDiscover
import app.chilifin.desktop.discover.rememberDesktopDiscover
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.offline.DownloadsScreen
import app.chilifin.desktop.offline.OfflineIcons
import app.chilifin.desktop.offline.offlineStrings
import app.chilifin.desktop.player.PlayerScreen
import app.chilifin.desktop.remote.LocalDesktopRemote
import app.chilifin.desktop.remote.RemoteButton
import app.chilifin.desktop.remote.rememberDesktopRemote
import app.chilifin.desktop.ui.screens.AccountScreen
import app.chilifin.desktop.ui.screens.FavoritesScreen
import app.chilifin.desktop.ui.screens.GridScreen
import app.chilifin.desktop.ui.screens.HistoryScreen
import app.chilifin.desktop.ui.screens.HomeScreen
import app.chilifin.desktop.ui.screens.LibrariesScreen
import app.chilifin.desktop.ui.screens.MovieScreen
import app.chilifin.desktop.ui.screens.PersonScreen
import app.chilifin.desktop.ui.screens.SearchScreen
import app.chilifin.desktop.ui.screens.SeriesScreen
import app.chilifin.desktop.ui.screens.SignInScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

private data class TabInfo(val tab: Tab, val icon: ImageVector, val label: (Strings) -> String)

private val tabs = listOf(
    TabInfo(Tab.HOME, ChillIcons.Home) { it.home },
    TabInfo(Tab.SEARCH, ChillIcons.Search) { it.search },
    TabInfo(Tab.LIBRARY, ChillIcons.Library) { it.library },
    TabInfo(Tab.FAVORITES, BrowseIcons.Favorite) { it.browse.favorites },
    TabInfo(Tab.HISTORY, ChillIcons.History) { it.history },
    TabInfo(Tab.DOWNLOADS, OfflineIcons.Download) { offlineStrings(it).downloads },
    TabInfo(Tab.ACCOUNT, ChillIcons.Person) { it.account },
)

/** Root of the window: sign-in, the main pages with navigation, or the player. */
@Composable
fun App(app: AppState, strings: Strings? = null) {
    val activeStrings = strings ?: app.strings
    LaunchedEffect(app) {
        app.sessions.session.collect { session ->
            if (app.session !== session) {
                app.closePlayer()
                app.onSession(session)
            }
        }
    }
    val remote = rememberDesktopRemote(app)
    val discover = rememberDesktopDiscover(app, activeStrings.code)
    // Seerr sign-ins last only for this process and are scoped to saved accounts. An
    // account switch keeps its login. Removal, logout and a 401 all forget it.
    LaunchedEffect(app.sessions) {
        var known = app.sessions.accounts.value.map { it.key }.toSet()
        app.sessions.accounts.collect { accounts ->
            val saved = accounts.map { it.key }.toSet()
            (known - saved).forEach { DesktopDiscover.deviceLogins.forget(it) }
            known = saved
        }
    }
    val session = app.session
    LaunchedEffect(session) {
        if (session == null) return@LaunchedEffect
        while (true) {
            delay(300_000)
            if (!app.windowState.isMinimized || app.downloads.pendingProgress.value > 0) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.downloads.sync(session) }
            }
        }
    }
    val themeSettings = app.themeSettings
    val theme = key(themeSettings) {
        themeSettings?.theme?.collectAsState()?.value ?: DefaultPlayerTheme
    }
    val windowInfo = LocalWindowInfo.current
    // Theme and player settings sync the same way: at start, every 60 s while the window is
    // not minimized, when it gets the focus back and right after a change.
    SyncWhileVisible(app, themeSettings, windowInfo, { it.requestRefresh() }) { it.refreshOnRequest() }
    SyncWhileVisible(app, app.playbackSettings, windowInfo, { it.requestRefresh() }) { it.refreshOnRequest() }
    CompositionLocalProvider(
        LocalStrings provides activeStrings,
        // The player handles timeline pointer positions in left-to-right screen coordinates.
        LocalLayoutDirection provides if (app.playRequest == null) activeStrings.direction else LayoutDirection.Ltr,
        LocalDesktopRemote provides remote,
        LocalDesktopDiscover provides discover,
        LocalWindowBack provides app.windowBack,
    ) {
        ChillTheme(theme) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                val request = app.playRequest
                when {
                    request != null -> PlayerScreen(app, request, app.store.loadSettings()?.volume ?: 100) { v ->
                        app.store.updateSettings { it.copy(volume = v) }
                    }
                    app.session == null && app.uiLanguage.needsSetup -> LanguageSetup(app.uiLanguage)
                    app.session == null -> SignInScreen(app.sessions) { app.onSession(it) }
                    else -> {
                        MainScaffold(app)
                        DiscoverDetailHost(app)
                    }
                }
            }
        }
    }
}

/** Runs [refreshOnRequest] for [target] (one per session) and asks for refreshes while visible. */
@Composable
private fun <T : Any> SyncWhileVisible(
    app: AppState,
    target: T?,
    windowInfo: androidx.compose.ui.platform.WindowInfo,
    requestRefresh: (T) -> Unit,
    refreshOnRequest: suspend (T) -> Unit,
) {
    LaunchedEffect(target, windowInfo) {
        if (target == null) return@LaunchedEffect
        launch {
            // A movie can stay visible on another monitor while a different app has focus.
            snapshotFlow { app.windowState.isMinimized }.collectLatest { minimized ->
                if (!minimized) {
                    while (true) {
                        requestRefresh(target)
                        delay(60_000)
                    }
                }
            }
        }
        launch {
            snapshotFlow { windowInfo.isWindowFocused }.drop(1).collect { focused ->
                if (focused && !app.windowState.isMinimized) requestRefresh(target)
            }
        }
        refreshOnRequest(target)
    }
}

/**
 * Navigation on the left when the window is wider than high (the usual PC case), at the bottom
 * otherwise, like the phone in landscape and portrait.
 */
@Composable
private fun MainScaffold(app: AppState) {
    val s = LocalStrings.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val rail = maxWidth >= maxHeight
        if (rail) {
            Row(Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = ChillColors.background,
                    modifier = Modifier.fillMaxHeight().verticalScroll(rememberScrollState()),
                ) {
                    Spacer(Modifier.height(12.dp))
                    Text("cf", color = ChillColors.accent, fontWeight = FontWeight.Bold, fontSize = 22.sp, modifier = Modifier.padding(bottom = 20.dp))
                    tabs.forEach { t ->
                        NavigationRailItem(
                            selected = app.currentTab == t.tab,
                            onClick = { app.selectTab(t.tab) },
                            icon = { Icon(t.icon, null) },
                            label = { Text(t.label(s)) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = ChillColors.accent, selectedTextColor = ChillColors.accent,
                                indicatorColor = ChillColors.surface2,
                            ),
                        )
                    }
                    LocalDesktopRemote.current?.let { remote ->
                        val prefs = app.playerPrefs()
                        RemoteButton(remote, prefs.back, prefs.forward)
                        Spacer(Modifier.height(12.dp))
                    }
                }
                VerticalDivider()
                Box(Modifier.weight(1f).fillMaxHeight()) { CurrentPage(app) }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) { CurrentPage(app) }
                NavigationBar(containerColor = ChillColors.surface) {
                    tabs.forEach { t ->
                        NavigationBarItem(
                            selected = app.currentTab == t.tab,
                            onClick = { app.selectTab(t.tab) },
                            icon = { Icon(t.icon, null) },
                            label = { Text(t.label(s)) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = ChillColors.accent, selectedTextColor = ChillColors.accent,
                                indicatorColor = ChillColors.surface2,
                            ),
                        )
                    }
                    LocalDesktopRemote.current?.let { remote ->
                        val prefs = app.playerPrefs()
                        RemoteButton(remote, prefs.back, prefs.forward, Modifier.align(Alignment.CenterVertically))
                    }
                }
            }
        }
    }
}

@Composable
private fun CurrentPage(app: AppState) {
    when (val page = app.current) {
        null -> Unit
        is Page.Home -> HomeScreen(app, page)
        is Page.Libraries -> LibrariesScreen(app, page)
        is Page.Grid -> androidx.compose.runtime.key(page) { GridScreen(app, page) }
        is Page.Movie -> androidx.compose.runtime.key(page) { MovieScreen(app, page) }
        is Page.Series -> androidx.compose.runtime.key(page) { SeriesScreen(app, page) }
        is Page.Search -> SearchScreen(app, page)
        is Page.Favorites -> FavoritesScreen(app, page)
        is Page.History -> HistoryScreen(app, page)
        is Page.Downloads -> app.session?.let { session ->
            DownloadsScreen(app.downloads, session, onPlay = app::playDownload, modifier = Modifier.fillMaxSize())
        }
        is Page.Account -> AccountScreen(app)
        is PlaylistsPage -> key(page) { PlaylistsScreen(app, page) }
        is PlaylistPage -> key(page) { PlaylistScreen(app, page, app::playQueue) }
        is Page.Discover -> DiscoverScreen(app, page.state)
        is PersonPage -> androidx.compose.runtime.key(page) { PersonScreen(app, page) }
    }
}
