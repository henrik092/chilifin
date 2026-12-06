package app.chilifin.shared.model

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
     * Landscape image: an episode's own image, else thumb, backdrop, the parent's thumb or
     * backdrop, and as a last resort the primary image.
     */
    fun landscape(item: MediaItem, width: Int = 640): String? {
        val i = item.images
        return when {
            item.kind == ItemKind.EPISODE && i.primaryTag != null -> url(item.id, ImageType.PRIMARY, i.primaryTag, width)
            i.thumbTag != null -> url(item.id, ImageType.THUMB, i.thumbTag, width)
            i.backdropTag != null -> url(item.id, ImageType.BACKDROP, i.backdropTag, width)
            i.parentThumbItemId != null && i.parentThumbTag != null -> url(i.parentThumbItemId, ImageType.THUMB, i.parentThumbTag, width)
            i.parentBackdropItemId != null && i.parentBackdropTag != null -> url(i.parentBackdropItemId, ImageType.BACKDROP, i.parentBackdropTag, width)
            i.primaryTag != null -> url(item.id, ImageType.PRIMARY, i.primaryTag, width)
            else -> null
        }
    }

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
}
