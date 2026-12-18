package app.chilifin.desktop.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.discover.DiscoverHomeEntry
import app.chilifin.desktop.offline.DownloadsScreen
import app.chilifin.desktop.offline.offlineStrings
import app.chilifin.desktop.ui.AppState
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.Load
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.Page
import app.chilifin.desktop.ui.Tab
import app.chilifin.desktop.ui.browse
import app.chilifin.desktop.ui.components.ErrorBox
import app.chilifin.desktop.ui.components.ImageFallback
import app.chilifin.desktop.ui.components.Loading
import app.chilifin.desktop.ui.components.NetImage
import app.chilifin.desktop.ui.components.PosterCard
import app.chilifin.desktop.ui.components.ProgressLine
import app.chilifin.desktop.ui.components.ShelfRow
import app.chilifin.desktop.ui.components.WideCard
import app.chilifin.desktop.ui.components.bottomScrim
import app.chilifin.desktop.ui.components.fallbackIcon
import app.chilifin.desktop.ui.components.metaLine
import app.chilifin.desktop.ui.components.progressOf
import app.chilifin.shared.browse.HomeRow
import app.chilifin.player.browse.HomeRows
import app.chilifin.player.usesVideoThumbnail
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.LibraryType
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.model.landscapeImage
import kotlinx.coroutines.launch

/**
 * Let the viewer open a local copy while Jellyfin is still connecting. On failure the
 * downloads themselves replace the empty home screen. Keep Retry and the Home tab so a
 * later reconnect cannot pull the viewer away from a different page.
 */
@Composable
private fun HomeOffline(app: AppState, page: Page.Home, failure: Load.Failed?) {
    val session = app.session ?: return
    val entries by app.downloads.entries.collectAsState()
    val available = app.downloads.activeAccount == session.key && entries.any { it.isDone }
    val s = LocalStrings.current
    if (failure == null) {
        Box(Modifier.fillMaxSize()) {
            Loading()
            if (available) {
                Button(
                    onClick = { app.selectTab(Tab.DOWNLOADS) },
                    modifier = Modifier.align(Alignment.Center).padding(top = 144.dp),
                ) { Text(offlineStrings(s).downloads) }
            }
        }
        return
    }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val retry: () -> Unit = { scope.launch { page.rows.reload() } }
    if (!available) {
        ErrorBox(s.errorHome, failure.error, onRetry = retry)
        return
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(s.errorHome, color = ChillColors.text2, modifier = Modifier.weight(1f))
            TextButton(onClick = retry) { Text(s.tryAgain) }
        }
        DownloadsScreen(app.downloads, session, onPlay = app::playDownload, modifier = Modifier.weight(1f))
    }
}

/** Horizontal page margin and card sizes grow with the window. */
data class Metrics(val margin: Dp, val poster: Dp, val wide: Dp, val columns: Int)

fun metricsFor(width: Dp): Metrics = when {
    width < 900.dp -> Metrics(20.dp, 140.dp, 240.dp, 1)
    width < 1400.dp -> Metrics(32.dp, 160.dp, 280.dp, 2)
    width < 2200.dp -> Metrics(48.dp, 180.dp, 320.dp, 2)
    else -> Metrics(64.dp, 210.dp, 380.dp, 3)
}

/**
 * Home page of design "Overview": a large card for the last started item (with the next ones
 * beside it on wide windows), then rows: continue watching, next up, new per library.
 */
