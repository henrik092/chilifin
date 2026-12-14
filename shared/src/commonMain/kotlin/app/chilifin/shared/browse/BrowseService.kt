package app.chilifin.shared.browse

import app.chilifin.player.browse.LibraryFilterOptions
import app.chilifin.player.browse.LibraryRequest
import app.chilifin.player.browse.LibraryRules
import app.chilifin.player.browse.LibraryScope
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
import org.jellyfin.sdk.api.client.extensions.get
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.client.extensions.userViewsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemDtoQueryResult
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
    ): Page<MediaItem> =
        itemsPage(LibraryRules.request(query.filter, type.scope, openable = OPENABLE_KINDS), parentId, startIndex, limit)

    /**
     * Genres, tags and audio and subtitle languages below a library or folder, for its filter
     * menus. The SDK's `QueryFilters` model has no language lists yet, so the SDK client reads
     * the same endpoint into [FilterListsDto].
     */
    suspend fun filterOptions(parentId: String): LibraryFilterOptions =
        api.get<FilterListsDto>(
            "/Items/Filters2",
            queryParameters = mapOf("userId" to userId, "parentId" to parentId.toUUID(), "recursive" to true),
        ).content.toOptions()

    /**
     * One page of `/Items` for [request]. Paging, the user and the fields are added here, so all
     * pages of a grid send the same criteria. The SDK's typed `getItems` has no language
     * parameters, so the SDK client sends the parameters by their API names.
     */
    private suspend fun itemsPage(request: LibraryRequest, parentId: String?, startIndex: Int, limit: Int): Page<MediaItem> {
        val parameters = buildMap {
            put("userId", userId)
            parentId?.let { put("parentId", it.toUUID()) }
            putAll(request.parameters())
            put("startIndex", startIndex)
            put("limit", limit)
            put("fields", LIST_FIELDS)
            put("enableUserData", true)
            put("enableTotalRecordCount", true)
        }
        val r = api.get<BaseItemDtoQueryResult>("/Items", queryParameters = parameters).content
        val items = r.items.filter { it.openableHere() }.map { it.toMediaItem() }
        return Page(items, startIndex, r.totalRecordCount, consumed = r.items.size)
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

    /**
     * Mark a movie, episode or video as watched or unwatched for the current user and return the
     * state confirmed by Jellyfin. [played] is the target value, not a toggle, so repeating the
     * same request cannot flip the mark back. Only called after an explicit user action.
     */
    suspend fun setPlayed(id: String, played: Boolean): PlayedState {
        val itemId = id.toUUID()
        val response = if (played) {
            api.playStateApi.markPlayedItem(itemId = itemId, userId = userId)
        } else {
            api.playStateApi.markUnplayedItem(itemId = itemId, userId = userId)
        }
        val data = response.content
        return PlayedState(data.played, data.playbackPositionTicks, data.playedPercentage)
    }

    /**
     * One page of the user's favorites across all libraries (the types the PC app can open),
     * with the sort order and filters of [query]; its favorites flag is ignored.
     */
    suspend fun favoritesPage(startIndex: Int, limit: Int = 60, query: LibraryQuery = LibraryQuery()): Page<MediaItem> =
        itemsPage(LibraryRules.request(query.filter, LibraryScope.FAVORITES, openable = OPENABLE_KINDS), null, startIndex, limit)

    /**
     * Local trailers, extras and similar titles of a movie or series, loaded in parallel. Each
     * part fails on its own: a failing part is empty and flagged, the others still show.
     */
    suspend fun detailExtras(id: String, similarLimit: Int = 18): DetailExtras = coroutineScope {
        val itemId = id.toUUID()
        val trailers = async {
            runCatchingCancellable {
                api.userLibraryApi.getLocalTrailers(itemId = itemId, userId = userId).content.map { it.toExtraItem() }
            }
        }
        val extras = async {
            runCatchingCancellable {
                api.userLibraryApi.getSpecialFeatures(itemId = itemId, userId = userId).content.map { it.toExtraItem() }
            }
        }
        val similar = async {
            runCatchingCancellable {
                api.libraryApi.getSimilarItems(itemId = itemId, userId = userId, limit = similarLimit, fields = LIST_FIELDS)
                    .content.items.map { it.toMediaItem() }
                    .filter { it.id != id }
            }
        }
        DetailExtras.of(trailers.await(), extras.await(), similar.await())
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

    // A mediaTypes filter on the whole query would also discard series and collections.
    private fun BaseItemDto.openableHere(): Boolean =
        type != BaseItemKind.PLAYLIST || mediaType !in PlaylistService.NOT_VIDEO

    /** Movies, shows, episodes, collections, videos and video playlists matching [term]. */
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
        ).content.items.filter { it.openableHere() }.map { it.toMediaItem() }
    }

    companion object {
        val LIST_FIELDS = listOf(ItemFields.PRIMARY_IMAGE_ASPECT_RATIO, ItemFields.CHILD_COUNT, ItemFields.OVERVIEW)
        val EPISODE_FIELDS = listOf(ItemFields.OVERVIEW, ItemFields.PRIMARY_IMAGE_ASPECT_RATIO)
        val HISTORY_TYPES = listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE, BaseItemKind.VIDEO, BaseItemKind.MUSIC_VIDEO)

        /** This many items without a date at the end of a page mean the played items are over. */
        const val HISTORY_END = 10
        val SEARCH_TYPES = listOf(
            BaseItemKind.MOVIE, BaseItemKind.SERIES, BaseItemKind.EPISODE,
            BaseItemKind.BOX_SET, BaseItemKind.VIDEO, BaseItemKind.MUSIC_VIDEO, BaseItemKind.PLAYLIST,
        )

        /** What the favorites page lists: the same types search finds, all of them openable. */
        val FAVORITE_TYPES = SEARCH_TYPES

        /** Item types the PC app can open, by API name: the limit for type filters and favorites. */
        val OPENABLE_KINDS: List<String> = FAVORITE_TYPES.map { it.serialName }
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
    val order = listOf(ItemKind.MOVIE, ItemKind.SERIES, ItemKind.EPISODE, ItemKind.COLLECTION, ItemKind.VIDEO, ItemKind.MUSIC_VIDEO, ItemKind.PLAYLIST)
    return order.mapNotNull { kind -> items.filter { it.kind == kind }.takeIf { it.isNotEmpty() }?.let { kind to it } }
}
