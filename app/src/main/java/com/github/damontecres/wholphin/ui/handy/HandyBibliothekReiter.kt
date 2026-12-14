package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// "Recommended", "Genres" and "Studios" tabs of a library. Data from Wholphin's
// RecommendedViewModel, GenreViewModel and StudioViewModel; the recommended rows are taken over
// from Wholphin's RecommendedMovie.kt / RecommendedTvShow.kt (GPL-2.0, private there).

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.HomeRowViewOptions
import com.github.damontecres.wholphin.ui.SlimItemFields
import com.github.damontecres.wholphin.ui.components.GenreViewModel
import com.github.damontecres.wholphin.ui.components.RecommendedRow
import com.github.damontecres.wholphin.ui.components.RecommendedViewModel
import com.github.damontecres.wholphin.ui.components.StudioViewModel
import com.github.damontecres.wholphin.util.DataLoadingState
import com.github.damontecres.wholphin.util.GetItemsRequestHandler
import com.github.damontecres.wholphin.util.GetNextUpRequestHandler
import com.github.damontecres.wholphin.util.GetResumeItemsRequestHandler
import com.github.damontecres.wholphin.util.HomeRowLoadingState
import com.github.damontecres.wholphin.util.LoadingState
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.sdk.model.api.request.GetNextUpRequest
import org.jellyfin.sdk.model.api.request.GetResumeItemsRequest
import java.time.LocalDateTime
import java.util.UUID

/** One genre or studio card. */
private data class GenreKarte(
    val id: UUID,
    val name: String,
    val bildUrl: String?,
)

/**
 * Cards of the genres or studios in library [elternId]; a tap opens the genre/studio page scoped
 * to the library.
 */
