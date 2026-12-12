@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.chilifin.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.player.PlayerScreen
import app.chilifin.desktop.ui.screens.AccountScreen
import app.chilifin.desktop.ui.screens.GridScreen
import app.chilifin.desktop.ui.screens.HistoryScreen
import app.chilifin.desktop.ui.screens.HomeScreen
import app.chilifin.desktop.ui.screens.LibrariesScreen
import app.chilifin.desktop.ui.screens.MovieScreen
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
    TabInfo(Tab.HISTORY, ChillIcons.History) { it.history },
    TabInfo(Tab.ACCOUNT, ChillIcons.Person) { it.account },
)

/** Root of the window: sign-in, the main pages with navigation, or the player. */
@Composable
fun App(app: AppState, strings: Strings) {
    LaunchedEffect(app) {
        app.sessions.session.collect { session ->
            if (app.session !== session) {
                app.closePlayer()
                app.onSession(session)
            }
        }
    }
    val themeSettings = app.themeSettings
    val theme = key(themeSettings) {
        themeSettings?.theme?.collectAsState()?.value ?: DefaultPlayerTheme
    }
    val windowInfo = LocalWindowInfo.current
    LaunchedEffect(themeSettings, windowInfo) {
        if (themeSettings == null) return@LaunchedEffect
        launch {
            // A movie can stay visible on another monitor while a different app has focus.
            snapshotFlow { app.windowState.isMinimized }.collectLatest { minimized ->
                if (!minimized) {
                    while (true) {
                        themeSettings.requestRefresh()
                        delay(60_000)
                    }
                }
            }
        }
        launch {
            snapshotFlow { windowInfo.isWindowFocused }.drop(1).collect { focused ->
                if (focused && !app.windowState.isMinimized) themeSettings.requestRefresh()
            }
        }
        themeSettings.refreshOnRequest()
    }
    CompositionLocalProvider(LocalStrings provides strings) {
        ChillTheme(theme) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                val request = app.playRequest
                when {
                    request != null -> PlayerScreen(app, request, app.store.loadSettings()?.volume ?: 100) { v ->
                        app.store.loadSettings()?.let { app.store.saveSettings(it.copy(volume = v)) }
                    }
                    app.session == null -> SignInScreen(app.sessions) { app.onSession(it) }
                    else -> MainScaffold(app)
                }
            }
        }
    }
}

/**
 * Navigation on the left when the window is wider than high (the usual PC case), at the bottom
 * otherwise, like the phone in landscape and portrait.
 */
@Composable
private fun MainScaffold(app: AppState) {
    val s = LocalStrings.current
    BoxWithConstraints(
        Modifier.fillMaxSize().onPointerEvent(PointerEventType.Press) { e ->
            if (e.buttons.isBackPressed) app.back()
        },
    ) {
        val rail = maxWidth >= maxHeight
        if (rail) {
            Row(Modifier.fillMaxSize()) {
                NavigationRail(containerColor = ChillColors.background, modifier = Modifier.fillMaxHeight()) {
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
        is Page.History -> HistoryScreen(app, page)
        is Page.Account -> AccountScreen(app)
    }
}
