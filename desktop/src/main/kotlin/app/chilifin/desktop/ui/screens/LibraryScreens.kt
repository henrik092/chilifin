package app.chilifin.desktop.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.ui.AppState
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.Load
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.Page
import app.chilifin.desktop.ui.components.ErrorBox
import app.chilifin.desktop.ui.components.Loading
import app.chilifin.desktop.ui.components.NetImage
import app.chilifin.desktop.ui.components.PageHeader
import app.chilifin.desktop.ui.components.PosterCard
import app.chilifin.desktop.ui.components.WideCard
import app.chilifin.desktop.ui.components.cardLines
import app.chilifin.shared.browse.LibraryQuery
import app.chilifin.shared.browse.LibrarySort
import app.chilifin.shared.browse.WatchedFilter
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.model.cardImage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** All libraries as wide tiles. */
@Composable
fun LibrariesScreen(app: AppState, page: Page.Libraries) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(app.refreshTick) { page.libraries.refresh() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val m = metricsFor(maxWidth)
        Column(Modifier.fillMaxSize()) {
            PageHeader(s.library, onBack = null, horizontalPadding = m.margin)
            when (val st = page.libraries.state) {
                Load.Loading -> Loading()
                is Load.Failed -> ErrorBox(s.errorLibraries, st.error, onRetry = { scope.launch { page.libraries.reload() } })
                is Load.Ready -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(300.dp),
                    state = page.grid,
                    contentPadding = PaddingValues(start = m.margin, end = m.margin, top = 8.dp, bottom = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(st.value, key = { it.id }) { lib ->
                        // Keep the title below the wide image even when only the icon is available.
                        val url = app.images?.library(lib, 800)
                        Column(Modifier.clickable { app.openLibrary(lib) }.pointerHoverIcon(PointerIcon.Hand)) {
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp))
                                    .background(ChillColors.surface2),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (url != null) NetImage(url, Modifier.fillMaxSize())
                                else Icon(ChillIcons.Library, null, Modifier.size(44.dp), tint = ChillColors.accent)
                            }
                            Text(
                                lib.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** How many of the first items decide between poster and wide tiles. */
private const val TILE_SAMPLE = 24

/**
 * True when the first items of a grid all have landscape pictures, for example the folders of a
 * folder library: they get 16:9 tiles instead of being squeezed into posters. A grid with any
 * poster keeps poster cells and fits its few wide pictures into them.
 */
fun prefersWideTiles(items: List<MediaItem>): Boolean {
    val sample = items.take(TILE_SAMPLE)
    return sample.isNotEmpty() && sample.all { cardImage(it)?.wide ?: (it.kind == ItemKind.FOLDER) }
}

/**
 * A library, collection or folder as a poster grid, or as 16:9 tiles when its items have only
 * landscape pictures ([prefersWideTiles]); the next page loads near the end.
 */
@Composable
fun GridScreen(app: AppState, page: Page.Grid) {
    val s = LocalStrings.current
    val browse = app.browse ?: return
    val results = page.results
    val refreshTick = app.refreshTick
    LaunchedEffect(results, refreshTick, results.retryAttempt) {
        results.load(
            refreshTick = refreshTick,
            awaitMore = {
                snapshotFlow {
                    val last = results.grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index
                    last != null && last >= results.items.size - 20
                }.first { it }
            },
            fetch = { start, limit -> browse.folderPage(page.id, page.type, start, limit, results.query) },
        )
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val m = metricsFor(maxWidth)
        Column(Modifier.fillMaxSize()) {
            PageHeader(page.title, onBack = { app.back() }, horizontalPadding = m.margin) {
                if (results.total >= 0) Text(s.items(results.total), color = ChillColors.text2)
            }
            LibraryControls(results.query, page::changeQuery, Modifier.padding(horizontal = m.margin, vertical = 4.dp))
            if (results.items.isNotEmpty() && results.error != null) {
                FlowRow(
                    Modifier.padding(horizontal = m.margin),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(s.errorLibrary, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = results::retry) { Text(s.tryAgain) }
                }
            }
            when {
                results.items.isEmpty() && results.error != null ->
                    ErrorBox(s.errorLibrary, results.error, onRetry = results::retry)
                results.items.isEmpty() && results.total == 0 && !results.loading ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(s.nothingHere, color = ChillColors.text2) }
                results.items.isEmpty() -> Loading()
                else -> {
                    val wideTiles = prefersWideTiles(results.items)
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(if (wideTiles) m.wide else m.poster),
                        state = results.grid,
                        contentPadding = PaddingValues(start = m.margin, end = m.margin, top = 8.dp, bottom = 32.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        items(results.items, key = { it.id }) { item ->
                            val onPlay = if (item.isPlayable) ({ app.play(item) }) else null
                            if (wideTiles) {
                                val image = app.images?.card(item, 640)
                                val (title, second) = s.cardLines(item)
                                WideCard(
                                    item, image?.url, null, title, second,
                                    onOpen = { app.open(item) }, onPlay = onPlay, fitImage = image != null && !image.wide,
                                )
                            } else {
                                PosterCard(item, app.images?.card(item, 400), null, onOpen = { app.open(item) }, onPlay = onPlay)
                            }
                        }
                        if (results.loading) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryControls(
    query: LibraryQuery,
    onChange: ((LibraryQuery) -> LibraryQuery) -> Unit,
    modifier: Modifier,
) {
    val s = LocalStrings.current
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        LibraryMenu(
            buttonText = s.librarySortBy(s.librarySortLabel(query.sort)),
            options = LibrarySort.entries,
            selected = query.sort,
            label = s::librarySortLabel,
            onSelect = { sort ->
                onChange { current ->
                    if (sort == current.sort) current else current.copy(sort = sort, ascending = sort == LibrarySort.NAME)
                }
            },
        )
        OutlinedButton(onClick = { onChange { it.copy(ascending = !it.ascending) } }) {
            Text(if (query.ascending) s.libraryAscending else s.libraryDescending)
        }
        LibraryMenu(
            buttonText = s.libraryWatchedStatus(s.libraryWatchedLabel(query.watched)),
            options = WatchedFilter.entries,
            selected = query.watched,
            label = s::libraryWatchedLabel,
            onSelect = { watched -> onChange { it.copy(watched = watched) } },
        )
        FilterChip(
            selected = query.favoritesOnly,
            onClick = { onChange { it.copy(favoritesOnly = !it.favoritesOnly) } },
            label = { Text(s.libraryFavorites) },
        )
    }
}

@Composable
private fun <T> LibraryMenu(
    buttonText: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) { Text(buttonText) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(label(option)) },
                    trailingIcon = if (option == selected) ({ Icon(ChillIcons.Check, null) }) else null,
                    onClick = {
                        expanded = false
                        onSelect(option)
                    },
                )
            }
        }
    }
}
