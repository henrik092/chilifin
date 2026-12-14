@file:OptIn(ExperimentalJsExport::class)

import app.chilifin.player.browse.LibraryFilter
import app.chilifin.player.browse.LibraryFilterOptions
import app.chilifin.player.browse.LibraryOption
import app.chilifin.player.browse.LibraryRules
import app.chilifin.player.browse.LibraryScope

/*
 * Browser bridge to [LibraryRules]. A filter crosses the boundary as a flat array
 * `[name0, value0, name1, value1, ...]` with the field names of the web's stored filter object
 * (`Object.entries(filter).flat()`); values are strings or booleans. [scope] is a library's
 * collection type, "favorites" or "search"; anything else is a plain folder.
 */

/** Sort keys offered for the grid, in display order. */
@JsExport fun librarySorts(scope: String?, kind: String): Array<String> =
    LibraryRules.sorts(LibraryScope.of(scope), kind).toTypedArray()

/** Item types the type filter offers. */
@JsExport fun libraryKinds(scope: String?): Array<String> = LibraryRules.kinds(LibraryScope.of(scope)).toTypedArray()

/** Filter field names the grid offers (kind, letter, watched, favorite, genre, ...). */
@JsExport fun libraryFields(scope: String?, kind: String): Array<String> =
    LibraryRules.fields(LibraryScope.of(scope), kind).toTypedArray()

@JsExport fun libraryQualities(): Array<String> = LibraryRules.QUALITIES.toTypedArray()
@JsExport fun libraryRatings(): Array<Int> = LibraryRules.RATINGS.toTypedArray()
@JsExport fun libraryLetters(): Array<String> = LibraryRules.LETTERS.toTypedArray()
@JsExport fun libraryDescendingByDefault(sort: String): Boolean = LibraryRules.descendingByDefault(sort)

/** The stored or edited filter as the grid uses it, flat; see [LibraryRules.clean]. */
@JsExport fun cleanLibraryFilter(flat: Array<Any?>, scope: String?): Array<Any> =
    flatten(LibraryRules.clean(filterOf(flat), LibraryScope.of(scope)))

/**
 * [flat] without values the server no longer lists. Each list holds the option values; pass null
 * for a list that did not load so that part stays untouched.
 */
@JsExport fun pruneLibraryFilter(
    flat: Array<Any?>,
    genres: Array<String>?,
    tags: Array<String>?,
    audio: Array<String>?,
    subtitle: Array<String>?,
): Array<Any> {
    val filter = filterOf(flat)
    fun list(values: Array<String>?, current: String) =
        values?.map { LibraryOption(it, it) } ?: listOf(LibraryOption(current, current))
    val options = LibraryFilterOptions(
        genres = list(genres, filter.genre),
        tags = list(tags, filter.tag),
        audio = list(audio, filter.audio),
        subtitle = list(subtitle, filter.subtitle),
    )
    return flatten(LibraryRules.prune(filter, options))
}

/** `/Items` criteria; null fields are left out of the request. */
@JsExport
class LibraryItemsQuery(
    val recursive: Boolean,
    val includeItemTypes: Array<String>?,
    val sortBy: Array<String>?,
    val sortOrder: Array<String>?,
    val isPlayed: Boolean?,
    val isFavorite: Boolean?,
    val genreIds: Array<String>?,
    val tags: Array<String>?,
    val years: Array<Int>?,
    val minCommunityRating: Double?,
    val is4K: Boolean?,
    val isHd: Boolean?,
    val audioLanguages: Array<String>?,
    val subtitleLanguages: Array<String>?,
    val nameStartsWith: String?,
)

/** See [LibraryRules.request]; [searching] is true while a search term is set. */
@JsExport fun libraryItemsQuery(flat: Array<Any?>, scope: String?, searching: Boolean): LibraryItemsQuery =
    LibraryRules.request(filterOf(flat), LibraryScope.of(scope), searching).let {
        LibraryItemsQuery(
            recursive = it.recursive,
            includeItemTypes = it.includeItemTypes?.toTypedArray(),
            sortBy = it.sortBy?.toTypedArray(),
            sortOrder = it.sortOrder?.toTypedArray(),
            isPlayed = it.isPlayed,
            isFavorite = it.isFavorite,
            genreIds = it.genreIds?.toTypedArray(),
            tags = it.tags?.toTypedArray(),
            years = it.years?.toTypedArray(),
            minCommunityRating = it.minCommunityRating,
            is4K = it.is4K,
            isHd = it.isHd,
            audioLanguages = it.audioLanguages?.toTypedArray(),
            subtitleLanguages = it.subtitleLanguages?.toTypedArray(),
            nameStartsWith = it.nameStartsWith,
        )
    }

/** Ignores entries whose name is not a string; a later entry wins. */
private fun filterOf(flat: Array<Any?>): LibraryFilter {
    val values = mutableMapOf<String, Any?>()
    var i = 0
    while (i + 1 < flat.size) {
        val key = flat[i]
        if (key is String) values[key] = flat[i + 1]
        i += 2
    }
    return LibraryFilter.of(values)
}

private fun flatten(filter: LibraryFilter): Array<Any> =
    filter.toMap().entries.flatMap { listOf(it.key, it.value) }.toTypedArray()
