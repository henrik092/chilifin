package com.github.damontecres.wholphin.ui.handy

// chillfin: own file for the phone UI (phase 2), not from Wholphin.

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
 * Root of the phone UI. Uses the same setup navigation as the TV UI
 * (choose server → sign in user → app), but shows its own touch pages.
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
                                HandyAnmeldeSeite(server = key.server)
                            }

                            is SetupDestination.AppContent -> {
                                HandyApp(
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