@Composable
fun HandyGenreRaster(
    art: HandyFilterArt,
    elternId: UUID,
    sammlungsTyp: CollectionType?,
    modifier: Modifier = Modifier,
) {
    val typen = if (sammlungsTyp == null) null else typenFuer(sammlungsTyp)
    // Image width as Wholphin computes it (about two cards per row on a phone).
    val breitePx = with(LocalDensity.current) { 200.dp.roundToPx() }
    val zustand: Pair<DataLoadingState<BaseItem>, List<GenreKarte>>
    val laden: () -> Unit
    when (art) {
        HandyFilterArt.GENRE -> {
            val vm =
                hiltViewModel<GenreViewModel, GenreViewModel.Factory>(key = "handy-genres-$elternId-$typen") {
                    it.create(elternId, typen)
                }
            val state by vm.state.collectAsState()
            zustand = state.item to remember(state.genres) { state.genres.map { GenreKarte(it.id, it.name, it.imageUrl) } }
            laden = { vm.init(breitePx) }
        }

        HandyFilterArt.STUDIO -> {
            val vm =
                hiltViewModel<StudioViewModel, StudioViewModel.Factory>(key = "handy-studios-$elternId-$typen") {
                    it.create(elternId, typen)
                }
            val state by vm.state.collectAsState()
            zustand = state.item to remember(state.studios) { state.studios.map { GenreKarte(it.id, it.name, it.imageUrl) } }
            laden = { vm.init(breitePx) }
        }
    }
    val (eltern, karten) = zustand
    // Load once per ViewModel; coming back to the tab keeps the loaded list.
    LaunchedEffect(Unit) { if (eltern is DataLoadingState.Pending) laden() }
    val navigator = handyNavigator()
    when (eltern) {
        DataLoadingState.Pending, DataLoadingState.Loading -> {
            HandyLaden(modifier)
        }

        is DataLoadingState.Error -> {
            HandyFehler(
                stringResource(if (art == HandyFilterArt.GENRE) R.string.handy_browse_error_genres else R.string.handy_browse_error_studios),
                onNochmal = laden,
                modifier = modifier,
                detail = eltern.localizedMessage,
            )
        }

        is DataLoadingState.Success -> {
            if (karten.isEmpty()) {
                Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.handy_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(150.dp),
                    state = rememberHandyGridState(),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = modifier.fillMaxSize(),
                ) {
                    items(karten, key = { it.id }, contentType = { "name" }) { karte ->
                        NamensKarte(karte.name, karte.bildUrl) {
                            navigator.hinzufuegen(
                                HandyGefiltertZiel(art, karte.id, karte.name, sammlungsTyp, neueNr(), elternId = elternId),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Wide card with an image (if any) and the name on top, for genres, studios and channels. */
@Composable
fun NamensKarte(
    name: String,
    bildUrl: String?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    // Home rows can supply original backdrops and studio thumbs without a server-side size.
    val url = remember(bildUrl) { mitBildBreite(bildUrl, 480) }
    val bildAnfrage = handyBildAnfrage(url, 480, 270)
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(HandyKachelForm)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (bildAnfrage != null) {
            AsyncImage(
                model = bildAnfrage,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.25f), 1f to Color.Black.copy(alpha = 0.7f))),
            )
        }
        Text(
            name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = if (bildUrl != null) Color.White else MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(8.dp),
        )
    }
}

/** Rows of the TV's "Recommended" tab for a movie library (from Wholphin's RecommendedMovie.kt). */
private fun filmEmpfehlungen(parentId: UUID): List<RecommendedRow<*>> =
    listOf(
        RecommendedRow(
            title = R.string.continue_watching,
            handler = GetResumeItemsRequestHandler,
            request =
                GetResumeItemsRequest(
                    parentId = parentId,
                    fields = SlimItemFields,
                    includeItemTypes = listOf(BaseItemKind.MOVIE),
                    enableUserData = true,
                    enableTotalRecordCount = false,
                ),
        ),
        RecommendedRow(
            title = R.string.recently_released,
            handler = GetItemsRequestHandler,
            request =
                GetItemsRequest(
                    parentId = parentId,
                    fields = SlimItemFields,
                    includeItemTypes = listOf(BaseItemKind.MOVIE),
                    recursive = true,
                    enableUserData = true,
                    sortBy = listOf(ItemSortBy.PREMIERE_DATE, ItemSortBy.SORT_NAME),
                    sortOrder = listOf(SortOrder.DESCENDING, SortOrder.ASCENDING),
                    enableTotalRecordCount = false,
                    maxPremiereDate = LocalDateTime.now(),
                ),
        ),
        RecommendedRow(
            title = R.string.recently_added,
            handler = GetItemsRequestHandler,
            request =
                GetItemsRequest(
                    parentId = parentId,
                    fields = SlimItemFields,
                    includeItemTypes = listOf(BaseItemKind.MOVIE),
                    recursive = true,
                    enableUserData = true,
                    sortBy = listOf(ItemSortBy.DATE_CREATED),
                    sortOrder = listOf(SortOrder.DESCENDING),
                    enableTotalRecordCount = false,
                ),
        ),
        RecommendedRow(
            title = R.string.top_unwatched,
            handler = GetItemsRequestHandler,
            request =
                GetItemsRequest(
                    parentId = parentId,
                    fields = SlimItemFields,
                    includeItemTypes = listOf(BaseItemKind.MOVIE),
                    recursive = true,
                    enableUserData = true,
                    isPlayed = false,
                    sortBy = listOf(ItemSortBy.COMMUNITY_RATING),
                    sortOrder = listOf(SortOrder.DESCENDING),
                    enableTotalRecordCount = false,
                ),
        ),
    )

/** Rows of the TV's "Recommended" tab for a show library (from Wholphin's RecommendedTvShow.kt). */
private fun serienEmpfehlungen(
    parentId: UUID,
    nochmalSchauen: Boolean,
): List<RecommendedRow<*>> =
    listOf(
        RecommendedRow(
            title = R.string.continue_watching,
            handler = GetResumeItemsRequestHandler,
            request =
                GetResumeItemsRequest(
                    parentId = parentId,
                    fields = SlimItemFields,
                    includeItemTypes = listOf(BaseItemKind.EPISODE),
                    enableUserData = true,
                    enableTotalRecordCount = false,
                ),
        ),
        RecommendedRow(
            title = R.string.next_up,
            handler = GetNextUpRequestHandler,
            request =
                GetNextUpRequest(
                    fields = SlimItemFields,
                    imageTypeLimit = 1,
                    parentId = parentId,
                    enableResumable = false,
                    enableUserData = true,
                    enableRewatching = nochmalSchauen,
                ),
        ),
        RecommendedRow(
            title = R.string.recently_released,
            handler = GetItemsRequestHandler,
            request =
                GetItemsRequest(
                    parentId = parentId,
                    fields = SlimItemFields,
                    includeItemTypes = listOf(BaseItemKind.EPISODE),
                    recursive = true,
                    enableUserData = true,
                    sortBy = listOf(ItemSortBy.PREMIERE_DATE, ItemSortBy.SERIES_SORT_NAME, ItemSortBy.AIRED_EPISODE_ORDER),
                    sortOrder = listOf(SortOrder.DESCENDING, SortOrder.ASCENDING, SortOrder.DESCENDING),
                    enableTotalRecordCount = false,
                    maxPremiereDate = LocalDateTime.now(),
                    isUnaired = false,
                ),
        ),
        RecommendedRow(
            title = R.string.recently_added,
            handler = GetItemsRequestHandler,
            request =
                GetItemsRequest(
                    parentId = parentId,
                    fields = SlimItemFields,
                    includeItemTypes = listOf(BaseItemKind.EPISODE),
                    recursive = true,
                    enableUserData = true,
                    sortBy = listOf(ItemSortBy.DATE_CREATED),
                    sortOrder = listOf(SortOrder.DESCENDING),
                    enableTotalRecordCount = false,
                ),
        ),
        RecommendedRow(
            title = R.string.top_unwatched,
            handler = GetItemsRequestHandler,
            request =
                GetItemsRequest(
                    parentId = parentId,
                    fields = SlimItemFields,
                    includeItemTypes = listOf(BaseItemKind.SERIES),
                    recursive = true,
                    enableUserData = true,
                    isPlayed = false,
                    sortBy = listOf(ItemSortBy.COMMUNITY_RATING),
                    sortOrder = listOf(SortOrder.DESCENDING),
                    enableTotalRecordCount = false,
                ),
        ),
    )

/** "Recommended" tab: the TV's rows plus suggestions, as horizontal rows. */
@Composable
fun HandyEmpfohlen(
    elternId: UUID,
    sammlungsTyp: CollectionType?,
    modifier: Modifier = Modifier,
) {
    val serien = sammlungsTyp == CollectionType.TVSHOWS
    val browse = hiltViewModel<HandyBrowseViewModel>()
    // Next up follows the "rewatch" setting, as on the TV; read it before creating the ViewModel.
    val nochmal by produceState<Boolean?>(if (serien) null else false) {
        if (serien) value = browse.nochmalSchauen()
    }
    val n = nochmal
    if (n == null) {
        HandyLaden(modifier)
        return
    }
    val vm =
        hiltViewModel<RecommendedViewModel, RecommendedViewModel.Factory>(key = "handy-empfohlen-$elternId") {
            it.create(
                parentId = elternId,
                suggestionsType = if (serien) BaseItemKind.SERIES else BaseItemKind.MOVIE,
                recommendedRows = if (serien) serienEmpfehlungen(elternId, n) else filmEmpfehlungen(elternId),
                viewOptions = HomeRowViewOptions(),
            )
        }
    val state by vm.state.collectAsState()
    LaunchedEffect(Unit) { if (state.loading == LoadingState.Pending) vm.init() }
    BeiAenderung { vm.init() }
    val navigator = handyNavigator()
    when (val laden = state.loading) {
        LoadingState.Pending, LoadingState.Loading -> {
            // Rows appear as soon as the first one has items.
            if (state.rows.none { it is HomeRowLoadingState.Success && it.items.isNotEmpty() }) {
                HandyLaden(modifier)
                return
            }
        }

        is LoadingState.Error -> {
            HandyFehler(stringResource(R.string.handy_error_home), onNochmal = { vm.init() }, modifier = modifier, detail = laden.localizedMessage)
            return
        }

        LoadingState.Success -> {}
    }
    LazyColumn(
        state = rememberHandyListState(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        state.rows.forEachIndexed { index, reihe ->
            if (reihe is HomeRowLoadingState.Success && reihe.items.any { it != null }) {
                item(key = "reihe-$index", contentType = "reihe") {
                    // The first rows: continue watching (row 0), for shows next up (row 1).
                    val zeile =
                        when {
                            index == 0 -> HandyWeiterZeile.WEITERSCHAUEN
                            serien && index == 1 -> HandyWeiterZeile.NAECHSTE
                            else -> HandyWeiterZeile.KEINE
                        }
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ReihenTitel(reihe.title.getString(), Modifier.padding(horizontal = 16.dp))
                        PosterReihe(reihe.items.filterNotNull(), reihe.viewOptions, { navigator.startOeffnen(it, sammlungsTyp) }, zeile = zeile)
                    }
                }
            }
        }
    }
}
