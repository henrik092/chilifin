package app.chilifin.shared.browse

import app.chilifin.player.browse.LibraryFilter
import app.chilifin.player.browse.LibraryRules

/** The first three desktop sorts; [LibraryFilter.sort] holds any of [LibraryRules.SORTS]. */
enum class LibrarySort(val key: String) {
    NAME(LibraryRules.NAME),
    DATE_ADDED(LibraryRules.DATE_ADDED),
    RATING(LibraryRules.RATING),
}

enum class WatchedFilter(val key: String) {
    ALL(""),
    WATCHED(LibraryRules.WATCHED),
    UNWATCHED(LibraryRules.UNWATCHED),
}

/**
 * Sort order and filters of a library grid for the entire server-side query. The criteria are
 * the portable [LibraryFilter] the web client uses too; [LibraryRules] turns them into the query.
 */
class LibraryQuery(val filter: LibraryFilter = LibraryFilter()) {
    /** The original desktop criteria (sort, direction, watched state, favorites only). */
    constructor(
        sort: LibrarySort,
        ascending: Boolean = sort == LibrarySort.NAME,
        watched: WatchedFilter = WatchedFilter.ALL,
        favoritesOnly: Boolean = false,
    ) : this(LibraryFilter(sort = sort.key, descending = !ascending, watched = watched.key, favorite = favoritesOnly))

    fun copy(watched: WatchedFilter): LibraryQuery = LibraryQuery(filter.copy(watched = watched.key))

    /** This query with [transform] applied to its filter. */
    fun change(transform: (LibraryFilter) -> LibraryFilter): LibraryQuery = LibraryQuery(transform(filter))

    override fun equals(other: Any?): Boolean = other is LibraryQuery && other.filter == filter
    override fun hashCode(): Int = filter.hashCode()
    override fun toString(): String = "LibraryQuery($filter)"
}
