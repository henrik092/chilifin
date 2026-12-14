package app.chilifin.player.browse

/**
 * Sort order and filters of one library grid, the same on the web and the PC. All values use
 * Jellyfin's wire names (`SortName`, `Movie`, genre ids, ISO language codes), so a host passes
 * them to its SDK without a mapping table. An empty string means "not set".
 *
 * The web client stores this per account and library as an object with exactly these field
 * names ([toMap] / [of]), so the names must not change.
 */
data class LibraryFilter(
    /** One of [LibraryRules.SORTS]. */
    val sort: String = LibraryRules.NAME,
    val descending: Boolean = false,
    /** One item type (`BaseItemKind`), or empty for the library's own types. */
    val kind: String = "",
    /** [LibraryRules.WATCHED], [LibraryRules.UNWATCHED] or empty. */
    val watched: String = "",
    val favorite: Boolean = false,
    /** Genre id from the server's filter list. */
    val genre: String = "",
    val tag: String = "",
    /** Four digits, see [LibraryRules.year]. Kept as typed so a text field can hold a partial year. */
    val year: String = "",
    /** Minimum community rating 1..9 as text. */
    val rating: String = "",
    /** One of [LibraryRules.QUALITIES]. */
    val quality: String = "",
    /** Audio language as the server lists it (`AudioLanguages[].Value`). */
    val audio: String = "",
    /** Subtitle language as the server lists it (`SubtitleLanguages[].Value`). */
    val subtitle: String = "",
    /** One capital letter A..Z: titles starting with it. */
    val letter: String = "",
) {
    /** The fields under the names the web client stores; booleans stay booleans. */
    fun toMap(): Map<String, Any> = linkedMapOf(
        SORT to sort, DESC to descending, KIND to kind, WATCHED to watched, FAVORITE to favorite,
        GENRE to genre, TAG to tag, YEAR to year, RATING to rating, QUALITY to quality,
        AUDIO to audio, SUBTITLE to subtitle, LETTER to letter,
    )

    companion object {
        const val SORT = "sort"
        const val DESC = "desc"
        const val KIND = "kind"
        const val WATCHED = "watched"
        const val FAVORITE = "favorite"
        const val GENRE = "genre"
        const val TAG = "tag"
        const val YEAR = "year"
        const val RATING = "rating"
        const val QUALITY = "quality"
        const val AUDIO = "audio"
        const val SUBTITLE = "subtitle"
        const val LETTER = "letter"

        /**
         * Reads stored or foreign values. Never throws: a missing or wrongly typed field gets its
         * default (numbers become text, so an old stored `rating: 7` still works). This does not
         * check the values against a library; that is [LibraryRules.clean].
         */
        fun of(values: Map<String, Any?>): LibraryFilter {
            fun text(key: String): String = when (val v = values[key]) {
                is String -> v.trim()
                is Int, is Long -> v.toString()
                is Double -> if (v % 1.0 == 0.0 && v in -1e9..1e9) v.toLong().toString() else ""
                is Float -> if (v % 1f == 0f) v.toLong().toString() else ""
                else -> ""
            }
            fun flag(key: String): Boolean = when (val v = values[key]) {
                is Boolean -> v
                is String -> v == "true"
                else -> false
            }
            return LibraryFilter(
                sort = text(SORT).ifEmpty { LibraryRules.NAME },
                descending = flag(DESC),
                kind = text(KIND),
                watched = text(WATCHED),
                favorite = flag(FAVORITE),
                genre = text(GENRE),
                tag = text(TAG),
                year = text(YEAR),
                rating = text(RATING),
                quality = text(QUALITY),
                audio = text(AUDIO),
                subtitle = text(SUBTITLE),
                letter = text(LETTER),
            )
        }
    }
}

/**
 * Where a grid is shown. It decides which item types a grid lists, which sorts and filters make
 * sense, and whether a plain folder shows its own children or searches below it.
 *
 * [key] is the Jellyfin collection type of a library, `favorites` or `search`. Anything else
 * (no collection type, `folders`, books, photos, a collection opened as a folder) is [FOLDER].
 */
enum class LibraryScope(val key: String) {
    MOVIES("movies"),
    SHOWS("tvshows"),
    MUSIC("music"),
    MUSIC_VIDEOS("musicvideos"),
    COLLECTIONS("boxsets"),
    PLAYLISTS("playlists"),
    HOME_VIDEOS("homevideos"),
    FOLDER("folder"),
    FAVORITES("favorites"),
    SEARCH("search"),
    ;

    companion object {
        fun of(key: String?): LibraryScope {
            val k = key?.trim()?.lowercase() ?: return FOLDER
            return entries.firstOrNull { it.key == k } ?: FOLDER
        }
    }
}

/** One entry of a server filter list: [value] goes into the query, [label] is shown. */
data class LibraryOption(val value: String, val label: String)

/** What the server offers below one library (`/Items/Filters2`). An empty list hides the filter. */
data class LibraryFilterOptions(
    val genres: List<LibraryOption> = emptyList(),
    val tags: List<LibraryOption> = emptyList(),
    val audio: List<LibraryOption> = emptyList(),
    val subtitle: List<LibraryOption> = emptyList(),
)

/**
 * The `/Items` query for a [LibraryFilter], with Jellyfin's parameter names. Null means "leave the
 * parameter out". Paging (`startIndex`, `limit`), the parent, the user and the fields stay with the
 * host, so every page of one grid sends the same criteria.
 */
data class LibraryRequest(
    val recursive: Boolean,
    val includeItemTypes: List<String>? = null,
    /** Null only for a search in relevance order. */
    val sortBy: List<String>? = null,
    val sortOrder: List<String>? = null,
    val isPlayed: Boolean? = null,
    val isFavorite: Boolean? = null,
    val genreIds: List<String>? = null,
    val tags: List<String>? = null,
    val years: List<Int>? = null,
    val minCommunityRating: Double? = null,
    val is4K: Boolean? = null,
    val isHd: Boolean? = null,
    val audioLanguages: List<String>? = null,
    val subtitleLanguages: List<String>? = null,
    val nameStartsWith: String? = null,
) {
    /** The set parameters in a fixed order, values as the SDKs take them (lists, booleans, numbers). */
    fun parameters(): Map<String, Any> = buildMap {
        put("recursive", recursive)
        includeItemTypes?.let { put("includeItemTypes", it) }
        sortBy?.let { put("sortBy", it) }
        sortOrder?.let { put("sortOrder", it) }
        isPlayed?.let { put("isPlayed", it) }
        isFavorite?.let { put("isFavorite", it) }
        genreIds?.let { put("genreIds", it) }
        tags?.let { put("tags", it) }
        years?.let { put("years", it) }
        minCommunityRating?.let { put("minCommunityRating", it) }
        is4K?.let { put("is4K", it) }
        isHd?.let { put("isHd", it) }
        audioLanguages?.let { put("audioLanguages", it) }
        subtitleLanguages?.let { put("subtitleLanguages", it) }
        nameStartsWith?.let { put("nameStartsWith", it) }
    }
}
