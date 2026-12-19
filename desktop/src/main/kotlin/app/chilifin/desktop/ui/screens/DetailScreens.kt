package app.chilifin.desktop.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import app.chilifin.desktop.remote.LocalDesktopRemote
import app.chilifin.desktop.offline.DownloadButton
import app.chilifin.desktop.offline.DownloadIconButton
import app.chilifin.desktop.offline.SeasonDownloadButton
import app.chilifin.desktop.remote.PlayOnTargetButton
import app.chilifin.desktop.ui.Tab
import app.chilifin.desktop.ui.AppState
import app.chilifin.desktop.ui.BrowseIcons
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.FavoriteSave
import app.chilifin.desktop.ui.Load
import app.chilifin.desktop.ui.Loader
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.Page
import app.chilifin.desktop.ui.Strings
import app.chilifin.desktop.ui.browse
import app.chilifin.desktop.ui.components.ArtImage
import app.chilifin.desktop.ui.components.Chip
import app.chilifin.desktop.ui.components.metaLine
import app.chilifin.desktop.ui.components.ErrorBox
import app.chilifin.desktop.ui.components.HoverPlayButton
import app.chilifin.desktop.ui.components.ImageFallback
import app.chilifin.desktop.ui.components.Loading
import app.chilifin.desktop.ui.components.NetImage
import app.chilifin.desktop.ui.components.ProgressLine
import app.chilifin.desktop.ui.components.WatchedBadge
import app.chilifin.desktop.ui.components.bottomScrim
import app.chilifin.desktop.ui.components.duration
import app.chilifin.desktop.ui.components.fallbackIcon
import app.chilifin.desktop.ui.components.minutesOf
import app.chilifin.desktop.ui.components.progressOf
import app.chilifin.player.usesVideoThumbnail
import app.chilifin.shared.browse.firstRegularSeason
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import kotlinx.coroutines.launch

/** Backdrop across the top of a detail page, fading into the background. */
@Composable
private fun Backdrop(url: String?, height: Dp) {
    if (url == null) return
    Box(Modifier.fillMaxWidth().height(height)) {
        NetImage(url, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(bottomScrim))
    }
}

@Composable
private fun BackButton(app: AppState, modifier: Modifier = Modifier) {
    androidx.compose.material3.FilledIconButton(
        onClick = { app.back() },
        modifier = modifier.padding(12.dp).size(44.dp).pointerHoverIcon(PointerIcon.Hand),
        colors = androidx.compose.material3.IconButtonDefaults.filledIconButtonColors(
            containerColor = androidx.compose.ui.graphics.Color(0xF21A1D22), contentColor = ChillColors.text,
        ),
    ) { Icon(ChillIcons.Back, LocalStrings.current.back) }
}

private fun Strings.movieMeta(item: MediaItem): String = listOfNotNull(
    item.productionYear?.toString(),
    duration(item.runTimeTicks),
    shortRating(item.officialRating),
    item.communityRating?.let { "★ %.1f".format(lang.locale, it) },
).joinToString(" · ")

/**
 * Age rating as one short value: metadata often holds several variants ("DE:FSK 0 / DE:FSK-0")
 * and a country prefix; the first variant without the prefix is enough.
 */
internal fun shortRating(rating: String?): String? =
    rating?.split('/')?.firstOrNull()?.trim()?.substringAfter(':')?.trim()?.takeIf { it.isNotEmpty() }

