package com.github.damontecres.wholphin.ui.detail.video

// ChiliFin: own file, not from Wholphin. Slim TV detail page for standalone Jellyfin Video items
// with Play/Resume, metadata, stream selection, playlist/favorite/watched/delete actions, a 16:9
// preview with a clean fallback when artwork is missing, and directly selectable chapters.

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.tv.material3.surfaceColorAtElevation
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ChosenStreams
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.Chapter
import com.github.damontecres.wholphin.ui.FontAwesome
import com.github.damontecres.wholphin.ui.LocalImageUrlService
import com.github.damontecres.wholphin.ui.RequestOrRestoreFocus
import com.github.damontecres.wholphin.ui.cards.ItemCardImageOverlay
import com.github.damontecres.wholphin.ui.components.ExpandablePlayButtons
import com.github.damontecres.wholphin.ui.components.GenreText
import com.github.damontecres.wholphin.ui.components.HeaderUtils
import com.github.damontecres.wholphin.ui.components.OverviewText
import com.github.damontecres.wholphin.ui.components.TimeRemaining
import com.github.damontecres.wholphin.ui.components.VideoStreamDetails
import com.github.damontecres.wholphin.ui.data.ChooseVersionParams
import com.github.damontecres.wholphin.ui.detail.movie.MovieState
import com.github.damontecres.wholphin.ui.formatDuration
import com.github.damontecres.wholphin.ui.letNotEmpty
import com.github.damontecres.wholphin.ui.rememberInt
import com.github.damontecres.wholphin.ui.roundMinutes
import com.github.damontecres.wholphin.ui.timeRemaining
import com.github.damontecres.wholphin.util.ExceptionHandler
import kotlinx.coroutines.launch
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.extensions.ticks
import kotlin.time.Duration

private const val HEADER_ROW = 0
private const val CHAPTER_ROW = HEADER_ROW + 1

@Composable
fun VideoDetailsContent(
    video: BaseItem,
    state: MovieState,
    playOnClick: (Duration) -> Unit,
    chapterOnClick: (Chapter) -> Unit,
    overviewOnClick: () -> Unit,
    watchOnClick: () -> Unit,
    favoriteOnClick: () -> Unit,
    moreOnClick: () -> Unit,
    canDelete: Boolean,
    onConfirmDelete: () -> Unit,
    onChooseVersion: (MediaSourceInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var position by rememberInt(HEADER_ROW)
    val focusRequesters = remember { List(CHAPTER_ROW + 1) { FocusRequester() } }
    val dto = video.data
    val resumePosition = dto.userData?.playbackPositionTicks?.ticks ?: Duration.ZERO
    val bringIntoViewRequester = remember { BringIntoViewRequester() }

    val focusIndex = if (position == CHAPTER_ROW && state.chapters.isEmpty()) HEADER_ROW else position
    RequestOrRestoreFocus(focusRequesters.getOrNull(focusIndex))

    Box(modifier = modifier) {
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                Column(
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .bringIntoViewRequester(bringIntoViewRequester),
                ) {
                    VideoDetailsHeader(
                        video = video,
                        chosenStreams = state.chosenStreams,
                        bringIntoViewRequester = bringIntoViewRequester,
                        overviewOnClick = overviewOnClick,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(top = HeaderUtils.topPadding, bottom = 16.dp),
                    )
                    ExpandablePlayButtons(
                        title = video.title ?: "",
                        resumePosition = resumePosition,
                        watched = dto.userData?.played ?: false,
                        favorite = dto.userData?.isFavorite ?: false,
                        playOnClick = {
                            position = HEADER_ROW
                            playOnClick.invoke(it)
                        },
                        moreOnClick = moreOnClick,
                        watchOnClick = watchOnClick,
                        favoriteOnClick = favoriteOnClick,
                        buttonOnFocusChanged = {
                            if (it.isFocused) {
                                position = HEADER_ROW
                                scope.launch(ExceptionHandler()) {
                                    bringIntoViewRequester.bringIntoView()
                                }
                            }
                        },
                        trailers = null,
                        trailerOnClick = {},
                        canDelete = canDelete,
                        onConfirmDelete = onConfirmDelete,
                        chooseVersionParams =
                            remember(state.chosenStreams, video, onChooseVersion) {
                                ChooseVersionParams(
                                    chosenStreams = state.chosenStreams,
                                    mediaSources = video.data.mediaSources.orEmpty(),
                                    onChooseVersion = onChooseVersion,
                                )
                            },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .focusRequester(focusRequesters[HEADER_ROW]),
                    )
                }
            }

            state.chapters.letNotEmpty { chapters ->
                item {
                    VideoChapterRow(
                        chapters = chapters,
                        onClick = { chapter ->
                            position = CHAPTER_ROW
                            chapterOnClick(chapter)
                        },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequesters[CHAPTER_ROW]),
                    )
                }
            }
        }
    }
}

