package com.github.damontecres.wholphin.data.filter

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
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.VideoType
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Android's library grids (TV and phone) order and filter by resolution like the web and the PC. */
class ChiliLibraryRulesTest {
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
}
