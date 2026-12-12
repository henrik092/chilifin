package app.chilifin.shared.browse

enum class LibrarySort { NAME, DATE_ADDED, RATING }

enum class WatchedFilter { ALL, WATCHED, UNWATCHED }

/** Sort order and user-data filters for the entire server-side library query. */
data class LibraryQuery(
    val sort: LibrarySort = LibrarySort.NAME,
    val ascending: Boolean = sort == LibrarySort.NAME,
    val watched: WatchedFilter = WatchedFilter.ALL,
    val favoritesOnly: Boolean = false,
)
