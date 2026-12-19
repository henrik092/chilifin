package com.github.damontecres.wholphin.ui.detail.music

import androidx.lifecycle.viewModelScope
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.services.MusicService
import com.github.damontecres.wholphin.services.PlaylistCreationResult
import com.github.damontecres.wholphin.services.PlaylistCreator
import com.github.damontecres.wholphin.ui.data.SortAndDirection
import com.github.damontecres.wholphin.ui.successQueryResult
import com.github.damontecres.wholphin.util.GetItemsRequestHandler
import com.github.damontecres.wholphin.util.GetPlaylistItemsRequestHandler
import com.github.damontecres.wholphin.util.PlaylistEntries
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.checkedPlaylistEntry
import com.github.damontecres.wholphin.util.configure
import com.github.damontecres.wholphin.util.reset
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.sdk.model.api.request.GetPlaylistItemsRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistPlaybackTest {
    private val dispatcher = StandardTestDispatcher()
    private val api = mockk<ApiClient>()
    private val music = mockk<MusicService>(relaxed = true)
    private val playlist = BaseItem(BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.PLAYLIST))
    private val a = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE, playlistItemId = "same")
    private val b = a.copy(id = UUID.randomUUID(), playlistItemId = "unique")
    private val c = a.copy(id = UUID.randomUUID(), playlistItemId = "last")
    private val entries = listOf(a, b, a, c)
    private val request = slot<GetItemsRequest>()
    private lateinit var model: MusicViewModel

    @Before
    fun setUp() {
        WholphinDispatchers.configure(dispatcher)
        mockkObject(GetItemsRequestHandler, GetPlaylistItemsRequestHandler)
        val audio = a.copy(type = BaseItemKind.AUDIO)
        coEvery { GetPlaylistItemsRequestHandler.execute(api, any()) } returns successQueryResult(listOf(audio))
        coEvery { GetItemsRequestHandler.execute(api, capture(request)) } returns successQueryResult(listOf(audio))
        coEvery { GetItemsRequestHandler.execute(api, match { it.ids != null }) } returns successQueryResult(listOf(audio))
        model =
            object : MusicViewModel(playlist.id, mockk(), api, music, mockk(), mockk()) {
                override fun init() = Unit
            }
    }

    @After
    fun tearDown() {
        model.viewModelScope.cancel()
        unmockkObject(GetItemsRequestHandler, GetPlaylistItemsRequestHandler)
        WholphinDispatchers.reset()
    }

    @Test
    fun defaultOrderUsesPlaylistPositions() =
        runTest(dispatcher) {
            model.play(playlist)
            advanceUntilIdle()
            coVerify(exactly = 1) { music.setQueue(any(), 0, false) }
            val query = request.captured
            assertEquals(playlist.id, query.parentId)
            assertEquals(false, query.recursive)
            assertEquals(listOf(ItemSortBy.DEFAULT), query.sortBy)
            assertEquals(listOf(BaseItemKind.AUDIO), query.includeItemTypes)
        }

    @Test
    fun playAllKeepsTheVisibleFilterAndSortWithoutAddingVideoTracks() =
        runTest(dispatcher) {
            model.play(
                item = playlist,
                shuffled = true,
                filter = GetItemsFilter(favorite = true, played = false),
                sortAndDirection = SortAndDirection(ItemSortBy.SORT_NAME, SortOrder.DESCENDING),
            )
            advanceUntilIdle()
            coVerify(exactly = 1) { music.setQueue(any(), 0, true) }
            val query = request.captured
            assertEquals(playlist.id, query.parentId)
            assertEquals(false, query.recursive)
            assertEquals(true, query.isFavorite)
            assertEquals(false, query.isPlayed)
            assertEquals(listOf(ItemSortBy.SORT_NAME), query.sortBy)
            assertEquals(listOf(SortOrder.DESCENDING), query.sortOrder)
            assertEquals(listOf(BaseItemKind.AUDIO), query.includeItemTypes)
        }

    @Test
    fun equalPlayCountsUseTheSameAscendingTitleOrderAsTheGrid() =
        runTest(dispatcher) {
            val order = SortAndDirection(ItemSortBy.PLAY_COUNT, SortOrder.DESCENDING)
            model.play(item = playlist, sortAndDirection = order)
            advanceUntilIdle()
            val audioQuery = request.captured
            request.clear()
            val video = PlaylistCreator(mockk(), api, mockk(relaxed = true))
            video.createFrom(playlist.data, sortAndDirection = order)
            val videoQuery = request.captured
            for (query in listOf(audioQuery, videoQuery)) {
                assertEquals(listOf(ItemSortBy.PLAY_COUNT, ItemSortBy.SORT_NAME), query.sortBy)
                assertEquals(listOf(SortOrder.DESCENDING, SortOrder.ASCENDING), query.sortOrder)
            }
        }

    @Test
    fun videoQueueLoadsOccurrencesBeforeApplyingTheStartPosition() =
        runTest(dispatcher) {
            coEvery { GetPlaylistItemsRequestHandler.execute(api, any()) } answers {
                val query = secondArg<GetPlaylistItemsRequest>()
                assertEquals(playlist.id, query.playlistId)
                assertEquals(100, query.limit)
                successQueryResult(entries.drop(requireNotNull(query.startIndex)), entries.size)
            }
            val creator = PlaylistCreator(mockk(), api, mockk(relaxed = true))
            for (start in listOf(0, 2)) {
                val result = creator.createFrom(playlist.data, startIndex = start) as PlaylistCreationResult.Success
                assertEquals(entries.drop(start), result.playlist.items.map { it.item.data })
            }
            coVerify(exactly = 0) { GetItemsRequestHandler.execute(api, any()) }
        }

    @Test
    fun filteredAndSortedQueueRetainsBothEntriesAndTheirIds() =
        runTest(dispatcher) {
            val second = a.copy(playlistItemId = "other")
            coEvery { GetPlaylistItemsRequestHandler.execute(api, any()) } returns successQueryResult(listOf(a, b, second, c))
            coEvery { GetItemsRequestHandler.execute(api, match { it.isFavorite == true }) } returns successQueryResult(listOf(b, a))
            coEvery { GetItemsRequestHandler.execute(api, match { it.ids != null }) } returns successQueryResult(listOf(a, b))
            val creator = PlaylistCreator(mockk(), api, mockk(relaxed = true))
            val result = creator.createFrom(
                playlist.data,
                startIndex = 1,
                sortAndDirection = SortAndDirection.DEFAULT,
                filter = GetItemsFilter(favorite = true),
            ) as PlaylistCreationResult.Success
            assertEquals(listOf(a, second), result.playlist.items.map { it.item.data })
        }

    @Test
    fun randomViewAndPlayerUseTheSamePositionsAndShuffleKeepsAllCopies() =
        runTest(dispatcher) {
            coEvery { GetPlaylistItemsRequestHandler.execute(api, any()) } returns successQueryResult(entries)
            coEvery { GetItemsRequestHandler.execute(api, any()) } returns successQueryResult(listOf(b, a, c))
            val sort = SortAndDirection(ItemSortBy.RANDOM, SortOrder.ASCENDING)
            val rows = PlaylistEntries(sort, GetItemsFilter()).execute(api, GetItemsRequest(parentId = playlist.id)).content.items
            val creator = PlaylistCreator(mockk(), api, mockk(relaxed = true))
            val result = creator.createFrom(playlist.data, startIndex = 1, sortAndDirection = sort) as PlaylistCreationResult.Success
            assertEquals(rows.drop(1), result.playlist.items.map { it.item.data })
            val shuffled = creator.createFrom(playlist.data, shuffled = true) as PlaylistCreationResult.Success
            assertEquals(entries.map { it.id }.sorted(), shuffled.playlist.items.map { it.id }.sorted())
        }

    @Test
    fun letterJumpCountsOccurrencesInsteadOfDistinctTitles() =
        runTest(dispatcher) {
            coEvery { GetPlaylistItemsRequestHandler.execute(api, any()) } returns successQueryResult(entries)
            coEvery { GetItemsRequestHandler.execute(api, match { it.nameLessThan == "C" }) } returns successQueryResult(listOf(a, b))
            val handler = PlaylistEntries(SortAndDirection.DEFAULT, GetItemsFilter())
            assertEquals(3, handler.countMatching(api, GetItemsRequest(parentId = playlist.id, nameLessThan = "C", limit = 0)))
        }

    @Test
    fun editsCheckEveryPageAndRequireTheOriginalMovePosition() =
        runTest(dispatcher) {
            coEvery { GetPlaylistItemsRequestHandler.execute(api, any()) } answers {
                val start = secondArg<GetPlaylistItemsRequest>().startIndex!!
                successQueryResult(entries.drop(start).take(2), entries.size)
            }
            suspend fun edit(item: BaseItemDto, from: Int? = null, to: Int? = null) =
                try {
                    checkedPlaylistEntry(api, playlist.id, null, item.id, item.playlistItemId, from, to)
                } catch (_: IllegalStateException) {
                    null
                }
            assertNull(edit(a))
            assertNull(edit(a, 2, 1))
            assertNull(edit(b, 0, 1))
            assertNull(edit(b, 1, 3))
            assertEquals("unique", edit(b, 1, 2))
            assertEquals("last", edit(c))
        }
}
