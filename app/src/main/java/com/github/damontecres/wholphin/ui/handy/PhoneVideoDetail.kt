package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI, not from Wholphin.
// Slim detail page for standalone Jellyfin videos (BaseItemKind.VIDEO): wide preview with a
// graceful fallback when artwork is missing, play/resume/actions, track picker when needed,
// optional description and directly selectable chapters with timestamps.

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.Chapter
import com.github.damontecres.wholphin.ui.cards.rememberChapterImageModel
import com.github.damontecres.wholphin.ui.formatDate
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import kotlin.time.Duration

/** true when at least one chapter has a server image or trickplay tile to display. */
fun hasChapterThumbnails(chapters: List<Chapter>): Boolean =
    chapters.any { !it.tag.isNullOrBlank() || it.trickplay != null }

/** Index of the chapter currently being watched, or -1 if the video has not been started. */
fun activeChapterIndex(
    chapters: List<Chapter>,
    playbackPosition: Duration,
): Int {
    if (chapters.isEmpty() || playbackPosition <= Duration.ZERO) return -1
    return aktuellesKapitel(chapters.map { it.position.inWholeMilliseconds }, playbackPosition.inWholeMilliseconds)
}

/** Returns the chapter's non-blank name, or null when a numbered fallback should be used. */
fun chapterTitleOrNull(chapter: Chapter): String? = chapter.name?.trim()?.takeIf { it.isNotEmpty() }

