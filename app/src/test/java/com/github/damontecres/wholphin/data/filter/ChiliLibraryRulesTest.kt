package com.github.damontecres.wholphin.data.filter

import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.ui.data.AlbumSortOptions
import com.github.damontecres.wholphin.ui.data.ArtistSortOptions
import com.github.damontecres.wholphin.ui.data.BoxSetSortOptions
import com.github.damontecres.wholphin.ui.data.EpisodeSortOptions
import com.github.damontecres.wholphin.ui.data.MovieSortOptions
import com.github.damontecres.wholphin.ui.data.PlaylistSortOptions
import com.github.damontecres.wholphin.ui.data.SeriesSortOptions
import com.github.damontecres.wholphin.ui.data.SongSortOptions
import com.github.damontecres.wholphin.ui.data.SortAndDirection
import com.github.damontecres.wholphin.ui.data.VideoSortOptions
import com.github.damontecres.wholphin.ui.handy.HandyAnsicht
import com.github.damontecres.wholphin.ui.handy.bereinigteAnsicht
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.VideoType
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/** Android's library grids (TV and phone) order and filter by resolution like the web and the PC. */
class ChiliLibraryRulesTest {
    private fun item(
        type: BaseItemKind,
        collectionType: CollectionType? = null,
    ) = BaseItem(
        BaseItemDto(
            id = UUID.randomUUID(),
            type = type,
            collectionType = collectionType,
        ),
    )

    private fun order(
        sort: ItemSortBy,
        direction: SortOrder = SortOrder.DESCENDING,
        types: List<BaseItemKind>? = listOf(BaseItemKind.MOVIE),
        thenBy: List<ItemSortBy> = emptyList(),
    ) = gridOrder(SortAndDirection(sort, direction), types, thenBy)

    @Test
    fun `every Wholphin sort keeps its field and pages with name as tie-breaker`() {
        val all =
            (
                MovieSortOptions + SeriesSortOptions + EpisodeSortOptions + VideoSortOptions + PlaylistSortOptions +
                    BoxSetSortOptions + AlbumSortOptions + ArtistSortOptions + SongSortOptions
            ).toSet()
        for (sort in all) {
            val o = order(sort, types = null)
            assertEquals(sort.name, o.sortBy.size, o.sortOrder.size)
            when (sort) {
                ItemSortBy.DEFAULT -> assertEquals(GridOrder(emptyList(), emptyList()), o)
                ItemSortBy.RANDOM -> assertEquals(listOf(ItemSortBy.RANDOM), o.sortBy)
                ItemSortBy.SORT_NAME -> assertEquals(listOf(ItemSortBy.SORT_NAME), o.sortBy)
                else -> {
                    assertEquals(sort.name, listOf(sort, ItemSortBy.SORT_NAME), o.sortBy)
                    assertEquals(sort.name, listOf(SortOrder.DESCENDING, SortOrder.ASCENDING), o.sortOrder)
                }
            }
        }
    }

    @Test
    fun `movie libraries keep Wholphin's production year after the name`() {
        assertEquals(
            GridOrder(
                listOf(ItemSortBy.DATE_CREATED, ItemSortBy.SORT_NAME, ItemSortBy.PRODUCTION_YEAR),
                listOf(SortOrder.DESCENDING, SortOrder.ASCENDING, SortOrder.ASCENDING),
            ),
            order(ItemSortBy.DATE_CREATED, thenBy = listOf(ItemSortBy.PRODUCTION_YEAR)),
        )
        assertEquals(
            GridOrder(listOf(ItemSortBy.SORT_NAME, ItemSortBy.PRODUCTION_YEAR), listOf(SortOrder.DESCENDING, SortOrder.ASCENDING)),
            order(ItemSortBy.SORT_NAME, thenBy = listOf(ItemSortBy.PRODUCTION_YEAR)),
        )
    }

    @Test
    fun `last played follows the listed types`() {
        val series = listOf(BaseItemKind.SERIES)
        assertEquals(ItemSortBy.SERIES_DATE_PLAYED, order(ItemSortBy.DATE_PLAYED, types = series).sortBy.first())
        assertEquals(ItemSortBy.SERIES_DATE_PLAYED, order(ItemSortBy.SERIES_DATE_PLAYED, types = series).sortBy.first())
        assertEquals(ItemSortBy.DATE_PLAYED, order(ItemSortBy.SERIES_DATE_PLAYED, types = listOf(BaseItemKind.EPISODE)).sortBy.first())
        // Unknown types: Wholphin's choice stays.
        assertEquals(ItemSortBy.SERIES_DATE_PLAYED, order(ItemSortBy.SERIES_DATE_PLAYED, types = null).sortBy.first())
    }

    private fun resolution(vararg types: FilterVideoType): Pair<Boolean?, Boolean?> {
        val request = GetItemsFilter(videoTypes = types.toList()).applyTo(GetItemsRequest())
        return request.is4k to request.isHd
    }

    @Test
    fun `chosen resolutions mean any of them, as on the web`() {
        assertEquals(null to null, resolution())
        assertEquals(true to null, resolution(FilterVideoType.FOUR_K))
        assertEquals(null to true, resolution(FilterVideoType.HD))
        assertEquals(null to false, resolution(FilterVideoType.SD))
        assertEquals(null to true, resolution(FilterVideoType.FOUR_K, FilterVideoType.HD))
        assertEquals(null to null, resolution(FilterVideoType.HD, FilterVideoType.SD))
        assertEquals(null to null, resolution(FilterVideoType.FOUR_K, FilterVideoType.SD))
    }

