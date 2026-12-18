package app.chilifin.player.browse

/**
 * Which sorts, item types and filters a library grid offers, how stored values are cleaned, and
 * the `/Items` query they produce. The web client (through the JS exports) and the PC app use
 * this one rule, so the same choice gives the same list on both.
 *
 * The lists follow the web client's controls and Wholphin's per-type lists on Android
 * (`SortAndDirection.kt`, `ItemFilterBy.kt`). Criteria that give a wrong or empty list are left
 * out instead of offered:
 * - "Plays" for a list of shows only: Jellyfin counts plays per episode, a show stays at 0.
 * - "Last played" for a list of shows only becomes `SeriesDatePlayed`; `DatePlayed` of a show
 *   is not set when its episodes are played.
 * - Random order is not offered: every page would come from a new shuffle, so paging would
 *   repeat and skip titles.
 * - Resolution and languages only where the list holds videos; the rating and year not for
 *   playlists.
 */
object LibraryRules {
    const val NAME = "SortName"
    const val DATE_ADDED = "DateCreated"
    const val RATING = "CommunityRating"
    const val RELEASE = "PremiereDate"
    const val RUNTIME = "Runtime"
    const val LAST_PLAYED = "DatePlayed"
    const val PLAYS = "PlayCount"
    const val LAST_EPISODE_ADDED = "DateLastContentAdded"

    /** "Last played" as Jellyfin sorts a list of shows; [order] picks it, a grid never offers it. */
    const val SERIES_LAST_PLAYED = "SeriesDatePlayed"

    /** Android-only orders [order] accepts but no shared grid offers (see [order]). */
    const val RANDOM = "Random"
    const val LIST_ORDER = "Default"

    /** Every sort a grid can offer, in display order. */
    val SORTS = listOf(NAME, DATE_ADDED, RATING, RELEASE, RUNTIME, LAST_PLAYED, PLAYS, LAST_EPISODE_ADDED)

    const val WATCHED = "yes"
    const val UNWATCHED = "no"
    val WATCHED_STATES = listOf(WATCHED, UNWATCHED)

    /** Resolution filter values: 4K, HD (720p and up) and SD (below HD, like Android). */
    val QUALITIES = listOf("4k", "hd", "sd")

    /** Minimum ratings offered in the menus; stored values 1..9 stay valid (Android offers 1+). */
    val RATINGS = listOf(5, 6, 7, 8, 9)
    val LETTERS = ('A'..'Z').map { it.toString() }
    const val MIN_YEAR = 1800
    const val MAX_YEAR = 2100

    /** Filter field names (as in [LibraryFilter]) a grid can offer, in display order. */
    val FIELDS = listOf(
        LibraryFilter.KIND, LibraryFilter.LETTER, LibraryFilter.WATCHED, LibraryFilter.FAVORITE,
        LibraryFilter.GENRE, LibraryFilter.TAG, LibraryFilter.AUDIO, LibraryFilter.SUBTITLE,
        LibraryFilter.QUALITY, LibraryFilter.RATING, LibraryFilter.YEAR,
    )

    private const val MOVIE = "Movie"
    private const val SERIES = "Series"
    private const val EPISODE = "Episode"
    private const val BOX_SET = "BoxSet"
    private const val VIDEO = "Video"
    private const val MUSIC_VIDEO = "MusicVideo"
    private const val ALBUM = "MusicAlbum"
    private const val ARTIST = "MusicArtist"
    private const val AUDIO = "Audio"
    private const val PLAYLIST = "Playlist"
    private const val PERSON = "Person"
    // Jellyfin can classify a folder with both photos and videos as a photo album.
    private val HOME_VIDEO_FOLDERS = listOf("Folder", "PhotoAlbum")
    private val VIDEO_TYPES = setOf(MOVIE, SERIES, EPISODE, VIDEO, MUSIC_VIDEO)

    /** What a search lists when no type is chosen (the web search page). */
    val SEARCH_TYPES = listOf(MOVIE, SERIES, EPISODE, BOX_SET, VIDEO, "Person", ARTIST, ALBUM, MUSIC_VIDEO, AUDIO, PLAYLIST)

