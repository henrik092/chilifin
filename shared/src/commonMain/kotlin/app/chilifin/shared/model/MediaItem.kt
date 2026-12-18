package app.chilifin.shared.model

import app.chilifin.shared.playback.Chapter
import app.chilifin.shared.playback.chaptersOf
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ImageType

/** Jellyfin's time unit: 10,000,000 ticks per second. */
const val TICKS_PER_SECOND = 10_000_000L

fun ticksToSeconds(ticks: Long): Double = ticks.toDouble() / TICKS_PER_SECOND

fun secondsToTicks(seconds: Double): Long = (seconds * TICKS_PER_SECOND).toLong()

/** What the UI distinguishes. Everything else is [OTHER]. */
enum class ItemKind { MOVIE, SERIES, SEASON, EPISODE, COLLECTION, FOLDER, VIDEO, MUSIC_VIDEO, PLAYLIST, OTHER }

/**
 * The part of a Jellyfin item the UIs need, independent of the SDK's large DTO. Ids are strings
 * (Jellyfin's UUIDs) so this class has no platform types.
 */
data class MediaItem(
    val id: String,
    val name: String,
    val kind: ItemKind,
    val overview: String? = null,
    val productionYear: Int? = null,
    val endYear: Int? = null,
    val status: String? = null,
    val runTimeTicks: Long? = null,
    val officialRating: String? = null,
    val communityRating: Float? = null,
    val genres: List<String> = emptyList(),
    val seriesId: String? = null,
    val seriesName: String? = null,
    val seasonId: String? = null,
    val seasonName: String? = null,
    val indexNumber: Int? = null,
    val parentIndexNumber: Int? = null,
    val positionTicks: Long = 0,
    val playedPercentage: Double? = null,
    val played: Boolean = false,
    val unplayedCount: Int? = null,
    val childCount: Int? = null,
    val images: ItemImages = ItemImages(),
    val primaryAspectRatio: Double? = null,
    val isFolder: Boolean = false,
    /**
     * When the user last played it, as ISO local date-time of the device ("2026-12-07T17:37:09.590"):
     * the SDK converts Jellyfin's UTC time to the local zone. null if never played.
     */
    val lastPlayed: String? = null,
    val isFavorite: Boolean = false,
    val chapters: List<Chapter> = emptyList(),
) {
    /**
     * Has a saved position. Also true for items marked as watched that are being watched again:
     * Jellyfin keeps the watched mark and stores the new position.
     */
    val isResumable: Boolean get() = positionTicks > 0

    /** Remaining time of a started item in ticks, null if not started or unknown. */
    val remainingTicks: Long?
        get() {
            val total = runTimeTicks ?: return null
            if (positionTicks <= 0) return null
            return (total - positionTicks).takeIf { it > 0 }
        }

    /** Can be handed to the player directly (no folder, no series). */
    val isPlayable: Boolean
        get() = kind == ItemKind.MOVIE || kind == ItemKind.EPISODE || kind == ItemKind.VIDEO || kind == ItemKind.MUSIC_VIDEO
}

/** Image ids and tags. An image is identified by the item that owns it plus its tag. */
data class ItemImages(
    val primaryTag: String? = null,
    val thumbTag: String? = null,
    val backdropTag: String? = null,
    /** Item that owns a usable landscape image when the item itself has none (series, parent). */
    val parentThumbItemId: String? = null,
    val parentThumbTag: String? = null,
    val parentBackdropItemId: String? = null,
    val parentBackdropTag: String? = null,
    val seriesPrimaryTag: String? = null,
    /**
     * Nearest parent with a primary image (for episodes usually the season). Jellyfin sends it
     * with the item, so it costs no extra request; it is not always present.
     */
    val parentPrimaryItemId: String? = null,
    val parentPrimaryTag: String? = null,
)

/** A library ("user view") such as Movies or Shows. */
data class Library(
    val id: String,
    val name: String,
    val type: LibraryType,
    val primaryTag: String? = null,
)

enum class LibraryType { MOVIES, SHOWS, HOME_VIDEOS, COLLECTIONS, MUSIC_VIDEOS, MIXED, OTHER }

