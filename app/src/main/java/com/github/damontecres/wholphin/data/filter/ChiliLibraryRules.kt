package com.github.damontecres.wholphin.data.filter

// ChiliFin: own file, not from Wholphin. Connects Wholphin's library grids (TV and phone share
// CollectionFolderViewModel) to the shared rules in player-core (LibraryRules), so Android orders,
// pages and filters by resolution like the web and the PC. Wholphin's own sort lists, its extra
// sorts (critic and parental rating, random, aired order ...) and its extra filters (decades,
// studios, 3D, Blu-ray, DVD, parental rating) stay; only the decisions both make go through here.

import app.chilifin.player.browse.LibraryFilter
import app.chilifin.player.browse.LibraryResolution
import app.chilifin.player.browse.LibraryRules
import app.chilifin.player.browse.LibraryScope
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.ui.data.SortAndDirection
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder

/** Sort fields and their directions for a `GetItemsRequest` (same length). */
data class GridOrder(
    val sortBy: List<ItemSortBy>,
    val sortOrder: List<SortOrder>,
)

/**
 * The order of a library grid for [sort] over [types] (the request's `includeItemTypes`, null =
 * not limited), see [LibraryRules.order]: every sort but name ends with name ascending (stable
 * paging), "last played" of a list of shows only becomes `SeriesDatePlayed` and of any other
 * list `DatePlayed`, random and the list's own order get no tie-breaker. [thenBy] adds Android's
 * own later tie-breakers (Wholphin adds the production year in movie libraries).
 */
fun gridOrder(
    sort: SortAndDirection,
    types: Collection<BaseItemKind>?,
    thenBy: List<ItemSortBy> = emptyList(),
): GridOrder {
    val order =
        LibraryRules.order(
            sort = sort.sort.serialName,
            descending = sort.direction == SortOrder.DESCENDING,
            types = types?.map { it.serialName },
            thenBy = thenBy.map { it.serialName },
        )
    // Every name came from ItemSortBy / SortOrder or LibraryRules' Jellyfin names, so none drops.
    val pairs =
        order.sortBy.zip(order.sortOrder).mapNotNull { (field, direction) ->
            val by = ItemSortBy.fromNameOrNull(field) ?: return@mapNotNull null
            val dir = SortOrder.fromNameOrNull(direction) ?: return@mapNotNull null
            by to dir
        }
    return GridOrder(pairs.map { it.first }, pairs.map { it.second })
}

/** The shared resolution value ([LibraryRules.QUALITIES]) of a video type, null for 3D and discs. */
fun FilterVideoType.libraryQuality(): String? =
    when (this) {
        FilterVideoType.FOUR_K -> "4k"
        FilterVideoType.HD -> "hd"
        FilterVideoType.SD -> "sd"
        FilterVideoType.THREE_D, FilterVideoType.BLU_RAY, FilterVideoType.DVD -> null
    }

/** `is4K` / `isHd` for the chosen video types, see [LibraryRules.resolution]. */
fun libraryResolution(videoTypes: Collection<FilterVideoType>?): LibraryResolution =
    LibraryRules.resolution(videoTypes.orEmpty().mapNotNull { it.libraryQuality() })

/** Effective `recursive` flag and `includeItemTypes` for a `CollectionFolderViewModel` query. */
data class FolderQueryScope(
    val recursive: Boolean,
    val includeItemTypes: List<BaseItemKind>?,
)

// Non-folder media types returned when filtering inside a generic folder (excludes Folder / PhotoAlbum).
private val FOLDER_FILTER_OPENABLES =
    LibraryRules.kinds(LibraryScope.FOLDER) + "Photo"

/**
 * Resolves `recursive` and `includeItemTypes` for a `CollectionFolderViewModel` grid through the
 * shared [LibraryRules] in `player-core`.
 *
 * - Explicit `filter.includeItemTypes` (movie, series, music, box-set tabs) stay untouched.
 * - Home video libraries (`CollectionType.HOMEVIDEOS`), `PhotoAlbum`s and non-recursive `Folder`s
 *   browse one level at a time (including `Folder` and `PhotoAlbum` containers) when unfiltered,
 *   and switch to recursive media-only queries when any filter narrows the list so filters reach
 *   recordings inside nested folders and photo albums.
 */
fun folderQueryScope(
    item: BaseItem?,
    defaultRecursive: Boolean,
    filter: GetItemsFilter,
): FolderQueryScope {
    val explicitTypes = filter.includeItemTypes?.takeIf { it.isNotEmpty() }
    if (explicitTypes != null) {
        return FolderQueryScope(
            recursive = defaultRecursive,
            includeItemTypes = explicitTypes,
        )
    }

    val scope: LibraryScope
    val openable: Collection<String>?
    when {
        item?.data?.collectionType == CollectionType.HOMEVIDEOS -> {
            scope = LibraryScope.HOME_VIDEOS
            openable = null
        }

        !defaultRecursive &&
            (item?.type == BaseItemKind.PHOTO_ALBUM || item?.data?.collectionType == CollectionType.PHOTOS) -> {
            scope = LibraryScope.HOME_VIDEOS
            openable = null
        }

        !defaultRecursive && item?.type == BaseItemKind.FOLDER -> {
            scope = LibraryScope.FOLDER
            openable = FOLDER_FILTER_OPENABLES
        }

        else -> {
            return FolderQueryScope(
                recursive = defaultRecursive,
                includeItemTypes = null,
            )
        }
    }

    return folderQueryScope(scope, filter, openable)
}

/** The SDK applies the actual filters. Only their presence affects which level to fetch. */
internal fun folderQueryScope(
    scope: LibraryScope,
    filter: GetItemsFilter,
    openable: Collection<String>?,
): FolderQueryScope {
    val narrowed =
        filter.played != null || filter.favorite != null || filter.minCommunityRating != null ||
            !filter.genres.isNullOrEmpty() || !filter.tags.isNullOrEmpty() ||
            !filter.officialRatings.isNullOrEmpty() || !filter.persons.isNullOrEmpty() ||
            !filter.studios.isNullOrEmpty() || !filter.years.isNullOrEmpty() ||
            !filter.decades.isNullOrEmpty() || !filter.videoTypes.isNullOrEmpty()
    val request = LibraryRules.request(LibraryFilter(), scope, searching = narrowed, openable = openable)
    return FolderQueryScope(
        recursive = request.recursive,
        includeItemTypes = request.includeItemTypes?.mapNotNull { BaseItemKind.fromNameOrNull(it) },
    )
}
