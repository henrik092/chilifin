package app.chilifin.desktop.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.ui.AppState
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.Load
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.Page
import app.chilifin.desktop.ui.Strings
import app.chilifin.desktop.ui.components.ArtImage
import app.chilifin.desktop.ui.components.ErrorBox
import app.chilifin.desktop.ui.components.ImageFallback
import app.chilifin.desktop.ui.components.Loading
import app.chilifin.desktop.ui.components.PageHeader
import app.chilifin.desktop.ui.components.ProgressLine
import app.chilifin.desktop.ui.components.cardLines
import app.chilifin.desktop.ui.components.fallbackIcon
import app.chilifin.desktop.ui.components.minutesOf
import app.chilifin.desktop.ui.components.progressOf
import app.chilifin.player.usesVideoThumbnail
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.runCatchingCancellable
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** One day of the history: the items last played on [date], the latest first. */
data class HistoryDay(val date: LocalDate, val items: List<MediaItem>)

/**
 * Groups the history (sorted by last played, newest first) by the local day of [MediaItem.lastPlayed].
 * Items without a time are left out.
 */
fun groupHistoryByDay(items: List<MediaItem>): List<HistoryDay> =
    items.mapNotNull { item -> playedAt(item)?.let { it.toLocalDate() to item } }
        .groupBy({ it.first }, { it.second })
        .map { (day, list) -> HistoryDay(day, list) }
        .sortedByDescending { it.date }

fun playedAt(item: MediaItem): LocalDateTime? =
    item.lastPlayed?.let { runCatchingCancellable { LocalDateTime.parse(it) }.getOrNull() }

/** "Today", "Yesterday" or the weekday with the date (the year only when it is not this year). */
fun Strings.dayHeading(date: LocalDate, today: LocalDate): String = when (date) {
    today -> this.today
    today.minusDays(1) -> yesterday
    else -> day(date, withYear = date.year != today.year)
}

private val timeFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

internal fun Strings.historyTime(value: LocalDateTime): String = atTime(value.format(timeFormat.withLocale(lang.locale)))

/**
 * History page: everything played, also finished titles, grouped by day, the last played first.
 * A click opens the item, the play button plays it (from the saved position if there is one).
 */
@Composable
fun HistoryScreen(app: AppState, page: Page.History) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(app.refreshTick) { page.items.refresh() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val m = metricsFor(maxWidth)
        when (val state = page.items.state) {
            Load.Loading -> Loading()
            is Load.Failed -> ErrorBox(s.errorHistory, state.error, onRetry = { scope.launch { page.items.reload() } })
            is Load.Ready -> {
                val days = remember(state.value) { groupHistoryByDay(state.value) }
                val today = LocalDate.now()
                LazyColumn(state = page.list, modifier = Modifier.fillMaxSize()) {
                    item { PageHeader(s.history, onBack = null, horizontalPadding = m.margin) }
                    if (days.isEmpty()) {
                        item {
                            Text(s.historyEmpty, color = ChillColors.text2, modifier = Modifier.padding(horizontal = m.margin, vertical = 24.dp))
                        }
                    }
                    days.forEach { day ->
                        item(key = "d" + day.date) {
                            Text(
                                s.dayHeading(day.date, today),
                                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(start = m.margin, end = m.margin, top = 20.dp, bottom = 8.dp),
                            )
                        }
                        items(day.items, key = { "i" + day.date + it.id }) { item ->
                            Box(Modifier.padding(horizontal = m.margin, vertical = 4.dp)) { HistoryEntry(app, item) }
                        }
                    }
                    item { Spacer(Modifier.height(40.dp)) }
                }
            }
        }
    }
}

@Composable
private fun HistoryEntry(app: AppState, item: MediaItem) {
    val s = LocalStrings.current
    val urls = app.images ?: return
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Row(
        Modifier.widthIn(max = 1100.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (hovered) ChillColors.surface2 else ChillColors.surface)
            .hoverable(hover).clickable { app.open(item) }.pointerHoverIcon(PointerIcon.Hand).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Standalone videos use a 16:9 thumbnail; movies and episodes keep their 2:3 poster
        // (episodes show their series or season poster, fitting a wide fallback instead of cropping).
        val videoThumb = usesVideoThumbnail(item.kind.name)
        val image = urls.card(item, if (videoThumb) 320 else 200)
        val thumbModifier = if (videoThumb) {
            Modifier.width(120.dp).aspectRatio(16f / 9f)
        } else {
            Modifier.width(64.dp).aspectRatio(2f / 3f)
        }
        Box(thumbModifier.clip(RoundedCornerShape(8.dp))) {
            ArtImage(
                image?.url,
                fit = if (videoThumb) image != null && !image.wide else image?.wide == true,
                modifier = Modifier.fillMaxSize(),
                fallback = { ImageFallback(fallbackIcon(item.kind), Modifier.fillMaxSize(), iconSize = 24.dp) },
            )
            progressOf(item)?.let { ProgressLine(it, Modifier.align(Alignment.BottomCenter).padding(4.dp)) }
        }
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            val (title, second) = s.cardLines(item)
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!second.isNullOrBlank()) Text(second, color = ChillColors.text2, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            HistoryStatus(item, s)
        }
        playedAt(item)?.let {
            Text(s.historyTime(it), color = ChillColors.text2, fontSize = 13.sp, modifier = Modifier.padding(end = 12.dp))
        }
        if (item.isPlayable) {
            FilledIconButton(
                onClick = { app.play(item) }, modifier = Modifier.size(40.dp).pointerHoverIcon(PointerIcon.Hand),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = ChillColors.surface2, contentColor = ChillColors.text),
            ) { Icon(ChillIcons.Play, s.play, Modifier.size(22.dp)) }
        }
    }
}

/** "Watched" with a check mark, or the time left of a started item. */
@Composable
private fun HistoryStatus(item: MediaItem, s: Strings) {
    val remaining = item.remainingTicks
    when {
        remaining != null -> Text(s.minutesLeft(minutesOf(remaining)), color = ChillColors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        item.played -> Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(16.dp).background(ChillColors.accent, CircleShape), contentAlignment = Alignment.Center) {
                Icon(ChillIcons.Check, null, tint = ChillColors.onAccent, modifier = Modifier.size(12.dp))
            }
            Spacer(Modifier.width(6.dp))
            Text(s.watched, color = ChillColors.text2, fontSize = 12.sp)
        }
        else -> Unit
    }
}
