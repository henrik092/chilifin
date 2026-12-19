package app.chilifin.desktop.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.player.chapterTitle
import app.chilifin.desktop.player.formatTime
import app.chilifin.desktop.player.playerOptionStrings
import app.chilifin.desktop.ui.AppState
import app.chilifin.desktop.ui.BrowseIcons
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.Strings
import app.chilifin.desktop.ui.components.HoverPlayButton
import app.chilifin.desktop.ui.components.ImageFallback
import app.chilifin.desktop.ui.components.NetImage
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.model.ticksToSeconds
import app.chilifin.shared.playback.indexAt

/** Compact fact line of a standalone video: year, exact duration, age and community rating. */
internal fun Strings.videoMeta(item: MediaItem): String = listOfNotNull(
    item.productionYear?.toString(),
    item.runTimeTicks?.takeIf { it > 0 }?.let { formatTime(ticksToSeconds(it), lang.locale) },
    shortRating(item.officialRating),
    item.communityRating?.let { "★ %.1f".format(lang.locale, it) },
).joinToString(" · ")

/** Index of the chapter the saved resume position falls into, or -1 when not started. */
internal fun activeChapterIndex(item: MediaItem): Int {
    if (!item.isResumable || item.chapters.isEmpty()) return -1
    return item.chapters.indexAt(ticksToSeconds(item.positionTicks))
}

/**
 * Directly selectable chapters of a standalone video, with timestamps and thumbnails when the
 * server has chapter images (or compact tiles when it does not). Clicking a chapter starts
 * playback at its timestamp while keeping any selected version and tracks.
 */
@Composable
internal fun VideoChaptersSection(
    app: AppState,
    item: MediaItem,
    choice: StartChoiceState?,
    margin: Dp,
) {
    val chapters = item.chapters
    if (chapters.isEmpty()) return
    val s = LocalStrings.current
    val o = playerOptionStrings(s.code)
    val urls = app.images
    val active = activeChapterIndex(item)
    val hasImages = chapters.any { it.imageTag != null }
    Column(Modifier.fillMaxWidth().padding(horizontal = margin, vertical = 20.dp)) {
        Text(o.chapters, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            chapters.forEachIndexed { index, chapter ->
                val title = chapterTitle(chapters, index, o)
                val timestamp = formatTime(chapter.startSeconds, s.lang.locale)
                val onPick = { app.play(item, startSeconds = chapter.startSeconds, choice = choice?.choice) }
                if (hasImages) {
                    ChapterThumbnailCard(
                        imageUrl = urls?.chapter(item.id, chapter, 360),
                        title = title,
                        timestamp = timestamp,
                        active = index == active,
                        onClick = onPick,
                    )
                } else {
                    ChapterCompactCard(
                        title = title,
                        timestamp = timestamp,
                        active = index == active,
                        onClick = onPick,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChapterThumbnailCard(
    imageUrl: String?,
    title: String,
    timestamp: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val highlight = hovered || active
    Column(
        Modifier.width(220.dp).hoverable(hover).clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick).pointerHoverIcon(PointerIcon.Hand),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp))
                .then(if (highlight) Modifier.border(2.dp, ChillColors.accent, RoundedCornerShape(10.dp)) else Modifier),
        ) {
            NetImage(
                imageUrl,
                Modifier.fillMaxSize(),
                fallback = { ImageFallback(BrowseIcons.Video, Modifier.fillMaxSize(), iconSize = 26.dp) },
            )
            HoverPlayButton(hovered, onClick, Modifier.align(Alignment.Center), size = 38.dp)
            Box(
                Modifier.align(Alignment.BottomEnd).padding(6.dp)
                    .background(Color(0xD9101318), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    timestamp,
                    color = if (active) ChillColors.accent else ChillColors.text,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        Text(
            title,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = if (active) ChillColors.accent else ChillColors.text,
            modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
        )
    }
}

@Composable
private fun ChapterCompactCard(
    title: String,
    timestamp: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val borderColor = when {
        active -> ChillColors.accent
        hovered -> ChillColors.accent.copy(alpha = 0.7f)
        else -> ChillColors.line
    }
    Row(
        Modifier.widthIn(min = 210.dp, max = 300.dp).hoverable(hover)
            .clip(RoundedCornerShape(10.dp))
            .background(if (hovered) ChillColors.surface2 else ChillColors.surface)
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick).pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            ChillIcons.Play,
            contentDescription = null,
            tint = if (active || hovered) ChillColors.accent else ChillColors.text2,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                color = if (active) ChillColors.accent else ChillColors.text,
            )
            Text(timestamp, color = ChillColors.text2, fontSize = 12.sp)
        }
    }
}
