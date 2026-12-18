package app.chilifin.desktop.ui.screens

import app.chilifin.desktop.ui.DismissOnBack
import app.chilifin.desktop.ui.openPlaylists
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
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.OutlinedTextField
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
import app.chilifin.desktop.ui.BrowseIcons
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.LibraryGridResults
import app.chilifin.desktop.ui.Load
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.Page
import app.chilifin.desktop.ui.Strings
import app.chilifin.desktop.ui.browse
import app.chilifin.desktop.ui.components.ErrorBox
import app.chilifin.desktop.ui.components.ImageFallback
import app.chilifin.desktop.ui.components.Loading
import app.chilifin.desktop.ui.components.NetImage
import app.chilifin.desktop.ui.components.PageHeader
import app.chilifin.desktop.ui.components.PosterCard
import app.chilifin.desktop.ui.components.WideCard
import app.chilifin.desktop.ui.components.cardLines
import app.chilifin.desktop.ui.components.metaLine
import app.chilifin.desktop.ui.filters
import app.chilifin.player.browse.LibraryFilter
import app.chilifin.player.browse.LibraryFilterOptions
import app.chilifin.player.browse.LibraryOption
import app.chilifin.player.browse.LibraryRules
import app.chilifin.player.browse.LibraryScope
import app.chilifin.player.usesVideoThumbnail
import app.chilifin.shared.browse.BrowseService
import app.chilifin.shared.browse.LibraryQuery
import app.chilifin.shared.browse.scope
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.Library
import app.chilifin.shared.model.LibraryType
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.model.Page as MediaPage
import app.chilifin.shared.model.cardImage
import app.chilifin.shared.runCatchingCancellable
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
            PageHeader(s.library, onBack = null, horizontalPadding = m.margin) {
                OutlinedButton(onClick = { app.openPlaylists() }) { Text(playlistStrings(s).playlists) }
            }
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
                        LibraryTile(app, lib)
                    }
                }
            }
        }
    }
}

@Composable
internal fun LibraryTile(app: AppState, lib: Library, modifier: Modifier = Modifier) {
    // Keep the title below the wide image even when only the icon is available.
    val url = app.images?.library(lib, 800)
    Column(modifier.clickable { app.openLibrary(lib) }.pointerHoverIcon(PointerIcon.Hand)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp))
                .background(ChillColors.surface2),
            contentAlignment = Alignment.Center,
        ) {
            val icon = if (lib.type == LibraryType.HOME_VIDEOS) BrowseIcons.Video else ChillIcons.Library
            NetImage(
                url,
                Modifier.fillMaxSize(),
                fallback = { ImageFallback(icon, Modifier.fillMaxSize(), iconSize = 44.dp, tint = ChillColors.accent) },
            )
        }
        Text(
            lib.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp),
        )
    }
}

/** How many of the first items decide between poster and wide tiles. */
private const val TILE_SAMPLE = 24

/**
 * True when the first items of a grid all use landscape tiles, for example folders or standalone
 * videos: they get 16:9 tiles instead of being squeezed into posters. A mixed grid with posters
 * keeps poster column sizing, while standalone videos still render in a 16:9 frame.
 */
fun prefersWideTiles(items: List<MediaItem>): Boolean {
    val sample = items.take(TILE_SAMPLE)
    return sample.isNotEmpty() && sample.all {
        usesVideoThumbnail(it.kind.name) || (cardImage(it)?.wide ?: (it.kind == ItemKind.FOLDER))
    }
}

/** Home-video grids always use wide 16:9 tiles, even when a folder has square or portrait art. */
internal fun prefersWideTiles(scope: LibraryScope, items: List<MediaItem>): Boolean =
    scope == LibraryScope.HOME_VIDEOS || prefersWideTiles(items)

/** True when a grid cell should use a landscape 16:9 frame instead of a 2:3 poster. */
internal fun gridItemIsWide(wideTiles: Boolean, item: MediaItem): Boolean =
    wideTiles || usesVideoThumbnail(item.kind.name)

/**
 * Second line of a grid card: standalone videos show year and remaining time or duration,
 * folder totals can include hidden photos, so use a type label instead.
 */
internal fun Strings.gridCardSubtitle(item: MediaItem, defaultSecond: String?): String? = when {
    usesVideoThumbnail(item.kind.name) -> metaLine(item).ifBlank { null }
    item.kind == ItemKind.FOLDER -> browse.folder
    else -> defaultSecond
}

/**
 * A library, collection or folder as a poster grid, or as 16:9 tiles when its items have only
 * landscape pictures ([prefersWideTiles]); the next page loads near the end.
 */
