package com.github.damontecres.wholphin.ui.handy

// chillfin: eigene Datei für die Handy-Oberfläche (Phase 2), nicht aus Wholphin.

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.github.damontecres.wholphin.services.SetupDestination
import com.github.damontecres.wholphin.services.SetupNavigationManager

/**
 * Wurzel der Handy-Oberfläche. Nutzt dieselbe Setup-Navigation wie die TV-Oberfläche
 * (Server wählen → Benutzer anmelden → App), zeigt aber eigene Touch-Seiten.
 */
@Composable
fun HandyInhalt(
    setupNavigationManager: SetupNavigationManager,
    modifier: Modifier = Modifier,
) {
    HandyThema {
        Surface(
            modifier = modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            NavDisplay(
                backStack = setupNavigationManager.backStack,
                onBack = { setupNavigationManager.backStack.removeLastOrNull() },
                entryDecorators =
                    listOf(
                        rememberSaveableStateHolderNavEntryDecorator(),
                        rememberViewModelStoreNavEntryDecorator(),
                    ),
                entryProvider = { key ->
                    NavEntry(key) {
                        when (key) {
                            SetupDestination.Loading -> {
                                HandyLaden()
                            }

                            SetupDestination.ServerList -> {
                                HandyServerSeite()
                            }

                            is SetupDestination.UserList -> {
                                BackHandler {
                                    setupNavigationManager.navigateTo(SetupDestination.ServerList)
                                }
                                HandyAnmeldeSeite(server = key.server)
                            }

                            is SetupDestination.AppContent -> {
                                HandyStartSeite(
                                    current = key.current,
                                    onBenutzerWechseln = {
                                        setupNavigationManager.navigateTo(
                                            SetupDestination.UserList(key.current.server),
                                        )
                                    },
                                    onServerWechseln = {
                                        setupNavigationManager.navigateTo(SetupDestination.ServerList)
                                    },
                                )
                            }
                        }
                    }
                },
            )
        }
    }
}

@Composable
fun HandyLaden(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}
