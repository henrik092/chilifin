package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (phase 2), not from Wholphin.
// Series page after draft B: poster and title side by side, button for the next episode,
// seasons as tabs, all episodes of the season as a list, tapping an episode opens a bottom sheet.
// Series, seasons and episodes come from Wholphin's SeriesViewModel (page type OVERVIEW).
// Feature parity with the TV: watched/favorite/"more" for the series, season watched, long press
// on seasons and episodes opens the item menu, episode sheet with tracks, media info and download;
// below the episodes trailers, cast, extras and similar series (HandyDetailViewModel).

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ChosenStreams
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.ui.detail.series.EpisodeList
import com.github.damontecres.wholphin.ui.detail.series.SeasonEpisodeIds
import com.github.damontecres.wholphin.ui.detail.series.SeriesPageType
import com.github.damontecres.wholphin.ui.detail.series.SeriesViewModel
import com.github.damontecres.wholphin.ui.seriesProductionYears
import com.github.damontecres.wholphin.util.BlockingList
import com.github.damontecres.wholphin.util.DataLoadingState
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.successValue
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.PersonKind
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject
import kotlin.time.Duration

/**
 * Next episode of a series for the button at the top, in this order: an episode that was started
 * and not finished, Jellyfin's "next up" (if anything was watched), otherwise the first episode.
 * Wholphin's SeriesViewModel can only play that (playNextUp), not show it. "First episode" means
 * the first one of the first regular season, not a special from season 0.
 */
@HiltViewModel
class HandyNaechsteFolgeViewModel
    @Inject
    constructor(
        private val api: ApiClient,
    ) : ViewModel() {
        private val _folge = MutableStateFlow<BaseItem?>(null)
        val folge: StateFlow<BaseItem?> = _folge

        private var laufend: Job? = null

        fun laden(serienId: UUID) {
            // Resume and the server's stop report can overlap. Only the latest lookup should
            // continue through the fallbacks or replace the button's episode.
            laufend?.cancel()
            laufend = viewModelScope.launch {
                try {
                    val folge = withContext(WholphinDispatchers.IO) { naechsteFolge(serienId)?.let { BaseItem(it) } }
                    ensureActive()
                    _folge.value = folge
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.e(ex, "ChiliFin: next episode for %s not loaded", serienId)
                }
            }
        }

        // The button uses episode numbers, runtime and progress, not images or descriptions.
        private suspend fun naechsteFolge(serienId: UUID): BaseItemDto? {
            // Started and not finished: resume that one (the most recently played).
            val angefangen =
                api.itemsApi
                    .getItems(
                        GetItemsRequest(
                            parentId = serienId,
                            recursive = true,
                            includeItemTypes = listOf(BaseItemKind.EPISODE),
                            filters = listOf(ItemFilter.IS_RESUMABLE),
                            sortBy = listOf(ItemSortBy.DATE_PLAYED),
                            sortOrder = listOf(SortOrder.DESCENDING),
                            enableImages = false,
                            enableTotalRecordCount = false,
                            enableUserData = true,
                            limit = 1,
                        ),
                    ).content.items
                    .firstOrNull()
            if (angefangen != null) return angefangen
            // Nothing watched yet: always the first episode. Otherwise Jellyfin's "next up"
            // sometimes returns an episode from a later season for episodes without a number.
            currentCoroutineContext().ensureActive()
            val schonGesehen =
                api.itemsApi
                    .getItems(
                        GetItemsRequest(
                            parentId = serienId,
                            recursive = true,
                            includeItemTypes = listOf(BaseItemKind.EPISODE),
                            isPlayed = true,
                            limit = 0,
                            enableTotalRecordCount = true,
                        ),
                    ).content.totalRecordCount > 0
            if (schonGesehen) {
                currentCoroutineContext().ensureActive()
                api.tvShowsApi
                    .getNextUp(seriesId = serienId, limit = 1, enableImages = false, enableTotalRecordCount = false)
                    .content.items
                    .firstOrNull()
                    ?.let { return it }
            }
            return ersteFolge(serienId)
        }

        /** First episode of the lowest season with a number above 0; without one, the first episode at all. */
        private suspend fun ersteFolge(serienId: UUID): BaseItemDto? {
            currentCoroutineContext().ensureActive()
            val ersteStaffel =
                api.tvShowsApi
                    .getSeasons(seriesId = serienId, enableImages = false, enableUserData = false)
                    .content.items
                    .filter { (it.indexNumber ?: 0) > 0 }
                    .minByOrNull { it.indexNumber ?: 0 }
            if (ersteStaffel != null) {
                currentCoroutineContext().ensureActive()
                api.tvShowsApi
                    .getEpisodes(
                        serienId,
                        seasonId = ersteStaffel.id,
                        limit = 1,
                        enableImages = false,
                        sortBy = ItemSortBy.INDEX_NUMBER,
                    ).content.items
                    .firstOrNull()
                    ?.let { return it }
            }
            currentCoroutineContext().ensureActive()
            return api.tvShowsApi
                .getEpisodes(serienId, limit = 1, enableImages = false)
                .content.items
                .firstOrNull()
        }
    }

