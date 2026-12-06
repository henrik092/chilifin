package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (phase 2), not from Wholphin.
// Series page after draft B: poster and title side by side, button for the next episode,
// seasons as tabs, all episodes of the season as a list, tapping an episode opens a bottom sheet.
// Series, seasons and episodes come from Wholphin's SeriesViewModel (page type OVERVIEW).

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.ui.detail.series.EpisodeList
import com.github.damontecres.wholphin.ui.detail.series.SeasonEpisodeIds
import com.github.damontecres.wholphin.ui.detail.series.SeriesPageType
import com.github.damontecres.wholphin.ui.detail.series.SeriesViewModel
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.seriesProductionYears
import com.github.damontecres.wholphin.util.BlockingList
import com.github.damontecres.wholphin.util.DataLoadingState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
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

        fun laden(serienId: UUID) {
            viewModelScope.launchIO {
                try {
                    val felder = listOf(ItemFields.OVERVIEW, ItemFields.PRIMARY_IMAGE_ASPECT_RATIO)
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
                                    fields = felder,
                                    enableUserData = true,
                                    limit = 1,
                                ),
                            ).content.items
                            .firstOrNull()
                    if (angefangen != null) {
                        _folge.value = BaseItem(angefangen)
                        return@launchIO
                    }
                    // Nothing watched yet: always the first episode. Otherwise Jellyfin's "next up"
                    // sometimes returns an episode from a later season for episodes without a number.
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
                    val naechste =
                        (
                            if (schonGesehen) {
                                api.tvShowsApi
                                    .getNextUp(seriesId = serienId, fields = felder, limit = 1)
                                    .content.items
                                    .firstOrNull()
                            } else {
                                null
                            }
                        ) ?: ersteFolge(serienId, felder)
                    _folge.value = naechste?.let { BaseItem(it) }
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.e(ex, "ChiliFin: next episode for %s not loaded", serienId)
                }
            }
        }

        /** First episode of the lowest season with a number above 0; without one, the first episode at all. */
        private suspend fun ersteFolge(
            serienId: UUID,
            felder: List<ItemFields>,
        ): BaseItemDto? {
            val ersteStaffel =
                api.tvShowsApi
                    .getSeasons(seriesId = serienId)
                    .content.items
                    .filter { (it.indexNumber ?: 0) > 0 }
                    .minByOrNull { it.indexNumber ?: 0 }
            if (ersteStaffel != null) {
                api.tvShowsApi
                    .getEpisodes(
                        serienId,
                        seasonId = ersteStaffel.id,
                        limit = 1,
                        fields = felder,
                        sortBy = ItemSortBy.INDEX_NUMBER,
                    ).content.items
                    .firstOrNull()
                    ?.let { return it }
            }
            return api.tvShowsApi
                .getEpisodes(serienId, limit = 1, fields = felder)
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

/** Number of list rows before the first episode (header, description, seasons, "download season"). */
private const val ZEILEN_VOR_FOLGEN = 4

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HandySerienSeite(
    ziel: HandyZiel.Serie,
    naechsteViewModel: HandyNaechsteFolgeViewModel = hiltViewModel(),
    downloadsViewModel: HandyDownloadsViewModel = hiltViewModel(),
    nutzerdaten: HandyNutzerdatenViewModel = hiltViewModel(),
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
    val downloads by downloadsViewModel.alle.collectAsState()
    var blatt by remember { mutableStateOf<BaseItem?>(null) }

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
                val liste = rememberLazyListState()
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
                    item(key = "kopf") {
                        SerienKopf(serie, seasons.size, naechste, onAbspielen = { navigator.abspielen(it) })
                    }
                    item(key = "beschreibung") {
                        // In landscape the description sits in the header next to the poster.
                        if (!quer) serie.data.overview?.let { KurzeBeschreibung(it, Modifier.padding(horizontal = 16.dp)) }
                    }
                    item(key = "staffeln") {
                        StaffelReiter(
                            seasons = seasons,
                            gewaehlt = position.seasonTabIndex,
                            onWaehlen = { index, staffel ->
                                staffelGewaehlt = true
                                staffelLaden(index, staffel)
                            },
                        )
                    }
                    when {
                        episoden == EpisodeList.Loading || !passend -> {
                            item(key = "laden") { HandyLadenKlein() }
                        }

                        episoden is EpisodeList.Error -> {
                            item(key = "fehler") {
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
                                item(key = "leer") {
                                    Text(
                                        stringResource(R.string.handy_no_episodes),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(16.dp),
                                    )
                                }
                            }
                            if (folgen.isNotEmpty()) {
                                item(key = "staffel-download-${episoden.seasonId}") {
                                    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.CenterEnd) {
                                        StaffelDownloadKnopf(serienId = ziel.id, staffelId = episoden.seasonId)
                                    }
                                }
                            }
                            // Accessing folgen[index] loads missing pages.
                            items(count = folgen.size, key = { "folge-${episoden.seasonId}-$it" }) { index ->
                                val folge = folgen[index]
                                FolgenZeile(
                                    folge,
                                    eintrag = folge?.let { downloads[it.id] },
                                    downloadsViewModel = downloadsViewModel,
                                    onClick = { blatt = it },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    blatt?.let { folge ->
        ModalBottomSheet(
            onDismissRequest = { blatt = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            FolgenBlatt(folge, onAbspielen = { navigator.abspielen(it) })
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
            FilterChip(
                selected = index == gewaehlt,
                onClick = { staffel?.let { onWaehlen(index, it) } },
                label = {
                    Text(
                        staffel?.name ?: "…",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = if (index == gewaehlt) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                },
                shape = RoundedCornerShape(50),
                colors =
                    FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        labelColor = MaterialTheme.colorScheme.onSurface,
                        selectedContainerColor = MaterialTheme.colorScheme.onSurface,
                        selectedLabelColor = MaterialTheme.colorScheme.background,
                    ),
                border = null,
            )
        }
    }
}

/** "1. Episode title" */
private fun folgenTitel(folge: BaseItem): String = listOfNotNull(folge.indexNumber?.let { "$it." }, folge.name).joinToString(" ")

@Composable
private fun FolgenZeile(
    folge: BaseItem?,
    eintrag: HandyDownload?,
    downloadsViewModel: HandyDownloadsViewModel,
    onClick: (BaseItem) -> Unit,
) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .then(if (folge != null) Modifier.clickable { onClick(folge) } else Modifier)
                    .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        ) {
            Box(
                Modifier
                    .width(128.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer),
            ) {
                if (folge != null) {
                    AsyncImage(
                        model = breitesBild(folge, 400),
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

/** Bottom sheet: image, title, description and play. */
@Composable
private fun FolgenBlatt(
    folge: BaseItem,
    onAbspielen: (BaseItem) -> Unit,
) {
    val quer = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val kopf: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(folgenTitel(folge), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                val details =
                    listOfNotNull(
                        folge.data.parentIndexNumber?.let { s ->
                            folge.indexNumber?.let { stringResource(R.string.handy_season_episode, s, it) }
                        },
                        dauerText(laufzeit(folge)),
                        if (folge.played) stringResource(R.string.handy_watched_lower) else null,
                    ).joinToString(" · ")
                if (details.isNotBlank()) {
                    Text(details, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                AbspielenKnopf(folge, text = null, onAbspielen = onAbspielen)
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
        if (quer) {
            // In landscape image and header side by side, otherwise there is hardly any room for the text.
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                bild(Modifier.width(240.dp))
                Box(Modifier.weight(1f)) { kopf() }
            }
        } else {
            bild(Modifier.fillMaxWidth())
            kopf()
        }
        Text(
            folge.data.overview?.takeIf { it.isNotBlank() } ?: stringResource(R.string.handy_no_description),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
