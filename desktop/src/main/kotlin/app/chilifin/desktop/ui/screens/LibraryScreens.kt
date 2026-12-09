package app.chilifin.desktop.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.ui.AppState
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.Load
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.Page
import app.chilifin.desktop.ui.components.ErrorBox
import app.chilifin.desktop.ui.components.Loading
import app.chilifin.desktop.ui.components.NetImage
import app.chilifin.desktop.ui.components.PageHeader
import app.chilifin.desktop.ui.components.PosterCard
import app.chilifin.shared.runCatchingCancellable
import kotlinx.coroutines.CancellationException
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
                        // Jellyfin's library images usually contain the name already, so the
                        // name goes below the tile, and into it only when there is no image.
                        val url = app.images?.library(lib, 800)
                        Column(Modifier.clickable { app.openLibrary(lib) }.pointerHoverIcon(PointerIcon.Hand)) {
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp))
                                    .background(ChillColors.surface2),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (url != null) NetImage(url, Modifier.fillMaxSize())
                                else Text(lib.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = ChillColors.text2)
                            }
                            Text(
                                lib.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                                modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A library, collection or folder as a poster grid; the next page loads near the end. */
@Composable
fun GridScreen(app: AppState, page: Page.Grid) {
    val s = LocalStrings.current
    val browse = app.browse ?: return
    val scope = rememberCoroutineScope()

    suspend fun loadMore() {
        if (page.loading) return
        if (page.total >= 0 && page.items.size >= page.total) return
        page.loading = true
        page.error = null
        try {
            val p = browse.folderPage(page.id, page.type, page.items.size, PAGE_SIZE)
            page.items.addAll(p.items)
            page.total = p.totalCount
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            page.error = e
        } finally {
            page.loading = false
        }
    }

    LaunchedEffect(Unit) { if (page.items.isEmpty()) loadMore() }
    // Refresh watched marks after playback without losing the scroll position.
    LaunchedEffect(app.refreshTick) {
        if (app.refreshTick == 0 || page.items.isEmpty()) return@LaunchedEffect
        runCatchingCancellable { browse.folderPage(page.id, page.type, 0, page.items.size.coerceAtMost(500)) }.onSuccess { p ->
            p.items.forEachIndexed { i, item -> if (i < page.items.size && page.items[i].id == item.id) page.items[i] = item }
        }
    }
    val nearEnd by remember {
        derivedStateOf {
            val last = page.grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= page.items.size - 20
        }
    }
    LaunchedEffect(nearEnd, page.items.size) { if (nearEnd && page.error == null) loadMore() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val m = metricsFor(maxWidth)
        Column(Modifier.fillMaxSize()) {
            PageHeader(page.title, onBack = { app.back() }, horizontalPadding = m.margin) {
                if (page.total >= 0) Text(s.items(page.total), color = ChillColors.text2)
            }
            when {
                page.items.isEmpty() && page.error != null ->
                    ErrorBox(s.errorLibrary, page.error, onRetry = { scope.launch { loadMore() } })
                page.items.isEmpty() && page.total == 0 ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(s.nothingHere, color = ChillColors.text2) }
                page.items.isEmpty() -> Loading()
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(m.poster),
                    state = page.grid,
                    contentPadding = PaddingValues(start = m.margin, end = m.margin, top = 8.dp, bottom = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    items(page.items, key = { it.id }) { item ->
                        PosterCard(
                            item, app.images?.poster(item, 400), null,
                            onOpen = { app.open(item) },
                            onPlay = if (item.isPlayable) ({ app.play(item) }) else null,
                        )
                    }
                    if (page.loading || page.error != null) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                if (page.loading) CircularProgressIndicator()
                                else ErrorBox(s.errorLibrary, page.error, onRetry = { scope.launch { loadMore() } })
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val PAGE_SIZE = 60