@Composable
internal fun PhoneVideoDetailContent(
    video: BaseItem,
    zustand: HandyDetailZustand,
    savedFile: HandyDownload?,
    viewModel: HandyDetailViewModel,
    modifier: Modifier,
    download: @Composable () -> Unit,
    onMehr: () -> Unit,
    onGeaendert: () -> Unit,
) {
    val navigator = handyNavigator()
    val landscape = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    val imageUrl = breitesBild(video, 800)
    val imageRequest = handyBildAnfrage(imageUrl, 800, 450)
    val chapters = zustand.kapitel
    val showChapterThumbs = remember(chapters) { hasChapterThumbnails(chapters) }
    val activeChapter = remember(chapters, video.playbackPosition) { activeChapterIndex(chapters, video.playbackPosition) }

    val metadata =
        videoMetadataParts(
            dateText =
                video.data.premiereDate?.let(::formatDate)
                    ?: video.data.dateCreated?.let(::formatDate)
                    ?: video.data.productionYear?.toString(),
            durationText = dauerText(laufzeit(video)),
            resolution = videoResolutionLabel(video),
        )

    LazyColumn(
        state = rememberHandyListState(),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item(key = "kopf", contentType = "kopf") {
            val details: @Composable (Modifier) -> Unit = { detailsModifier ->
                Column(detailsModifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = video.name ?: "",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    if (metadata.isNotBlank()) {
                        Text(
                            text = metadata,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    AbspielenKnopf(
                        item = video,
                        text = null,
                        onAbspielen = { navigator.abspielen(it, zustand.gewaehlt) },
                    )
                    if (landscape) {
                        video.data.overview?.takeIf { it.isNotBlank() }?.let { AufklappText(it) }
                    }
                }
            }
            val headerPadding = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            if (!landscape) {
                Column(headerPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    VideoHeaderArtwork(
                        video = video,
                        imageRequest = imageRequest,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .then(
                                    if (imageRequest != null) {
                                        Modifier.aspectRatio(16f / 9f)
                                    } else {
                                        Modifier.height(116.dp)
                                    },
                                ),
                    )
                    details(Modifier)
                }
            } else {
                Row(headerPadding, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    VideoHeaderArtwork(
                        video = video,
                        imageRequest = imageRequest,
                        modifier = Modifier.width(240.dp).aspectRatio(16f / 9f),
                    )
                    details(Modifier.weight(1f))
                }
            }
        }

        item(key = "knoepfe", contentType = "knoepfe") {
            DetailKnoepfe(
                video,
                onGesehen = { viewModel.gesehen(video.id, !video.played, onGeaendert) },
                onFavorit = { viewModel.favorit(video.id, !video.favorite, onGeaendert) },
                onMehr = onMehr,
                modifier = Modifier.padding(horizontal = 12.dp),
            ) {
                VonAnfangKnopf(video)
                download()
            }
        }

        item(key = "spuren", contentType = "spuren") {
            SpurWahlKnoepfe(
                video,
                zustand.gewaehlt,
                onVersion = viewModel::versionWaehlen,
                onSpur = viewModel::spurWaehlen,
                onZuruecksetzen = viewModel::wahlLoeschen,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                download = savedFile,
            )
        }

        if (!landscape) {
            val overview = video.data.overview?.takeIf { it.isNotBlank() }
            if (overview != null) {
                item(key = "beschreibung", contentType = "beschreibung") {
                    AufklappText(overview, Modifier.padding(horizontal = 16.dp))
                }
            }
        }

        val genres = video.data.genreItems.orEmpty()
        val studios = video.data.studios.orEmpty()
        if (genres.isNotEmpty() || studios.isNotEmpty()) {
            item(key = "chips", contentType = "chips") {
                GenreStudioChips(genres, studios, CollectionType.HOMEVIDEOS)
            }
        }

        if (chapters.isNotEmpty()) {
            item(key = "kapitel-kopf", contentType = "kapitel-kopf") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(top = 14.dp, bottom = 8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.chapters),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = pluralStringResource(R.plurals.handy_home_video_chapter_count, chapters.size, chapters.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            itemsIndexed(
                items = chapters,
                key = { i, chapter -> "kapitel-${chapter.index}-$i" },
                contentType = { _, _ -> "kapitel-zeile" },
            ) { index, chapter ->
                VideoChapterRow(
                    chapter = chapter,
                    index = index,
                    showThumbnail = showChapterThumbs,
                    active = index == activeChapter,
                    onClick = {
                        navigator.abspielenMit(video, chapter.position.inWholeMilliseconds, exact = true)
                    },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun VideoHeaderArtwork(
    video: BaseItem,
    imageRequest: Any?,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .clip(HandyKachelForm)
                .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        PhoneTileArtwork(
            model = imageRequest,
            kind = video.type,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
        fortschritt(video)?.let { progress ->
            HandyFortschritt(
                wert = progress,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp),
                spur = Color.Black.copy(alpha = 0.5f),
            )
        }
        KachelMarke(video, Modifier.align(Alignment.TopEnd).padding(8.dp))
    }
}

@Composable
private fun VideoChapterRow(
    chapter: Chapter,
    index: Int,
    showThumbnail: Boolean,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val timeLabel = remember(chapter.position) { zeitText(chapter.position) }
    val title = chapterTitleOrNull(chapter) ?: stringResource(R.string.handy_home_video_chapter_number, index + 1)
    val jumpDescription = stringResource(R.string.handy_home_video_jump_to_chapter, timeLabel)
    val rowShape = RoundedCornerShape(12.dp)
    val containerColor =
        if (active) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        }
    val border =
        if (active) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
        } else {
            null
        }

    Surface(
        shape = rowShape,
        color = containerColor,
        border = border,
        modifier =
            modifier
                .fillMaxWidth()
                .clip(rowShape)
                .clickable(onClick = onClick)
                .semantics { contentDescription = "$title, $jumpDescription" },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            if (showThumbnail) {
                val rawModel = rememberChapterImageModel(chapter, cardHeight = 60.dp)
                val thumbModel = if (rawModel is String) handyBildAnfrage(rawModel, 320, 180) else rawModel
                Box(
                    modifier =
                        Modifier
                            .width(104.dp)
                            .aspectRatio(16f / 9f)
                            .clip(HandyKleineForm)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    PhoneTileArtwork(
                        model = thumbModel,
                        kind = BaseItemKind.VIDEO,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        compactFallback = true,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = timeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Box(
                    modifier =
                        Modifier
                            .widthIn(min = 64.dp)
                            .clip(HandyKleineForm)
                            .background(
                                if (active) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            ).padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = timeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = null,
                tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
