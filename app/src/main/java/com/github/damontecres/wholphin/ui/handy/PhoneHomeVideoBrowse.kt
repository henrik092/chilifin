package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI, not from Wholphin.
// Generic home video and folder browsing rules (backed by player-core's LibraryRules),
// wide artwork resolution without 404 requests, and styled fallbacks when artwork is missing.

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.chilifin.player.browse.LibraryRules
import app.chilifin.player.browse.LibraryScope
import app.chilifin.player.usesVideoThumbnail
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.filter.ItemFilterBy
import com.github.damontecres.wholphin.data.filter.folderQueryScope
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.ui.formatDate
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.MediaStreamType
import java.util.UUID

/** Resolved filter and recursion flag for one phone grid query. */
data class HandyRasterAbfrage(
    val filter: GetItemsFilter,
    val rekursiv: Boolean,
)

/** Resolved server image target for a wide tile or video detail header. */
data class WideImageSpec(
    val itemId: UUID,
    val imageType: ImageType,
    val tag: String,
)

/** Item types the phone can open inside a home video library (photos have no viewer on phone). */
internal val phoneHomeVideoOpenable: List<String> =
    listOf(
        BaseItemKind.VIDEO,
        BaseItemKind.FOLDER,
        BaseItemKind.PHOTO_ALBUM,
    ).map { it.serialName }

/** Item types the phone can open when a generic folder library is filtered recursively. */
internal val phoneFolderOpenable: List<String> =
    listOf(
        BaseItemKind.MOVIE,
        BaseItemKind.SERIES,
        BaseItemKind.EPISODE,
        BaseItemKind.BOX_SET,
        BaseItemKind.VIDEO,
        BaseItemKind.MUSIC_VIDEO,
        BaseItemKind.PLAYLIST,
    ).map { it.serialName }

internal fun phoneOpenableKinds(scope: LibraryScope): List<String>? =
    when (scope) {
        LibraryScope.HOME_VIDEOS -> phoneHomeVideoOpenable
        LibraryScope.FOLDER -> phoneFolderOpenable
        else -> null
    }

/**
 * Resolves the effective [GetItemsFilter] and `recursive` flag for a phone grid backed by
 * [LibraryRules] (home video libraries and plain folders).
 *
 * Unfiltered home video grids list only the current level (videos, folders and photo albums).
 * Active filters switch to recursive video queries so recordings inside nested folders and
 * photo albums remain reachable without duplicating parent folders.
 */
fun homeVideoBrowseQuery(
    scope: LibraryScope,
    baseFilter: GetItemsFilter,
    userFilter: GetItemsFilter,
    filterOptions: List<ItemFilterBy<*>>,
): HandyRasterAbfrage {
    val cleanUser = nurNutzerFilter(userFilter, filterOptions)
    val merged = baseFilter.merge(cleanUser)
    val query = folderQueryScope(scope, cleanUser, phoneOpenableKinds(scope))
    return HandyRasterAbfrage(
        filter = merged.copy(includeItemTypes = query.includeItemTypes),
        rekursiv = query.recursive,
    )
}

/** true for folder-like containers that open as another grid level. */
internal fun isFolderLike(kind: BaseItemKind): Boolean =
    kind == BaseItemKind.FOLDER ||
        kind == BaseItemKind.PHOTO_ALBUM ||
        kind == BaseItemKind.COLLECTION_FOLDER ||
        kind == BaseItemKind.USER_VIEW

/**
 * Picks the best landscape image actually advertised by Jellyfin's tags so missing artwork
 * renders a clean fallback instead of firing 404 requests.
 *
 * Mirrors ChiliFin's shared image rules (`ImageUrls.landscapeImage`): episodes prefer their own
 * primary still, standalone videos prefer their own thumb or primary thumbnail over backdrops,
 * and seasons/episodes may fall back to parent artwork.
 */
fun wideImageSpec(item: BaseItem): WideImageSpec? {
    val d = item.data
    val tags = d.imageTags.orEmpty()
    val primaryTag = tags[ImageType.PRIMARY]?.takeIf { it.isNotBlank() }
    val thumbTag = tags[ImageType.THUMB]?.takeIf { it.isNotBlank() }
    val backdropTag = d.backdropImageTags?.firstOrNull { it.isNotBlank() }
    return when {
        item.type == BaseItemKind.EPISODE && primaryTag != null -> {
            WideImageSpec(item.id, ImageType.PRIMARY, primaryTag)
        }

        thumbTag != null -> {
            WideImageSpec(item.id, ImageType.THUMB, thumbTag)
        }

        usesVideoThumbnail(item.type.name) && primaryTag != null -> {
            WideImageSpec(item.id, ImageType.PRIMARY, primaryTag)
        }

        backdropTag != null -> {
            WideImageSpec(item.id, ImageType.BACKDROP, backdropTag)
        }

        primaryTag != null -> {
            WideImageSpec(item.id, ImageType.PRIMARY, primaryTag)
        }

        (item.type == BaseItemKind.EPISODE || item.type == BaseItemKind.SEASON) &&
            d.parentThumbItemId != null &&
            !d.parentThumbImageTag.isNullOrBlank() -> {
            WideImageSpec(d.parentThumbItemId!!, ImageType.THUMB, d.parentThumbImageTag!!)
        }

        (item.type == BaseItemKind.EPISODE || item.type == BaseItemKind.SEASON) &&
            d.parentBackdropItemId != null &&
            !d.parentBackdropImageTags.isNullOrEmpty() -> {
            d.parentBackdropImageTags?.firstOrNull { it.isNotBlank() }?.let {
                WideImageSpec(d.parentBackdropItemId!!, ImageType.BACKDROP, it)
            }
        }

        else -> null
    }
}