    /**
     * The types a grid lists when no type is chosen; null lets the server list everything (a plain
     * folder shows its own children, favorites everything that was marked).
     */
    fun defaultTypes(scope: LibraryScope): List<String>? = when (scope) {
        LibraryScope.MOVIES -> listOf(MOVIE, BOX_SET)
        LibraryScope.SHOWS -> listOf(SERIES)
        LibraryScope.MUSIC -> listOf(ALBUM, ARTIST)
        LibraryScope.MUSIC_VIDEOS -> listOf(MUSIC_VIDEO)
        LibraryScope.COLLECTIONS -> listOf(BOX_SET)
        LibraryScope.PLAYLISTS -> listOf(PLAYLIST)
        LibraryScope.HOME_VIDEOS -> listOf(VIDEO, "Photo") + HOME_VIDEO_FOLDERS
        LibraryScope.SEARCH -> SEARCH_TYPES
        LibraryScope.FOLDER, LibraryScope.FAVORITES -> null
    }

    /**
     * The item types the type filter offers. [openable] limits them to what the host can open (the
     * PC app has no music or people pages); null means everything.
     */
    fun kinds(scope: LibraryScope, openable: Collection<String>? = null): List<String> = when (scope) {
        LibraryScope.MOVIES -> listOf(MOVIE, BOX_SET)
        LibraryScope.SHOWS -> listOf(SERIES, EPISODE)
        LibraryScope.MUSIC -> listOf(ALBUM, AUDIO)
        LibraryScope.MUSIC_VIDEOS -> listOf(MUSIC_VIDEO)
        LibraryScope.COLLECTIONS -> listOf(BOX_SET)
        LibraryScope.PLAYLISTS -> listOf(PLAYLIST)
        LibraryScope.HOME_VIDEOS -> listOf(VIDEO)
        LibraryScope.FOLDER -> listOf(MOVIE, SERIES, EPISODE, BOX_SET, VIDEO, MUSIC_VIDEO, ALBUM, AUDIO)
        LibraryScope.FAVORITES, LibraryScope.SEARCH ->
            listOf(MOVIE, SERIES, EPISODE, BOX_SET, VIDEO, MUSIC_VIDEO, ALBUM, AUDIO, PLAYLIST, PERSON)
    }.filter { openable == null || it in openable }

    /** The types the list holds for [kind] (empty = the scope's own); null = not limited. */
    private fun listedTypes(scope: LibraryScope, kind: String): List<String>? =
        if (kind.isNotEmpty()) listOf(kind) else defaultTypes(scope)

    private fun showsOnly(scope: LibraryScope, kind: String) = listedTypes(scope, kind) == listOf(SERIES)

    /** The sorts offered for [scope] with the type filter at [kind], in display order. */
    fun sorts(scope: LibraryScope, kind: String = ""): List<String> =
        if (showsOnly(scope, kind)) SORTS - PLAYS else SORTS - LAST_EPISODE_ADDED

    /** A new sort starts descending except by name, so "Date added" shows the newest first. */
    fun descendingByDefault(sort: String): Boolean = sort != NAME

    /** The filter fields offered for [scope] with the type filter at [kind]. */
    fun fields(scope: LibraryScope, kind: String = "", openable: Collection<String>? = null): List<String> {
        val types = listedTypes(scope, kind)
        val videos = types == null || types.any { it in VIDEO_TYPES }
        return FIELDS.filter { field ->
            when (field) {
                LibraryFilter.KIND -> kinds(scope, openable).size > 1
                LibraryFilter.FAVORITE -> scope != LibraryScope.FAVORITES
                LibraryFilter.AUDIO, LibraryFilter.SUBTITLE, LibraryFilter.QUALITY -> videos
                LibraryFilter.RATING, LibraryFilter.YEAR -> scope != LibraryScope.PLAYLISTS
                else -> true
            }
        }
    }

    /** The year as a number, or null while it is not four digits in [MIN_YEAR]..[MAX_YEAR]. */
    fun year(text: String): Int? =
        text.trim().takeIf { it.length == 4 && it.all(Char::isDigit) }?.toInt()?.takeIf { it in MIN_YEAR..MAX_YEAR }

    private fun rating(text: String): Int? = text.trim().toIntOrNull()?.takeIf { it in 1..9 }

