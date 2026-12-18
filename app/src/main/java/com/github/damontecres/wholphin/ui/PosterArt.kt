package com.github.damontecres.wholphin.ui

// ChiliFin: own file, not from Wholphin. Which picture a 2:3 poster tile shows (Henrik
// 2026-12-12, the same rule as the browser and the PC app, shared/.../ImageUrls.card): movies and
// series their poster, an episode the poster of its series, then of its season, and only as a
// last resort its own landscape still. Landscape pictures (stills, library folders, home videos)
// are shown whole inside the tile, never stretched or cropped to 2:3. Everything is read from the
// item the list already loaded, so no tile asks the server for more.

import app.chilifin.player.usesVideoThumbnail
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.services.ImageUrlService
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import java.util.UUID

/** Replace only portrait slots. Preserve explicit square and landscape layouts. */
fun BaseItem?.thumbnailRatio(ratio: Float): Float =
    if (ratio < 1f && usesVideoThumbnail(this?.type?.name)) AspectRatios.WIDE else ratio

/** The picture of a poster tile. [wide]: a landscape picture, shown whole instead of cropped. */
data class PosterArt(
    val itemId: UUID,
    val tag: String,
    val wide: Boolean,
)

/** The URL of a [PosterArt]. */
data class PosterUrl(
    val url: String?,
    val wide: Boolean,
)

/** Primary images wider than this count as landscape (2:3 posters are 0.67, 16:9 is 1.78). */
private const val WIDE_RATIO = 1.2

/** Types whose own picture is landscape when the server sent no aspect ratio. */
private val wideByDefault =
    setOf(
        BaseItemKind.COLLECTION_FOLDER,
        BaseItemKind.USER_VIEW,
        BaseItemKind.VIDEO,
        BaseItemKind.MUSIC_VIDEO,
    )

/**
 * The picture a poster tile shows for the episode [data]: the series' poster, otherwise the
 * poster of the nearest parent that has one (usually the season; Jellyfin sends it with the
 * item, but not always), otherwise the episode's own still. null if there is none of these.
 */
fun episodePosterArt(
    data: BaseItemDto,
    useSeries: Boolean = true,
): PosterArt? {
    if (useSeries) {
        val seriesId = data.seriesId
        val seriesTag = data.seriesPrimaryImageTag
        if (seriesId != null && seriesTag != null) return PosterArt(seriesId, seriesTag, wide = false)
        val parentId = data.parentPrimaryImageItemId?.toUUIDOrNull()
        val parentTag = data.parentPrimaryImageTag
        if (parentId != null && parentTag != null && parentId != data.id) return PosterArt(parentId, parentTag, wide = false)
    }
    val ownTag = data.imageTags?.get(ImageType.PRIMARY) ?: return null
    return PosterArt(data.id, ownTag, wide = data.primaryImageAspectRatio?.let { it > WIDE_RATIO } ?: true)
}

/** true if the own primary image of [data] is landscape (library folders, home videos). */
fun hasWidePrimary(data: BaseItemDto): Boolean =
    data.primaryImageAspectRatio?.let { it > WIDE_RATIO } ?: (data.type in wideByDefault)

/** The picture of a 2:3 poster tile for [item]; the URL is null if it has none. */
fun ImageUrlService.posterUrl(
    item: BaseItem,
    fillWidth: Int? = null,
    fillHeight: Int? = null,
    useSeries: Boolean = item.useSeriesForPrimary,
): PosterUrl =
    if (item.type == BaseItemKind.EPISODE) {
        val art = episodePosterArt(item.data, useSeries)
        PosterUrl(
            art?.let {
                getItemImageUrl(
                    itemId = it.itemId,
                    imageType = ImageType.PRIMARY,
                    fillWidth = fillWidth,
                    fillHeight = fillHeight,
                    tag = it.tag,
                )
            },
            art?.wide == true,
        )
    } else {
        PosterUrl(
            getItemImageUrl(item, ImageType.PRIMARY, fillWidth = fillWidth, fillHeight = fillHeight),
            hasWidePrimary(item.data),
        )
    }