    @Test
    fun `3D and disc types stay Android filters next to the resolution`() {
        val request =
            GetItemsFilter(videoTypes = listOf(FilterVideoType.SD, FilterVideoType.THREE_D, FilterVideoType.DVD))
                .applyTo(GetItemsRequest())
        assertEquals(false, request.isHd)
        assertNull(request.is4k)
        assertEquals(true, request.is3d)
        assertEquals(listOf(VideoType.DVD), request.videoTypes)
    }

    @Test
    fun `a stored phone view loses only a sort the grid no longer offers`() {
        val standard = HandyAnsicht()
        val filter = GetItemsFilter(played = false, videoTypes = listOf(FilterVideoType.HD))
        val stored = HandyAnsicht(sort = ItemSortBy.PLAY_COUNT, richtung = SortOrder.DESCENDING, filter = filter, liste = true)
        assertEquals(standard.copy(filter = filter, liste = true), bereinigteAnsicht(stored, SeriesSortOptions, standard))
        assertEquals(stored, bereinigteAnsicht(stored, MovieSortOptions, standard))
        assertEquals(stored, bereinigteAnsicht(stored, emptyList(), standard))
        assertEquals(standard, bereinigteAnsicht(null, MovieSortOptions, standard))
    }

    @Test
    fun `home videos library lists current level including folders and photo albums when unfiltered`() {
        val library = item(BaseItemKind.COLLECTION_FOLDER, CollectionType.HOMEVIDEOS)

        val scope = folderQueryScope(library, defaultRecursive = false, filter = GetItemsFilter())

        assertFalse(scope.recursive)
        assertEquals(
            listOf(BaseItemKind.VIDEO, BaseItemKind.PHOTO, BaseItemKind.FOLDER, BaseItemKind.PHOTO_ALBUM),
            scope.includeItemTypes,
        )
    }

    @Test
    fun `home videos library ignores recursive default from USER_VIEW when unfiltered`() {
        val userView = item(BaseItemKind.USER_VIEW, CollectionType.HOMEVIDEOS)

        val scope = folderQueryScope(userView, defaultRecursive = true, filter = GetItemsFilter())

        assertFalse(scope.recursive)
        assertEquals(
            listOf(BaseItemKind.VIDEO, BaseItemKind.PHOTO, BaseItemKind.FOLDER, BaseItemKind.PHOTO_ALBUM),
            scope.includeItemTypes,
        )
    }

    @Test
    fun `home videos filter reaches recordings recursively without parent folders`() {
        val library = item(BaseItemKind.COLLECTION_FOLDER, CollectionType.HOMEVIDEOS)

        val scope = folderQueryScope(library, defaultRecursive = false, filter = GetItemsFilter(played = false))

        assertTrue(scope.recursive)
        assertEquals(listOf(BaseItemKind.VIDEO, BaseItemKind.PHOTO), scope.includeItemTypes)
    }

    @Test
    fun `home videos Android-only filters also narrow recursively without parent folders`() {
        val library = item(BaseItemKind.COLLECTION_FOLDER, CollectionType.HOMEVIDEOS)

        for (filter in listOf(
            GetItemsFilter(favorite = false),
            GetItemsFilter(decades = listOf(2020)),
            GetItemsFilter(officialRatings = listOf("PG")),
            GetItemsFilter(minCommunityRating = 10.0),
            GetItemsFilter(videoTypes = listOf(FilterVideoType.BLU_RAY)),
        )) {
            val scope = folderQueryScope(library, defaultRecursive = false, filter = filter)
            assertTrue("Expected recursive for $filter", scope.recursive)
            assertEquals("Expected media-only types for $filter", listOf(BaseItemKind.VIDEO, BaseItemKind.PHOTO), scope.includeItemTypes)
        }
    }

    @Test
    fun `photo album browses current level unfiltered and reaches recordings when filtered`() {
        val album = item(BaseItemKind.PHOTO_ALBUM)

        val unfiltered = folderQueryScope(album, defaultRecursive = false, filter = GetItemsFilter())
        assertFalse(unfiltered.recursive)
        assertEquals(
            listOf(BaseItemKind.VIDEO, BaseItemKind.PHOTO, BaseItemKind.FOLDER, BaseItemKind.PHOTO_ALBUM),
            unfiltered.includeItemTypes,
        )

        val filtered = folderQueryScope(album, defaultRecursive = false, filter = GetItemsFilter(favorite = true))
        assertTrue(filtered.recursive)
        assertEquals(listOf(BaseItemKind.VIDEO, BaseItemKind.PHOTO), filtered.includeItemTypes)
    }

    @Test
    fun `folder browses current level unfiltered and filters out container folders when narrowed`() {
        val folder = item(BaseItemKind.FOLDER)

        val unfiltered = folderQueryScope(folder, defaultRecursive = false, filter = GetItemsFilter())
        assertFalse(unfiltered.recursive)
        assertNull(unfiltered.includeItemTypes)

        val filtered = folderQueryScope(folder, defaultRecursive = false, filter = GetItemsFilter(played = false))
        assertTrue(filtered.recursive)
        val types = filtered.includeItemTypes.orEmpty()
        assertTrue(BaseItemKind.VIDEO in types)
        assertTrue(BaseItemKind.PHOTO in types)
        assertFalse(BaseItemKind.FOLDER in types)
        assertFalse(BaseItemKind.PHOTO_ALBUM in types)
    }

    @Test
    fun `explicit includeItemTypes from caller stay untouched`() {
        val movies = item(BaseItemKind.COLLECTION_FOLDER, CollectionType.MOVIES)
        val filter = GetItemsFilter(includeItemTypes = listOf(BaseItemKind.MOVIE))

        val scope = folderQueryScope(movies, defaultRecursive = true, filter = filter)

        assertTrue(scope.recursive)
        assertEquals(listOf(BaseItemKind.MOVIE), scope.includeItemTypes)
    }
}
