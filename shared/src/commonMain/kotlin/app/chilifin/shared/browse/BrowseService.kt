package app.chilifin.shared.browse

import app.chilifin.shared.auth.Session
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.Library
import app.chilifin.shared.model.LibraryType
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.model.Page
import app.chilifin.shared.model.toLibrary
import app.chilifin.shared.model.toMediaItem
import app.chilifin.shared.runCatchingCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.client.extensions.userViewsApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.serializer.toUUID

/** One row of the home page. [error] is set when only this row failed to load. */
data class HomeRow(
    val kind: Kind,
    val items: List<MediaItem>,
    val library: Library? = null,
    val error: Throwable? = null,
) {
    enum class Kind { RESUME, NEXT_UP, LATEST }
}

/** Libraries the PC app can show (no music, no Live TV, no playlists yet). */
fun Library.isBrowsable(): Boolean = type != LibraryType.OTHER

/**
 * Home rows, libraries, series with seasons and episodes, search and favorite changes.
 * All calls run as the signed-in user of [session].
 */
class BrowseService(private val session: Session) {
    private val api get() = session.api
    private val userId get() = session.userId

    suspend fun libraries(): List<Library> =
        api.userViewsApi.getUserViews(userId = userId).content.items
            .map { it.toLibrary() }
            .filter { it.isBrowsable() }

    suspend fun resume(limit: Int = 24): List<MediaItem> =
        api.itemsApi.getResumeItems(
            userId = userId,
            limit = limit,
            mediaTypes = listOf(MediaType.VIDEO),
            fields = LIST_FIELDS,
            enableUserData = true,
        ).content.items.map { it.toMediaItem() }

    suspend fun nextUp(limit: Int = 24): List<MediaItem> =
        api.tvShowsApi.getNextUp(
            userId = userId,
            limit = limit,
            fields = LIST_FIELDS,
            enableUserData = true,
            enableResumable = false,
        ).content.items.map { it.toMediaItem() }

    suspend fun latest(library: Library, limit: Int = 24): List<MediaItem> =
        api.userLibraryApi.getLatestMedia(
            userId = userId,
            parentId = library.id.toUUID(),
            fields = LIST_FIELDS,
            enableUserData = true,
            limit = limit,
        ).content.map { it.toMediaItem() }

    /**
     * Home page: "Continue watching", "Next up" and "Latest" per library, loaded in parallel.
     * A failing row does not fail the page; only a failing library list does. The first two rows
     * do not depend on the libraries, so they are requested together with the library list
     * instead of after it (one round trip less until the page shows).
     */
    suspend fun home(): List<HomeRow> = coroutineScope {
        val resume = async { runCatchingCancellable { resume() } }
        val nextUp = async { runCatchingCancellable { nextUp() } }
        val libraries = libraries()
        val latest = libraries.map { lib -> async { lib to runCatchingCancellable { latest(lib) } } }
        val rows = mutableListOf<HomeRow>()
        resume.await().let { r -> rows += HomeRow(HomeRow.Kind.RESUME, r.getOrDefault(emptyList()), error = r.exceptionOrNull()) }
        nextUp.await().let { r -> rows += HomeRow(HomeRow.Kind.NEXT_UP, r.getOrDefault(emptyList()), error = r.exceptionOrNull()) }
        latest.awaitAll().forEach { (lib, r) ->
            rows += HomeRow(HomeRow.Kind.LATEST, r.getOrDefault(emptyList()), library = lib, error = r.exceptionOrNull())
        }
        rows
    }

    /**
     * One sorted and filtered page of a library. Movie and show libraries list their movies or
     * shows across all folders; other libraries show their folder structure.
     */
    suspend fun libraryPage(
        library: Library,
        startIndex: Int,
        limit: Int = 60,
        query: LibraryQuery = LibraryQuery(),
    ): Page<MediaItem> = folderPage(library.id, library.type, startIndex, limit, query)