fun CollectionType?.toLibraryType(): LibraryType = when (this) {
    CollectionType.MOVIES -> LibraryType.MOVIES
    CollectionType.TVSHOWS -> LibraryType.SHOWS
    CollectionType.HOMEVIDEOS -> LibraryType.HOME_VIDEOS
    CollectionType.BOXSETS -> LibraryType.COLLECTIONS
    CollectionType.MUSICVIDEOS -> LibraryType.MUSIC_VIDEOS
    null, CollectionType.UNKNOWN, CollectionType.FOLDERS -> LibraryType.MIXED
    else -> LibraryType.OTHER
}

fun BaseItemKind.toItemKind(): ItemKind = when (this) {
    BaseItemKind.MOVIE -> ItemKind.MOVIE
    BaseItemKind.SERIES -> ItemKind.SERIES
    BaseItemKind.SEASON -> ItemKind.SEASON
    BaseItemKind.EPISODE -> ItemKind.EPISODE
    BaseItemKind.BOX_SET -> ItemKind.COLLECTION
    BaseItemKind.FOLDER, BaseItemKind.COLLECTION_FOLDER, BaseItemKind.USER_VIEW, BaseItemKind.PHOTO_ALBUM -> ItemKind.FOLDER
    BaseItemKind.VIDEO -> ItemKind.VIDEO
    BaseItemKind.MUSIC_VIDEO -> ItemKind.MUSIC_VIDEO
    BaseItemKind.PLAYLIST -> ItemKind.PLAYLIST
    else -> ItemKind.OTHER
}

/** Year from Jellyfin's ISO date ("2018-04-02T00:00:00"); the SDK's date type is platform specific. */
private fun yearOf(date: Any?): Int? = date?.toString()?.take(4)?.toIntOrNull()

fun BaseItemDto.toMediaItem(): MediaItem = MediaItem(
    id = id.toString(),
    name = name.orEmpty(),
    kind = type.toItemKind(),
    overview = overview,
    productionYear = productionYear ?: yearOf(premiereDate),
    endYear = yearOf(endDate),
    status = status,
    runTimeTicks = runTimeTicks,
    officialRating = officialRating,
    communityRating = communityRating,
    genres = genres.orEmpty(),
    seriesId = seriesId?.toString(),
    seriesName = seriesName,
    seasonId = seasonId?.toString(),
    seasonName = seasonName,
    indexNumber = indexNumber,
    parentIndexNumber = parentIndexNumber,
    positionTicks = userData?.playbackPositionTicks ?: 0,
    playedPercentage = userData?.playedPercentage,
    played = userData?.played ?: false,
    unplayedCount = userData?.unplayedItemCount,
    childCount = childCount,
    images = ItemImages(
        primaryTag = imageTags?.get(ImageType.PRIMARY),
        thumbTag = imageTags?.get(ImageType.THUMB),
        backdropTag = backdropImageTags?.firstOrNull(),
        parentThumbItemId = parentThumbItemId?.toString(),
        parentThumbTag = parentThumbImageTag,
        parentBackdropItemId = parentBackdropItemId?.toString(),
        parentBackdropTag = parentBackdropImageTags?.firstOrNull(),
        seriesPrimaryTag = seriesPrimaryImageTag,
        parentPrimaryItemId = parentPrimaryImageItemId,
        parentPrimaryTag = parentPrimaryImageTag,
    ),
    primaryAspectRatio = primaryImageAspectRatio,
    isFolder = isFolder ?: false,
    lastPlayed = userData?.lastPlayedDate?.toString(),
    isFavorite = userData?.isFavorite ?: false,
    chapters = chaptersOf(chapters, runTimeTicks?.takeIf { it > 0 }?.let(::ticksToSeconds)),
)

fun BaseItemDto.toLibrary(): Library = Library(
    id = id.toString(),
    name = name.orEmpty(),
    type = collectionType.toLibraryType(),
    primaryTag = imageTags?.get(ImageType.PRIMARY),
)

/** One page of a paged list. */
data class Page<T>(
    val items: List<T>,
    val startIndex: Int,
    val totalCount: Int,
    /** Rows received, including unplayable playlist types omitted from the desktop grid. */
    val consumed: Int = items.size,
) {
    val hasMore: Boolean get() = startIndex + consumed < totalCount
}