/** Button label: "Play episode 3", with several seasons "Play S2 · E3". */
@Composable
private fun naechsteText(
    folge: BaseItem,
    mehrereStaffeln: Boolean,
): String {
    val nr = folge.indexNumber
    val staffel = folge.data.parentIndexNumber
    val fortsetzen = folge.playbackPosition > Duration.ZERO
    return when {
        nr == null -> {
            stringResource(if (fortsetzen) R.string.handy_next_resume else R.string.handy_next_play)
        }

        mehrereStaffeln && staffel != null -> {
            stringResource(
                if (fortsetzen) R.string.handy_next_resume_season_episode else R.string.handy_next_play_season_episode,
                staffel,
                nr,
            )
        }

        else -> {
            stringResource(if (fortsetzen) R.string.handy_next_resume_episode else R.string.handy_next_play_episode, nr)
        }
    }
}

/**
 * Number of list rows before the first episode when the season has episodes: "kopf", "knoepfe",
 * "beschreibung", "chips", "staffeln" and "staffel-download". Keep in sync with the LazyColumn below.
 */
private const val ZEILEN_VOR_FOLGEN = 6

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HandySerienSeite(
    ziel: HandyZiel.Serie,
    naechsteViewModel: HandyNaechsteFolgeViewModel = hiltViewModel(),
    downloadsViewModel: HandyDownloadsViewModel = hiltViewModel(),
    nutzerdaten: HandyNutzerdatenViewModel = hiltViewModel(),
    detailViewModel: HandyDetailViewModel =
        hiltViewModel<HandyDetailViewModel, HandyDetailViewModel.Factory>(
            key = "handy-serie-details-${ziel.id}",
            creationCallback = { it.create(ziel.id, HandyDetailUmfang.SERIE) },
        ),
) {
    // SeriesViewModel loads the series only in its init block and has no public way to repeat
    // that. If that fails, "Try again" creates a fresh ViewModel under a new key (as in HandyRaster).
    var neuerVersuch by rememberSaveable(ziel.id) { mutableIntStateOf(0) }
    val viewModel =
        hiltViewModel<SeriesViewModel, SeriesViewModel.Factory>(
            key = "handy-serie-${ziel.id}-$neuerVersuch",
            creationCallback = {
                val staffelFolge =
                    ziel.staffelId?.let { SeasonEpisodeIds(it, ziel.staffelNummer, ziel.folgeId, ziel.folgeNummer) }
                it.create(ziel.id, staffelFolge, SeriesPageType.OVERVIEW)
            },
        )
    val navigator = handyNavigator()
    val state by viewModel.state.collectAsState()
    val position by viewModel.position.collectAsState()
    val naechste by naechsteViewModel.folge.collectAsState()
    var blatt by remember { mutableStateOf<BaseItem?>(null) }
    val details by detailViewModel.zustand.collectAsState()
    val aktionen = handyAktionen()
    // Season watched state right after a toggle, until the reloaded season list agrees (then removed).
    val staffelGesehen = remember { mutableStateMapOf<UUID, Boolean>() }
    // Confirmation before marking the whole series or a season (as the TV's SeriesDetails).
    var serieFragen by remember { mutableStateOf(false) }
    // Season to confirm with its current watched state (from the episode list).
    var staffelFragen by remember { mutableStateOf<Pair<BaseItem, Boolean>?>(null) }

    // Episodes of the season on screen again (same season: the old list stays until the new one is
    // there), so progress bars and watched marks are current after playback (leftover of 2.3/2.4).
    fun folgenAuffrischen() {
        val episoden = viewModel.state.value.episodes as? EpisodeList.Success ?: return
        val nummer = viewModel.state.value.seasons.getOrNull(viewModel.position.value.seasonTabIndex)
        viewModel.loadEpisodes(episoden.seasonId, nummer?.indexNumber)
    }

    // Fetch the next episode again on every return (e.g. after playback) and on "Try again".
    var ersterStart by rememberSaveable(ziel.id) { mutableStateOf(true) }
    LifecycleResumeEffect(ziel.id, neuerVersuch) {
        naechsteViewModel.laden(ziel.id)
        if (ersterStart) ersterStart = false else folgenAuffrischen()
        onPauseOrDispose { }
    }
    // The stop report of the player can arrive after the return; the server's "user data
    // changed" message (episode and its season) refreshes the page once it is through (review K3).
    LaunchedEffect(ziel.id, neuerVersuch) {
        nutzerdaten.aenderungen
            .filter { ids ->
                val staffel = (viewModel.state.value.episodes as? EpisodeList.Success)?.seasonId
                val naechsteFolge = naechsteViewModel.folge.value
                ziel.id in ids || staffel in ids || naechsteFolge?.id in ids || naechsteFolge?.data?.seasonId in ids
            }.collect {
                naechsteViewModel.laden(ziel.id)
                folgenAuffrischen()
            }
    }

    // Changes from the item menu or the buttons (watched, favorite, deleted episode ...).
    BeiAenderung(ziel.id) {
        naechsteViewModel.laden(ziel.id)
        folgenAuffrischen()
        detailViewModel.laden(still = true)
    }
    // The series itself was deleted: nothing left to show. The open episode was deleted: close its sheet.
    LaunchedEffect(ziel.id) {
        detailViewModel.geloescht.collect { geloescht ->
            when (geloescht.item.id) {
                ziel.id -> navigator.zurueck()
                blatt?.id -> blatt = null
            }
        }
    }

    val seasons = state.seasons
    val serienLaden = state.series

    // Without a given season show the season of the next episode, not simply the first one
    // (that is often "Specials"). Only once; after that the user decides.
    var staffelGewaehlt by rememberSaveable { mutableStateOf(ziel.staffelId != null) }
    // Season the user (or the effect below) asked for last. A slower answer for a season tapped
    // earlier can overwrite the episode list; then this season is loaded again.
    var angefordert by rememberSaveable { mutableStateOf<UUID?>(null) }

    fun staffelLaden(
        index: Int,
        staffel: BaseItem,
    ) {
        angefordert = staffel.id
        viewModel.position.update { it.copy(seasonTabIndex = index, episodeRowIndex = 0) }
        viewModel.loadEpisodes(staffel.id, staffel.indexNumber)
    }

    LaunchedEffect(naechste, seasons.size, serienLaden is DataLoadingState.Success) {
        val folge = naechste ?: return@LaunchedEffect
        if (staffelGewaehlt || serienLaden !is DataLoadingState.Success || seasons.isEmpty()) return@LaunchedEffect
        val staffelId = folge.data.seasonId
        if (staffelId == null) {
            // Nothing to match against; keep the season the ViewModel picked.
            staffelGewaehlt = true
            return@LaunchedEffect
        }
        // The seasons come as a pager (20 per page). For series with more seasons the wanted one may
        // not be loaded yet, and loading a page does not re-run this effect. The waiting accessors
        // fetch the missing pages here instead.
        val treffer =
            try {
                val liste = seasons as? BlockingList<BaseItem?>
                if (liste != null) {
                    val index = liste.indexOfBlocking { it?.id == staffelId }
                    if (index >= 0) liste.getBlocking(index)?.let { index to it } else null
                } else {
                    seasons.indices.firstOrNull { seasons[it]?.id == staffelId }?.let { i -> seasons[i]?.let { i to it } }
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.w(ex, "ChiliFin: season of the next episode not found")
                null
            }
        // The user may have picked a season while the pages were loading.
        if (staffelGewaehlt) return@LaunchedEffect
        treffer?.let { (index, staffel) ->
            if (index != viewModel.position.value.seasonTabIndex) staffelLaden(index, staffel)
        }
        // Not found: keep the season the ViewModel picked.
        staffelGewaehlt = true
    }

    val episodenJetzt = state.episodes
    LaunchedEffect(episodenJetzt, angefordert) {
        val soll = angefordert ?: return@LaunchedEffect
        if (episodenJetzt is EpisodeList.Success && episodenJetzt.seasonId != soll) {
            viewModel.loadEpisodes(soll, seasons.firstOrNull { it?.id == soll }?.indexNumber)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            HandyKopf(serienLaden.let { (it as? DataLoadingState.Success)?.data?.name } ?: "", onZurueck = { navigator.zurueck() }) {
                FernZielKnopf(Modifier.padding(end = 8.dp))
            }
        },
    ) { innen ->
        when (serienLaden) {
            DataLoadingState.Pending, DataLoadingState.Loading -> {
                HandyLaden(Modifier.padding(innen))
            }

            is DataLoadingState.Error -> {
                HandyFehler(
                    stringResource(R.string.handy_error_show),
                    onNochmal = { neuerVersuch++ },
                    modifier = Modifier.padding(innen),
                    detail = serienLaden.localizedMessage,
                )
            }

            is DataLoadingState.Success -> {
                val serie = serienLaden.data
                val liste = rememberHandyListState()
                val episoden = state.episodes
                // Show a list only if it belongs to the season tapped last; otherwise it is still loading.
                // Before any tap the ViewModel's own choice counts.
                val passend = episoden !is EpisodeList.Success || angefordert == null || episoden.seasonId == angefordert
                val quer = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }

                // Opened from an episode: scroll to it once.
                var hingescrollt by rememberSaveable { mutableStateOf(ziel.folgeId == null) }
                LaunchedEffect(episoden) {
                    if (!hingescrollt && episoden is EpisodeList.Success && episoden.seasonId == ziel.staffelId) {
                        if (episoden.initialEpisodeIndex > 0) {
                            liste.scrollToItem(ZEILEN_VOR_FOLGEN + episoden.initialEpisodeIndex)
                        }
                        hingescrollt = true
                    }
                }

                LazyColumn(
                    state = liste,
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize().padding(innen),
                ) {
                    // The series with fresh user data (watched, favorite) once the details are there.
                    val aktuell = details.item ?: serie
                    item(key = "kopf", contentType = "kopf") {
                        SerienKopf(serie, seasons.size, naechste, onAbspielen = { navigator.abspielen(it) })
                    }
                    item(key = "knoepfe", contentType = "knoepfe") {
                        DetailKnoepfe(
                            aktuell,
                            onGesehen = { serieFragen = true },
                            onFavorit = { detailViewModel.favorit(aktuell.id, !aktuell.favorite) { aktionen.geaendert() } },
                            onMehr = { aktionen.oeffnen(aktuell) },
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )
                    }
                    item(key = "beschreibung", contentType = "beschreibung") {
                        // In landscape the description sits in the header next to the poster.
                        if (!quer) serie.data.overview?.let { KurzeBeschreibung(it, Modifier.padding(horizontal = 16.dp)) }
                    }
                    item(key = "chips", contentType = "chips") {
                        GenreStudioChips(serie.data.genreItems.orEmpty(), serie.data.studios.orEmpty(), CollectionType.TVSHOWS)
                    }
                    item(key = "staffeln", contentType = "staffeln") {
                        StaffelReiter(
                            seasons = seasons,
                            gewaehlt = position.seasonTabIndex,
                            onWaehlen = { index, staffel ->
                                staffelGewaehlt = true
                                staffelLaden(index, staffel)
                            },
                            onLang = { aktionen.oeffnen(it) },
                        )
                    }
                    when {
                        episoden == EpisodeList.Loading || !passend -> {
                            item(key = "laden", contentType = "laden") { HandyLadenKlein() }
                        }

                        episoden is EpisodeList.Error -> {
                            item(key = "fehler", contentType = "fehler") {
                                Column(
                                    Modifier.fillMaxWidth().padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        stringResource(R.string.handy_episodes_not_loaded),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                    HandyFehlerDetail(episoden.message ?: episoden.exception?.localizedMessage)
                                    Button(onClick = {
                                        val index = position.seasonTabIndex
                                        val staffel = seasons.getOrNull(index)
                                        // No season to load (e.g. the season list itself failed): start over.
                                        if (staffel != null) staffelLaden(index, staffel) else neuerVersuch++
                                    }) { Text(stringResource(R.string.handy_try_again)) }
                                }
                            }
                        }

                        episoden is EpisodeList.Success -> {
                            val folgen = episoden.episodes
                            if (folgen.isEmpty()) {
                                item(key = "leer", contentType = "leer") {
                                    Text(
                                        stringResource(R.string.handy_no_episodes),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(16.dp),
                                    )
                                }
                            }
                            if (folgen.isNotEmpty()) {
                                item(key = "staffel-download-${episoden.seasonId}", contentType = "staffel-download") {
                                    val staffel = seasons.getOrNull(position.seasonTabIndex)?.takeIf { it.id == episoden.seasonId }
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (staffel != null) {
                                            // The season list of the OVERVIEW page has no user data (Wholphin loads it
                                            // without), so the season counts as watched when all its episodes are.
                                            val ausFolgen = staffelGesehenAusFolgen(folgen)
                                            val gesehen = staffelGesehen[staffel.id] ?: ausFolgen
                                            // The episode list was loaded again and agrees: the override is no longer needed.
                                            LaunchedEffect(staffel.id, ausFolgen, staffelGesehen[staffel.id]) {
                                                if (staffelGesehen[staffel.id] == ausFolgen) staffelGesehen.remove(staffel.id)
                                            }
                                            TextButton(onClick = { staffelFragen = staffel to gesehen }) {
                                                Text(
                                                    stringResource(
                                                        if (gesehen) R.string.handy_details_season_unwatched else R.string.handy_details_season_watched,
                                                    ),
                                                )
                                            }
                                        }
                                        StaffelDownloadKnopf(serienId = ziel.id, staffelId = episoden.seasonId)
                                    }
                                }
                            }
                            // Accessing folgen[index] loads missing pages.
                            items(
                                count = folgen.size,
                                key = { "folge-${episoden.seasonId}-$it" },
                                contentType = { "folge" },
                            ) { index ->
                                val folge = folgen[index]
                                FolgenZeile(
                                    folge,
                                    downloadsViewModel = downloadsViewModel,
                                    onClick = { blatt = it },
                                )
                            }
                        }
                    }
                    // More about the series below the episodes, so the episodes stay near the top.
                    item(key = "fakten", contentType = "fakten") {
                        DetailFakten(aktuell, details.personen, Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                    }
                    item(key = "trailer", contentType = "trailer") { TrailerZeile(details.trailer) }
                    item(key = "personen", contentType = "personen") { PersonenZeile(details.personen) }
                    item(key = "extras", contentType = "extras") { ExtrasZeile(details.extras) }
                    item(key = "aehnliche", contentType = "aehnliche") { ItemZeile(stringResource(R.string.more_like_this), details.aehnliche) }
                }
            }
        }
    }

    // The series with fresh user data, as the "watched" button shows it.
    (details.item ?: state.series.successValue)?.takeIf { serieFragen }?.let { serie ->
        WirklichDialog(
            titel = serie.name ?: "",
            text = stringResource(if (serie.played) R.string.mark_entire_series_as_unplayed else R.string.mark_entire_series_as_played),
            onJa = {
                serieFragen = false
                detailViewModel.gesehen(serie.id, !serie.played) { aktionen.geaendert() }
            },
            onNein = { serieFragen = false },
        )
    }
    staffelFragen?.let { (staffel, gesehen) ->
        WirklichDialog(
            titel = staffel.name ?: "",
            text = stringResource(if (gesehen) R.string.handy_details_season_confirm_unwatched else R.string.handy_details_season_confirm_watched),
            onJa = {
                staffelFragen = null
                detailViewModel.gesehen(staffel.id, !gesehen) {
                    staffelGesehen[staffel.id] = !gesehen
                    aktionen.geaendert()
                }
            },
            onNein = { staffelFragen = null },
        )
    }

    blatt?.let { folge ->
        val blattEintrag by remember(folge.id, downloadsViewModel) {
            downloadsViewModel.alle.map { it[folge.id] }.distinctUntilChanged()
        }.collectAsState(initial = downloadsViewModel.alle.value[folge.id])
        ModalBottomSheet(
            onDismissRequest = { blatt = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            FolgenBlatt(
                folge,
                onAbspielen = { episode, choice ->
                    blatt = null
                    navigator.abspielen(episode, choice)
                },
                downloadsViewModel = downloadsViewModel,
                eintrag = blattEintrag,
            )
        }
    }
}

@Composable
private fun SerienKopf(
    serie: BaseItem,
    staffelAnzahl: Int,
    naechste: BaseItem?,
    onAbspielen: (BaseItem) -> Unit,
) {
    val quer = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        AsyncImage(
            model = posterBild(serie, 400),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier =
                Modifier
                    .width(if (quer) 100.dp else 110.dp)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer),
        )
        Column(
            Modifier.weight(1f).align(Alignment.CenterVertically),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(serie.name ?: "", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            val details =
                buildList {
                    serie.data.seriesProductionYears?.let { add(it) }
                    serie.data.genres
                        ?.firstOrNull()
                        ?.let { add(it) }
                    if (staffelAnzahl > 0) add(pluralStringResource(R.plurals.handy_seasons_count, staffelAnzahl, staffelAnzahl))
                }.joinToString(" · ")
            if (details.isNotBlank()) {
                Text(details, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (naechste != null) {
                Spacer(Modifier.height(2.dp))
                AbspielenKnopf(naechste, text = naechsteText(naechste, staffelAnzahl > 1), onAbspielen = onAbspielen)
            }
            if (quer) serie.data.overview?.let { KurzeBeschreibung(it, zeilen = 2) }
        }
    }
}

/** A few lines; tapping expands the full text. */
@Composable
private fun KurzeBeschreibung(
    text: String,
    modifier: Modifier = Modifier,
    zeilen: Int = 3,
) {
    var offen by rememberSaveable { mutableStateOf(false) }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = if (offen) Int.MAX_VALUE else zeilen,
        overflow = TextOverflow.Ellipsis,
        modifier =
            modifier
                .fillMaxWidth()
                .clickable { offen = !offen }
                .padding(vertical = 6.dp),
    )
}

@Composable
private fun StaffelReiter(
    seasons: List<BaseItem?>,
    gewaehlt: Int,
    onWaehlen: (Int, BaseItem) -> Unit,
    onLang: (BaseItem) -> Unit,
) {
    if (seasons.isEmpty()) return
    val zeile = rememberLazyListState()
    LaunchedEffect(gewaehlt) {
        if (gewaehlt in seasons.indices) zeile.animateScrollToItem(gewaehlt)
    }
    LazyRow(
        state = zeile,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(count = seasons.size) { index ->
            val staffel = seasons[index]
            // Looks like the former FilterChip; drawn by hand because a chip has no long click.
            // Long press on a season opens the item menu (shuffle, watched, download ...).
            val aktiv = index == gewaehlt
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (aktiv) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceContainerHigh)
                    .combinedClickable(
                        onClick = { staffel?.let { onWaehlen(index, it) } },
                        onLongClick = { staffel?.let(onLang) },
                    ).padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Text(
                    staffel?.name ?: "…",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (aktiv) FontWeight.Bold else FontWeight.Normal,
                    color = if (aktiv) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/** "1. Episode title" */
private fun folgenTitel(folge: BaseItem): String = listOfNotNull(folge.indexNumber?.let { "$it." }, folge.name).joinToString(" ")

@Composable
private fun FolgenZeile(
    folge: BaseItem?,
    downloadsViewModel: HandyDownloadsViewModel,
    onClick: (BaseItem) -> Unit,
) {
    val eintrag by remember(folge?.id, downloadsViewModel) {
        downloadsViewModel.alle.map { m -> folge?.let { m[it.id] } }.distinctUntilChanged()
    }.collectAsState(initial = folge?.let { downloadsViewModel.alle.value[it.id] })
    val bildAnfrage = handyBildAnfrage(folge?.let { breitesBild(it, 400) }, 400, 225)
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .mitMenue(folge, onClick)
                    .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        ) {
            Box(
                Modifier
                    .width(128.dp)
                    .aspectRatio(16f / 9f)
                    .clip(HandyKleineForm)
                    .background(MaterialTheme.colorScheme.surfaceContainer),
            ) {
                if (folge != null) {
                    AsyncImage(
                        model = bildAnfrage,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    fortschritt(folge)?.takeIf { !folge.played }?.let {
                        HandyFortschritt(
                            it,
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(5.dp),
                            spur = Color.Black.copy(alpha = 0.5f),
                        )
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    folge?.let { folgenTitel(it) } ?: "",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                folge?.let { f ->
                    val rest = restzeit(f)
                    val text =
                        if (rest != null && !f.played) {
                            dauerText(rest)?.let { stringResource(R.string.handy_time_left, it) }
                        } else {
                            dauerText(laufzeit(f))
                        }
                    text?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (folge?.played == true) {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = stringResource(R.string.handy_watched),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            }
            // Download button on every episode (step 2.7)
            if (folge != null) {
                HandyDownloadKnopf(folge, eintrag, downloadsViewModel)
            } else {
                Spacer(Modifier.width(48.dp))
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outline)
    }
}

/**
 * Bottom sheet with the episode's details: image, title, play / from the start, download, watched,
 * favorite and the item menu, choice of audio and subtitles, description, guest stars, chapters
 * and the media information (as Wholphin's EpisodeDetails).
 */
@Composable
private fun FolgenBlatt(
    folge: BaseItem,
    onAbspielen: (BaseItem, ChosenStreams?) -> Unit,
    downloadsViewModel: HandyDownloadsViewModel,
    eintrag: HandyDownload?,
    viewModel: HandyDetailViewModel =
        hiltViewModel<HandyDetailViewModel, HandyDetailViewModel.Factory>(
            key = "handy-folge-${folge.id}",
            creationCallback = { it.create(folge.id, HandyDetailUmfang.FOLGE) },
        ),
) {
    val zustand by viewModel.zustand.collectAsState()
    val aktionen = handyAktionen()
    BeiAenderung(folge.id) { viewModel.laden(still = true) }
    // The ViewModel outlives the sheet: opened again, it fetches the episode quietly (watched, position).
    LaunchedEffect(folge.id) { if (viewModel.zustand.value.item != null) viewModel.laden(still = true) }
    // The full episode once loaded (media sources, people, chapters); until then the one from the list.
    val aktuell = zustand.item ?: folge
    val quer = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    var infoOffen by rememberSaveable(folge.id) { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val kopf: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(folgenTitel(aktuell), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                val details =
                    listOfNotNull(
                        aktuell.data.parentIndexNumber?.let { s ->
                            aktuell.indexNumber?.let { stringResource(R.string.handy_season_episode, s, it) }
                        },
                        dauerText(laufzeit(aktuell)),
                        bewertungText(aktuell.data.communityRating, null, aktuell.data.officialRating),
                        if (aktuell.played) stringResource(R.string.handy_watched_lower) else null,
                    ).joinToString(" · ")
                if (details.isNotBlank()) {
                    Text(details, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                AbspielenKnopf(aktuell, text = null, onAbspielen = { onAbspielen(it, zustand.gewaehlt) })
            }
        }
        val bild: @Composable (Modifier) -> Unit = { modifier ->
            AsyncImage(
                model = breitesBild(folge, 800),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier =
                    modifier
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer),
            )
        }
        Box(Modifier.padding(horizontal = 20.dp)) {
            if (quer) {
                // In landscape image and header side by side, otherwise there is hardly any room for the text.
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    bild(Modifier.width(240.dp))
                    Box(Modifier.weight(1f)) { kopf() }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    bild(Modifier.fillMaxWidth())
                    kopf()
                }
            }
        }
        DetailKnoepfe(
            aktuell,
            onGesehen = { viewModel.gesehen(aktuell.id, !aktuell.played) { aktionen.geaendert() } },
            onFavorit = { viewModel.favorit(aktuell.id, !aktuell.favorite) { aktionen.geaendert() } },
            onMehr = { aktionen.oeffnen(aktuell) },
            modifier = Modifier.padding(horizontal = 16.dp),
        ) {
            VonAnfangKnopf(aktuell)
            HandyDownloadKnopf(
                aktuell,
                eintrag,
                downloadsViewModel,
                rund = true,
                mediaSourceId = gewaehlteDownloadVersionId(aktuell.data.mediaSources.orEmpty(), zustand.gewaehlt?.source),
            )
        }
        SpurWahlKnoepfe(
            aktuell,
            zustand.gewaehlt,
            onVersion = viewModel::versionWaehlen,
            onSpur = viewModel::spurWaehlen,
            onZuruecksetzen = viewModel::wahlLoeschen,
            modifier = Modifier.padding(horizontal = 20.dp),
            download = eintrag,
        )
        Text(
            aktuell.data.overview?.takeIf { it.isNotBlank() } ?: stringResource(R.string.handy_no_description),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        // Only the episode's own people (guest stars, director, writer); the series cast is on the page.
        val eigene = remember(zustand.personen) { zustand.personen.filter { it.type != PersonKind.ACTOR } }
        DetailFakten(aktuell, eigene, Modifier.padding(horizontal = 20.dp))
        PersonenZeile(eigene.filter { it.type == PersonKind.GUEST_STAR })
        KapitelZeile(aktuell, zustand.kapitel)
        val quellen = aktuell.data.mediaSources.orEmpty()
        if (quellen.isNotEmpty()) {
            TextButton(onClick = { infoOffen = !infoOffen }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text(stringResource(R.string.media_information))
            }
            if (infoOffen) {
                val ja = stringResource(R.string.yes)
                val nein = stringResource(R.string.no)
                // A few dozen lines at most: a plain column inside the scrolling sheet is enough.
                quellen.forEach { quelle ->
                    if (quellen.size > 1) {
                        Text(
                            quelle.name ?: "",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        )
                    }
                    MedienInfoSpalte(medienInfo(quelle, ja, nein))
                }
            }
        }
    }
}

/** Yes/no question before a change that affects many items (whole series or season watched). */
@Composable
internal fun WirklichDialog(
    titel: String,
    text: String,
    onJa: () -> Unit,
    onNein: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onNein,
        title = { Text(titel) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onJa) { Text(stringResource(R.string.confirm)) } },
        dismissButton = { TextButton(onClick = onNein) { Text(stringResource(R.string.cancel)) } },
    )
}

/** A season counts as watched when its episode list is fully loaded and every episode is played. */
internal fun staffelGesehenAusFolgen(folgen: List<BaseItem?>): Boolean = folgen.isNotEmpty() && folgen.all { it?.played == true }
