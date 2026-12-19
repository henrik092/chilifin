package com.github.damontecres.wholphin.ui.components

import androidx.lifecycle.SavedStateHandle
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.filter.FilterVideoType
import com.github.damontecres.wholphin.data.model.CollectionFolderFilter
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.data.model.GetItemsFilterOverride
import com.github.damontecres.wholphin.services.DeletedItem
import com.github.damontecres.wholphin.services.MediaManagementService
import com.github.damontecres.wholphin.ui.data.SortAndDirection
import com.github.damontecres.wholphin.ui.successQueryResult
import com.github.damontecres.wholphin.ui.successResponse
import com.github.damontecres.wholphin.util.DataLoadingState
import com.github.damontecres.wholphin.util.GetAlbumArtistsHandler
import com.github.damontecres.wholphin.util.GetArtistsHandler
import com.github.damontecres.wholphin.util.GetItemsRequestHandler
import com.github.damontecres.wholphin.util.GetPersonsHandler
import com.github.damontecres.wholphin.util.GetPlaylistItemsRequestHandler
import com.github.damontecres.wholphin.util.LoadingState
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.canEditEntry
import com.github.damontecres.wholphin.util.configure
import com.github.damontecres.wholphin.util.reset
import com.github.damontecres.wholphin.util.successValue
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.operations.UserLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetAlbumArtistsRequest
import org.jellyfin.sdk.model.api.request.GetArtistsRequest
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

