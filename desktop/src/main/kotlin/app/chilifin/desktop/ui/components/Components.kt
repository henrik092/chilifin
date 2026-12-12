package app.chilifin.desktop.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.Strings
import app.chilifin.shared.model.CardImage
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.model.TICKS_PER_SECOND
import coil3.compose.AsyncImage
import coil3.compose.rememberAsyncImagePainter
import kotlinx.coroutines.launch

/** Image from the server with a dark placeholder; [url] null shows only the placeholder. */
@Composable
fun NetImage(url: String?, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    Box(modifier.background(ChillColors.surface2)) {
        if (url != null) {
            AsyncImage(model = url, contentDescription = null, contentScale = contentScale, modifier = Modifier.fillMaxSize())
        }
    }
}

/**
 * Card image in a box of any shape. A picture of the box's own shape fills it ([fit] false); a
 * picture of another shape ([fit] true) is shown whole and undistorted over a blurred, darkened
 * copy of itself, so nothing important is cut off and the box has no empty bars.
 */
@Composable
fun ArtImage(url: String?, fit: Boolean, modifier: Modifier = Modifier) {
    if (url == null || !fit) {
        NetImage(url, modifier)
        return
    }
    Box(modifier.background(ChillColors.surface2)) {
        val painter = rememberAsyncImagePainter(url)
        Image(painter, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().blur(18.dp))
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
        Image(painter, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
    }
}

/** Title and second line of a card: series, then "S1 · E3 · Episode title"; else name and year. */
fun Strings.cardLines(item: MediaItem): Pair<String, String?> {
    if (item.kind != ItemKind.EPISODE) return item.name to item.productionYear?.toString()
    val series = item.seriesName?.takeIf { it.isNotBlank() }
    val season = item.parentIndexNumber
    val episode = item.indexNumber
    val number = when {
        season != null && episode != null -> seasonEpisode(season, episode)
        episode != null -> episodeShort(episode)
        else -> null
    }
    if (series == null) return item.name to number
    // Do not repeat the series name when the episode has no title of its own.
    val episodeTitle = item.name.takeIf { it.isNotBlank() && !it.equals(series, ignoreCase = true) }
    return series to listOfNotNull(number, episodeTitle).joinToString(" · ").ifEmpty { null }
}

/** Shared share of [item], null if not started. */
fun progressOf(item: MediaItem): Float? {
    // A watched item that is being watched again has a position and shows it.
    if (item.played && item.positionTicks <= 0) return null
    item.playedPercentage?.let { if (it > 0) return (it / 100).toFloat() }
    val total = item.runTimeTicks ?: return null
    if (item.positionTicks <= 0 || total <= 0) return null
    return (item.positionTicks.toFloat() / total).coerceIn(0f, 1f)
}

fun minutesOf(ticks: Long): Int = (ticks / TICKS_PER_SECOND / 60).toInt().coerceAtLeast(1)

/** "1 h 52 min" or "24 min". */
fun Strings.duration(ticks: Long?): String? {
    if (ticks == null || ticks <= 0) return null
    val m = minutesOf(ticks)
    return if (m >= 60) durationHoursMinutes(m / 60, m % 60) else durationMinutes(m)
}

/** "S1 · E3 · 14 min left" for episodes, "2019 · 1 h 52 min" otherwise. */
fun Strings.metaLine(item: MediaItem): String {
    val parts = mutableListOf<String>()
    if (item.kind == ItemKind.EPISODE) {
        val s = item.parentIndexNumber
        val e = item.indexNumber
        when {
            s != null && e != null -> parts += seasonEpisode(s, e)
            e != null -> parts += episodeShort(e)
        }
    } else {
        item.productionYear?.let { parts += it.toString() }
    }
    val remaining = item.remainingTicks
    if (remaining != null) parts += minutesLeft(minutesOf(remaining))
    else duration(item.runTimeTicks)?.let { parts += it }
    return parts.joinToString(" · ")
}

/** Thin progress bar in the accent color. */
@Composable
fun ProgressLine(progress: Float, modifier: Modifier = Modifier) {
    LinearProgressIndicator(
        progress = { progress },
        modifier = modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
        color = MaterialTheme.colorScheme.primary,
        trackColor = Color.White.copy(alpha = 0.18f),
        drawStopIndicator = {},
        gapSize = 0.dp,
    )
}

/** Watched mark in the corner of a card. */
@Composable
fun BoxScope.WatchedBadge(item: MediaItem) {
    if (!item.played && (item.unplayedCount ?: 1) > 0) return
    Box(
        Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).background(ChillColors.accent, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(ChillIcons.Check, null, tint = ChillColors.onAccent, modifier = Modifier.size(16.dp))
    }
}

/** Round play button that appears on hovered cards. */
@Composable
fun HoverPlayButton(visible: Boolean, onPlay: () -> Unit, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        FilledIconButton(
            onClick = onPlay,
            modifier = Modifier.size(size).pointerHoverIcon(PointerIcon.Hand),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = ChillColors.accent, contentColor = ChillColors.onAccent),
        ) { Icon(ChillIcons.Play, LocalStrings.current.play, modifier = Modifier.size(size * 0.55f)) }
    }
}

