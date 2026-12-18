package app.chilifin.shared.model

import app.chilifin.player.usesVideoThumbnail
import app.chilifin.shared.playback.Chapter
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.imageApi
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.serializer.toUUID

/**
 * Builds Jellyfin image URLs. Images need no access token. Widths are pixels; the server scales
 * and caches them.
 */
class ImageUrls(private val api: ApiClient) {
    private fun url(itemId: String, type: ImageType, tag: String?, width: Int): String =
        api.imageApi.getItemImageUrl(
            itemId = itemId.toUUID(),
            imageType = type,
            fillWidth = width,
            quality = 90,
            tag = tag,
        )

    /** Portrait poster. Episodes use the series poster when asked for [seriesForEpisodes]. */
    fun poster(item: MediaItem, width: Int = 300, seriesForEpisodes: Boolean = true): String? {
        val i = item.images
        if (item.kind == ItemKind.EPISODE && seriesForEpisodes && item.seriesId != null && i.seriesPrimaryTag != null) {
            return url(item.seriesId, ImageType.PRIMARY, i.seriesPrimaryTag, width)
        }
        return i.primaryTag?.let { url(item.id, ImageType.PRIMARY, it, width) }
    }

    /**
     * Landscape image: an episode's own image, else thumb, a standalone video's own image,
     * backdrop, the parent's thumb or backdrop, and as a last resort the primary image.
     */
    fun landscape(item: MediaItem, width: Int = 640): String? = landscapeImage(item)?.let { url(it, width) }

    /**
     * Image for a poster card in grids, search and history. Movies, series, seasons and
     * collections show their poster; episodes the poster of their series, else of their season.
     * A wide picture is only the fallback: [CardImage.wide] tells the card to fit it instead of
     * cropping it. Uses only what the list request already returned.
     */
    fun card(item: MediaItem, width: Int = 400): CardImage? =
        cardImage(item)?.let { CardImage(url(it, width), it.wide) }

    /** Wide background image of the item or its parent, null if there is none. */
    fun backdrop(item: MediaItem, width: Int = 1920): String? {
        val i = item.images
        return when {
            i.backdropTag != null -> url(item.id, ImageType.BACKDROP, i.backdropTag, width)
            i.parentBackdropItemId != null && i.parentBackdropTag != null -> url(i.parentBackdropItemId, ImageType.BACKDROP, i.parentBackdropTag, width)
            else -> null
        }
    }

    fun library(library: Library, width: Int = 480): String? =
        library.primaryTag?.let { url(library.id, ImageType.PRIMARY, it, width) }

    /** Chapter thumbnail, null when the server has no image for [chapter]. */
    fun chapter(itemId: String, chapter: Chapter, width: Int = 360): String? {
        val index = chapter.imageIndex ?: return null
        val tag = chapter.imageTag ?: return null
        return api.imageApi.getItemImageByIndexUrl(
            itemId = itemId.toUUID(),
            imageType = ImageType.CHAPTER,
            imageIndex = index,
            fillWidth = width,
            quality = 90,
            tag = tag,
        )
    }

    private fun url(ref: ImageRef, width: Int): String = url(ref.itemId, ref.type, ref.tag, width)
}

/** A card image URL; [wide] marks a landscape picture that a portrait card must not crop. */
data class CardImage(val url: String, val wide: Boolean)

/** One server image: the item that owns it, its type and tag, and whether it is wide. */
data class ImageRef(val itemId: String, val type: ImageType, val tag: String, val wide: Boolean)

/** Primary images wider than this count as landscape (2:3 posters are 0.67, 16:9 is 1.78). */
private const val WIDE_RATIO = 1.2

/** Whether the item's own primary image is landscape, judged by the ratio Jellyfin reports. */
val MediaItem.hasWidePrimary: Boolean
    get() = when {
        kind == ItemKind.EPISODE -> true
        else -> primaryAspectRatio?.let { it > WIDE_RATIO } ?: (kind == ItemKind.FOLDER || usesVideoThumbnail(kind.name))
    }

/** See [ImageUrls.landscape]. */
fun landscapeImage(item: MediaItem): ImageRef? {
    val i = item.images
    return when {
        item.kind == ItemKind.EPISODE && i.primaryTag != null -> ImageRef(item.id, ImageType.PRIMARY, i.primaryTag, true)
        i.thumbTag != null -> ImageRef(item.id, ImageType.THUMB, i.thumbTag, true)
        usesVideoThumbnail(item.kind.name) && i.primaryTag != null -> ImageRef(item.id, ImageType.PRIMARY, i.primaryTag, item.hasWidePrimary)
        i.backdropTag != null -> ImageRef(item.id, ImageType.BACKDROP, i.backdropTag, true)
        i.parentThumbItemId != null && i.parentThumbTag != null -> ImageRef(i.parentThumbItemId, ImageType.THUMB, i.parentThumbTag, true)
        i.parentBackdropItemId != null && i.parentBackdropTag != null -> ImageRef(i.parentBackdropItemId, ImageType.BACKDROP, i.parentBackdropTag, true)
        i.primaryTag != null -> ImageRef(item.id, ImageType.PRIMARY, i.primaryTag, item.hasWidePrimary)
        else -> null
    }
}

/** See [ImageUrls.card]. */
fun cardImage(item: MediaItem): ImageRef? {
    val i = item.images
    val own = i.primaryTag?.let { ImageRef(item.id, ImageType.PRIMARY, it, item.hasWidePrimary) }
    val series = if (item.seriesId != null && i.seriesPrimaryTag != null) {
        ImageRef(item.seriesId, ImageType.PRIMARY, i.seriesPrimaryTag, false)
    } else {
        null
    }
    // The parent of an episode or season is a season or series, whose primary image is a poster.
    val parent = if (i.parentPrimaryItemId != null && i.parentPrimaryTag != null && i.parentPrimaryItemId != item.id) {
        ImageRef(i.parentPrimaryItemId, ImageType.PRIMARY, i.parentPrimaryTag, false)
    } else {
        null
    }
    return when {
        item.kind == ItemKind.EPISODE -> series ?: parent ?: landscapeImage(item)
        item.kind == ItemKind.SEASON -> own ?: series ?: parent
        usesVideoThumbnail(item.kind.name) -> landscapeImage(item)
        else -> own ?: landscapeImage(item)
    }
}