    /** Contents of a folder or collection, same rules as [libraryPage]. */
    suspend fun folderPage(
        parentId: String,
        type: LibraryType,
        startIndex: Int,
        limit: Int = 60,
        query: LibraryQuery = LibraryQuery(),
    ): Page<MediaItem> {
        val types = when (type) {
            LibraryType.MOVIES -> listOf(BaseItemKind.MOVIE)
            LibraryType.SHOWS -> listOf(BaseItemKind.SERIES)
            LibraryType.COLLECTIONS -> listOf(BaseItemKind.BOX_SET)
            LibraryType.MUSIC_VIDEOS -> listOf(BaseItemKind.MUSIC_VIDEO)
            else -> emptyList()
        }
        val sort = when (query.sort) {
            LibrarySort.NAME -> ItemSortBy.SORT_NAME
            LibrarySort.DATE_ADDED -> ItemSortBy.DATE_CREATED
            LibrarySort.RATING -> ItemSortBy.COMMUNITY_RATING
        }
        val direction = if (query.ascending) SortOrder.ASCENDING else SortOrder.DESCENDING
        val played = when (query.watched) {
            WatchedFilter.ALL -> null
            WatchedFilter.WATCHED -> true
            WatchedFilter.UNWATCHED -> false
        }
        val r = api.itemsApi.getItems(
            userId = userId,
            parentId = parentId.toUUID(),
            recursive = types.isNotEmpty(),
            includeItemTypes = types,
            sortBy = if (sort == ItemSortBy.SORT_NAME) listOf(sort) else listOf(sort, ItemSortBy.SORT_NAME),
            sortOrder = if (sort == ItemSortBy.SORT_NAME) listOf(direction) else listOf(direction, SortOrder.ASCENDING),
            isPlayed = played,
            isFavorite = if (query.favoritesOnly) true else null,
            startIndex = startIndex,
            limit = limit,
            fields = LIST_FIELDS,
            enableUserData = true,
            enableTotalRecordCount = true,
        ).content
        return Page(r.items.map { it.toMediaItem() }, startIndex, r.totalRecordCount)
    }

    /** One item with everything a detail page shows (overview, genres, user data). */
    suspend fun item(id: String): MediaItem =
        api.userLibraryApi.getItem(itemId = id.toUUID(), userId = userId).content.toMediaItem()

    /** Set the favorite flag and return the value confirmed by Jellyfin. */
    suspend fun setFavorite(id: String, favorite: Boolean): Boolean {
        val itemId = id.toUUID()
        val response = if (favorite) {
            api.userLibraryApi.markFavoriteItem(itemId = itemId, userId = userId)
        } else {
            api.userLibraryApi.unmarkFavoriteItem(itemId = itemId, userId = userId)
        }
        return response.content.isFavorite
    }

    suspend fun seasons(seriesId: String): List<MediaItem> =
        api.tvShowsApi.getSeasons(
            seriesId = seriesId.toUUID(),
            userId = userId,
            fields = LIST_FIELDS,
            enableUserData = true,
        ).content.items.map { it.toMediaItem() }

    /** All episodes of one season, in order. */
    suspend fun episodes(seriesId: String, seasonId: String): List<MediaItem> =
        api.tvShowsApi.getEpisodes(
            seriesId = seriesId.toUUID(),
            userId = userId,
            seasonId = seasonId.toUUID(),
            fields = EPISODE_FIELDS,
            enableUserData = true,
        ).content.items.map { it.toMediaItem() }

    /**
     * The episode the series page offers to play: the started or next episode from "next up",
     * else episode 1 of the first regular season (not the specials). [seasons] and [episodes]
     * let the series page hand in the lists it loads anyway ([SeriesRequests]).
     */
    suspend fun episodeToPlay(
        seriesId: String,
        seasons: suspend () -> List<MediaItem> = { this.seasons(seriesId) },
        episodes: suspend (seasonId: String) -> List<MediaItem> = { this.episodes(seriesId, it) },
    ): MediaItem? {
        val next = api.tvShowsApi.getNextUp(
            userId = userId,
            seriesId = seriesId.toUUID(),
            limit = 1,
            fields = LIST_FIELDS,
            enableUserData = true,
            enableResumable = true,
        ).content.items.firstOrNull()?.toMediaItem()
        if (next != null) return next
        val first = firstRegularSeason(seasons()) ?: return null
        return episodes(first.id).firstOrNull()
    }

    /** The episode after [episode] in the series, across seasons; null at the end. */
    suspend fun nextEpisode(episode: MediaItem): MediaItem? {
        val seriesId = episode.seriesId ?: return null
        val r = api.tvShowsApi.getEpisodes(
            seriesId = seriesId.toUUID(),
            userId = userId,
            startItemId = episode.id.toUUID(),
            limit = 2,
            fields = LIST_FIELDS,
            enableUserData = true,
        ).content.items.map { it.toMediaItem() }
        return pickNextEpisode(episode, r)
    }

