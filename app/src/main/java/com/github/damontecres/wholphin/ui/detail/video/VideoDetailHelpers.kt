package com.github.damontecres.wholphin.ui.detail.video

// ChiliFin: own file, not from Wholphin. Pure formatting, progress and image-selection helpers
// shared by TV home-video grid cards and the slim TV video detail page.

import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.Chapter
import com.github.damontecres.wholphin.services.ImageUrlService
import com.github.damontecres.wholphin.ui.formatDate
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ImageType
import java.util.Locale
import kotlin.time.Duration

/**
 * Playback progress in percent (0..100), or null when not started.
 * Falls back to `playbackPositionTicks / runTimeTicks` if the server omitted `playedPercentage`.
 */
fun playbackProgressPercent(dto: BaseItemDto?): Double? {
    val userData = dto?.userData ?: return null
    userData.playedPercentage?.takeIf { it > 0.0 }?.let { return it.coerceIn(0.0, 100.0) }
    val position = userData.playbackPositionTicks
    val runtime = dto.runTimeTicks ?: return null
    if (position <= 0L || runtime <= 0L) return null
    return (position.toDouble() / runtime.toDouble() * 100.0).coerceIn(0.0, 100.0)
}

/**
 * Best available image URL for a home-video grid card (videos, folders, photo albums, photos).
 * Inspects image tags first so missing artwork falls back directly without issuing a 404 request
 * while scrolling.
 */
fun homeVideoCardImageUrl(
    imageUrlService: ImageUrlService,
    item: BaseItem?,
    preferredType: ImageType = ImageType.PRIMARY,
    fillWidth: Int? = null,
    fillHeight: Int? = null,
): String? {
    if (item == null) return null
    item.imageUrlOverride?.takeIf { it.isNotBlank() }?.let { return it }

    val imageTags = item.data.imageTags.orEmpty()
    val backdropTag = item.data.backdropImageTags?.firstOrNull()?.takeIf { it.isNotBlank() }

    fun taggedUrl(
        type: ImageType,
        tag: String?,
    ): String? =
        tag?.takeIf { it.isNotBlank() }?.let {
            imageUrlService.getItemImageUrl(
                itemId = item.id,
                imageType = type,
                fillWidth = fillWidth,
                fillHeight = fillHeight,
                tag = it,
            )
        }

    return when (preferredType) {
        ImageType.THUMB -> {
            taggedUrl(ImageType.THUMB, imageTags[ImageType.THUMB])
                ?: taggedUrl(ImageType.BACKDROP, backdropTag)
                ?: taggedUrl(ImageType.PRIMARY, imageTags[ImageType.PRIMARY])
        }

        ImageType.BACKDROP -> {
            taggedUrl(ImageType.BACKDROP, backdropTag)
                ?: taggedUrl(ImageType.THUMB, imageTags[ImageType.THUMB])
                ?: taggedUrl(ImageType.PRIMARY, imageTags[ImageType.PRIMARY])
        }

        else -> {
            taggedUrl(preferredType, imageTags[preferredType])
                ?: taggedUrl(ImageType.PRIMARY, imageTags[ImageType.PRIMARY])
                ?: taggedUrl(ImageType.THUMB, imageTags[ImageType.THUMB])
                ?: taggedUrl(ImageType.BACKDROP, backdropTag)
        }
    }
}

/**
 * Best ambient backdrop URL for a standalone video detail screen.
 * Most home videos have a primary frame instead of a dedicated backdrop, so fall back cleanly from
 * Backdrop -> Thumb -> Primary, or null when no artwork exists.
 */
fun videoBackdropUrl(
    imageUrlService: ImageUrlService,
    item: BaseItem?,
): String? =
    homeVideoCardImageUrl(
        imageUrlService = imageUrlService,
        item = item,
        preferredType = ImageType.BACKDROP,
    )

/** Best 16:9 preview image URL for the video detail header, or null if none is available. */
fun videoPreviewImageUrl(
    imageUrlService: ImageUrlService,
    item: BaseItem?,
    fillWidth: Int? = null,
    fillHeight: Int? = null,
): String? =
    homeVideoCardImageUrl(
        imageUrlService = imageUrlService,
        item = item,
        preferredType = ImageType.PRIMARY,
        fillWidth = fillWidth,
        fillHeight = fillHeight,
    )

/** Formats a chapter start position as `M:SS` or `H:MM:SS` (e.g. `0:00`, `12:40`, `1:05:20`). */
fun formatChapterTimestamp(position: Duration): String {
    val totalSeconds = position.inWholeSeconds.coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
    }
}

/** Returns the trimmed chapter title or a localized fallback such as `Chapter 1`. */
fun chapterDisplayTitle(
    chapter: Chapter,
    fallbackNumber: Int,
    fallbackFormat: (Int) -> String,
): String = chapter.name?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackFormat(fallbackNumber)

/** Formatted release/recording date for a video, falling back to production year when absent. */
fun videoDateLabel(dto: BaseItemDto?): String? =
    dto?.premiereDate?.let(::formatDate) ?: dto?.productionYear?.toString()
