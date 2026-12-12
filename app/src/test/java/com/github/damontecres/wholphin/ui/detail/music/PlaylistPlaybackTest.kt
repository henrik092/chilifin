package com.github.damontecres.wholphin.ui.detail.music

import androidx.lifecycle.viewModelScope
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.services.MusicService
import com.github.damontecres.wholphin.services.PlaylistCreator
import com.github.damontecres.wholphin.ui.data.SortAndDirection
import com.github.damontecres.wholphin.ui.successQueryResult
import com.github.damontecres.wholphin.util.GetItemsRequestHandler
import com.github.damontecres.wholphin.util.WholphinDispatchers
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistPlaybackTest {
    private val dispatcher = StandardTestDispatcher()
    private val api = mockk<ApiClient>()
    private val music = mockk<MusicService>(relaxed = true)
    private val playlist = BaseItem(BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.PLAYLIST))
    private val request = slot<GetItemsRequest>()
    private lateinit var model: MusicViewModel

    @Before
    fun setUp() {
        WholphinDispatchers.configure(dispatcher)
        mockkObject(GetItemsRequestHandler)
        coEvery { GetItemsRequestHandler.execute(api, capture(request)) } returns
            successQueryResult(listOf(BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.AUDIO)))
        model =
            object : MusicViewModel(playlist.id, mockk(), api, music, mockk(), mockk()) {
                override fun init() = Unit
            }
    }

    @After
    fun tearDown() {
        model.viewModelScope.cancel()
        unmockkObject(GetItemsRequestHandler)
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
}
