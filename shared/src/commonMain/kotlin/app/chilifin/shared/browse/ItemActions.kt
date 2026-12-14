package app.chilifin.shared.browse

import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.model.toMediaItem
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MediaType

/** The watched state Jellyfin confirmed after marking an item watched or unwatched. */
data class PlayedState(
    val played: Boolean,
    val positionTicks: Long,
    val playedPercentage: Double?,
)

/** [item] with the confirmed watched state; everything else (favorite, metadata) stays. */
fun MediaItem.withPlayed(state: PlayedState): MediaItem =
    copy(played = state.played, positionTicks = state.positionTicks, playedPercentage = state.playedPercentage)

/**
 * Items the user can mark watched or unwatched with one click: single videos. Series and seasons
 * change many episodes at once and are left out on purpose.
 */
val MediaItem.canMarkPlayed: Boolean
    get() = kind == ItemKind.MOVIE || kind == ItemKind.EPISODE || kind == ItemKind.VIDEO || kind == ItemKind.MUSIC_VIDEO

/**
 * Trailers, extras and similar titles of a detail page. The flags say which part could not be
 * loaded, so the page can tell "none" from "failed".
 */
data class DetailExtras(
    val trailers: List<MediaItem> = emptyList(),
    val extras: List<MediaItem> = emptyList(),
    val similar: List<MediaItem> = emptyList(),
    val trailersFailed: Boolean = false,
    val extrasFailed: Boolean = false,
    val similarFailed: Boolean = false,
) {
    /** Trailers first, then the other extras, each video once. */
    val videos: List<MediaItem> get() = (trailers + extras).distinctBy { it.id }

    val anyFailed: Boolean get() = trailersFailed || extrasFailed || similarFailed

    companion object {
        fun of(
            trailers: Result<List<MediaItem>>,
            extras: Result<List<MediaItem>>,
            similar: Result<List<MediaItem>>,
        ) = DetailExtras(
            trailers = trailers.getOrDefault(emptyList()),
            extras = extras.getOrDefault(emptyList()),
            similar = similar.getOrDefault(emptyList()),
            trailersFailed = trailers.isFailure,
            extrasFailed = extras.isFailure,
            similarFailed = similar.isFailure,
        )
    }
}

/**
 * A trailer or extra as a playable item. Jellyfin sends local trailers with the type "Trailer",
 * which the shared model does not know; as videos they can go straight to the player.
 */
internal fun BaseItemDto.toExtraItem(): MediaItem {
    val item = toMediaItem()
    // Older servers leave the media type of extras unknown; anything but audio or a photo is a video.
    val video = mediaType != MediaType.AUDIO && mediaType != MediaType.PHOTO && mediaType != MediaType.BOOK
    return if (item.kind == ItemKind.OTHER && video) item.copy(kind = ItemKind.VIDEO) else item
}

internal fun LibrarySort.toItemSortBy(): ItemSortBy = when (this) {
    LibrarySort.NAME -> ItemSortBy.SORT_NAME
    LibrarySort.DATE_ADDED -> ItemSortBy.DATE_CREATED
    LibrarySort.RATING -> ItemSortBy.COMMUNITY_RATING
}

internal fun WatchedFilter.isPlayed(): Boolean? = when (this) {
    WatchedFilter.ALL -> null
    WatchedFilter.WATCHED -> true
    WatchedFilter.UNWATCHED -> false
}