/**
 * Each endpoint is stubbed with a distinct total, so a returned index identifies which endpoint
 * produced it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CollectionFolderViewModelTest {
    private val testDispatcher = StandardTestDispatcher()

    private val mockApi = mockk<ApiClient>(relaxed = true)
    private val mockServerRepository = mockk<ServerRepository>(relaxed = true)
    private val mockMediaManagementService = mockk<MediaManagementService>(relaxed = true)
    private val mockUserLibraryApi = mockk<UserLibraryApi>()

    private val artistsRequest = slot<GetArtistsRequest>()
    private val albumArtistsRequest = slot<GetAlbumArtistsRequest>()
    private val itemsRequest = slot<GetItemsRequest>()

    private val libraryId = UUID.randomUUID()

    private val library =
        BaseItemDto(
            id = libraryId,
            type = BaseItemKind.COLLECTION_FOLDER,
            collectionType = CollectionType.MUSIC,
        )

    @Before
    fun setUp() {
        WholphinDispatchers.configure(testDispatcher)

        every { mockApi.userLibraryApi } returns mockUserLibraryApi
        coEvery { mockUserLibraryApi.getItem(libraryId) } returns successResponse(library)

        // No current user, so no saved LibraryDisplayInfo is consulted
        every { mockServerRepository.currentUser } returns null
        every { mockMediaManagementService.deletedItemFlow } returns MutableSharedFlow<DeletedItem>()

        // mockkObject spies by default, so every handler must be stubbed or the real one runs
        // against the relaxed ApiClient
        mockkObject(GetItemsRequestHandler)
        mockkObject(GetArtistsHandler)
        mockkObject(GetAlbumArtistsHandler)
        mockkObject(GetPersonsHandler)
        coEvery { GetItemsRequestHandler.execute(mockApi, capture(itemsRequest)) } returns
            successQueryResult(totalRecordCount = LIBRARY_ITEM_COUNT)
        coEvery { GetArtistsHandler.execute(mockApi, capture(artistsRequest)) } returns
            successQueryResult(totalRecordCount = ARTIST_COUNT)
        coEvery { GetAlbumArtistsHandler.execute(mockApi, capture(albumArtistsRequest)) } returns
            successQueryResult(totalRecordCount = ALBUM_ARTIST_COUNT)
        coEvery { GetPersonsHandler.execute(mockApi, any()) } returns
            successQueryResult(totalRecordCount = PERSON_COUNT)
    }

    @After
    fun tearDown() {
        WholphinDispatchers.reset()
        unmockkObject(GetItemsRequestHandler)
        unmockkObject(GetArtistsHandler)
        unmockkObject(GetAlbumArtistsHandler)
        unmockkObject(GetPersonsHandler)
    }

    private fun createViewModel(
        filter: GetItemsFilter,
        viewOptions: ViewOptions = ViewOptionsSquare,
        sort: SortAndDirection? = null,
    ) = CollectionFolderViewModel(
        savedStateHandle = SavedStateHandle(),
        api = mockApi,
        context = mockk(relaxed = true),
        serverRepository = mockServerRepository,
        libraryDisplayInfoDao = mockk(relaxed = true),
        favoriteWatchManager = mockk(relaxed = true),
        backdropService = mockk(relaxed = true),
        navigationManager = mockk(relaxed = true),
        themeSongPlayer = mockk(relaxed = true),
        userPreferencesService = mockk(relaxed = true),
        mediaManagementService = mockMediaManagementService,
        musicService = mockk(relaxed = true),
        streamChoiceService = mockk(relaxed = true),
        serverReportService = mockk(relaxed = true),
        filterOptionCache = mockk(relaxed = true),
        itemId = libraryId.toString(),
        initialSortAndDirection = sort,
        recursive = true,
        collectionFilter = CollectionFolderFilter(filter = filter),
        useSeriesForPrimary = false,
        defaultViewOptions = viewOptions,
    )

    @Test
    fun `playlist grid displays every occurrence in server order`() =
        runTest(testDispatcher) {
            val a = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE, playlistItemId = "same")
            val b = a.copy(id = UUID.randomUUID(), playlistItemId = "different")
            val c = a.copy(id = UUID.randomUUID(), playlistItemId = "last")
            val entries = listOf(a, b, a, c)
            coEvery { mockUserLibraryApi.getItem(libraryId) } returns
                successResponse(BaseItemDto(id = libraryId, type = BaseItemKind.PLAYLIST))
            mockkObject(GetPlaylistItemsRequestHandler)
            try {
                coEvery { GetPlaylistItemsRequestHandler.execute(mockApi, match { it.playlistId == libraryId }) } returns
                    successQueryResult(entries)
                val model = createViewModel(GetItemsFilter(), sort = SortAndDirection(ItemSortBy.DEFAULT, SortOrder.ASCENDING))
                advanceUntilIdle()
                val rows = requireNotNull(model.state.value.items.successValue)
                assertEquals(entries, rows.map { it?.data })
                assertEquals(listOf(false, true, false, true), rows.map { rows.canEditEntry(it) })
                coVerify(exactly = 0) { GetItemsRequestHandler.execute(mockApi, any()) }
            } finally {
                unmockkObject(GetPlaylistItemsRequestHandler)
            }
        }

    @Test
    fun `rapid changes keep the latest filter and sort even when an older pager finishes last`() =
        runTest(testDispatcher) {
            val olderItem = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MUSIC_ALBUM)
            val latestItem = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MUSIC_ALBUM)
            val oldStarted = CompletableDeferred<Unit>()
            val finishOld = CompletableDeferred<Unit>()
            coEvery { GetItemsRequestHandler.execute(mockApi, match { it.isFavorite == true }) } coAnswers {
                withContext(NonCancellable) {
                    oldStarted.complete(Unit)
                    finishOld.await()
                    successQueryResult(listOf(olderItem))
                }
            }
            coEvery { GetItemsRequestHandler.execute(mockApi, match { it.isPlayed == false }) } returns
                successQueryResult(listOf(latestItem))
            val viewModel = createViewModel(GetItemsFilter())
            advanceUntilIdle()

            val favorite = GetItemsFilter(favorite = true)
            val unplayed = GetItemsFilter(played = false)
            val sort = SortAndDirection(ItemSortBy.DATE_CREATED, SortOrder.DESCENDING)
            viewModel.onFilterChange(favorite, recursive = true)
            runCurrent()
            assertTrue(oldStarted.isCompleted)

            // These inputs are delivered before another load has a turn on the dispatcher.
            viewModel.onSortChange(sort, recursive = true, filter = viewModel.state.value.filter)
            assertEquals(favorite, viewModel.state.value.filter)
            viewModel.onFilterChange(unplayed, recursive = true)
            advanceUntilIdle()
            assertEquals(latestItem.id, viewModel.state.value.items.successValue?.single()?.id)

            finishOld.complete(Unit)
            advanceUntilIdle()
            val state = viewModel.state.value
            assertEquals(latestItem.id, state.items.successValue?.single()?.id)
            assertEquals(unplayed, state.filter)
            assertEquals(sort, state.sortAndDirection)
            assertEquals(LoadingState.Success, state.backgroundLoading)
            coVerify {
                GetItemsRequestHandler.execute(
                    mockApi,
                    match {
                        it.parentId == libraryId &&
                            it.isPlayed == false &&
                            it.sortBy?.firstOrNull() == sort.sort &&
                            it.sortOrder?.firstOrNull() == sort.direction
                    },
                )
            }
        }

    @Test
    fun `a superseded failure leaves the current request loading`() =
        runTest(testDispatcher) {
            val failOld = CompletableDeferred<Unit>()
            val finishLatest = CompletableDeferred<Unit>()
            coEvery { GetItemsRequestHandler.execute(mockApi, match { it.isFavorite == true }) } coAnswers {
                withContext(NonCancellable) {
                    failOld.await()
                    error("Previous request failed")
                }
            }
            coEvery { GetItemsRequestHandler.execute(mockApi, match { it.isPlayed == false }) } coAnswers {
                finishLatest.await()
                successQueryResult()
            }
            val viewModel = createViewModel(GetItemsFilter())
            advanceUntilIdle()

            viewModel.onFilterChange(GetItemsFilter(favorite = true), recursive = true)
            runCurrent()
            viewModel.onFilterChange(GetItemsFilter(played = false), recursive = true)
            runCurrent()
            failOld.complete(Unit)
            runCurrent()
            assertEquals(DataLoadingState.Loading, viewModel.state.value.items)

            finishLatest.complete(Unit)
            advanceUntilIdle()
            assertTrue(viewModel.state.value.items.successValue?.isEmpty() == true)
        }

    /** Counting via /Items would return every song and album, overshooting the artist grid */
    @Test
    fun `positionOfLetter counts artists for the ARTIST override`() =
        runTest(testDispatcher) {
            val viewModel = createViewModel(GetItemsFilter(override = GetItemsFilterOverride.ARTIST))
            advanceUntilIdle()

            val position = viewModel.positionOfLetter('K')

            assertEquals(ARTIST_COUNT, position)
            assertEquals("K", artistsRequest.captured.nameLessThan)
            assertEquals(libraryId, artistsRequest.captured.parentId)
            assertEquals(0, artistsRequest.captured.limit)

            // Counting library items rather than artists is the bug this guards against
            coVerify(exactly = 0) { GetItemsRequestHandler.execute(any(), any<GetItemsRequest>()) }
        }

    @Test
    fun `positionOfLetter counts album artists for the ALBUM_ARTIST source`() =
        runTest(testDispatcher) {
            val viewModel =
                createViewModel(
                    GetItemsFilter(override = GetItemsFilterOverride.ARTIST),
                    ViewOptionsSquare.copy(extras = ViewOptionsExtras.MusicLibrary(ArtistSource.ALBUM_ARTIST)),
                )
            advanceUntilIdle()

            val position = viewModel.positionOfLetter('K')

            assertEquals(ALBUM_ARTIST_COUNT, position)
            assertEquals("K", albumArtistsRequest.captured.nameLessThan)
            assertEquals(libraryId, albumArtistsRequest.captured.parentId)
            coVerify(exactly = 0) { GetArtistsHandler.execute(any(), any<GetArtistsRequest>()) }
        }

    @Test
    fun `changing the artist source reloads from the album artists endpoint`() =
        runTest(testDispatcher) {
            val viewModel = createViewModel(GetItemsFilter(override = GetItemsFilterOverride.ARTIST))
            advanceUntilIdle()
            coVerify(exactly = 0) { GetAlbumArtistsHandler.execute(any(), any<GetAlbumArtistsRequest>()) }

            viewModel.saveViewOptions(ViewOptionsSquare.copy(extras = ViewOptionsExtras.MusicLibrary(ArtistSource.ALBUM_ARTIST)))
            advanceUntilIdle()

            coVerify { GetAlbumArtistsHandler.execute(any(), any<GetAlbumArtistsRequest>()) }
        }

    /** ChiliFin: the grid uses the shared library rules (player-core LibraryRules) like web and PC. */
    @Test
    fun `a series grid pages stably by last played and treats HD or SD as any resolution`() =
        runTest(testDispatcher) {
            val filter =
                GetItemsFilter(
                    includeItemTypes = listOf(BaseItemKind.SERIES),
                    videoTypes = listOf(FilterVideoType.HD, FilterVideoType.SD),
                )
            val viewModel = createViewModel(filter)
            advanceUntilIdle()
            viewModel.onSortChange(SortAndDirection(ItemSortBy.DATE_PLAYED, SortOrder.DESCENDING), recursive = true, filter = filter)
            advanceUntilIdle()

            val request = itemsRequest.captured
            assertEquals(listOf(ItemSortBy.SERIES_DATE_PLAYED, ItemSortBy.SORT_NAME), request.sortBy)
            assertEquals(listOf(SortOrder.DESCENDING, SortOrder.ASCENDING), request.sortOrder)
            assertEquals(null, request.isHd)
            assertEquals(null, request.is4k)
        }

    /**
     * Without SortName, the alphabet highlight falls back to Name and highlights "T" for artists
     * like "The Beatles" even though the grid sorts them under "B".
     */
    @Test
    fun `artist pager requests SortName for alphabet highlighting`() =
        runTest(testDispatcher) {
            createViewModel(GetItemsFilter(override = GetItemsFilterOverride.ARTIST))
            advanceUntilIdle()

            assertTrue(ItemFields.SORT_NAME in artistsRequest.captured.fields.orEmpty())
        }

    /**
     * /Persons has no nameLessThan or startIndex, so counting up to a letter is not expressible.
     * Falling back to /Items would count media rather than people, ie the same defect as the artist
     * grid, so guard against it even though no screen currently sorts people by name.
     */
    @Test
    fun `positionOfLetter does not fall back to counting items for the PERSON override`() =
        runTest(testDispatcher) {
            val viewModel = createViewModel(GetItemsFilter(override = GetItemsFilterOverride.PERSON))
            advanceUntilIdle()

            val position = viewModel.positionOfLetter('K')

            assertEquals(null, position)
            coVerify(exactly = 0) { GetItemsRequestHandler.execute(any(), any<GetItemsRequest>()) }
            coVerify(exactly = 0) { GetArtistsHandler.execute(any(), any<GetArtistsRequest>()) }
        }

    @Test
    fun `positionOfLetter counts items for the NONE override`() =
        runTest(testDispatcher) {
            val viewModel =
                createViewModel(
                    GetItemsFilter(
                        override = GetItemsFilterOverride.NONE,
                        includeItemTypes = listOf(BaseItemKind.MUSIC_ALBUM),
                    ),
                )
            advanceUntilIdle()

            val position = viewModel.positionOfLetter('K')

            assertEquals(LIBRARY_ITEM_COUNT, position)
            assertEquals("K", itemsRequest.captured.nameLessThan)
            assertEquals(libraryId, itemsRequest.captured.parentId)
            assertEquals(0, itemsRequest.captured.limit)
        }

    companion object {
        private const val LIBRARY_ITEM_COUNT = 7315
        private const val ARTIST_COUNT = 730
        private const val ALBUM_ARTIST_COUNT = 215
        private const val PERSON_COUNT = 12
    }
}
