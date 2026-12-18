package com.github.damontecres.wholphin.ui.detail

// ChiliFin: own file, not from Wholphin. Generic TV browser for Jellyfin home-video libraries and
// their nested folders/photo albums: level-by-level by default, sortable, recursive media filtering
// via LibraryRules, wide 16:9 cards with progress and clean type-aware fallbacks.

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.filter.DefaultFilterOptions
import com.github.damontecres.wholphin.data.filter.ItemFilterBy
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.CollectionFolderFilter
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.ui.AspectRatios
import com.github.damontecres.wholphin.ui.FontAwesome
import com.github.damontecres.wholphin.ui.LocalImageUrlService
import com.github.damontecres.wholphin.ui.cards.ItemCardImageOverlay
import com.github.damontecres.wholphin.ui.cards.SlidingCardText
import com.github.damontecres.wholphin.ui.components.CollectionFolderState
import com.github.damontecres.wholphin.ui.components.CollectionFolderView
import com.github.damontecres.wholphin.ui.components.CollectionFolderViewModel
import com.github.damontecres.wholphin.ui.components.GridClickActions
import com.github.damontecres.wholphin.ui.components.ViewOptionImageType
import com.github.damontecres.wholphin.ui.components.ViewOptionsWide
import com.github.damontecres.wholphin.ui.data.VideoSortOptions
import com.github.damontecres.wholphin.ui.detail.video.homeVideoCardImageUrl
import com.github.damontecres.wholphin.ui.detail.video.playbackProgressPercent
import com.github.damontecres.wholphin.ui.detail.video.videoDateLabel
import com.github.damontecres.wholphin.ui.enableMarquee
import com.github.damontecres.wholphin.ui.formatDuration
import com.github.damontecres.wholphin.ui.gt
import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.ui.playback.scale
import com.github.damontecres.wholphin.ui.roundMinutes
import com.github.damontecres.wholphin.ui.thumbnailRatio
import com.github.damontecres.wholphin.ui.toServerString
import com.github.damontecres.wholphin.util.successValue
import kotlinx.coroutines.delay
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.extensions.ticks
import java.util.UUID
import kotlin.time.Duration

@Composable
fun CollectionFolderHomeVideos(
    preferences: UserPreferences,
    itemId: UUID,
    modifier: Modifier = Modifier,
    filter: CollectionFolderFilter = CollectionFolderFilter(),
    filterOptions: List<ItemFilterBy<*>> = DefaultFilterOptions,
    sortOptions: List<ItemSortBy> = VideoSortOptions,
    viewModel: CollectionFolderViewModel =
        hiltViewModel<CollectionFolderViewModel, CollectionFolderViewModel.Factory>(
            key = itemId.toServerString(),
        ) {
            it.create(
                itemId = itemId.toServerString(),
                initialSortAndDirection = null,
                recursive = false,
                collectionFilter = filter,
                useSeriesForPrimary = false,
                defaultViewOptions = ViewOptionsWide,
            )
        },
) {
    var showHeader by rememberSaveable { mutableStateOf(true) }
    val state by viewModel.state.collectAsState()
    val playEnabled = state.item.successValue?.type != BaseItemKind.FOLDER

    CollectionFolderView(
        preferences = preferences,
        actions =
            remember(itemId, viewModel) {
                GridClickActions(
                    onClickItem = { index, item ->
                        val destination =
                            homeVideoItemDestination(
                                parentId = itemId,
                                index = index,
                                item = item,
                                state = viewModel.state.value,
                            )
                        viewModel.navigateTo(destination)
                    },
                )
            },
        itemId = itemId.toServerString(),
        initialFilter = filter,
        showTitle = showHeader,
        recursive = false,
        sortOptions = sortOptions,
        modifier = modifier,
        positionCallback = { columns, position ->
            showHeader = position < columns
        },
        defaultViewOptions = ViewOptionsWide,
        playEnabled = playEnabled,
        filterOptions = filterOptions,
        viewModel = viewModel,
        gridCardContent = { (item, _, onClick, onLongClick, widthPx, mod) ->
            HomeVideoGridCard(
                item = item,
                onClick = onClick,
                onLongClick = onLongClick,
                imageContentScale = viewOptions.contentScale.scale,
                imageAspectRatio = viewOptions.aspectRatio.ratio,
                imageType = viewOptions.imageType,
                showTitle = viewOptions.showTitles,
                fillWidth = widthPx,
                modifier = mod,
            )
        },
    )
}

/**
 * Target destination when opening an item inside a home-video library or subfolder.
 * Keeps `CollectionType.HOMEVIDEOS` on nested `Folder` and `PhotoAlbum` containers so every level
 * stays in the wide, level-by-level, filterable home-video view.
 */