/**
 * Portrait card: poster, title, a second line. Click opens, the play button on hover plays
 * (only for playable items).
 */
@Composable
fun PosterCard(
    item: MediaItem,
    image: CardImage?,
    /** null: as wide as the grid cell. */
    width: Dp?,
    onOpen: () -> Unit,
    onPlay: (() -> Unit)?,
    subtitle: String? = null,
) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Column(
        (if (width != null) Modifier.width(width) else Modifier.fillMaxWidth()).hoverable(hover).clip(RoundedCornerShape(10.dp)).clickable(onClick = onOpen)
            .pointerHoverIcon(PointerIcon.Hand),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp))
                .then(if (hovered) Modifier.border(2.dp, ChillColors.accent, RoundedCornerShape(10.dp)) else Modifier),
        ) {
            ArtImage(image?.url, fit = image?.wide == true, modifier = Modifier.fillMaxSize())
            WatchedBadge(item)
            progressOf(item)?.let { ProgressLine(it, Modifier.align(Alignment.BottomCenter).padding(6.dp)) }
            if (onPlay != null) HoverPlayButton(hovered, onPlay, Modifier.align(Alignment.Center))
        }
        val (title, defaultSecond) = LocalStrings.current.cardLines(item)
        Text(
            title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
        )
        val second = subtitle ?: defaultSecond
        if (second != null) {
            Text(second, maxLines = 1, overflow = TextOverflow.Ellipsis, color = ChillColors.text2, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 2.dp))
        }
    }
}

/** Landscape card (16:9) with title and meta line below, used for episodes and "continue watching". */
@Composable
fun WideCard(
    item: MediaItem,
    imageUrl: String?,
    /** null: as wide as the grid cell. */
    width: Dp?,
    title: String,
    subtitle: String?,
    onOpen: () -> Unit,
    onPlay: (() -> Unit)?,
    /** The picture is not landscape: show it whole instead of cropping it to 16:9. */
    fitImage: Boolean = false,
) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Column((if (width != null) Modifier.width(width) else Modifier.fillMaxWidth()).hoverable(hover).clip(RoundedCornerShape(10.dp)).clickable(onClick = onOpen).pointerHoverIcon(PointerIcon.Hand)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp))
                .then(if (hovered) Modifier.border(2.dp, ChillColors.accent, RoundedCornerShape(10.dp)) else Modifier),
        ) {
            ArtImage(imageUrl, fit = fitImage, modifier = Modifier.fillMaxSize())
            WatchedBadge(item)
            progressOf(item)?.let { ProgressLine(it, Modifier.align(Alignment.BottomCenter).padding(8.dp)) }
            if (onPlay != null) HoverPlayButton(hovered, onPlay, Modifier.align(Alignment.Center))
        }
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp, start = 2.dp))
        if (subtitle != null) Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, color = ChillColors.text2, fontSize = 12.sp, modifier = Modifier.padding(start = 2.dp))
    }
}

