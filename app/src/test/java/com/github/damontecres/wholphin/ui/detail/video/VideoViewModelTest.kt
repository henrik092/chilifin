package com.github.damontecres.wholphin.ui.detail.video

import android.content.Context
import com.github.damontecres.wholphin.ui.detail.movie.MovieViewModel
import com.github.damontecres.wholphin.data.ItemPlaybackRepository
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.services.BackdropService
import com.github.damontecres.wholphin.services.FavoriteWatchManager
import com.github.damontecres.wholphin.services.ImageUrlService
import com.github.damontecres.wholphin.services.MediaManagementService
import com.github.damontecres.wholphin.services.NavigationManager
import com.github.damontecres.wholphin.services.ServerReportService
import com.github.damontecres.wholphin.services.StreamChoiceService
import com.github.damontecres.wholphin.services.UserPreferencesService
import com.github.damontecres.wholphin.ui.successResponse
import com.github.damontecres.wholphin.util.DataLoadingState
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.configure
import com.github.damontecres.wholphin.util.reset
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.imageApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.operations.ImageApi
import org.jellyfin.sdk.api.operations.UserLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ChapterInfo
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import java.util.UUID
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class VideoViewModelTest {
    private val testDispatcher = StandardTestDispatcher()

    private val mockApi = mockk<ApiClient>(relaxed = true)
    private val mockUserLibraryApi = mockk<UserLibraryApi>()
    private val mockContext = mockk<Context>(relaxed = true)
    private val mockNavigationManager = mockk<NavigationManager>(relaxed = true)
    private val mockServerRepository = mockk<ServerRepository>(relaxed = true)
    private val mockItemPlaybackRepository = mockk<ItemPlaybackRepository>(relaxed = true)
    private val mockStreamChoiceService = mockk<StreamChoiceService>(relaxed = true)
    private val mockServerReportService = mockk<ServerReportService>(relaxed = true)
    private val mockFavoriteWatchManager = mockk<FavoriteWatchManager>(relaxed = true)
    private val mockUserPreferencesService = mockk<UserPreferencesService>(relaxed = true)
    private val mockBackdropService = mockk<BackdropService>(relaxed = true)
    private val mockMediaManagementService = mockk<MediaManagementService>(relaxed = true)
    private lateinit var imageUrlService: ImageUrlService

    private val videoId = UUID.randomUUID()

    @Before
    fun setUp() {
        WholphinDispatchers.configure(testDispatcher)
        every { mockApi.baseUrl } returns "http://localhost"
        every { mockApi.createUrl(any(), any(), any(), any()) } answers { callOriginal() }
        every { mockApi.imageApi } returns ImageApi(mockApi)
        every { mockApi.userLibraryApi } returns mockUserLibraryApi
        coEvery { mockItemPlaybackRepository.getSelectedTracks(any(), any(), any()) } returns null
        imageUrlService = ImageUrlService(mockApi)
    }

    @After
    fun tearDown() {
        WholphinDispatchers.reset()
    }

    private fun createViewModel() =
        MovieViewModel(
            seerrService = mockk(),
            themeSongPlayer = mockk(relaxed = true),
            peopleFavorites = mockk(),
            trailerService = mockk(),
            extrasService = mockk(),
            api = mockApi,
            context = mockContext,
            navigationManager = mockNavigationManager,
            serverRepository = mockServerRepository,
            itemPlaybackRepository = mockItemPlaybackRepository,
            streamChoiceService = mockStreamChoiceService,
            serverReportService = mockServerReportService,
            favoriteWatchManager = mockFavoriteWatchManager,
            userPreferencesService = mockUserPreferencesService,
            backdropService = mockBackdropService,
            imageUrlService = imageUrlService,
            mediaManagementService = mockMediaManagementService,
            itemId = videoId,
        )

    @Test
    fun `loads video chapters in chronological order and falls back to primary image for backdrop`() =
        runTest(testDispatcher) {
            val dto =
                BaseItemDto(
                    id = videoId,
                    type = BaseItemKind.VIDEO,
                    name = "Family Trip",
                    imageTags = mapOf(ImageType.PRIMARY to "primary-tag"),
                    chapters =
                        listOf(
                            ChapterInfo(
                                startPositionTicks = 600_000_000L * 2, // 2m
                                name = "Second",
                                imageDateModified = LocalDateTime.MIN,
                            ),
                            ChapterInfo(
                                startPositionTicks = 0L,
                                name = "Intro",
                                imageTag = "chap-0",
                                imageDateModified = LocalDateTime.MIN,
                            ),
                        ),
                )
            coEvery { mockUserLibraryApi.getItem(videoId) } returns successResponse(dto)

            val viewModel = createViewModel()
            advanceUntilIdle()

            val state = viewModel.state.value
            assertTrue(state.loading is DataLoadingState.Success)
            assertEquals("Family Trip", state.movie?.name)
            assertEquals(listOf("Intro", "Second"), state.chapters.map { it.name })
            assertEquals(listOf(0.seconds, 2.minutes), state.chapters.map { it.position })
            coVerify {
                mockBackdropService.submit(
                    videoId.toString(),
                    match { it != null && it.contains("/Images/Primary") && it.contains("tag=primary-tag") },
                )
            }
        }

    @Test
    fun `clears backdrop cleanly when video has no artwork`() =
        runTest(testDispatcher) {
            val dto =
                BaseItemDto(
                    id = videoId,
                    type = BaseItemKind.VIDEO,
                    name = "No Artwork Clip",
                )
            coEvery { mockUserLibraryApi.getItem(videoId) } returns successResponse(dto)

            createViewModel()
            advanceUntilIdle()

            coVerify { mockBackdropService.submit(videoId.toString(), null) }
        }

    @Test
    fun `setWatched and setFavorite refresh video state`() =
        runTest(testDispatcher) {
            val initial =
                BaseItemDto(
                    id = videoId,
                    type = BaseItemKind.VIDEO,
                    name = "Clip",
                    userData =
                        UserItemDataDto(
                            playbackPositionTicks = 0L,
                            playCount = 0,
                            isFavorite = false,
                            played = false,
                            key = "k",
                            itemId = videoId,
                        ),
                )
            val watched =
                initial.copy(
                    userData = initial.userData?.copy(played = true, isFavorite = true),
                )
            coEvery { mockUserLibraryApi.getItem(videoId) } returnsMany
                listOf(
                    successResponse(initial),
                    successResponse(watched),
                    successResponse(watched),
                )

            val viewModel = createViewModel()
            advanceUntilIdle()
            assertEquals(false, viewModel.state.value.movie?.played)

            viewModel.setWatched(videoId, true)
            advanceUntilIdle()
            coVerify { mockFavoriteWatchManager.setWatched(videoId, true) }
            assertEquals(true, viewModel.state.value.movie?.played)

            viewModel.setFavorite(videoId, true)
            advanceUntilIdle()
            coVerify { mockFavoriteWatchManager.setFavorite(videoId, true) }
            assertEquals(true, viewModel.state.value.movie?.favorite)
        }

    @Test
    fun `fetch failure surfaces DataLoadingState Error`() =
        runTest(testDispatcher) {
            coEvery { mockUserLibraryApi.getItem(videoId) } throws IllegalStateException("offline")

            val viewModel = createViewModel()
            advanceUntilIdle()

            assertTrue(viewModel.state.value.loading is DataLoadingState.Error)
        }
}
