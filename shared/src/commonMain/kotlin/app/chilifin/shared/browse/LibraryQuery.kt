package app.chilifin.shared.browse

import app.chilifin.player.browse.LibraryFilter
import app.chilifin.player.browse.LibraryRules

/**
 * Sort order and filters of a library grid for the entire server-side query. The criteria are
 * the portable [LibraryFilter] the web client uses too; [LibraryRules] turns them into the query.
 */
data class LibraryQuery(val filter: LibraryFilter = LibraryFilter()) {
    /** This query with [transform] applied to its filter. */
    fun change(transform: (LibraryFilter) -> LibraryFilter): LibraryQuery = LibraryQuery(transform(filter))
}
