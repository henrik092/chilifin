package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (phase 2), not from Wholphin.
// Frame of the signed-in app: bar at the bottom (on the left in landscape) and own back stack.

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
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
import com.github.damontecres.wholphin.ui.chili.ChiliFeedback
import com.github.damontecres.wholphin.ui.chili.uiString
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.main.settings.Library
import com.github.damontecres.wholphin.util.DataLoadingState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.jellyfin.sdk.model.api.CollectionType
import timber.log.Timber
import javax.inject.Inject

/** Library types the phone UI can show (music, live TV, photos and books not yet). */
private val gezeigteArten =
    setOf(
        CollectionType.MOVIES,
        CollectionType.TVSHOWS,
        CollectionType.BOXSETS,
        CollectionType.HOMEVIDEOS,
        CollectionType.MUSICVIDEOS,
        CollectionType.FOLDERS,
        CollectionType.PLAYLISTS,
        CollectionType.UNKNOWN,
    )

/**
 * Libraries of the signed-in user, via Wholphin's NavDrawerService. Created once for the whole
 * app and shared by the home page (filter chips) and the library page.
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

        init {
            laden()
        }

        fun laden() {
            _bibliotheken.value = DataLoadingState.Loading
            viewModelScope.launchIO {
                try {
                    val user = serverRepository.currentUserDto ?: error(context.uiString(R.string.handy_no_user))
                    val liste =
                        navDrawerService
                            .getAllUserLibraries(user.id, user.tvAccess)
                            .filter { !it.isRecordingFolder && it.collectionType in gezeigteArten }
                    _bibliotheken.value = DataLoadingState.Success(liste)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.e(ex, "ChiliFin: loading libraries failed")
                    _bibliotheken.value = DataLoadingState.Error(exception = ex)
                }
            }
        }
    }

/** Signed-in app on the phone: pages with a bar at the bottom. */
@Composable
fun HandyApp(
    current: CurrentUser,
    onBenutzerWechseln: () -> Unit,
    onServerWechseln: () -> Unit,
    bibliothekenViewModel: HandyBibliothekenViewModel = hiltViewModel(),
    fernViewModel: HandyFernsteuerungViewModel = hiltViewModel(),
    downloadsViewModel: HandyDownloadsViewModel = hiltViewModel(),
) {
    val stapel = rememberNavBackStack(HandyZiel.Start)
    val context = LocalContext.current
    val videoReturn = remember(stapel, current.server.id, current.user.id) {
        val store = PhoneVideoReturn(context, "${current.server.id}/${current.user.id}")
        // Saved navigation may predate ON_STOP. Only the private, account-checked snapshot wins.
        stapel.removeAll { it is HandyZiel.SpielerZiel }
        store.read()?.let { paused ->
            val file = paused.download
            if (file == null || (downloadsViewModel.lokalAbspielbar(file.id, current.server.id, current.user.id) &&
                    downloadsViewModel.alle.value[file.id]?.returnIdentity() == file.fileIdentity)
            ) {
                stapel.add(paused)
            } else {
                store.clear()
            }
        }
        store
    }
    val aktuellerBenutzer by rememberUpdatedState(current)
    val playScope = rememberCoroutineScope()
    val navigator =
        remember(stapel, context, fernViewModel, videoReturn) {
            HandyNavigator(stapel, context, fernViewModel::abspielen, playScope, downloadsViewModel.savedStart::read) { id ->
                // Only own downloads whose file is there play from the phone (step 2.7)
                downloadsViewModel.playableDownload(id, aktuellerBenutzer.server.id, aktuellerBenutzer.user.id)
            }.also { it.videoReturn = videoReturn }
        }
    DisposableEffect(navigator) {
        ChiliFeedback.aktuelleSeite = navigator::aktuelleSeite
        onDispose {
            navigator.cancelPendingPlay()
            ChiliFeedback.aktuelleSeite = { null }
        }
    }
    // Remote control (step 2.6): sheet to choose the device, and starts sent from other devices.
    var fernAuswahlOffen by rememberSaveable { mutableStateOf(false) }
    val fern = remember(fernViewModel) { HandyFern(fernViewModel) { fernAuswahlOffen = true } }
    LaunchedEffect(navigator) {
        fernViewModel.eingehendeStarts.collect { navigator.vonFernAbspielen(it.itemId, it.positionMs, it.zufall) }
    }
    val bibliotheken by bibliothekenViewModel.bibliotheken.collectAsState()
    val quer = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }

    // Long-press / "more" menu for an item (HandyAktionen.kt), shared by all pages.
    val aktionen = remember { HandyAktionen() }
    CompositionLocalProvider(
        LocalHandyNavigator provides navigator,
        LocalHandyFern provides fern,
        LocalHandyAktionen provides aktionen,
    ) {
        val aktuell = navigator.aktuellerReiter
        // The player fills the whole screen: no bar, no insets (it handles them itself).
        val spielerOben = stapel.lastOrNull() is HandyZiel.SpielerZiel
        // Discover tab only while a Seerr server is set up for the user.
        val seerrAktiv = rememberSeerrAktiv()
        val reiterListe = HandyReiter.entries.filter { it != HandyReiter.ENTDECKEN || seerrAktiv }
        // Portrait and landscape share the same structure so nothing is recreated on rotation
        // (scroll position, ViewModels). In landscape the bar sits on the left instead of the bottom.
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = if (spielerOben) WindowInsets(0) else ScaffoldDefaults.contentWindowInsets,
            bottomBar = {
                if (!quer && !spielerOben) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                        reiterListe.forEach { reiter ->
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
                if (quer && !spielerOben) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        windowInsets = WindowInsets(0),
                    ) {
                        reiterListe.forEach { reiter ->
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
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    NavDisplay(
                        backStack = stapel,
                        onBack = { navigator.zurueck() },
                        popTransitionSpec = { handyZurueckUebergang() },
                        predictivePopTransitionSpec = { handyZurueckUebergang() },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        entryDecorators =
                            listOf(
                                rememberSaveableStateHolderNavEntryDecorator(),
                                rememberViewModelStoreNavEntryDecorator(),
                            ),
                        entryProvider = { key ->
                            NavEntry(key) {
                                // An outgoing entry can still compose during the transition. A pending
                                // start must never create a player once its page has been replaced.
                                if (key is HandyZiel.SpielerZiel && stapel.lastOrNull() != key) return@NavEntry
                                Seite(key, current, bibliotheken, onBenutzerWechseln, onServerWechseln) {
                                    bibliothekenViewModel.laden()
                                }
                            }
                        },
                    )
                    // Remote panel above the bottom bar while a device is chosen (not over the player).
                    if (!spielerOben) FernBedienung(fernViewModel)
                }
            }
        }
        if (fernAuswahlOffen) {
            FernZielAuswahl(fernViewModel) { fernAuswahlOffen = false }
        }
        aktionen.offen?.let { anfrage ->
            HandyAktionenBlatt(anfrage = anfrage, onSchliessen = { aktionen.schliessen() })
        }
    }
}