private val PreviewCardWidth = 280.dp
private val PreviewCardHeight = 158.dp

@Composable
private fun VideoDetailsHeader(
    video: BaseItem,
    chosenStreams: ChosenStreams?,
    bringIntoViewRequester: BringIntoViewRequester,
    overviewOnClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dto = video.data
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val progressPercent = remember(dto) { playbackProgressPercent(dto) }

    val metadataSummary =
        remember(dto, resources) {
            buildList {
                videoDateLabel(dto)?.let(::add)
                dto.runTimeTicks
                    ?.ticks
                    ?.roundMinutes
                    ?.takeIf { it > Duration.ZERO }
                    ?.let { add(resources.formatDuration(it)) }
                dto.timeRemaining
                    ?.roundMinutes
                    ?.takeIf { it > Duration.ZERO }
                    ?.let { add(resources.getString(R.string.time_left, resources.formatDuration(it))) }
            }.joinToString("  \u2022  ")
        }

    Row(
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.Top,
        modifier = modifier.padding(end = 24.dp),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.weight(1f),
        ) {
            Text(
                text = video.title.orEmpty(),
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = HeaderUtils.startPadding),
            )

            if (metadataSummary.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(start = HeaderUtils.startPadding),
                ) {
                    Text(
                        text = metadataSummary,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    video.timeRemainingOrRuntime?.takeIf { it > Duration.ZERO }?.let { remaining ->
                        TimeRemaining(
                            remaining = remaining,
                            textStyle = MaterialTheme.typography.titleSmall,
                        )
                    }
                }
            }

            dto.genres?.letNotEmpty { genres ->
                GenreText(genres, Modifier.padding(start = HeaderUtils.startPadding))
            }

            VideoStreamDetails(
                chosenStreams = chosenStreams,
                numberOfVersions = dto.mediaSourceCount ?: 0,
                modifier =
                    Modifier.padding(
                        start = HeaderUtils.startPadding,
                        top = 4.dp,
                        bottom = 4.dp,
                    ),
            )

            dto.overview?.takeIf { it.isNotBlank() }?.let { overview ->
                OverviewText(
                    overview = overview,
                    maxLines = 3,
                    onClick = overviewOnClick,
                    textBoxHeight = Dp.Unspecified,
                    modifier =
                        Modifier.onFocusChanged {
                            if (it.isFocused) {
                                scope.launch(ExceptionHandler()) {
                                    bringIntoViewRequester.bringIntoView()
                                }
                            }
                        },
                )
            }
        }

        VideoDetailPreviewArtwork(
            video = video,
            progressPercent = progressPercent,
            modifier = Modifier.width(PreviewCardWidth).height(PreviewCardHeight),
        )
    }
}

@Composable
private fun VideoDetailPreviewArtwork(
    video: BaseItem,
    progressPercent: Double?,
    modifier: Modifier = Modifier,
) {
    val imageUrlService = LocalImageUrlService.current
    val density = LocalDensity.current
    val fillWidth = remember(density) { with(density) { PreviewCardWidth.roundToPx() } }
    val fillHeight = remember(density) { with(density) { PreviewCardHeight.roundToPx() } }
    val previewUrl =
        remember(video, fillWidth, fillHeight) {
            videoPreviewImageUrl(
                imageUrlService = imageUrlService,
                item = video,
                fillWidth = fillWidth,
                fillHeight = fillHeight,
            )
        }
    var imageError by remember(previewUrl) { mutableStateOf(false) }

    Box(
        modifier =
            modifier
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp)),
    ) {
        if (previewUrl != null && !imageError) {
            AsyncImage(
                model = previewUrl,
                contentDescription = video.title,
                contentScale = ContentScale.Crop,
                onError = { imageError = true },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            VideoDetailFallbackArtwork(
                modifier = Modifier.fillMaxSize(),
            )
        }

        ItemCardImageOverlay(
            favorite = video.favorite,
            watched = video.played,
            unwatchedCount = -1,
            watchedPercent = progressPercent,
            numberOfVersions = video.data.mediaSourceCount ?: 0,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun VideoDetailFallbackArtwork(
    modifier: Modifier = Modifier,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .align(Alignment.TopStart)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier
                        .size(56.dp)
                        .background(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f),
                            shape = CircleShape,
                        ),
            ) {
                Text(
                    text = stringResource(R.string.fa_video),
                    fontFamily = FontAwesome,
                    fontSize = 22.sp,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Text(
                text = stringResource(R.string.video),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
