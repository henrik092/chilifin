@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.chilifin.desktop.ui.screens

import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.ui.AppState
import app.chilifin.desktop.ui.BrowseIcons
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.Page
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.WatchedSave
import app.chilifin.desktop.ui.browse
import app.chilifin.desktop.ui.components.PosterCard
import app.chilifin.desktop.ui.components.ShelfRow
import app.chilifin.desktop.ui.components.WideCard
import app.chilifin.desktop.ui.components.duration
import app.chilifin.desktop.ui.components.metaLine
import app.chilifin.player.usesVideoThumbnail
import app.chilifin.shared.browse.DetailExtras
import app.chilifin.shared.browse.canMarkPlayed
import app.chilifin.shared.model.ImageUrls
import app.chilifin.shared.model.MediaItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
internal fun EpisodeDetailsButton(app: AppState, episode: MediaItem) {
    val label = LocalStrings.current.browse.episodeOptions
    TooltipArea(
        tooltip = {
            Surface(shape = RoundedCornerShape(6.dp), color = ChillColors.surface2, shadowElevation = 4.dp) {
                Text(label, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            }
        },
    ) {
        IconButton(
            onClick = { app.openEpisodeDetails(episode) },
            modifier = Modifier.size(40.dp).pointerHoverIcon(PointerIcon.Hand),
        ) { Icon(ChillIcons.Tune, label, tint = ChillColors.text2) }
    }
}

/** "Mark as watched" / "Mark as unwatched" on a movie or video page. Writes only on click. */
@Composable
internal fun WatchedButton(app: AppState, item: MediaItem) {
    if (!item.canMarkPlayed) return
    val b = LocalStrings.current.browse
    val save = app.watchedSave(item.id)
    Column {
        OutlinedButton(
            onClick = { app.toggleWatched(item) },
            enabled = save != WatchedSave.SAVING,
            modifier = Modifier.pointerHoverIcon(PointerIcon.Hand),
        ) {
            if (save != WatchedSave.SAVING) {
                Icon(if (item.played) BrowseIcons.CheckCircle else BrowseIcons.CheckCircleOutline, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(
                when {
                    save == WatchedSave.SAVING -> b.savingWatched
                    item.played -> b.markUnwatched
                    else -> b.markWatched
                },
            )
        }
        if (save == WatchedSave.FAILED) {
            Text(b.errorWatched, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * Small watched toggle at the end of an episode row: a filled check when watched, an outline
 * when not; a spinner while saving, red after a failure. The tooltip says what a click does.
 */
@Composable
internal fun EpisodeWatchedToggle(app: AppState, episode: MediaItem) {
    if (!episode.canMarkPlayed) return
    val b = LocalStrings.current.browse
    val save = app.watchedSave(episode.id)
    val label = when (save) {
        WatchedSave.SAVING -> b.savingWatched
        WatchedSave.FAILED -> b.errorWatched
        null -> if (episode.played) b.markUnwatched else b.markWatched
    }
    TooltipArea(
        tooltip = {
            Surface(shape = RoundedCornerShape(6.dp), color = ChillColors.surface2, shadowElevation = 4.dp) {
                Text(label, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            }
        },
    ) {
        IconButton(
            onClick = { app.toggleWatched(episode) },
            enabled = save != WatchedSave.SAVING,
            modifier = Modifier.size(40.dp).pointerHoverIcon(PointerIcon.Hand),
        ) {
            if (save == WatchedSave.SAVING) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                Icon(
                    if (episode.played) BrowseIcons.CheckCircle else BrowseIcons.CheckCircleOutline,
                    contentDescription = label,
                    tint = when {
                        save == WatchedSave.FAILED -> MaterialTheme.colorScheme.error
                        episode.played -> ChillColors.accent
                        else -> ChillColors.text2
                    },
                )
            }
        }
    }
}

/**
 * Rows under a movie or series: trailers and extras (a click plays them) and similar titles (a
 * click opens them). Parts without content are left out; a failed part shows a short note with
 * "Try again" so the page itself stays usable. The page loads these rows when it first shows and
 * again after playback or a relevant change, so scrolling the rows in and out of a list sends nothing.
 */
@Composable
internal fun DetailExtrasRows(app: AppState, page: Page.Detail, margin: Dp, poster: Dp, wide: Dp) {
    val value = page.extras.value ?: return
    val urls = app.images ?: return
    Column { ExtrasContent(app, page, value, urls, margin, poster, wide) }
}

@Composable
private fun ExtrasContent(
    app: AppState,
    page: Page.Detail,
    value: DetailExtras,
    urls: ImageUrls,
    margin: Dp,
    poster: Dp,
    wide: Dp,
) {
    val s = LocalStrings.current
    val b = s.browse
    val scope = rememberCoroutineScope()
    val retry = remember { mutableStateOf<Job?>(null) }
    val videos = value.videos
    if (videos.isNotEmpty()) {
        val trailerIds = value.trailers.mapTo(HashSet()) { it.id }
        ShelfRow(b.trailersAndExtras, contentPadding = margin) {
            items(videos, key = { it.id }) { video ->
                WideCard(
                    video, urls.landscape(video, 640), wide, video.name,
                    if (video.id in trailerIds) b.trailer else s.duration(video.runTimeTicks),
                    onOpen = { app.play(video) }, onPlay = { app.play(video) },
                )
            }
        }
    }
    if (value.similar.isNotEmpty()) {
        ShelfRow(b.similar, contentPadding = margin) {
            items(value.similar, key = { it.id }) { item ->
                val onPlay = if (item.isPlayable) ({ app.play(item) }) else null
                if (usesVideoThumbnail(item.kind.name)) {
                    val image = urls.card(item, 640)
                    WideCard(
                        item, image?.url, wide, item.name, s.metaLine(item),
                        onOpen = { app.open(item) }, onPlay = onPlay, fitImage = image != null && !image.wide,
                    )
                } else {
                    PosterCard(
                        item, urls.card(item, 400), poster,
                        onOpen = { app.open(item) }, onPlay = onPlay,
                    )
                }
            }
        }
    }
    if (value.anyFailed) {
        Row(Modifier.padding(horizontal = margin, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(b.errorDetailExtras, color = ChillColors.text2, fontSize = 13.sp)
            TextButton(
                onClick = {
                    // One retry at a time: quick clicks must not send the same requests twice.
                    if (retry.value?.isActive != true) retry.value = scope.launch { page.refreshExtras(app.playbackTick) }
                },
            ) { Text(s.tryAgain) }
        }
    }
}