@Composable
fun HomeScreen(app: AppState, page: Page.Home) {
    HomeRemovalError(app)
    val s = LocalStrings.current
    LaunchedEffect(app.refreshTick) { page.rows.refresh() }
    when (val state = page.rows.state) {
        Load.Loading, is Load.Failed -> HomeOffline(app, page, state as? Load.Failed)
        is Load.Ready -> BoxWithConstraints(Modifier.fillMaxSize()) {
            val m = metricsFor(maxWidth)
            val owner = app.session?.key ?: return@BoxWithConstraints
            val arrangement = rememberHomeArrangement(app, page, owner)
            val index = state.value.associateBy { it.rowId }
            val ordered = HomeRows.order(index.keys.toList(), arrangement.order).mapNotNull(index::get)
            val rows = ordered.filterNot { it.rowId in arrangement.hidden }
            val resume = rows.firstOrNull { it.kind == HomeRow.Kind.RESUME }?.items.orEmpty()
            LazyColumn(state = page.list, modifier = Modifier.fillMaxSize()) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(start = m.margin, end = m.margin, top = 20.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("ChiliFin", fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        DiscoverHomeEntry(onOpen = { app.openDiscover() })
                        CustomizeHomeButton(arrangement, ordered)
                    }
                }
                // Jellyfin can return no latest titles when the viewer has seen the entire
                // library. Keep all libraries reachable without making another request.
                if (rows.none { it.items.isNotEmpty() }) {
                    val libraries = ordered.mapNotNull { it.library }.distinctBy { it.id }
                    if (libraries.isNotEmpty()) {
                        item {
                            ShelfRow(s.library, contentPadding = m.margin) {
                                items(libraries, key = { it.id }) { lib -> LibraryTile(app, lib, Modifier.width(m.wide)) }
                            }
                        }
                    }
                    val failure = rows.firstNotNullOfOrNull { it.error }
                    if (failure != null) {
                        item {
                            val scope = androidx.compose.runtime.rememberCoroutineScope()
                            ErrorBox(s.errorHome, failure, onRetry = { scope.launch { page.rows.reload() } })
                        }
                    } else if (libraries.isEmpty()) {
                        item { Text(s.nothingHere, Modifier.padding(m.margin)) }
                    }
                }
                if (resume.isNotEmpty()) {
                    item { Hero(app, resume, m) }
                }
                rows.forEach { row ->
                    val items = if (row.kind == HomeRow.Kind.RESUME) resume.drop(heroCount(m)) else row.items
                    if (items.isEmpty()) return@forEach
                    item(key = row.kind.name + (row.library?.id ?: "")) {
                        val title = row.title(s)
                        val lib = row.library
                        ShelfRow(title, action = if (lib != null) s.all else null, onAction = lib?.let { { app.openLibrary(it) } }, contentPadding = m.margin) {
                            items(items, key = { it.id }) { item -> HomeCard(app, row.kind, item, m, lib?.type) }
                        }
                    }
                }
                item { Spacer(Modifier.height(40.dp)) }
            }
        }
    }
}

/** True when a card in a home row should use a landscape 16:9 frame instead of a 2:3 poster. */
internal fun homeCardIsWide(rowKind: HomeRow.Kind, item: MediaItem, libraryType: LibraryType? = null): Boolean =
    rowKind != HomeRow.Kind.LATEST || item.kind == ItemKind.EPISODE ||
        usesVideoThumbnail(item.kind.name) || libraryType == LibraryType.HOME_VIDEOS

@Composable
private fun HomeCard(app: AppState, kind: HomeRow.Kind, item: MediaItem, m: Metrics, libraryType: LibraryType? = null) {
    val s = LocalStrings.current
    val urls = app.images ?: return
    val playable = item.isPlayable
    if (!homeCardIsWide(kind, item, libraryType)) {
        PosterCard(item, urls.card(item, 400), m.poster, onOpen = { app.open(item, libraryType) }, onPlay = if (playable) ({ app.play(item) }) else null)
    } else {
        val title = if (item.kind == ItemKind.EPISODE) item.seriesName ?: item.name else item.name
        val sub = when {
            item.kind == ItemKind.EPISODE -> s.metaLine(item) + " · " + item.name
            item.kind == ItemKind.FOLDER -> s.browse.folder
            else -> s.metaLine(item).ifBlank { null }
        }
        val fitImage = landscapeImage(item)?.wide == false
        Box {
            WideCard(
                item, urls.landscape(item, 640), m.wide, title, sub,
                onOpen = { app.open(item, libraryType) }, onPlay = if (playable) ({ app.play(item) }) else null, fitImage = fitImage,
            )
            if (kind != HomeRow.Kind.LATEST) {
                HomeRemoveButton(app, item, kind == HomeRow.Kind.NEXT_UP, Modifier.align(Alignment.TopEnd))
            }
        }
    }
}