@Composable
fun GridScreen(app: AppState, page: Page.Grid) {
    val s = LocalStrings.current
    val browse = app.browse ?: return
    // The menus stay hidden until the lists load; a failed load is tried again with the next refresh.
    LaunchedEffect(page, browse, app.refreshTick) {
        if (page.filterOptions == null) runCatchingCancellable { browse.filterOptions(page.id) }.onSuccess { options ->
            page.filterOptions = options
            page.changeQuery { current -> current.change { LibraryRules.prune(it, options) } }
        }
    }
    ResultsGrid(
        app = app,
        results = page.results,
        title = page.title,
        onBack = { app.back() },
        changeQuery = page::changeQuery,
        errorText = s.errorLibrary,
        emptyText = s.nothingHere,
        scope = page.type.scope,
        filterOptions = page.filterOptions,
        collectionId = page.id.takeIf { page.collection },
    ) { query, start, limit -> browse.folderPage(page.id, page.type, start, limit, query) }
}

/**
 * The paged grid of [GridScreen], shared with the favorites page: header with the count, sort
 * and filter controls, errors with retry, poster or wide tiles, the next page near the end.
 */
@Composable
internal fun ResultsGrid(
    app: AppState,
    results: LibraryGridResults,
    title: String,
    onBack: (() -> Unit)?,
    changeQuery: ((LibraryQuery) -> LibraryQuery) -> Unit,
    errorText: String,
    emptyText: String,
    showFavoritesFilter: Boolean = true,
    /** Decides the offered sorts and filters (LibraryRules); the favorites page passes FAVORITES. */
    scope: LibraryScope = if (showFavoritesFilter) LibraryScope.FOLDER else LibraryScope.FAVORITES,
    filterOptions: LibraryFilterOptions? = null,
    collectionId: String? = null,
    fetch: suspend (query: LibraryQuery, start: Int, limit: Int) -> MediaPage<MediaItem>,
) {
    val s = LocalStrings.current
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
            fetch = { start, limit -> fetch(results.query, start, limit) },
        )
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val m = metricsFor(maxWidth)
        Column(Modifier.fillMaxSize()) {
            PageHeader(title, onBack = onBack, horizontalPadding = m.margin) {
                if (collectionId != null) {
                    CollectionShuffleButton(app, collectionId, results.query, app::playQueue)
                } else if (results.total >= 0) Text(s.items(results.total), color = ChillColors.text2)
            }
            LibraryControls(results.query, changeQuery, scope, filterOptions, Modifier.padding(horizontal = m.margin, vertical = 4.dp))
            if (results.items.isNotEmpty() && results.error != null) {
                FlowRow(
                    Modifier.padding(horizontal = m.margin),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(errorText, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = results::retry) { Text(s.tryAgain) }
                }
            }
            when {
                results.items.isEmpty() && results.error != null ->
                    ErrorBox(errorText, results.error, onRetry = results::retry)
                results.items.isEmpty() && results.total == 0 && !results.loading ->
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { Text(emptyText, color = ChillColors.text2) }
                results.items.isEmpty() -> Loading()
                else -> {
                    val wideTiles = prefersWideTiles(scope, results.items)
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(if (wideTiles) m.wide else m.poster),
                        state = results.grid,
                        contentPadding = PaddingValues(start = m.margin, end = m.margin, top = 8.dp, bottom = 32.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        items(results.items, key = { it.id }) { item ->
                            val onPlay = if (item.isPlayable) ({ app.play(item) }) else null
                            if (gridItemIsWide(wideTiles, item)) {
                                val image = app.images?.card(item, 640)
                                val (title, second) = s.cardLines(item)
                                WideCard(
                                    item, image?.url, null, title, s.gridCardSubtitle(item, second),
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

/**
 * Sort, direction, watched state and favorites in one row; the other filters of the web client
 * (type, initial, genre, tag, languages, resolution, rating, year) behind "Filters". What is
 * offered and how a change is cleaned comes from [LibraryRules] for [scope].
 */
@Composable
private fun LibraryControls(
    query: LibraryQuery,
    onChange: ((LibraryQuery) -> LibraryQuery) -> Unit,
    scope: LibraryScope,
    options: LibraryFilterOptions?,
    modifier: Modifier,
) {
    val s = LocalStrings.current
    val f = s.filters
    val openable = BrowseService.OPENABLE_KINDS
    val filter = LibraryRules.clean(query.filter, scope, openable)
    val fields = LibraryRules.fields(scope, filter.kind, openable)
    val update: ((LibraryFilter) -> LibraryFilter) -> Unit = { transform ->
        onChange { current -> current.change { LibraryRules.clean(transform(LibraryRules.clean(it, scope, openable)), scope, openable) } }
    }
    val narrowing = listOf(filter.kind, filter.letter, filter.genre, filter.tag, filter.audio, filter.subtitle, filter.quality, filter.rating, filter.year)
        .count { it.isNotEmpty() }
    var expanded by remember { mutableStateOf(narrowing > 0) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            LibraryMenu(
                buttonText = s.librarySortBy(f.sort(filter.sort)),
                options = LibraryRules.sorts(scope, filter.kind),
                selected = filter.sort,
                label = f::sort,
                onSelect = { sort ->
                    update { if (sort == it.sort) it else it.copy(sort = sort, descending = LibraryRules.descendingByDefault(sort)) }
                },
            )
            OutlinedButton(onClick = { update { it.copy(descending = !it.descending) } }) {
                Text(if (filter.descending) s.libraryDescending else s.libraryAscending)
            }
            LibraryMenu(
                buttonText = s.libraryWatchedStatus(watchedLabel(s, filter.watched)),
                options = listOf("") + LibraryRules.WATCHED_STATES,
                selected = filter.watched,
                label = { watchedLabel(s, it) },
                onSelect = { watched -> update { it.copy(watched = watched) } },
            )
            if (LibraryFilter.FAVORITE in fields) {
                FilterChip(
                    selected = filter.favorite,
                    onClick = { update { it.copy(favorite = !it.favorite) } },
                    label = { Text(s.libraryFavorites) },
                )
            }
            FilterChip(
                selected = expanded,
                onClick = { expanded = !expanded },
                label = { Text(if (narrowing > 0) f.filtersActive(narrowing) else f.filters) },
            )
        }
        if (expanded) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                @Composable
                fun menu(field: String, name: String, value: String, choices: List<LibraryOption>, set: (LibraryFilter, String) -> LibraryFilter) {
                    if (field !in fields || choices.isEmpty()) return
                    val all = listOf(LibraryOption("", f.any)) + choices
                    LibraryMenu(
                        buttonText = f.menu(name, all.firstOrNull { it.value == value }?.label ?: value),
                        options = all,
                        selected = all.firstOrNull { it.value == value } ?: all.first(),
                        label = LibraryOption::label,
                        onSelect = { option -> update { set(it, option.value) } },
                    )
                }
                menu(LibraryFilter.KIND, f.type, filter.kind, LibraryRules.kinds(scope, openable).map { LibraryOption(it, f.kind(it)) }) { x, v -> x.copy(kind = v) }
                menu(LibraryFilter.LETTER, f.initial, filter.letter, LibraryRules.LETTERS.map { LibraryOption(it, it) }) { x, v -> x.copy(letter = v) }
                menu(LibraryFilter.GENRE, f.genre, filter.genre, options?.genres.orEmpty()) { x, v -> x.copy(genre = v) }
                menu(LibraryFilter.TAG, f.tag, filter.tag, options?.tags.orEmpty()) { x, v -> x.copy(tag = v) }
                menu(LibraryFilter.AUDIO, f.audio, filter.audio, options?.audio.orEmpty()) { x, v -> x.copy(audio = v) }
                menu(LibraryFilter.SUBTITLE, f.subtitles, filter.subtitle, options?.subtitle.orEmpty()) { x, v -> x.copy(subtitle = v) }
                menu(LibraryFilter.QUALITY, f.resolution, filter.quality, LibraryRules.QUALITIES.map { LibraryOption(it, f.quality(it)) }) { x, v -> x.copy(quality = v) }
                menu(LibraryFilter.RATING, f.minimumRating, filter.rating, LibraryRules.RATINGS.map { LibraryOption("$it", "$it+") }) { x, v -> x.copy(rating = v) }
                if (LibraryFilter.YEAR in fields) YearField(filter, f.year) { year -> update { it.copy(year = year) } }
                if (narrowing > 0 || filter.watched.isNotEmpty() || filter.favorite) {
                    TextButton(onClick = { update { LibraryFilter(sort = it.sort, descending = it.descending) } }) { Text(f.reset) }
                }
            }
        }
    }
}

private fun watchedLabel(s: Strings, watched: String): String = when (watched) {
    LibraryRules.WATCHED -> s.watched
    LibraryRules.UNWATCHED -> s.libraryUnwatched
    else -> s.all
}

/**
 * Four-digit year. The query only changes for an empty field or a complete plausible year, so
 * typing "2", "20", "201" does not start three library loads. Any other filter change (reset)
 * shows the applied year again.
 */
@Composable
private fun YearField(filter: LibraryFilter, label: String, onYear: (String) -> Unit) {
    var text by remember(filter) { mutableStateOf(filter.year) }
    OutlinedTextField(
        value = text,
        onValueChange = { typed ->
            val digits = typed.filter(Char::isDigit).take(4)
            text = digits
            if (digits.isEmpty() || LibraryRules.year(digits) != null) onYear(digits)
        },
        singleLine = true,
        placeholder = { Text(label) },
        modifier = Modifier.width(120.dp),
    )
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
        if (expanded) DismissOnBack { expanded = false }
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
