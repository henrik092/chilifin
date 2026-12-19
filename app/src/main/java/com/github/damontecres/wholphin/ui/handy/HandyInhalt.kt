package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (phase 2), not from Wholphin.

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.datastore.core.DataStore
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.MostRecentServer
import com.github.damontecres.wholphin.data.MostRecentServerProvider
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.services.SetupDestination
import com.github.damontecres.wholphin.services.SetupNavigationManager
import com.github.damontecres.wholphin.ui.chili.uiString
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds

/**
 * Start of the phone UI regarding downloads (step 2.7): continues queued downloads, syncs offline
 * progress, decides whether the offline area is shown and signs in again from there. Uses
 * Wholphin's ServerRepository and SetupNavigationManager unchanged.
 */
@HiltViewModel
class HandyStartViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        downloads: HandyDownloads,
        private val serverRepository: ServerRepository,
        private val setupNavigationManager: SetupNavigationManager,
        private val mostRecentServerProvider: MostRecentServerProvider,
        private val prefsStore: DataStore<AppPreferences>,
    ) : ViewModel() {
        init {
            downloads.beimStart()
        }

        internal val downloadListe = downloads.alle

        private val _verbindet = MutableStateFlow(false)
        val verbindet: StateFlow<Boolean> = _verbindet

        /**
         * true if the start ended at the server or user selection because the server could not be
         * reached: no network at all, or the last signed-in session could not be restored
         * (Wholphin then falls back to the server list).
         */
        suspend fun startOhneServer(oben: SetupDestination?): Boolean {
            if (oben != SetupDestination.ServerList && oben !is SetupDestination.UserList) return false
            if (!netzVorhanden(context)) return true
            return oben == SetupDestination.ServerList &&
                prefsStore.data.first().signInAutomatically &&
                mostRecentServerProvider.get() is MostRecentServer.ServerAndUser
        }

        /** Signs in again as on app start; [onFertig] closes the offline area if the server answered. */
        fun verbinden(onFertig: () -> Unit) {
            if (_verbindet.value) return
            if (setupNavigationManager.backStack.lastOrNull() is SetupDestination.AppContent) {
                onFertig()
                return
            }
            _verbindet.value = true
            viewModelScope.launch {
                try {
                    val sitzung =
                        if (prefsStore.data.first().signInAutomatically) {
                            serverRepository.restoreLastSession()
                        } else {
                            serverRepository.getMostRecentServer()
                        }
                    setupNavigationManager.navigateTo(sitzung.destination)
                    onFertig()
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.w(ex, "chillfin: server still not reachable")
                    Toast.makeText(context, context.uiString(R.string.handy_offline_not_reachable), Toast.LENGTH_SHORT).show()
                } finally {
                    _verbindet.value = false
                }
            }
        }
    }

/**
 * Root of the phone UI. Uses the same setup navigation as the TV UI
 * (choose server → sign in user → app), but shows its own touch pages.
 */
@Composable
fun HandyInhalt(
    setupNavigationManager: SetupNavigationManager,
    modifier: Modifier = Modifier,
    startViewModel: HandyStartViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val oben = setupNavigationManager.backStack.lastOrNull()
    // Only setup needs the offline shortcut. Stop scanning progress updates once signed in,
    // and use the current snapshot immediately when returning to a picker.
    val hatFertige =
        if (oben is SetupDestination.AppContent) {
            false
        } else {
            val liste = startViewModel.downloadListe.collectAsState()
            remember(liste) {
                derivedStateOf { liste.value.values.any { it.zustand == DownloadZustand.FERTIG } }
            }.value
        }
    val verbindet by startViewModel.verbindet.collectAsState()
    // Offline area (step 2.7): downloads and offline player without a server.
    var offline by rememberSaveable { mutableStateOf(false) }
    var startGeprueft by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(oben, hatFertige) {
        if (startGeprueft || oben == SetupDestination.Loading) return@LaunchedEffect
        startGeprueft = true
        if (hatFertige && startViewModel.startOhneServer(oben)) {
            Timber.i("chillfin: server not reachable at start, showing the downloads")
            offline = true
        }
    }

    HandyThema {
        Surface(
            modifier = modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            if (offline) {
                HandyOfflineBereich(verbindet = verbindet, onVerbinden = { startViewModel.verbinden { offline = false } })
            } else {
                SetupSeiten(setupNavigationManager)
            }
            // Before sign-in (no server, choosing a server or user): a way to the downloads.
            if (!offline && hatFertige && oben !is SetupDestination.AppContent) {
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    ExtendedFloatingActionButton(
                        onClick = { offline = true },
                        icon = { Icon(painterResource(R.drawable.handy_download_done), contentDescription = null) },
                        text = { Text(stringResource(R.string.handy_offline_open)) },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                    )
                }
            }
        }
    }
}

/** Wholphin's setup navigation (server → user → app) with the phone pages. */
@Composable
private fun SetupSeiten(setupNavigationManager: SetupNavigationManager) {
    NavDisplay(
        backStack = setupNavigationManager.backStack,
        onBack = { setupNavigationManager.backStack.removeLastOrNull() },
        popTransitionSpec = { handyZurueckUebergang() },
        predictivePopTransitionSpec = { handyZurueckUebergang() },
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
                        AppVerbergen(key) {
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
            }
        },
    )
}

/**
 * As Wholphin does on the TV (MainContent): with "Sign in automatically" off, leaving the app hides
 * the signed-in pages; on return MainActivity goes to the user selection. So the app switcher and
 * the return do not show the last user's pages. Downloads keep running (WorkManager), and the
 * offline area is not affected (it runs outside the signed-in app).
 */
@Composable
private fun AppVerbergen(
    key: SetupDestination.AppContent,
    viewModel: HandyAnmeldungVerbergenViewModel = hiltViewModel(),
    inhalt: @Composable () -> Unit,
) {
    var zeigen by remember(key) { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (!viewModel.automatischAnmelden()) zeigen = false
    }
    // Normally the user selection replaces this page right after the return. If that does not
    // happen, show the pages again instead of a spinner forever.
    if (!zeigen) {
        LaunchedEffect(Unit) {
            delay(5.seconds)
            zeigen = true
        }
    }
    if (zeigen) inhalt() else HandyLaden()
}

/** Reads Wholphin's "Sign in automatically" setting for [AppVerbergen]. */
@HiltViewModel
class HandyAnmeldungVerbergenViewModel
    @Inject
    constructor(
        prefsStore: DataStore<AppPreferences>,
    ) : ViewModel() {
        private val automatisch: StateFlow<Boolean> =
            prefsStore.data
                .map { it.signInAutomatically }
                .stateIn(viewModelScope, SharingStarted.Eagerly, true)

        fun automatischAnmelden(): Boolean = automatisch.value
    }

@Composable
fun HandyLaden(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}
