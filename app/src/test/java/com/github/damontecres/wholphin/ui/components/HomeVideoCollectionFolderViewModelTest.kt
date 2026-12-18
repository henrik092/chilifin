package com.github.damontecres.wholphin.ui.components

import androidx.lifecycle.SavedStateHandle
import com.github.damontecres.wholphin.data.LibraryDisplayInfoDao
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.CollectionFolderFilter
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.data.model.LibraryDisplayInfo
import com.github.damontecres.wholphin.services.DeletedItem
import com.github.damontecres.wholphin.services.MediaManagementService
import com.github.damontecres.wholphin.ui.data.SortAndDirection
import com.github.damontecres.wholphin.ui.detail.homeVideoItemDestination
import com.github.damontecres.wholphin.ui.detail.photoDestination
import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.ui.successQueryResult
import com.github.damontecres.wholphin.ui.successResponse
import com.github.damontecres.wholphin.util.DataLoadingState
import com.github.damontecres.wholphin.util.GetItemsRequestHandler
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.configure
import com.github.damontecres.wholphin.util.reset
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.operations.LibraryApi
import org.jellyfin.sdk.api.operations.UserLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class HomeVideoCollectionFolderViewModelTest {
    private val testDispatcher = StandardTestDispatcher()

    private val mockApi = mockk<ApiClient>(relaxed = true)
    private val mockServerRepository = mockk<ServerRepository>(relaxed = true)
    private val mockLibraryDisplayInfoDao = mockk<LibraryDisplayInfoDao>(relaxed = true)
    private val mockMediaManagementService = mockk<MediaManagementService>(relaxed = true)
    private val mockUserLibraryApi = mockk<UserLibraryApi>()
    private val mockLibraryApi = mockk<LibraryApi>()
    private val itemsRequest = slot<GetItemsRequest>()

    @Before
    fun setUp() {
        WholphinDispatchers.configure(testDispatcher)
        every { mockApi.userLibraryApi } returns mockUserLibraryApi
        every { mockApi.libraryApi } returns mockLibraryApi
        every { mockServerRepository.currentUser } returns null
        every { mockMediaManagementService.deletedItemFlow } returns MutableSharedFlow<DeletedItem>()

        mockkObject(GetItemsRequestHandler)
        coEvery { GetItemsRequestHandler.execute(mockApi, capture(itemsRequest)) } returns
            successQueryResult(totalRecordCount = 5)
    }

    @After
    fun tearDown() {
        WholphinDispatchers.reset()
        unmockkObject(GetItemsRequestHandler)
    }

    private fun createViewModel(
        container: BaseItemDto,
        recursive: Boolean = false,
        filter: GetItemsFilter = GetItemsFilter(),
    ): CollectionFolderViewModel {
        coEvery { mockUserLibraryApi.getItem(container.id) } returns successResponse(container)
        return CollectionFolderViewModel(
            savedStateHandle = SavedStateHandle(),
            api = mockApi,
            context = mockk(relaxed = true),
            serverRepository = mockServerRepository,
            libraryDisplayInfoDao = mockLibraryDisplayInfoDao,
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
            itemId = container.id.toString(),
            initialSortAndDirection = null,
            recursive = recursive,
            collectionFilter = CollectionFolderFilter(filter = filter),
            useSeriesForPrimary = false,
            defaultViewOptions = ViewOptionsWide,
        )
    }

    @Test
    fun `home videos library browses level-by-level, sorts stably, and filters recursively into recordings`() =
        runTest(testDispatcher) {
            val library =
                BaseItemDto(
                    id = UUID.randomUUID(),
                    type = BaseItemKind.COLLECTION_FOLDER,
                    collectionType = CollectionType.HOMEVIDEOS,
                )
            val viewModel = createViewModel(library)
            advanceUntilIdle()

            // Initial unfiltered load stays on the current level and includes Folder + PhotoAlbum.
            assertEquals(false, itemsRequest.captured.recursive)
            assertEquals(
                listOf(BaseItemKind.VIDEO, BaseItemKind.PHOTO, BaseItemKind.FOLDER, BaseItemKind.PHOTO_ALBUM),
                itemsRequest.captured.includeItemTypes,
            )

            // Sorting keeps level-by-level browsing and adds SortName tie-breaker via LibraryRules.
            viewModel.onSortChange(
                SortAndDirection(ItemSortBy.DATE_CREATED, SortOrder.DESCENDING),
                recursive = false,
                filter = viewModel.state.value.filter,
            )
            advanceUntilIdle()
            assertEquals(false, itemsRequest.captured.recursive)
            assertEquals(listOf(ItemSortBy.DATE_CREATED, ItemSortBy.SORT_NAME), itemsRequest.captured.sortBy)
            assertEquals(listOf(SortOrder.DESCENDING, SortOrder.ASCENDING), itemsRequest.captured.sortOrder)

            // Filtering switches to recursive media-only query so recordings in subfolders are reached.
            viewModel.onFilterChange(GetItemsFilter(played = false), recursive = false)
            advanceUntilIdle()
            assertEquals(true, itemsRequest.captured.recursive)
            assertEquals(false, itemsRequest.captured.isPlayed)
            assertEquals(listOf(BaseItemKind.VIDEO, BaseItemKind.PHOTO), itemsRequest.captured.includeItemTypes)

            val queue = viewModel.state.value.playAllDestination(library.id, shuffle = true, recursive = false) as Destination.PlaybackList
            assertTrue(queue.shuffle)
            assertTrue(queue.recursive)
            assertEquals(false, queue.filter.played)
            assertEquals(SortAndDirection(ItemSortBy.DATE_CREATED, SortOrder.DESCENDING), queue.sortAndDirection)

            // Letter jump shares the same filtered recursive scope.
            viewModel.positionOfLetter('M')
            assertEquals(true, itemsRequest.captured.recursive)
            assertEquals(listOf(BaseItemKind.VIDEO, BaseItemKind.PHOTO), itemsRequest.captured.includeItemTypes)

            // Clearing the filter returns to level-by-level browsing with folders.
            viewModel.onFilterChange(GetItemsFilter(), recursive = false)
            advanceUntilIdle()
            assertEquals(false, itemsRequest.captured.recursive)
            assertEquals(
                listOf(BaseItemKind.VIDEO, BaseItemKind.PHOTO, BaseItemKind.FOLDER, BaseItemKind.PHOTO_ALBUM),
                itemsRequest.captured.includeItemTypes,
            )
        }

    @Test
    fun `letter jumps follow the current phone filter when switching between levels and recursive results`() =
        runTest(testDispatcher) {
            val folder = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.FOLDER)
            val level = GetItemsFilter(includeItemTypes = listOf(BaseItemKind.VIDEO, BaseItemKind.FOLDER, BaseItemKind.PHOTO_ALBUM))
            val viewModel = createViewModel(folder, filter = level)
            advanceUntilIdle()
            val videos = GetItemsFilter(played = false, includeItemTypes = listOf(BaseItemKind.VIDEO))
            viewModel.onFilterChange(videos, recursive = true)
            advanceUntilIdle()
            viewModel.positionOfLetter('M')
            assertEquals("M", itemsRequest.captured.nameLessThan)
            assertEquals(true, itemsRequest.captured.recursive)
            assertEquals(videos.includeItemTypes, itemsRequest.captured.includeItemTypes)

            viewModel.onFilterChange(level, recursive = false)
            advanceUntilIdle()
            viewModel.positionOfLetter('B')
            assertEquals("B", itemsRequest.captured.nameLessThan)
            assertEquals(false, itemsRequest.captured.recursive)
            assertEquals(level.includeItemTypes, itemsRequest.captured.includeItemTypes)
        }

    @Test
    fun `photo album inherits saved sort and view options from parent library`() =
        runTest(testDispatcher) {
            val libraryId = UUID.randomUUID()
            val albumId = UUID.randomUUID()
            val user =
                JellyfinUser(
                    rowId = 1,
                    id = UUID.randomUUID(),
                    name = "Test",
                    serverId = UUID.randomUUID(),
                    accessToken = "token",
                )
            every { mockServerRepository.currentUser } returns user
            every { mockLibraryDisplayInfoDao.getItem(user, albumId.toString()) } returns null
            val inherited =
                LibraryDisplayInfo(
                    user = user,
                    itemId = libraryId,
                    sort = ItemSortBy.DATE_CREATED,
                    direction = SortOrder.DESCENDING,
                    filter = GetItemsFilter(),
                    viewOptions = ViewOptionsWide.copy(columns = 3),
                )
            every { mockLibraryDisplayInfoDao.getItem(user, libraryId) } returns inherited
            coEvery { mockLibraryApi.getAncestors(albumId, user.id) } returns
                successResponse(
                    listOf(
                        BaseItemDto(
                            id = libraryId,
                            type = BaseItemKind.COLLECTION_FOLDER,
                            collectionType = CollectionType.HOMEVIDEOS,
                        ),
                    ),
                )

            val viewModel =
                createViewModel(
                    BaseItemDto(
                        id = albumId,
                        type = BaseItemKind.PHOTO_ALBUM,
                    ),
                )
            advanceUntilIdle()

            assertEquals(3, viewModel.state.value.viewOptions.columns)
            assertEquals(SortAndDirection(ItemSortBy.DATE_CREATED, SortOrder.DESCENDING), viewModel.state.value.sortAndDirection)
            assertEquals(false, itemsRequest.captured.recursive)
            assertEquals(
                listOf(BaseItemKind.VIDEO, BaseItemKind.PHOTO, BaseItemKind.FOLDER, BaseItemKind.PHOTO_ALBUM),
                itemsRequest.captured.includeItemTypes,
            )
        }

    @Test
    fun `nested folders and photo albums preserve home videos collectionType and filtered photo slideshow stays recursive`() {
        val parentId = UUID.randomUUID()
        val libraryItem =
            BaseItem(
                BaseItemDto(
                    id = parentId,
                    type = BaseItemKind.COLLECTION_FOLDER,
                    collectionType = CollectionType.HOMEVIDEOS,
                ),
            )
        val unfilteredState =
            CollectionFolderState(
                item = DataLoadingState.Success(libraryItem),
                viewOptions = ViewOptionsWide,
            )
        val folder = BaseItem(BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.FOLDER))
        val album = BaseItem(BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.PHOTO_ALBUM))
        val video = BaseItem(BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.VIDEO))
        val photo = BaseItem(BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.PHOTO))

        assertEquals(
            Destination.MediaItem(folder.id, BaseItemKind.FOLDER, CollectionType.HOMEVIDEOS),
            homeVideoItemDestination(parentId, 0, folder, unfilteredState),
        )
        assertEquals(
            Destination.MediaItem(album.id, BaseItemKind.PHOTO_ALBUM, CollectionType.HOMEVIDEOS),
            homeVideoItemDestination(parentId, 1, album, unfilteredState),
        )
        assertEquals(
            Destination.MediaItem(video.id, BaseItemKind.VIDEO, null),
            homeVideoItemDestination(parentId, 2, video, unfilteredState),
        )

        val unfilteredSlideshow = homeVideoItemDestination(parentId, 3, photo, unfilteredState) as Destination.Slideshow
        assertFalse(unfilteredSlideshow.recursive)

        val filteredState = unfilteredState.copy(filter = GetItemsFilter(favorite = true))
        val filteredSlideshow = homeVideoItemDestination(parentId, 3, photo, filteredState) as Destination.Slideshow
        assertTrue(filteredSlideshow.recursive)
    }

    @Test
    fun `a filtered photo and play all in an album use the current slideshow selection`() {
        val album = BaseItem(BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.PHOTO_ALBUM))
        val state =
            CollectionFolderState(
                item = DataLoadingState.Success(album),
                viewOptions = ViewOptionsWide,
                filter = GetItemsFilter(favorite = true),
                sortAndDirection = SortAndDirection(ItemSortBy.DATE_CREATED, SortOrder.DESCENDING),
            )
        val photo = state.photoDestination(album.id, 2)
        assertTrue(photo.recursive)
        assertEquals(2, photo.index)
        assertEquals(true, photo.filter.filter.favorite)
        assertEquals(listOf(BaseItemKind.VIDEO, BaseItemKind.PHOTO), photo.filter.filter.includeItemTypes)
        assertEquals(state.sortAndDirection, photo.sortAndDirection)
        val slideshow = state.playAllDestination(album.id, shuffle = false, recursive = false) as Destination.Slideshow
        assertTrue(slideshow.startSlideshow)
        assertEquals(state.filter, slideshow.filter.filter)
        assertEquals(state.sortAndDirection, slideshow.sortAndDirection)
    }
}
