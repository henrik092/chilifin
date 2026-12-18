@file:UseSerializers(UUIDSerializer::class)

package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// "View all" of a home row (the TV's Destination.MoreHomeRow / HomeRowGrid): the whole row as a
// grid, loaded through Wholphin's HomeDataService as HomeRowGridViewModel does; genre and studio
// rows as name cards.

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.HomeRowConfig
import com.github.damontecres.wholphin.services.HomeDataService
import com.github.damontecres.wholphin.services.NavDrawerService
import com.github.damontecres.wholphin.services.UserPreferencesService
import com.github.damontecres.wholphin.ui.AspectRatio
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.main.settings.Library
import com.github.damontecres.wholphin.ui.util.StringStringProvider
import com.github.damontecres.wholphin.util.ApiRequestPager
import com.github.damontecres.wholphin.util.HomeRowLoadingState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import org.jellyfin.sdk.model.serializer.UUIDSerializer
import timber.log.Timber
import javax.inject.Inject

@Serializable
data class HandyZeileMehrZiel(
    val titel: String,
    val config: HomeRowConfig,
    val nr: Long,
) : HandyZiel.EigeneSeite {
    override fun ohneNr(): HandyZiel = copy(nr = 0)

    @Composable
    override fun Inhalt() {
        val navigator = handyNavigator()
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = { HandyKopf(titel, onZurueck = { navigator.zurueck() }) },
        ) { innen ->
            val m = Modifier.padding(innen)
            when (val c = config) {
                is HomeRowConfig.Genres -> HandyGenreRaster(HandyFilterArt.GENRE, c.parentId, null, m)
                is HomeRowConfig.Studios -> HandyGenreRaster(HandyFilterArt.STUDIO, c.parentId, null, m)
                else -> ZeilenRaster(titel, c, m)
            }
        }
    }
}

/** Continue watching / next up: wide tiles and "remove from continue watching" in the menu. */
fun istWeiterschauenZeile(config: HomeRowConfig) =
    config is HomeRowConfig.ContinueWatching ||
        config is HomeRowConfig.NextUp ||
        config is HomeRowConfig.ContinueWatchingCombined

/** Only fetch user views for rows where HomeDataService uses them for fields, titles or navigation. */
internal suspend fun librariesForRow(
    config: HomeRowConfig,
    load: suspend () -> List<Library>,
): List<Library> =
    when (config) {
        is HomeRowConfig.RecentlyAdded,
        is HomeRowConfig.RecentlyReleased,
        is HomeRowConfig.ByParent,
        is HomeRowConfig.Genres,
        is HomeRowConfig.Studios,
        -> load()

        is HomeRowConfig.ContinueWatching,
        is HomeRowConfig.NextUp,
        is HomeRowConfig.ContinueWatchingCombined,
        is HomeRowConfig.GetItems,
        is HomeRowConfig.Favorite,
        is HomeRowConfig.Recordings,
        is HomeRowConfig.TvPrograms,
        is HomeRowConfig.TvChannels,
        is HomeRowConfig.Suggestions,
        is HomeRowConfig.CustomEndpoint,
        -> emptyList()
    }

/**
 * Loads a home row for "View all" the way Wholphin's HomeRowGridViewModel does (HomeDataService,
 * paged), but can load it again in place: after a change in the item menu the grid keeps its
 * position instead of starting over with a new ViewModel.
 */
@HiltViewModel
class HandyZeileViewModel
    @Inject
    constructor(
        private val serverRepository: ServerRepository,
        private val userPreferencesService: UserPreferencesService,
        private val navDrawerService: NavDrawerService,
        private val homeDataService: HomeDataService,
    ) : ViewModel() {
        private val _zustand = MutableStateFlow<HomeRowLoadingState>(HomeRowLoadingState.Pending(StringStringProvider("")))
        val zustand: StateFlow<HomeRowLoadingState> = _zustand
        private var laufend: Job? = null

        /** Loads [config]; with [still] the old items stay on screen and a failure keeps them. */
        fun laden(
            titel: String,
            config: HomeRowConfig,
            still: Boolean = false,
        ) {
            laufend?.cancel()
            val alt = _zustand.value as? HomeRowLoadingState.Success
            if (!still || alt == null) _zustand.value = HomeRowLoadingState.Loading(StringStringProvider(titel))
            laufend =
                viewModelScope.launchIO {
                    try {
                        // Same pager in place: the loaded pages are fetched again, positions stay.
                        val pager = alt?.items as? ApiRequestPager<*>
                        if (still && pager != null) {
                            pager.refresh()
                            return@launchIO
                        }
                        val nutzer = serverRepository.currentUserDto ?: error("no user")
                        val prefs = userPreferencesService.getCurrent().appPreferences.homePagePreferences
                        val bibliotheken =
                            librariesForRow(config) { navDrawerService.getAllUserLibraries(nutzer.id, nutzer.tvAccess) }
                        val ergebnis =
                            homeDataService.fetchDataForRow(
                                row = config,
                                scope = viewModelScope,
                                prefs = prefs,
                                userDto = nutzer,
                                libraries = bibliotheken,
                                isRefresh = true,
                                limit = 1_000,
                                usePaging = true,
                            )
                        if (still && alt != null && ergebnis is HomeRowLoadingState.Error) return@launchIO
                        _zustand.value = ergebnis
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.e(ex, "chillfin: row %s not loaded", config)
                        if (!still || alt == null) {
                            _zustand.value = HomeRowLoadingState.Error(StringStringProvider(titel), null, ex)
                        }
                    }
                }
        }
    }

@Composable
private fun ZeilenRaster(
    titel: String,
    config: HomeRowConfig,
    modifier: Modifier,
) {
    val navigator = handyNavigator()
    val aktionen = handyAktionen()
    val vm = hiltViewModel<HandyZeileViewModel>(key = "handy-zeile-${config.hashCode()}")
    LaunchedEffect(config) { if (vm.zustand.value is HomeRowLoadingState.Pending) vm.laden(titel, config) }
    // After a change in the item menu (watched, removed ...) load the row again in place.
    BeiAenderung { vm.laden(titel, config, still = true) }
    val zeileZustand by vm.zustand.collectAsState()
    val weiter = istWeiterschauenZeile(config)
    val herkunft = HandyWeiterZeile.von(config)
    val breit = weiter || config.viewOptions.aspectRatio == AspectRatio.WIDE
    when (val zeile = zeileZustand) {
        is HomeRowLoadingState.Pending, is HomeRowLoadingState.Loading -> {
            HandyLaden(modifier)
        }

        is HomeRowLoadingState.Error -> {
            HandyFehler(stringResource(R.string.handy_error_row), { vm.laden(titel, config) }, modifier, detail = zeile.localizedMessage)
        }

        is HomeRowLoadingState.Success -> {
            val liste = zeile.items
            if (liste.isEmpty()) {
                Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.handy_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                val wideGrid = breit || remember(liste) { isVideoOnlyGrid(liste) }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(if (wideGrid) 160.dp else 104.dp),
                    state = rememberHandyGridState(),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = modifier.fillMaxSize(),
                ) {
                    // Accessing liste[index] loads the missing page of a paged row.
                    items(count = liste.size, contentType = { "kachel" }) { index ->
                        val item = liste[index]
                        HandyKachel(
                            item = item,
                            breit = if (item == null) wideGrid else breit,
                            onClick = { navigator.startOeffnen(it) },
                            untertitel = item?.let { jahrOderAnzahl(it) },
                            onLongClick = { aktionen.oeffnen(it, herkunft) },
                        )
                    }
                }
            }
        }
    }
}