/** Movie (or other single video): backdrop, poster/thumbnail, facts, play/resume, chapters or extras. */
@Composable
fun MovieScreen(app: AppState, page: Page.Movie) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val knownKind = page.item.value?.kind ?: page.kind
    val standaloneVideo = usesVideoThumbnail(knownKind?.name)
    // Reload the title even after an uncertain write. Standalone videos skip movie extras and cast.
    LaunchedEffect(page, app.refreshTick) { page.item.refresh() }
    LaunchedEffect(page, standaloneVideo, app.refreshTick) {
        if (!standaloneVideo) page.refreshExtras(app.playbackTick)
    }
    when (val st = page.item.state) {
        Load.Loading -> Box(Modifier.fillMaxSize()) { Loading(); BackButton(app) }
        is Load.Failed -> Box(Modifier.fillMaxSize()) {
            val errorLabel = if (standaloneVideo) s.browse.errorVideo else s.errorMovie
            ErrorBox(errorLabel, st.error, onRetry = { scope.launch { page.item.reload() } }); BackButton(app)
        }
        is Load.Ready -> BoxWithConstraints(Modifier.fillMaxSize()) {
            val m = metricsFor(maxWidth)
            val item = st.value
            val urls = app.images ?: return@BoxWithConstraints
            val wide = maxWidth >= 900.dp
            val backdrop = urls.backdrop(item, 1920)
            val videoThumb = usesVideoThumbnail(item.kind.name)
            val choice = rememberStartChoice(app, page)
            Column(Modifier.fillMaxSize().verticalScroll(page.scroll)) {
                if (videoThumb) {
                    StandaloneVideoHeader(app, item, choice, backdrop, m.margin, this@BoxWithConstraints.maxWidth)
                    item.overview?.takeIf { it.isNotBlank() }?.let { overview ->
                        Text(
                            overview,
                            color = ChillColors.text,
                            lineHeight = 22.sp,
                            modifier = Modifier.padding(start = m.margin, end = m.margin, top = 20.dp).widthIn(max = 900.dp),
                        )
                    }
                    VideoChaptersSection(app, item, choice, m.margin)
                } else {
                    Box {
                        Backdrop(backdrop, if (wide) 420.dp else 260.dp)
                        Row(
                            Modifier.padding(start = m.margin, end = m.margin, top = if (backdrop != null) (if (wide) 220.dp else 140.dp) else 72.dp),
                            horizontalArrangement = Arrangement.spacedBy(28.dp),
                        ) {
                            if (item.kind != ItemKind.EPISODE) {
                                NetImage(
                                    urls.poster(item, 500),
                                    Modifier.width(if (wide) 240.dp else 160.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(14.dp)),
                                    fallback = { ImageFallback(fallbackIcon(item.kind), Modifier.fillMaxSize(), iconSize = 48.dp) },
                                )
                            }
                            Column(Modifier.weight(1f).padding(top = if (wide) 120.dp else 60.dp)) {
                                if (item.kind == ItemKind.EPISODE) {
                                    Text(listOfNotNull(item.seriesName, s.metaLine(item)).joinToString(" · "), color = ChillColors.accent)
                                }
                                Text(item.name, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(6.dp))
                                val meta = s.movieMeta(item)
                                if (meta.isNotEmpty()) Text(meta, color = ChillColors.text2)
                                if (item.genres.isNotEmpty()) Text(item.genres.joinToString(" · "), color = ChillColors.text2, fontSize = 13.sp)
                                Spacer(Modifier.height(18.dp))
                                PlayButtons(app, item, choice)
                                choice?.let { StartChoicePicker(app, item, it) }
                            }
                        }
                        BackButton(app)
                    }
                    Text(
                        item.overview ?: s.noDescription,
                        color = if (item.overview != null) ChillColors.text else ChillColors.text2,
                        lineHeight = 22.sp,
                        modifier = Modifier.padding(horizontal = m.margin, vertical = 24.dp).widthIn(max = 900.dp),
                    )
                    CastRow(app, page.cast, page.itemId, m.margin, m.poster * 0.8f)
                    DetailExtrasRows(app, page, m.margin, m.poster, m.wide)
                }
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

/** Lean header for standalone videos: 16:9 preview with progress/fallback, facts and play actions. */
@Composable
private fun StandaloneVideoHeader(
    app: AppState,
    item: MediaItem,
    choice: StartChoiceState?,
    backdrop: String?,
    margin: Dp,
    maxWidth: Dp,
) {
    val s = LocalStrings.current
    val urls = app.images ?: return
    val wide = maxWidth >= 900.dp
    val sideBySide = maxWidth >= 700.dp
    val image = urls.card(item, 720)
    val preview: @Composable (Modifier) -> Unit = { modifier ->
        val hover = remember { MutableInteractionSource() }
        val hovered by hover.collectIsHoveredAsState()
        val play = { app.play(item, choice = choice?.choice) }
        Box(
            modifier.aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp))
                .hoverable(hover).clickable(onClick = play).pointerHoverIcon(PointerIcon.Hand),
        ) {
            ArtImage(
                image?.url,
                fit = image != null && !image.wide,
                modifier = Modifier.fillMaxSize(),
                fallback = { ImageFallback(BrowseIcons.Video, Modifier.fillMaxSize(), iconSize = 48.dp) },
            )
            WatchedBadge(item)
            progressOf(item)?.let { ProgressLine(it, Modifier.align(Alignment.BottomCenter).padding(8.dp)) }
            HoverPlayButton(hovered, play, Modifier.align(Alignment.Center), size = 52.dp)
        }
    }
    val details: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier) {
            Text(
                item.name,
                style = if (wide) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = s.videoMeta(item)
            if (meta.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(meta, color = ChillColors.text2)
            }
            if (item.genres.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(item.genres.joinToString(" · "), color = ChillColors.text2, fontSize = 13.sp)
            }
            Spacer(Modifier.height(16.dp))
            PlayButtons(app, item, choice, showProgressLine = false)
            choice?.let { StartChoicePicker(app, item, it) }
        }
    }
    Box {
        Backdrop(backdrop, if (wide) 240.dp else 180.dp)
        if (sideBySide) {
            Row(
                Modifier.padding(start = margin, end = margin, top = 72.dp),
                horizontalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                preview(Modifier.width(if (wide) 380.dp else 260.dp))
                details(Modifier.weight(1f))
            }
        } else {
            Column(
                Modifier.padding(start = margin, end = margin, top = 72.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                preview(Modifier.widthIn(max = 420.dp).fillMaxWidth())
                details(Modifier.fillMaxWidth())
            }
        }
        BackButton(app)
    }
}

/** "Resume" (with the remaining time) plus "Play from start", or just "Play". */
@Composable
private fun PlayButtons(
    app: AppState,
    item: MediaItem,
    choice: StartChoiceState? = null,
    showProgressLine: Boolean = true,
) {
    val s = LocalStrings.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { app.play(item, choice = choice?.choice) }, modifier = Modifier.height(48.dp).pointerHoverIcon(PointerIcon.Hand)) {
            Icon(ChillIcons.Play, null, Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            val rest = item.remainingTicks
            Text(if (item.isResumable && rest != null) "${s.resume} · ${s.minutesLeft(minutesOf(rest))}" else s.play, fontWeight = FontWeight.SemiBold)
        }
        if (item.isResumable) {
            OutlinedButton(onClick = { app.play(item, startSeconds = 0.0, choice = choice?.choice) }, modifier = Modifier.height(48.dp).pointerHoverIcon(PointerIcon.Hand)) {
                Text(s.playFromStart)
            }
        }
        PlayOnTargetButton(LocalDesktopRemote.current, item)
        if (item.isPlayable) FavoriteButton(app, item)
        WatchedButton(app, item)
        AddToPlaylistButton(app, item)
        app.session?.let { session ->
            val versions = choice?.options.orEmpty()
            DownloadButton(
                app.downloads, session, item.id,
                sourceId = choice?.selection?.version(versions)?.id?.takeIf { versions.size > 1 } ?: choice?.choice?.sourceId,
                versions = versions.associate { it.id to it.name },
            ) { app.selectTab(Tab.DOWNLOADS) }
        }
    }
    if (showProgressLine) {
        progressOf(item)?.let { Spacer(Modifier.height(12.dp)); ProgressLine(it, Modifier.width(300.dp)) }
    }
}