@Composable
private fun Seite(
    key: NavKey,
    current: CurrentUser,
    bibliotheken: DataLoadingState<List<Library>>,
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
            HandySuchSeite(
                bibliotheken = bibliotheken,
                onBibliothekenNochmal = onBibliothekenNochmal,
            )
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

        is PausedVideo -> {
            val navigator = handyNavigator()
            PausedPlayer(key, { navigator.spielerSchliessen(key) }, { navigator.resumeVideo(key) })
        }

        is HandyZiel.Abspielen -> {
            HandySpieler(key)
        }

        HandyZiel.Einstellungen -> {
            HandyEinstellungenSeite()
        }

        HandyZiel.Downloads -> {
            val navigator = handyNavigator()
            HandyDownloadsSeite(onAbspielen = { navigator.offlineAbspielen(it) }, current = current)
        }

        is HandyZiel.OfflineAbspielen -> {
            val navigator = handyNavigator()
            HandyOfflineSpieler(
                key,
                onPauseVideo = { target, title -> navigator.parkVideo(key, target, title) },
                onSchliessen = { navigator.spielerSchliessen(key) },
            )
        }

        is HandyZiel.AbspielenListe -> {
            HandySpielerListe(key)
        }

        is HandyZiel.EigeneSeite -> {
            key.Inhalt()
        }

        else -> {
            Text(stringResource(R.string.handy_unknown_page, key.toString()))
        }
    }
}

@Composable
private fun HandyReiter.symbol(): ImageVector =
    when (this) {
        HandyReiter.START -> Icons.Default.Home
        HandyReiter.SUCHE -> Icons.Default.Search
        HandyReiter.BIBLIOTHEK -> Icons.AutoMirrored.Filled.List
        HandyReiter.ENTDECKEN -> ImageVector.vectorResource(R.drawable.handy_entdecken)
        HandyReiter.DOWNLOADS -> ImageVector.vectorResource(R.drawable.handy_download)
    }