    /**
     * [filter] with everything the grid cannot use reset: an unknown or unsuitable sort (back to
     * name, ascending), a type, field or value this [scope] does not offer, a partial year. Stored
     * filters pass through here before they are shown or sent, so an old or broken entry never
     * hides results behind a control that does not show it.
     */
    fun clean(filter: LibraryFilter, scope: LibraryScope, openable: Collection<String>? = null): LibraryFilter {
        // Older desktop versions saved a Video kind for home libraries. That hidden
        // restriction would bypass the folder level even when no filter is visible.
        val kind = filter.kind.takeIf { scope != LibraryScope.HOME_VIDEOS && it in kinds(scope, openable) }.orEmpty()
        val sortOk = filter.sort in sorts(scope, kind)
        val fields = fields(scope, kind, openable)
        fun allowed(field: String) = field in fields
        return LibraryFilter(
            sort = if (sortOk) filter.sort else NAME,
            descending = sortOk && filter.descending,
            kind = kind,
            watched = filter.watched.takeIf { it in WATCHED_STATES }.orEmpty(),
            favorite = filter.favorite && allowed(LibraryFilter.FAVORITE),
            genre = filter.genre.trim().takeIf { allowed(LibraryFilter.GENRE) }.orEmpty(),
            tag = filter.tag.trim().takeIf { allowed(LibraryFilter.TAG) }.orEmpty(),
            year = year(filter.year)?.takeIf { allowed(LibraryFilter.YEAR) }?.toString().orEmpty(),
            rating = rating(filter.rating)?.takeIf { allowed(LibraryFilter.RATING) }?.toString().orEmpty(),
            quality = filter.quality.lowercase().takeIf { it in QUALITIES && allowed(LibraryFilter.QUALITY) }.orEmpty(),
            audio = filter.audio.trim().takeIf { allowed(LibraryFilter.AUDIO) }.orEmpty(),
            subtitle = filter.subtitle.trim().takeIf { allowed(LibraryFilter.SUBTITLE) }.orEmpty(),
            letter = filter.letter.trim().uppercase().takeIf { it in LETTERS }.orEmpty(),
        )
    }

    /**
     * [filter] without a genre, tag or language the server no longer lists (renamed, removed or
     * from another server). Only call it with options that loaded; a failed load keeps the filter.
     */
    fun prune(filter: LibraryFilter, options: LibraryFilterOptions): LibraryFilter {
        fun keep(value: String, list: List<LibraryOption>) = if (list.any { it.value == value }) value else ""
        return filter.copy(
            genre = keep(filter.genre, options.genres),
            tag = keep(filter.tag, options.tags),
            audio = keep(filter.audio, options.audio),
            subtitle = keep(filter.subtitle, options.subtitle),
        )
    }

    /** True when the cleaned [filter] narrows the list beyond the scope's own types. */
    fun narrows(filter: LibraryFilter): Boolean = filter.copy(sort = NAME, descending = false) != LibraryFilter()

    /**
     * The `/Items` criteria for [filter] in [scope]. The filter is [clean]ed first. [searching] is
     * true while the user has a search term in this grid: then a folder searches below itself and a
     * search in name order uses the server's relevance order instead. With [openable], a list that
     * would otherwise hold every type (a filtered folder, favorites) holds only those types.
     *
     * Every sort except name ends with name ascending, so titles with the same date or rating keep
     * their order from page to page.
     */
    fun request(
        filter: LibraryFilter,
        scope: LibraryScope,
        searching: Boolean = false,
        openable: Collection<String>? = null,
    ): LibraryRequest {
        val f = clean(filter, scope, openable)
        // Home video folders often represent channels. Listing their contents alongside them
        // duplicates the same recordings at every level. Searches and filters still reach inside.
        val hierarchical = scope == LibraryScope.FOLDER || scope == LibraryScope.HOME_VIDEOS
        val recursive = !hierarchical || searching || narrows(f)
        val types = when {
            f.kind.isNotEmpty() -> listOf(f.kind)
            else -> defaultTypes(scope)?.filter { type ->
                (openable == null || type in openable) &&
                    !(scope == LibraryScope.HOME_VIDEOS && recursive && type in HOME_VIDEO_FOLDERS)
            } ?: openable?.toList()?.takeIf { recursive }
        }
        val relevance = scope == LibraryScope.SEARCH && searching && f.sort == NAME && !f.descending
        val sorting = if (relevance) null else order(f.sort, f.descending, listedTypes(scope, f.kind))
        val resolution = resolution(listOf(f.quality))
        return LibraryRequest(
            recursive = recursive,
            includeItemTypes = types,
            sortBy = sorting?.sortBy,
            sortOrder = sorting?.sortOrder,
            isPlayed = when (f.watched) {
                WATCHED -> true
                UNWATCHED -> false
                else -> null
            },
            isFavorite = if (scope == LibraryScope.FAVORITES || f.favorite) true else null,
            genreIds = f.genre.ifEmpty { null }?.let(::listOf),
            tags = f.tag.ifEmpty { null }?.let(::listOf),
            years = year(f.year)?.let(::listOf),
            minCommunityRating = rating(f.rating)?.toDouble(),
            is4K = resolution.is4K,
            isHd = resolution.isHd,
            audioLanguages = f.audio.ifEmpty { null }?.let(::listOf),
            subtitleLanguages = f.subtitle.ifEmpty { null }?.let(::listOf),
            nameStartsWith = f.letter.ifEmpty { null },
        )
    }