internal fun homeVideoItemDestination(
    parentId: UUID,
    index: Int,
    item: BaseItem,
    state: CollectionFolderState,
): Destination =
    when (item.type) {
        BaseItemKind.PHOTO -> state.photoDestination(parentId, index)

        BaseItemKind.FOLDER,
        BaseItemKind.PHOTO_ALBUM,
        -> {
            Destination.MediaItem(
                itemId = item.id,
                type = item.type,
                collectionType = CollectionType.HOMEVIDEOS,
            )
        }

        else -> {
            item.destination(index)
        }
    }

@Composable
private fun HomeVideoGridCard(
    item: BaseItem?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    imageAspectRatio: Float = AspectRatios.WIDE,
    imageContentScale: ContentScale = ContentScale.Crop,
    imageType: ViewOptionImageType = ViewOptionImageType.PRIMARY,
    showTitle: Boolean = true,
    fillWidth: Int? = null,
) {
    val dto = item?.data
    val resources = LocalResources.current
    val imageUrlService = LocalImageUrlService.current
    val ratio = item.thumbnailRatio(imageAspectRatio)
    val imageUrl =
        remember(item, imageType, fillWidth) {
            if (item != null && fillWidth.gt(0)) {
                homeVideoCardImageUrl(
                    imageUrlService = imageUrlService,
                    item = item,
                    preferredType = imageType.imageType,
                    fillWidth = fillWidth,
                )
            } else {
                null
            }
        }
    val progressPercent = remember(dto) { playbackProgressPercent(dto) }
    val subtitle = remember(item?.id, dto, resources) { homeVideoCardSubtitle(item, resources) }
    var imageError by remember(imageUrl) { mutableStateOf(false) }

    val focused by interactionSource.collectIsFocusedAsState()
    var focusedAfterDelay by remember { mutableStateOf(false) }
    if (focused) {
        LaunchedEffect(Unit) {
            delay(500L)
            if (focused) {
                focusedAfterDelay = true
            }
        }
    } else {
        focusedAfterDelay = false
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier,
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            onClick = onClick,
            onLongClick = onLongClick,
            interactionSource = interactionSource,
            colors = CardDefaults.colors(containerColor = Color.Transparent),
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(ratio.coerceAtLeast(AspectRatios.MIN))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                if (!imageError && imageUrl != null) {
                    AsyncImage(
                        model = imageUrl,
                        contentDescription = item?.name,
                        contentScale = if (ratio != imageAspectRatio) ContentScale.Fit else imageContentScale,
                        alignment = Alignment.Center,
                        onError = { imageError = true },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    HomeVideoCardFallback(
                        itemType = item?.type,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                ItemCardImageOverlay(
                    favorite = dto?.userData?.isFavorite ?: false,
                    watched = dto?.userData?.played ?: false,
                    unwatchedCount = dto?.userData?.unplayedItemCount ?: -1,
                    watchedPercent = progressPercent,
                    numberOfVersions = dto?.mediaSourceCount ?: 0,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        AnimatedVisibility(showTitle) {
            SlidingCardText(focused) {
                Text(
                    text = item?.title ?: "",
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp)
                            .enableMarquee(focusedAfterDelay),
                )
                Text(
                    text = subtitle.orEmpty(),
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Normal,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp)
                            .enableMarquee(focusedAfterDelay),
                )
            }
        }
    }
}

@Composable
private fun HomeVideoCardFallback(
    itemType: BaseItemKind?,
    modifier: Modifier = Modifier,
) {
    @StringRes
    val iconRes =
        when (itemType) {
            BaseItemKind.FOLDER -> R.string.fa_open_folder
            BaseItemKind.PHOTO_ALBUM -> R.string.fa_images
            BaseItemKind.PHOTO -> R.string.fa_image
            else -> R.string.fa_video
        }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        if (itemType == BaseItemKind.FOLDER || itemType == BaseItemKind.PHOTO_ALBUM) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .align(Alignment.TopStart)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier
                    .size(48.dp)
                    .background(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        shape = CircleShape,
                    ),
        ) {
            Text(
                text = stringResource(iconRes),
                fontFamily = FontAwesome,
                fontSize = 20.sp,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

internal fun homeVideoCardSubtitle(
    item: BaseItem?,
    resources: Resources,
): String? {
    if (item == null) return null
    val dto = item.data
    return when (item.type) {
        BaseItemKind.FOLDER,
        BaseItemKind.PHOTO_ALBUM,
        -> {
            dto.childCount
                ?.takeIf { it > 0 }
                ?.let { resources.getQuantityString(R.plurals.tv_home_video_items_count, it, it) }
                ?: item.subtitle
        }

        BaseItemKind.VIDEO -> {
            buildList {
                videoDateLabel(dto)?.let(::add)
                dto.runTimeTicks
                    ?.ticks
                    ?.roundMinutes
                    ?.takeIf { it > Duration.ZERO }
                    ?.let { add(resources.formatDuration(it)) }
            }.joinToString("  \u2022  ").ifEmpty { item.subtitle }
        }

        else -> {
            item.subtitle
        }
    }
}