/**
 * A titled horizontal row. Mouse wheels scroll vertically, so the row gets arrow buttons on
 * hover; touchpads and Shift+wheel scroll it directly.
 */
@Composable
fun ShelfRow(
    title: String,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    contentPadding: Dp,
    itemSpacing: Dp = 14.dp,
    content: LazyListScope.() -> Unit,
) {
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Column(Modifier.fillMaxWidth().padding(top = 18.dp).hoverable(hover)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = contentPadding), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (action != null && onAction != null) TextButton(onClick = onAction) { Text(action) }
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth()) {
            LazyRow(
                state = state,
                contentPadding = PaddingValues(horizontal = contentPadding),
                horizontalArrangement = Arrangement.spacedBy(itemSpacing),
                content = content,
            )
            val canBack = state.canScrollBackward
            val canForward = state.canScrollForward
            RowArrow(hovered && canBack, ChillIcons.ChevronLeft, Modifier.align(Alignment.CenterStart).padding(start = 4.dp)) {
                scope.launch { state.animateScrollBy(-state.layoutInfo.viewportSize.width * 0.8f) }
            }
            RowArrow(hovered && canForward, ChillIcons.ChevronRight, Modifier.align(Alignment.CenterEnd).padding(end = 4.dp)) {
                scope.launch { state.animateScrollBy(state.layoutInfo.viewportSize.width * 0.8f) }
            }
        }
    }
}

@Composable
private fun RowArrow(visible: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        FilledIconButton(
            onClick = onClick,
            modifier = Modifier.size(44.dp).pointerHoverIcon(PointerIcon.Hand),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xE6171A1F), contentColor = Color.White),
        ) { Icon(icon, null) }
    }
}

@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

/** Own message, the raw error as a small second line, and "Try again". */
@Composable
fun ErrorBox(text: String, error: Throwable?, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
        val detail = error?.message ?: error?.toString()
        if (!detail.isNullOrBlank()) {
            Text(detail, color = ChillColors.text2, fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 3, modifier = Modifier.padding(top = 6.dp))
        }
        if (onRetry != null) {
            Spacer(Modifier.height(16.dp))
            Button(onClick = onRetry) { Text(LocalStrings.current.tryAgain) }
        }
    }
}

/** Page header with a back arrow. */
@Composable
fun PageHeader(title: String, onBack: (() -> Unit)?, horizontalPadding: Dp, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(start = horizontalPadding - 8.dp, end = horizontalPadding, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            androidx.compose.material3.IconButton(onClick = onBack) { Icon(ChillIcons.Back, LocalStrings.current.back) }
            Spacer(Modifier.width(4.dp))
        } else {
            Spacer(Modifier.width(8.dp))
        }
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        trailing()
    }
}

/** Dark gradient from transparent to the background, for text over images. */
val bottomScrim: Brush
    @Composable get() {
        val background = ChillColors.background
        return remember(background) {
            Brush.verticalGradient(0f to Color.Transparent, 0.55f to background.copy(alpha = 0.6f), 1f to background)
        }
    }

val leftScrim: Brush
    @Composable get() {
        val background = ChillColors.background
        return remember(background) {
            Brush.horizontalGradient(0f to background, 0.5f to background.copy(alpha = 0.8f), 1f to Color.Transparent)
        }
    }

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = if (selected) ChillColors.accent else ChillColors.surface2,
        contentColor = if (selected) ChillColors.onAccent else ChillColors.text,
        modifier = Modifier.pointerHoverIcon(PointerIcon.Hand),
    ) {
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp))
    }
}

/** Unused height filler that keeps the last row clear of the window edge. */
@Composable
fun BottomSpace() = Spacer(Modifier.height(32.dp).fillMaxHeight())