/** Short resolution label for a standalone video (works for both landscape and vertical videos). */
fun videoResolutionLabel(item: BaseItem): String? {
    val stream =
        item.data.mediaSources
            ?.firstOrNull()
            ?.mediaStreams
            ?.firstOrNull { it.type == MediaStreamType.VIDEO }
    val width = stream?.width ?: item.data.width
    val height = stream?.height ?: item.data.height
    if (width == null || height == null || width <= 0 || height <= 0) return null
    val shortEdge = minOf(width, height)
    val longEdge = maxOf(width, height)
    return when {
        shortEdge >= 2100 || longEdge >= 3800 -> "4K"
        shortEdge >= 1400 || longEdge >= 2500 -> "1440p"
        shortEdge >= 1000 || longEdge >= 1900 -> "1080p"
        shortEdge >= 700 || longEdge >= 1200 -> "720p"
        shortEdge >= 460 -> "480p"
        else -> null
    }
}

/** Joins the available metadata parts of a standalone video with a middle dot. */
fun videoMetadataParts(
    dateText: String?,
    durationText: String?,
    resolution: String?,
): String =
    listOfNotNull(
        dateText?.takeIf { it.isNotBlank() },
        durationText?.takeIf { it.isNotBlank() },
        resolution?.takeIf { it.isNotBlank() },
    ).joinToString(" · ")

/** Subtitle for a standalone video tile: date/year plus remaining time or runtime. */
@Composable
fun videoTileSubtitle(item: BaseItem): String? {
    val date = item.data.premiereDate?.let(::formatDate) ?: item.data.productionYear?.toString()
    val time =
        restzeit(item)?.let { rest ->
            dauerText(rest)?.let { stringResource(R.string.handy_time_left, it) }
        } ?: dauerText(laufzeit(item))
    return listOfNotNull(date, time).joinToString(" · ").ifBlank { null }
}

/** Standard Material folder glyph built once so scrolling tiles never allocate vector paths. */
internal val PhoneFolderIcon: ImageVector =
    ImageVector
        .Builder(
            name = "PhoneFolder",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).addPath(
            pathData =
                addPathNodes(
                    "M10,4H4c-1.1,0 -1.99,0.9 -1.99,2L2,18c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V8c0,-1.1 -0.9,-2 -2,-2h-8l-2,-2z",
                ),
            fill = SolidColor(Color.White),
        ).build()

/** Styled placeholder shown whenever a folder, album or video has no artwork or loading fails. */
@Composable
fun PhoneMediaFallback(
    kind: BaseItemKind,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val surfaceHigh = MaterialTheme.colorScheme.surfaceContainerHigh
    val surface = MaterialTheme.colorScheme.surfaceContainer
    val primary = MaterialTheme.colorScheme.primary
    val onVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val folder = isFolderLike(kind)
    val video = usesVideoThumbnail(kind.name)
    val badgeSize = if (compact) 32.dp else 44.dp
    val iconSize = if (compact) 16.dp else 22.dp

    Box(
        modifier =
            modifier
                .background(Brush.verticalGradient(0f to surfaceHigh, 1f to surface))
                .background(
                    Brush.linearGradient(
                        0f to primary.copy(alpha = if (folder || video) 0.14f else 0.08f),
                        0.65f to Color.Transparent,
                    ),
                ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .size(badgeSize)
                    .clip(CircleShape)
                    .background(
                        if (folder || video) primary.copy(alpha = 0.14f) else surfaceHigh.copy(alpha = 0.9f),
                    ),
            contentAlignment = Alignment.Center,
        ) {
            when {
                folder -> {
                    Icon(
                        imageVector = PhoneFolderIcon,
                        contentDescription = null,
                        tint = primary,
                        modifier = Modifier.size(iconSize),
                    )
                }

                video -> {
                    Icon(
                        painter = painterResource(R.drawable.video_solid),
                        contentDescription = null,
                        tint = primary,
                        modifier = Modifier.size(iconSize),
                    )
                }

                else -> {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = onVariant,
                        modifier = Modifier.size(iconSize),
                    )
                }
            }
        }
    }
}

/**
 * Artwork image with an automatic [PhoneMediaFallback] when [model] is null or fails to load.
 * Keeps scrolling lightweight without subcomposition.
 */
@Composable
fun PhoneTileArtwork(
    model: Any?,
    kind: BaseItemKind,
    contentDescription: String?,
    contentScale: ContentScale,
    modifier: Modifier = Modifier,
    compactFallback: Boolean = false,
) {
    var failed by remember(model) { mutableStateOf(false) }
    Box(modifier) {
        if (model == null || failed) {
            PhoneMediaFallback(
                kind = kind,
                modifier = Modifier.fillMaxSize(),
                compact = compactFallback,
            )
        }
        if (model != null && !failed) {
            AsyncImage(
                model = model,
                contentDescription = contentDescription,
                contentScale = contentScale,
                onError = { failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