    /**
     * The sort fields and directions for [sort] over a list of [types] (Jellyfin `BaseItemKind`
     * names; null or empty = not known). Hosts with their own sort menus (Android) use this so a
     * grid pages and orders like the web and the PC:
     * - Every sort except name ends with name ascending, so titles with the same date or rating
     *   keep their order from page to page. [thenBy] adds a host's own later tie-breakers.
     * - "Last played" of a list of shows only is [SERIES_LAST_PLAYED], of any other known list
     *   [LAST_PLAYED], whichever of the two was chosen. With unknown [types] it stays as given.
     * - [RANDOM] and [LIST_ORDER] (a collection's or playlist's own order) get no tie-breaker:
     *   random order cannot page stably anyway, and the list order is the server's.
     * - Sorts the shared grids do not offer (e.g. `CriticRating`) pass through with the name
     *   tie-breaker; checking what a grid offers stays with [clean] or the host's lists.
     */
    fun order(
        sort: String,
        descending: Boolean,
        types: Collection<String>?,
        thenBy: List<String> = emptyList(),
    ): LibraryOrder {
        val direction = if (descending) "Descending" else "Ascending"
        val wire = when {
            types.isNullOrEmpty() || (sort != LAST_PLAYED && sort != SERIES_LAST_PLAYED) -> sort
            types.toSet() == setOf(SERIES) -> SERIES_LAST_PLAYED
            else -> LAST_PLAYED
        }
        if (wire == LIST_ORDER) return LibraryOrder(emptyList(), emptyList())
        if (wire == RANDOM) return LibraryOrder(listOf(RANDOM), listOf(direction))
        val tail = (listOf(NAME) + thenBy).distinct().filter { it != wire }
        return LibraryOrder(listOf(wire) + tail, listOf(direction) + tail.map { "Ascending" })
    }

    /**
     * The `is4K` / `isHd` parameters for a set of chosen [QUALITIES] (other values are ignored).
     * Several choices mean "any of them", like the other multi-choice filters. Jellyfin counts 4K
     * as HD (by width), so:
     * - 4K alone: `is4K`. HD, with or without 4K: `isHd = true`. SD alone: `isHd = false`.
     * - HD and SD together cover everything: no resolution filter.
     * - 4K and SD together cannot be one query; the list is not limited by resolution rather
     *   than left empty.
     */
    fun resolution(qualities: Collection<String>): LibraryResolution {
        val chosen = qualities.map { it.trim().lowercase() }.filter { it in QUALITIES }.toSet()
        val hd = "hd" in chosen || "4k" in chosen
        val sd = "sd" in chosen
        return when {
            chosen.isEmpty() || (hd && sd) -> LibraryResolution()
            chosen == setOf("4k") -> LibraryResolution(is4K = true)
            hd -> LibraryResolution(isHd = true)
            else -> LibraryResolution(isHd = false)
        }
    }
}

/** Sort fields with their directions, as [LibraryRules.order] produces them (same length). */
data class LibraryOrder(val sortBy: List<String>, val sortOrder: List<String>)

/** The resolution parameters of `/Items`; null leaves one out. See [LibraryRules.resolution]. */
data class LibraryResolution(val is4K: Boolean? = null, val isHd: Boolean? = null)
