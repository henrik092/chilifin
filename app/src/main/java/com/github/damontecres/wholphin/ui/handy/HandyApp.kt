package com.github.damontecres.wholphin.ui.handy

// chillfin: eigene Datei für die Handy-Oberfläche (Phase 2), nicht aus Wholphin.
// Rahmen der angemeldeten App: Leiste unten (im Querformat links) und eigener Rückstapel.

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.CurrentUser
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.services.NavDrawerService
import com.github.damontecres.wholphin.services.tvAccess
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.main.settings.Library
import com.github.damontecres.wholphin.util.DataLoadingState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.jellyfin.sdk.model.api.CollectionType
import timber.log.Timber
import javax.inject.Inject

/** Bibliotheksarten, die die Handy-Oberfläche zeigen kann (Musik, Live-TV usw. noch nicht). */
private val gezeigteArten =
    setOf(
        CollectionType.MOVIES,
        CollectionType.TVSHOWS,
        CollectionType.BOXSETS,
        CollectionType.HOMEVIDEOS,
        CollectionType.MUSICVIDEOS,
        CollectionType.FOLDERS,
        CollectionType.UNKNOWN,
    )

/**
 * Bibliotheken des angemeldeten Benutzers, über Wholphins NavDrawerService. Wird einmal für die
 * ganze App erzeugt und von Startseite (Filter-Chips) und Bibliotheksseite geteilt.
 */
@HiltViewModel
class HandyBibliothekenViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val serverRepository: ServerRepository,
        private val navDrawerService: NavDrawerService,
    ) : ViewModel() {
        private val _bibliotheken = MutableStateFlow<DataLoadingState<List<Library>>>(DataLoadingState.Pending)
        val bibliotheken: StateFlow<DataLoadingState<List<Library>>> = _bibliotheken

        /**
         * true, sobald Wholphins NavDrawerService die Bibliotheken kennt. Wholphins SearchViewModel
         * liest sie nur einmal beim Erzeugen; vorher erzeugt, sucht es nur nach Personen.
         */
        val sucheBereit: StateFlow<Boolean> =
            navDrawerService.state
                .map { it.allLibraries.isNotEmpty() }
                .stateIn(viewModelScope, SharingStarted.Eagerly, false)

        init {
            laden()
        }

        fun laden() {
            _bibliotheken.value = DataLoadingState.Loading
            viewModelScope.launchIO {
                try {
                    val user = serverRepository.currentUserDto ?: error(context.getString(R.string.handy_no_user))
                    val liste =
                        navDrawerService
                            .getAllUserLibraries(user.id, user.tvAccess)
                            .filter { !it.isRecordingFolder && it.collectionType in gezeigteArten }
                    _bibliotheken.value = DataLoadingState.Success(liste)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.e(ex, "chillfin: Bibliotheken laden fehlgeschlagen")
                    _bibliotheken.value = DataLoadingState.Error(exception = ex)
                }
            }
        }
    }

/** Angemeldete App auf dem Handy: Seiten mit Leiste unten. */
@Composable
fun HandyApp(
    current: CurrentUser,
    onBenutzerWechseln: () -> Unit,
    onServerWechseln: () -> Unit,
    bibliothekenViewModel: HandyBibliothekenViewModel = hiltViewModel(),
) {
    val stapel = rememberNavBackStack(HandyZiel.Start)
    val context = LocalContext.current
    val navigator = remember(stapel, context) { HandyNavigator(stapel, context) }
    val bibliotheken by bibliothekenViewModel.bibliotheken.collectAsState()
    val sucheBereit by bibliothekenViewModel.sucheBereit.collectAsState()
    val quer = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }

    CompositionLocalProvider(LocalHandyNavigator provides navigator) {
        val aktuell = navigator.aktuellerReiter
        // Hoch- und Querformat teilen denselben Aufbau, damit beim Drehen nichts neu entsteht
        // (Scrollposition, ViewModels). Im Querformat sitzt die Leiste links statt unten.
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!quer) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                        HandyReiter.entries.forEach { reiter ->
                            NavigationBarItem(
                                selected = reiter == aktuell,
                                onClick = { navigator.reiterWaehlen(reiter) },
                                icon = { Icon(reiter.symbol(), contentDescription = null) },
                                label = { Text(stringResource(reiter.titel)) },
                                colors =
                                    NavigationBarItemDefaults.colors(
                                        indicatorColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                    ),
                            )
                        }
                    }
                }
            },
        ) { innen ->
            Row(Modifier.fillMaxSize().padding(innen).consumeWindowInsets(innen)) {
                if (quer) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        windowInsets = WindowInsets(0),
                    ) {
                        HandyReiter.entries.forEach { reiter ->
                            NavigationRailItem(
                                selected = reiter == aktuell,
                                onClick = { navigator.reiterWaehlen(reiter) },
                                icon = { Icon(reiter.symbol(), contentDescription = null) },
                                label = { Text(stringResource(reiter.titel)) },
                                colors =
                                    NavigationRailItemDefaults.colors(
                                        indicatorColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                    ),
                            )
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    NavDisplay(
                        backStack = stapel,
                        onBack = { navigator.zurueck() },
                        modifier = Modifier.fillMaxSize(),
                        entryDecorators =
                            listOf(
                                rememberSaveableStateHolderNavEntryDecorator(),
                                rememberViewModelStoreNavEntryDecorator(),
                            ),
                        entryProvider = { key ->
                            NavEntry(key) {
                                Seite(key, current, bibliotheken, sucheBereit, onBenutzerWechseln, onServerWechseln) {
                                    bibliothekenViewModel.laden()
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun Seite(
    key: NavKey,
    current: CurrentUser,
    bibliotheken: DataLoadingState<List<Library>>,
    sucheBereit: Boolean,
    onBenutzerWechseln: () -> Unit,
    onServerWechseln: () -> Unit,
    onBibliothekenNochmal: () -> Unit,
) {
    when (key) {
        HandyZiel.Start -> {
            HandyStartSeite(
                current = current,
                bibliotheken = bibliotheken,
                onBenutzerWechseln = onBenutzerWechseln,
                onServerWechseln = onServerWechseln,
            )
        }

        HandyZiel.Suche -> {
            HandySuchSeite(sucheBereit = sucheBereit)
        }

        HandyZiel.Bibliotheken -> {
            HandyBibliothekenSeite(bibliotheken = bibliotheken, onNochmal = onBibliothekenNochmal)
        }

        is HandyZiel.Raster -> {
            HandyRasterSeite(key)
        }

        is HandyZiel.Film -> {
            HandyFilmSeite(key)
        }

        is HandyZiel.Serie -> {
            HandySerienSeite(key)
        }

        else -> {
            Text(stringResource(R.string.handy_unknown_page, key.toString()))
        }
    }
}

private fun HandyReiter.symbol(): ImageVector =
    when (this) {
        HandyReiter.START -> Icons.Default.Home
        HandyReiter.SUCHE -> Icons.Default.Search
        HandyReiter.BIBLIOTHEK -> Icons.AutoMirrored.Filled.List
    }
