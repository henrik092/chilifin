package com.github.damontecres.wholphin.ui.detail.video

// ChiliFin: own file, not from Wholphin. Directly selectable TV chapter row for the slim video
// detail page, showing chapter start times, chapter/trickplay artwork when available and a clean
// fallback when no image exists.

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.tv.material3.surfaceColorAtElevation
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.Chapter
import com.github.damontecres.wholphin.ui.AppColors
import com.github.damontecres.wholphin.ui.FontAwesome
import com.github.damontecres.wholphin.ui.cards.rememberChapterImageModel

private val ChapterCardWidth = 224.dp
private val ChapterImageHeight = 126.dp

@Composable
fun VideoChapterRow(
    chapters: List<Chapter>,
    onClick: (Chapter) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier,
    ) {
        Text(
            text = stringResource(R.string.tv_home_video_chapters_header, chapters.size),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = 8.dp),
        )
        LazyRow(
            state = rememberLazyListState(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(vertical = 8.dp, horizontal = 16.dp),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .focusRestorer(),
        ) {
            itemsIndexed(
                items = chapters,
                key = { index, chapter -> "${chapter.index}-${chapter.position.inWholeMilliseconds}-$index" },
            ) { index, chapter ->
                VideoChapterCard(
                    chapter = chapter,
                    chapterNumber = index + 1,
                    onClick = { onClick(chapter) },
                )
            }
        }
    }
}

@Composable
fun VideoChapterCard(
    chapter: Chapter,
    chapterNumber: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cardWidth: Dp = ChapterCardWidth,
    imageHeight: Dp = ChapterImageHeight,
    interactionSource: MutableInteractionSource? = null,
) {
    val resources = LocalResources.current
    val imageModel = rememberChapterImageModel(chapter, imageHeight)
    var imageError by remember(imageModel) { mutableStateOf(false) }
    val title =
        remember(chapter.name, chapterNumber, resources) {
            chapterDisplayTitle(chapter, chapterNumber) { number ->
                resources.getString(R.string.tv_home_video_chapter_fallback, number)
            }
        }
    val timestamp = remember(chapter.position) { formatChapterTimestamp(chapter.position) }

    Card(
        onClick = onClick,
        interactionSource = interactionSource,
        colors =
            CardDefaults.colors(
                containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(2.dp),
            ),
        modifier = modifier.width(cardWidth),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(imageHeight)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                if (imageModel != null && !imageError) {
                    AsyncImage(
                        model = imageModel,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        onError = { imageError = true },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    VideoChapterFallbackArtwork(
                        chapterNumber = chapterNumber,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                Box(
                    modifier =
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .background(
                                color = AppColors.TransparentBlack75,
                                shape = RoundedCornerShape(4.dp),
                            ).padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = timestamp,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                }
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun VideoChapterFallbackArtwork(
    chapterNumber: Int,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier.background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        // Subtle top accent bar and chapter index badge keep image-less chapters visually distinct
        // without adding dynamic shading or extra work while scrolling.
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .align(Alignment.TopStart)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
        )
        Box(
            modifier =
                Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .background(
                        color = MaterialTheme.colorScheme.surfaceColorAtElevation(4.dp).copy(alpha = 0.85f),
                        shape = RoundedCornerShape(4.dp),
                    ).padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            Text(
                text = "#$chapterNumber",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier
                    .size(44.dp)
                    .align(Alignment.Center)
                    .background(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        shape = CircleShape,
                    ),
        ) {
            Text(
                text = stringResource(R.string.fa_play),
                fontFamily = FontAwesome,
                fontSize = 16.sp,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}