    /**
     * The history: movies, episodes and videos the user has played, also finished ones, the
     * last played first, at most [max] items. Jellyfin sorts items that were never played behind
     * all others, so reading stops at a short page or at a page that ends with [HISTORY_END]
     * items without a date. A few items without a date in between (Jellyfin can sort a movie by
     * an alternate version's date) are skipped, not taken as the end.
     *
     * The first request asks for [pageSize] items, enough for a short history. Every request
     * sorts the whole library on the server and takes about as long for 50 items as for 200
     * (measured 2026-12-13 on Jellyfin 12.4.0: 170 ms each), so a longer history gets the rest
     * in one more request instead of one per page. The Android app reads it the same way
     * (`VerlaufService`).
     */
    suspend fun history(max: Int = 200, pageSize: Int = 50): List<MediaItem> {
        val result = mutableListOf<MediaItem>()
        var start = 0
        var limit = pageSize
        while (result.size < max) {
            val page = api.itemsApi.getItems(
                userId = userId,
                recursive = true,
                includeItemTypes = HISTORY_TYPES,
                sortBy = listOf(ItemSortBy.DATE_PLAYED),
                sortOrder = listOf(SortOrder.DESCENDING),
                startIndex = start,
                limit = limit,
                fields = LIST_FIELDS,
                enableUserData = true,
                enableTotalRecordCount = false,
            ).content.items.map { it.toMediaItem() }
            result += page.filter { it.lastPlayed != null }
            if (page.size < limit || page.takeLast(HISTORY_END).none { it.lastPlayed != null }) break
            start += limit
            limit = maxOf(max - start, pageSize)
        }
        return result.take(max)
    }

    /** Movies, shows, episodes, collections and videos whose name matches [term]. */
    suspend fun search(term: String, limit: Int = 80): List<MediaItem> {
        if (term.isBlank()) return emptyList()
        return api.itemsApi.getItems(
            userId = userId,
            searchTerm = term.trim(),
            recursive = true,
            includeItemTypes = SEARCH_TYPES,
            limit = limit,
            fields = LIST_FIELDS,
            enableUserData = true,
            enableTotalRecordCount = false,
        ).content.items.map { it.toMediaItem() }
    }

    companion object {
        val LIST_FIELDS = listOf(ItemFields.PRIMARY_IMAGE_ASPECT_RATIO, ItemFields.CHILD_COUNT, ItemFields.OVERVIEW)
        val EPISODE_FIELDS = listOf(ItemFields.OVERVIEW, ItemFields.PRIMARY_IMAGE_ASPECT_RATIO)
        val HISTORY_TYPES = listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE, BaseItemKind.VIDEO, BaseItemKind.MUSIC_VIDEO)

        /** This many items without a date at the end of a page mean the played items are over. */
        const val HISTORY_END = 10
        val SEARCH_TYPES = listOf(
            BaseItemKind.MOVIE, BaseItemKind.SERIES, BaseItemKind.EPISODE,
            BaseItemKind.BOX_SET, BaseItemKind.VIDEO, BaseItemKind.MUSIC_VIDEO,
        )
    }
}

/** Seasons sorted by number; season 0 (specials) only if there is nothing else. */
fun firstRegularSeason(seasons: List<MediaItem>): MediaItem? =
    seasons.filter { (it.indexNumber ?: 1) > 0 }.minByOrNull { it.indexNumber ?: Int.MAX_VALUE }
        ?: seasons.firstOrNull()

/**
 * Jellyfin's episode list starting at [current] holds the current episode first and the next one
 * second. Anything else (current not found, only one item) means there is no next episode.
 */
fun pickNextEpisode(current: MediaItem, listFromCurrent: List<MediaItem>): MediaItem? {
    val i = listFromCurrent.indexOfFirst { it.id == current.id }
    if (i < 0) return null
    return listFromCurrent.getOrNull(i + 1)?.takeIf { it.kind == ItemKind.EPISODE }
}

/** Search results grouped for display, in a fixed order. */
fun groupSearchResults(items: List<MediaItem>): List<Pair<ItemKind, List<MediaItem>>> {
    val order = listOf(ItemKind.MOVIE, ItemKind.SERIES, ItemKind.EPISODE, ItemKind.COLLECTION, ItemKind.VIDEO, ItemKind.MUSIC_VIDEO)
    return order.mapNotNull { kind -> items.filter { it.kind == kind }.takeIf { it.isNotEmpty() }?.let { kind to it } }
}