@Composable
internal fun FavoriteButton(app: AppState, item: MediaItem) {
    val s = LocalStrings.current
    val save = app.favoriteSave(item.id)
    Column {
        OutlinedButton(
            onClick = { app.setFavorite(item) },
            enabled = save != FavoriteSave.SAVING,
            modifier = Modifier.pointerHoverIcon(PointerIcon.Hand),
        ) {
            if (item.isFavorite && save != FavoriteSave.SAVING) {
                Icon(ChillIcons.Check, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(
                when {
                    save == FavoriteSave.SAVING -> s.savingFavorite
                    item.isFavorite -> s.removeFavorite
                    else -> s.addFavorite
                },
            )
        }
        if (save == FavoriteSave.FAILED) {
            Text(s.errorFavorite, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * Series: poster and facts, the play button for the next episode, season tabs and all episodes of
 * the selected season as a list. Wide windows put facts left and episodes right.
 */
@Composable
fun SeriesScreen(app: AppState, page: Page.Series) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    app.browse ?: return
    LaunchedEffect(page, app.refreshTick) {
        page.startRefresh()
        launch { page.series.refresh() }
        launch { page.toPlay.refresh() }
        page.seasons.refresh()
        val seasons = page.seasons.value.orEmpty()
        if (page.seasonId == null || seasons.none { it.id == page.seasonId }) {
            page.seasonId = (page.toPlay.value?.seasonId?.takeIf { id -> seasons.any { it.id == id } }) ?: firstRegularSeason(seasons)?.id
        }
        page.seasonId?.let { id -> page.episodes[id]?.refresh() }
    }
    LaunchedEffect(page, app.refreshTick) { page.refreshExtras(app.playbackTick) }
    val seasonId = page.seasonId
    val episodes = seasonId?.let { id -> page.episodesOf(id) }
    LaunchedEffect(seasonId) { episodes?.let { if (it.state !is Load.Ready) it.refresh() } }

    when (val st = page.series.state) {
        Load.Loading -> Box(Modifier.fillMaxSize()) { Loading(); BackButton(app) }
        is Load.Failed -> Box(Modifier.fillMaxSize()) {
            ErrorBox(s.errorShow, st.error, onRetry = { scope.launch { page.startRefresh(); page.series.reload(); page.seasons.reload(); page.toPlay.reload() } })
            BackButton(app)
        }
        is Load.Ready -> BoxWithConstraints(Modifier.fillMaxSize()) {
            val m = metricsFor(maxWidth)
            val series = st.value
            val urls = app.images ?: return@BoxWithConstraints
            val twoColumns = maxWidth >= 1100.dp
            val header: @Composable ColumnScope.() -> Unit = { SeriesHeader(app, page, series, twoColumns) }
            if (twoColumns) {
                Box(Modifier.fillMaxSize()) {
                    Backdrop(urls.backdrop(series, 1920), 460.dp)
                    Row(Modifier.fillMaxSize().padding(start = m.margin, end = m.margin), horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                        Column(Modifier.width(380.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 72.dp, bottom = 32.dp), content = header)
                        EpisodeColumn(app, page, episodes, Modifier.weight(1f), PaddingValues(top = 72.dp, bottom = 32.dp), m)
                    }
                    BackButton(app)
                }
            } else {
                Box(Modifier.fillMaxSize()) {
                    EpisodeColumn(app, page, episodes, Modifier.fillMaxSize(), PaddingValues(start = m.margin, end = m.margin, bottom = 32.dp), m) {
                        Box(Modifier.fillMaxWidth()) {
                            Backdrop(urls.backdrop(series, 1600), 260.dp)
                            Column(Modifier.padding(top = 120.dp), content = header)
                        }
                    }
                    BackButton(app)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.SeriesHeader(app: AppState, page: Page.Series, series: MediaItem, vertical: Boolean) {
    val s = LocalStrings.current
    val urls = app.images ?: return
    val seasons = page.seasons.value.orEmpty()
    val years = listOfNotNull(series.productionYear, series.endYear.takeIf { series.status != "Continuing" })
        .distinct().joinToString(" – ").let { if (series.status == "Continuing" && it.isNotEmpty()) "$it –" else it }
    val facts = listOfNotNull(
        years.ifBlank { null },
        series.genres.take(2).joinToString(", ").ifBlank { null },
        seasons.count { (it.indexNumber ?: 1) > 0 }.takeIf { it > 0 }?.let { s.seasons(it) },
    ).joinToString(" · ")
    val info: @Composable () -> Unit = {
        Column {
            Text(series.name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(facts, color = ChillColors.text2)
            Spacer(Modifier.height(16.dp))
            val next = page.toPlay.value
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (next != null) {
                    Button(onClick = { app.play(next) }, modifier = Modifier.height(48.dp).pointerHoverIcon(PointerIcon.Hand)) {
                        Icon(ChillIcons.Play, null, Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        val season = next.parentIndexNumber ?: 1
                        val ep = next.indexNumber ?: 1
                        Text(if (next.isResumable) s.resumeEpisode(season, ep) else s.playEpisode(season, ep), fontWeight = FontWeight.SemiBold)
                    }
                    PlayOnTargetButton(LocalDesktopRemote.current, next)
                } else if (page.toPlay.state is Load.Loading) {
                    CircularProgressIndicator(Modifier.size(28.dp))
                }
                FavoriteButton(app, series)
                GroupWatchedButton(app, series)
            }
        }
    }
    if (vertical) {
        NetImage(urls.poster(series, 600), Modifier.fillMaxWidth(0.75f).aspectRatio(2f / 3f).clip(RoundedCornerShape(14.dp)))
        Spacer(Modifier.height(20.dp))
        info()
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.Bottom) {
            NetImage(urls.poster(series, 400), Modifier.width(150.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)))
            info()
        }
    }
    if (series.overview != null) {
        Spacer(Modifier.height(16.dp))
        Text(series.overview!!, color = ChillColors.text2, lineHeight = 21.sp, maxLines = if (vertical) 12 else 4, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun EpisodeColumn(
    app: AppState,
    page: Page.Series,
    episodes: Loader<List<MediaItem>>?,
    modifier: Modifier,
    padding: PaddingValues,
    metrics: Metrics,
    header: (@Composable () -> Unit)? = null,
) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val seasons = page.seasons.value.orEmpty()
    LazyColumn(modifier, state = page.list, contentPadding = padding) {
        if (header != null) item { header() }
        item {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 20.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                seasons.forEach { season ->
                    Chip(
                        season.name.ifBlank { if (season.indexNumber == 0) s.specials else "${season.indexNumber}" },
                        selected = season.id == page.seasonId,
                        onClick = { page.seasonId = season.id },
                    )
                }
            }
        }
        page.seasonId?.let { id ->
            app.session?.let { session ->
                item(key = "download-$id") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SeasonDownloadButton(app.downloads, session, page.itemId, id)
                        seasons.find { it.id == id }?.let { GroupWatchedButton(app, it) }
                    }
                }
            }
        }
        when (val st = episodes?.state) {
            null, Load.Loading -> item { Box(Modifier.fillMaxWidth().height(200.dp)) { Loading() } }
            is Load.Failed -> item {
                Box(Modifier.fillMaxWidth().height(240.dp)) { ErrorBox(s.errorEpisodes, st.error, onRetry = { scope.launch { episodes.reload() } }) }
            }
            is Load.Ready -> if (st.value.isEmpty()) {
                item { Text(s.noEpisodes, color = ChillColors.text2, modifier = Modifier.padding(vertical = 24.dp)) }
            } else {
                items(st.value, key = { it.id }) { ep ->
                    EpisodeRow(app, ep)
                    HorizontalDivider()
                }
            }
        }
        // The column already has the page margin; the rows start flush with the episodes.
        item(key = "cast") { CastRow(app, page.cast, page.itemId, 0.dp, metrics.poster * 0.8f) }
        item(key = "extras") { DetailExtrasRows(app, page, 0.dp, metrics.poster, metrics.wide) }
    }
}

/** One episode: image with progress, "3. Title", duration or time left, description. Click plays. */
@Composable
private fun EpisodeRow(app: AppState, ep: MediaItem) {
    val s = LocalStrings.current
    val urls = app.images ?: return
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().hoverable(hover).clip(RoundedCornerShape(10.dp))
            .background(if (hovered) ChillColors.surface else androidx.compose.ui.graphics.Color.Transparent)
            .clickable { app.play(ep) }.pointerHoverIcon(PointerIcon.Hand).padding(vertical = 12.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(220.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp))) {
            NetImage(
                urls.landscape(ep, 480),
                Modifier.fillMaxSize(),
                fallback = { ImageFallback(fallbackIcon(ep.kind), Modifier.fillMaxSize(), iconSize = 32.dp) },
            )
            WatchedBadge(ep)
            progressOf(ep)?.let { ProgressLine(it, Modifier.align(Alignment.BottomCenter).padding(6.dp)) }
            HoverPlayButton(hovered, { app.play(ep) }, Modifier.align(Alignment.Center))
        }
        Column(Modifier.weight(1f).padding(start = 18.dp)) {
            Text(
                listOfNotNull(ep.indexNumber?.let { "$it." }, ep.name).joinToString(" "),
                fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val rest = ep.remainingTicks
            val meta = listOfNotNull(
                if (rest != null) s.minutesLeft(minutesOf(rest)) else s.duration(ep.runTimeTicks),
                if (ep.played) s.watched else null,
            ).joinToString(" · ")
            if (meta.isNotEmpty()) Text(meta, color = ChillColors.text2, fontSize = 13.sp)
            ep.overview?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, color = ChillColors.text2, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
            }
        }
        EpisodeDetailsButton(app, ep)
        app.session?.let { s -> DownloadIconButton(app.downloads, s, ep.id) { app.selectTab(Tab.DOWNLOADS) } }
        EpisodeWatchedToggle(app, ep)
    }
}
