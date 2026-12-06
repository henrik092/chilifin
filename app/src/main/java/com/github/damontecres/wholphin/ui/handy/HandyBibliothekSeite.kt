package com.github.damontecres.wholphin.ui.handy

// chillfin: own file for the phone UI (phase 2), not from Wholphin.
// Libraries and grid of all items. Wholphin's CollectionFolderViewModel loads the items page by
// page (ApiRequestPager), so even libraries with thousands of items stay smooth.

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.CollectionFolderFilter
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.ui.components.CollectionFolderViewModel
import com.github.damontecres.wholphin.ui.components.ViewOptionsPoster
import com.github.damontecres.wholphin.ui.data.SortAndDirection
import com.github.damontecres.wholphin.ui.main.settings.Library
import com.github.damontecres.wholphin.ui.toServerString
import com.github.damontecres.wholphin.util.DataLoadingState
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import java.util.UUID

/** "Library" tab: list of the user's libraries. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HandyBibliothekenSeite(
    bibliotheken: DataLoadingState<List<Library>>,
    onNochmal: () -> Unit,
) {
    val navigator = handyNavigator()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.handy_library_title), fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { innen ->
        when (bibliotheken) {
            DataLoadingState.Pending, DataLoadingState.Loading -> {
                HandyLaden(Modifier.padding(innen))
            }

            is DataLoadingState.Error -> {
                HandyFehler(
                    stringResource(R.string.handy_error_libraries),
                    onNochmal,
                    Modifier.padding(innen),
                    detail = bibliotheken.localizedMessage,
                )
            }

            is DataLoadingState.Success -> {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize().padding(innen),
                ) {
                    items(bibliotheken.data, key = { it.itemId }) { bib ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainer)
                                    .clickable { navigator.rasterOeffnen(bib.itemId, bib.name, bib.collectionType) }
                                    .padding(horizontal = 16.dp, vertical = 18.dp),
                        ) {
                            Icon(
                                bib.collectionType.symbol(),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                bib.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun CollectionType.symbol(): ImageVector =
    when (this) {
        CollectionType.MOVIES -> Icons.Default.PlayArrow
        CollectionType.TVSHOWS -> Icons.AutoMirrored.Filled.List
        CollectionType.BOXSETS -> Icons.Default.Star
        else -> Icons.Default.Face
    }

/** Own page with the grid of a library, collection or folder. */
@Composable
fun HandyRasterSeite(ziel: HandyZiel.Raster) {
    val navigator = handyNavigator()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { HandyKopf(ziel.name, onZurueck = { navigator.zurueck() }) },
    ) { innen ->
        HandyRaster(
            id = ziel.id,
            sammlungsTyp = ziel.sammlungsTyp,
            modifier = Modifier.padding(innen),
        )
    }
}

/** Items of a library: movies only movies, shows only series, otherwise everything directly inside. */
private fun rasterFilter(sammlungsTyp: CollectionType?): Pair<GetItemsFilter, Boolean> =
    when (sammlungsTyp) {
        CollectionType.MOVIES -> GetItemsFilter(includeItemTypes = listOf(BaseItemKind.MOVIE)) to true
        CollectionType.TVSHOWS -> GetItemsFilter(includeItemTypes = listOf(BaseItemKind.SERIES)) to true
        else -> GetItemsFilter() to false
    }

/** Wide images for video folders (e.g. recordings), otherwise posters. */
private fun breiteKacheln(sammlungsTyp: CollectionType?) =
    sammlungsTyp == CollectionType.HOMEVIDEOS ||
        sammlungsTyp == CollectionType.MUSICVIDEOS ||
        sammlungsTyp == CollectionType.FOLDERS

/**
 * Grid of all items below [id]. Uses Wholphin's CollectionFolderViewModel without reading or
 * changing the library's sort and filter saved on the TV.
 */
@Composable
fun HandyRaster(
    id: UUID,
    sammlungsTyp: CollectionType?,
    modifier: Modifier = Modifier,
) {
    // The ViewModel loads the library item only in its init block and has no public way to
    // repeat that. If that step fails, "Try again" creates a fresh ViewModel under a new key.
    // On the home page each library chip keeps its own ViewModel in the home entry's store for as
    // long as that entry lives. Accepted: bounded by the number of libraries (plus retries).
    var neuerVersuch by rememberSaveable(id) { mutableIntStateOf(0) }
    val viewModel =
        hiltViewModel<CollectionFolderViewModel, CollectionFolderViewModel.Factory>(
            key = "handy-raster-$id-$neuerVersuch",
        ) {
            val (filter, rekursiv) = rasterFilter(sammlungsTyp)
            it.create(
                itemId = id.toServerString(),
                initialSortAndDirection = SortAndDirection.DEFAULT,
                recursive = rekursiv,
                collectionFilter = CollectionFolderFilter(filter = filter, useSavedLibraryDisplayInfo = false),
                useSeriesForPrimary = true,
                defaultViewOptions = ViewOptionsPoster,
            )
        }
    val navigator = handyNavigator()
    val state by viewModel.state.collectAsState()
    val breit = breiteKacheln(sammlungsTyp)
    // The library item comes first; while it fails or loads, the list stays at Loading.
    when (val bibliothek = state.item) {
        DataLoadingState.Pending, DataLoadingState.Loading -> {
            HandyLaden(modifier)
            return
        }

        is DataLoadingState.Error -> {
            HandyFehler(
                stringResource(R.string.handy_error_library),
                onNochmal = { neuerVersuch++ },
                modifier = modifier,
                detail = bibliothek.localizedMessage,
            )
            return
        }

        is DataLoadingState.Success -> {}
    }
    when (val items = state.items) {
        DataLoadingState.Pending, DataLoadingState.Loading -> {
            HandyLaden(modifier)
        }

        is DataLoadingState.Error -> {
            HandyFehler(
                stringResource(R.string.handy_error_library),
                detail = items.localizedMessage,
                onNochmal = {
                    // Reloads the list with the same sort and filter. With useSavedLibraryDisplayInfo
                    // = false this saves nothing to the library settings.
                    viewModel.onSortChange(state.sortAndDirection, rasterFilter(sammlungsTyp).second, state.filter)
                },
                modifier = modifier,
            )
        }

        is DataLoadingState.Success -> {
            val liste = items.data
            if (liste.isEmpty()) {
                Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.handy_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                val gridState = rememberLazyGridState()
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(if (breit) 160.dp else 104.dp),
                    state = gridState,
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = modifier.fillMaxSize(),
                ) {
                    // Accessing liste[index] loads the missing page in the background.
                    items(count = liste.size) { index ->
                        val item = liste[index]
                        HandyKachel(
                            item = item,
                            breit = breit,
                            onClick = { navigator.oeffnen(it, sammlungsTyp) },
                            untertitel = item?.let { jahrOderAnzahl(it) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun jahrOderAnzahl(item: BaseItem): String? =
    when (item.type) {
        BaseItemKind.FOLDER, BaseItemKind.BOX_SET -> item.data.childCount?.let { pluralStringResource(R.plurals.handy_items_count, it, it) }
        else -> item.data.productionYear?.toString()
    }

/** Small loading spinner in the middle, for cells without their own size. */
@Composable
fun HandyLadenKlein(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
    }
}