private const val HERO_LIST = 4

/** How many started items the large card and its list show. */
private fun heroCount(m: Metrics) = if (m.columns >= 2) 1 + HERO_LIST else 1

/** The large "continue watching" card; on wide windows the next started items as a list beside it. */
@Composable
private fun Hero(app: AppState, resume: List<MediaItem>, m: Metrics) {
    val s = LocalStrings.current
    val urls = app.images ?: return
    val first = resume.first()
    Row(Modifier.fillMaxWidth().padding(horizontal = m.margin, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(
            Modifier.weight(1.6f).height(if (m.columns >= 2) 360.dp else 300.dp).clip(RoundedCornerShape(16.dp))
                .clickable { app.open(first) }.pointerHoverIcon(PointerIcon.Hand),
        ) {
            NetImage(
                urls.backdrop(first, 1600) ?: urls.landscape(first, 1280),
                Modifier.fillMaxSize(),
                fallback = { ImageFallback(fallbackIcon(first.kind), Modifier.fillMaxSize(), iconSize = 56.dp) },
            )
            Box(Modifier.fillMaxSize().background(bottomScrim))
            Column(Modifier.align(Alignment.BottomStart).padding(24.dp).fillMaxWidth(0.8f)) {
                Text(s.continueWatching.uppercase(), color = ChillColors.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.5.sp)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (first.kind == ItemKind.EPISODE) "${first.seriesName}: ${first.name}" else first.name,
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(s.metaLine(first), color = ChillColors.text2, fontSize = 14.sp)
                progressOf(first)?.let { Spacer(Modifier.height(10.dp)); ProgressLine(it, Modifier.width(260.dp)) }
            }
            HomeRemoveButton(app, first, false, Modifier.align(Alignment.TopEnd).padding(10.dp))
            FilledIconButton(
                onClick = { app.play(first) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(24.dp).size(64.dp).pointerHoverIcon(PointerIcon.Hand),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = ChillColors.accent, contentColor = ChillColors.onAccent),
            ) { Icon(ChillIcons.Play, s.resume, Modifier.size(36.dp)) }
        }
        if (m.columns >= 2 && resume.size > 1) {
            Column(Modifier.weight(1f).height(360.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                resume.drop(1).take(HERO_LIST).forEach { item -> ResumeListEntry(app, item) }
            }
        }
    }
}

/** One line of the "continue watching" list next to the large card. */
@Composable
private fun ResumeListEntry(app: AppState, item: MediaItem) {
    val s = LocalStrings.current
    val urls = app.images ?: return
    Row(
        Modifier.fillMaxWidth().height(78.dp).clip(RoundedCornerShape(10.dp)).clickable { app.open(item) }
            .pointerHoverIcon(PointerIcon.Hand).background(ChillColors.surface).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NetImage(
            urls.landscape(item, 320),
            Modifier.width(110.dp).height(62.dp).clip(RoundedCornerShape(8.dp)),
            fallback = { ImageFallback(fallbackIcon(item.kind), Modifier.fillMaxSize(), iconSize = 24.dp) },
        )
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(if (item.kind == ItemKind.EPISODE) item.seriesName ?: item.name else item.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(s.metaLine(item), color = ChillColors.text2, fontSize = 12.sp, maxLines = 1)
            progressOf(item)?.let { Spacer(Modifier.height(6.dp)); ProgressLine(it) }
        }
        HomeRemoveButton(app, item, false)
        FilledIconButton(
            onClick = { app.play(item) }, modifier = Modifier.size(40.dp).pointerHoverIcon(PointerIcon.Hand),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = ChillColors.surface2, contentColor = ChillColors.text),
        ) { Icon(ChillIcons.Play, s.resume, Modifier.size(22.dp)) }
    }
}
