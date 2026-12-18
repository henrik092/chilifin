package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (phase 2), not from Wholphin.
// Libraries and the pages of a library. Movie and show libraries get the TV's tabs (Wholphin's
// CollectionFolderMovie / CollectionFolderTv): Recommended, Library, Collections or Studios,
// Genres. The grid itself is HandyRasterInhalt (HandyRasterAnsicht.kt).

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chilifin.player.browse.LibraryScope
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.filter.DefaultFilterOptions
import com.github.damontecres.wholphin.data.filter.DefaultPlaylistItemsOptions
import com.github.damontecres.wholphin.data.filter.DefaultTvFilterOptions
import com.github.damontecres.wholphin.data.filter.FavoriteFilter
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.ui.LocalImageUrlService
import com.github.damontecres.wholphin.ui.data.VideoSortOptions
import com.github.damontecres.wholphin.ui.main.settings.Library
import com.github.damontecres.wholphin.ui.toServerString
import com.github.damontecres.wholphin.util.DataLoadingState
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemSortBy
import java.util.UUID

/** "Library" tab: favorites and the user's libraries (collections and playlists are libraries too). */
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
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(148.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize().padding(innen),
                ) {
                    item(key = "favoriten", span = { GridItemSpan(maxLineSpan) }) {
                        BibliothekEintrag(
                            stringResource(R.string.favorites),
                            rememberVectorPainter(Icons.Default.Favorite),
                        ) { navigator.hinzufuegen(HandyFavoritenZiel) }
                    }
                    // ChiliFin: history (Henrik 2026-12-07)
                    item(key = "verlauf", span = { GridItemSpan(maxLineSpan) }) {
                        BibliothekEintrag(
                            stringResource(R.string.chilifin_history),
                            painterResource(R.drawable.chilifin_history),
                        ) { navigator.hinzufuegen(HandyVerlaufZiel) }
                    }
                    items(bibliotheken.data, key = { it.itemId }) { bib ->
                        BibliothekKachel(bib) {
                            navigator.rasterOeffnen(bib.itemId, bib.name, bib.collectionType)
                        }
                    }
                }
            }
        }
    }
}

/** Jellyfin library art is a landscape collage. Keep the name legible below it. */
@Composable
private fun BibliothekKachel(
    bib: Library,
    onClick: () -> Unit,
) {
    val urls = LocalImageUrlService.current
    val url = remember(urls, bib.itemId) { urls.getItemImageUrl(bib.itemId, ImageType.PRIMARY, maxWidth = 640) }
    var imageLoaded by remember(url) { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.clip(shape).clickable(onClick = onClick)) {
        Box(
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer),
            contentAlignment = Alignment.Center,
        ) {
            if (!imageLoaded) {
                Icon(bib.collectionType.symbol(), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                onSuccess = { imageLoaded = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
        Text(
            text = bib.name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 2.dp, top = 6.dp, bottom = 4.dp),
        )
    }
}

@Composable
private fun BibliothekEintrag(
    name: String,
    symbol: Painter,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 18.dp),
    ) {
        Icon(symbol, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(
            name,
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

@Composable
private fun CollectionType.symbol(): Painter =
    when (this) {
        CollectionType.MOVIES -> rememberVectorPainter(Icons.Default.PlayArrow)
        CollectionType.TVSHOWS -> rememberVectorPainter(Icons.AutoMirrored.Filled.List)
        CollectionType.BOXSETS -> rememberVectorPainter(Icons.Default.Star)
        CollectionType.PLAYLISTS -> painterResource(R.drawable.handy_browse_playlist)
        CollectionType.HOMEVIDEOS -> painterResource(R.drawable.video_solid)
        else -> painterResource(R.drawable.handy_browse_grid)
    }

/** Tabs of a library page, as on the TV. */
enum class BibliothekReiter(
    @param:StringRes val titel: Int,
) {
    EMPFOHLEN(R.string.recommended),
    BIBLIOTHEK(R.string.library),
    SAMMLUNGEN(R.string.collections),
    GENRES(R.string.genres),
    STUDIOS(R.string.studios),
}

/** Movie libraries: Recommended, Library, Collections, Genres; shows: ... Genres, Studios; others: only the grid. */
fun bibliothekReiter(sammlungsTyp: CollectionType?): List<BibliothekReiter> =
    when (sammlungsTyp) {
        CollectionType.MOVIES -> {
            listOf(BibliothekReiter.EMPFOHLEN, BibliothekReiter.BIBLIOTHEK, BibliothekReiter.SAMMLUNGEN, BibliothekReiter.GENRES)
        }

        CollectionType.TVSHOWS -> {
            listOf(BibliothekReiter.EMPFOHLEN, BibliothekReiter.BIBLIOTHEK, BibliothekReiter.GENRES, BibliothekReiter.STUDIOS)
        }

        else -> {
            listOf(BibliothekReiter.BIBLIOTHEK)
        }
    }

/** Own page of a library, collection library or folder; tabs for movie and show libraries. */
@Composable
fun HandyRasterSeite(ziel: HandyZiel.Raster) {
    val navigator = handyNavigator()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { HandyKopf(ziel.name, onZurueck = { navigator.zurueck() }) },
    ) { innen ->
        val reiter = bibliothekReiter(ziel.sammlungsTyp)
        if (reiter.size <= 1) {
            HandyRaster(id = ziel.id, sammlungsTyp = ziel.sammlungsTyp, modifier = Modifier.padding(innen))
        } else {
            // Opens on "Library" (the grid), as the phone did before the tabs.
            var gewaehlt by rememberSaveable { mutableIntStateOf(reiter.indexOf(BibliothekReiter.BIBLIOTHEK)) }
            val halter = rememberSaveableStateHolder()
            Column(Modifier.padding(innen).fillMaxSize()) {
                PrimaryScrollableTabRow(
                    selectedTabIndex = gewaehlt,
                    edgePadding = 12.dp,
                    containerColor = MaterialTheme.colorScheme.background,
                ) {
                    reiter.forEachIndexed { index, r ->
                        Tab(
                            selected = index == gewaehlt,
                            onClick = { gewaehlt = index },
                            text = { Text(stringResource(r.titel)) },
                        )
                    }
                }
                val aktuell = reiter[gewaehlt]
                halter.SaveableStateProvider(aktuell.name) {
                    val m = Modifier.weight(1f).fillMaxWidth()
                    when (aktuell) {
                        BibliothekReiter.EMPFOHLEN -> {
                            HandyEmpfohlen(ziel.id, ziel.sammlungsTyp, m)
                        }

                        BibliothekReiter.BIBLIOTHEK -> {
                            HandyRaster(ziel.id, ziel.sammlungsTyp, m)
                        }

                        BibliothekReiter.SAMMLUNGEN -> {
                            val modell = rememberHandyRaster(sammlungenQuelle(ziel.id))
                            HandyRasterInhalt(modell, breit = false, sammlungsTyp = ziel.sammlungsTyp, modifier = m)
                        }

                        BibliothekReiter.GENRES -> {
                            HandyGenreRaster(HandyFilterArt.GENRE, ziel.id, ziel.sammlungsTyp, m)
                        }

                        BibliothekReiter.STUDIOS -> {
                            HandyGenreRaster(HandyFilterArt.STUDIO, ziel.id, ziel.sammlungsTyp, m)
                        }
                    }
                }
            }
        }
    }
}

/** Collections (box sets) inside a movie library, as the TV's "Collections" tab. */
private fun sammlungenQuelle(id: UUID) =
    HandyRasterQuelle(
        name = "sammlungen",
        itemId = id.toServerString(),
        basisFilter = GetItemsFilter(includeItemTypes = listOf(BaseItemKind.BOX_SET)),
        rekursiv = true,
        sortOptionen = VideoSortOptions,
        filterOptionen = DefaultFilterOptions,
        speicherBereich = "sammlungen",
        filterEltern = id,
    )

/** The grid of a library ("Library" tab) or folder, also used by the home page's library chips. */
fun bibliothekQuelle(
    id: UUID,
    sammlungsTyp: CollectionType?,
): HandyRasterQuelle {
    val basis =
        HandyRasterQuelle(
            name = "raster",
            itemId = id.toServerString(),
            basisFilter = GetItemsFilter(),
            rekursiv = false,
            sortOptionen = sortOptionenFuer(sammlungsTyp),
            filterOptionen = DefaultPlaylistItemsOptions,
            speicherBereich = "bibliothek",
            filterEltern = id,
        )
    return when (sammlungsTyp) {
        // Movies only movies, shows only series (recursive); otherwise everything directly inside.
        CollectionType.MOVIES -> {
            basis.copy(
                basisFilter = GetItemsFilter(includeItemTypes = listOf(BaseItemKind.MOVIE)),
                rekursiv = true,
                filterOptionen = DefaultFilterOptions,
            )
        }

        CollectionType.TVSHOWS -> {
            basis.copy(
                basisFilter = GetItemsFilter(includeItemTypes = listOf(BaseItemKind.SERIES)),
                rekursiv = true,
                filterOptionen = DefaultTvFilterOptions,
            )
        }

        CollectionType.BOXSETS -> {
            basis.copy(filterOptionen = DefaultFilterOptions)
        }

        CollectionType.PLAYLISTS -> {
            basis.copy(
                sortOptionen = listOf(ItemSortBy.SORT_NAME, ItemSortBy.DATE_CREATED, ItemSortBy.RANDOM),
                filterOptionen = listOf(FavoriteFilter),
            )
        }

        CollectionType.HOMEVIDEOS -> {
            val initial = homeVideoBrowseQuery(LibraryScope.HOME_VIDEOS, GetItemsFilter(), GetItemsFilter(), DefaultFilterOptions)
            basis.copy(
                basisFilter = initial.filter,
                rekursiv = initial.rekursiv,
                filterOptionen = DefaultFilterOptions,
                libraryScope = LibraryScope.HOME_VIDEOS,
            )
        }

        CollectionType.FOLDERS,
        CollectionType.UNKNOWN,
        null,
        -> {
            basis.copy(libraryScope = LibraryScope.FOLDER)
        }

        else -> {
            basis
        }
    }
}

/** Wide images for video folders (e.g. recordings), otherwise posters. */
fun breiteKacheln(sammlungsTyp: CollectionType?) =
    sammlungsTyp == CollectionType.HOMEVIDEOS ||
        sammlungsTyp == CollectionType.MUSICVIDEOS ||
        sammlungsTyp == CollectionType.FOLDERS

/** "Play all" and "shuffle" as on the TV: not for show, collection and playlist libraries. */
fun bibliothekAbspielbar(sammlungsTyp: CollectionType?) =
    sammlungsTyp != CollectionType.TVSHOWS &&
        sammlungsTyp != CollectionType.BOXSETS &&
        sammlungsTyp != CollectionType.PLAYLISTS

/**
 * Grid of all items below [id] with sort, filter and the other grid actions. Never reads or
 * changes the library's sort and filter saved on the TV.
 */
@Composable
fun HandyRaster(
    id: UUID,
    sammlungsTyp: CollectionType?,
    modifier: Modifier = Modifier,
) {
    val modell = rememberHandyRaster(bibliothekQuelle(id, sammlungsTyp))
    HandyRasterInhalt(
        modell = modell,
        breit = breiteKacheln(sammlungsTyp),
        sammlungsTyp = sammlungsTyp,
        modifier = modifier,
        abspielenId = id.takeIf { bibliothekAbspielbar(sammlungsTyp) },
    )
}

/** Small loading spinner in the middle, for cells without their own size. */
@Composable
fun HandyLadenKlein(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
    }
}
