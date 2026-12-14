package com.github.damontecres.wholphin.ui.detail.series

// ChiliFin: the season chosen last wins in Wholphin's SeriesViewModel (review 1.3). Late answers
// for an earlier choice (episodes, errors, extras, the initial list, an episode refresh) must not
// replace it.

import androidx.lifecycle.ViewModelStore
import com.github.damontecres.wholphin.data.ExtrasItem
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.services.ExtrasService
import com.github.damontecres.wholphin.services.FavoriteWatchManager
import com.github.damontecres.wholphin.services.MediaManagementService
import com.github.damontecres.wholphin.services.NavigationManager
import com.github.damontecres.wholphin.services.TrailerService
import com.github.damontecres.wholphin.ui.successQueryResult
import com.github.damontecres.wholphin.ui.successResponse
import com.github.damontecres.wholphin.util.DataLoadingState
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.configure
import com.github.damontecres.wholphin.util.reset
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.operations.ItemsApi
import org.jellyfin.sdk.api.operations.TvShowsApi
import org.jellyfin.sdk.api.operations.UserLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.jellyfin.sdk.model.api.request.GetEpisodesRequest
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SeriesSeasonSwitchTest {
    private val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()
    private val api = mockk<ApiClient>()
    private val library = mockk<UserLibraryApi>()
    private val tvShows = mockk<TvShowsApi>()
    private val items = mockk<ItemsApi>()
    private val extrasService = mockk<ExtrasService>()
    private val navigation = mockk<NavigationManager>(relaxed = true)
    private val favoriteWatchManager = mockk<FavoriteWatchManager>()

    private val seriesId = UUID.randomUUID()
    private val seasonA = season(1)
    private val seasonB = season(2)
    private val episodeA = episode(seasonA)
    private val episodeB = episode(seasonB)
    private val extrasA = listOf(mockk<ExtrasItem>())
    private val extrasB = listOf(mockk<ExtrasItem>())

    // Simulate an API that returns even after its caller was cancelled.
    private val slow = mutableSetOf<UUID>()
    private val failing = mutableSetOf<UUID>()

    @Before
    fun setUp() {
        WholphinDispatchers.configure(dispatcher)
        every { api.userLibraryApi } returns library
        every { api.tvShowsApi } returns tvShows
        every { api.itemsApi } returns items
        coEvery { library.getItem(any(), any()) } coAnswers {
            val id = firstArg<UUID>()
            when (id) {
                seriesId -> successResponse(BaseItemDto(id = seriesId, type = BaseItemKind.SERIES))
                episodeA.id -> successResponse(episodeA.copy(userData = played()))
                else -> error("unexpected item $id")
            }
        }
        coEvery { items.getItems(any<GetItemsRequest>()) } returns successQueryResult(listOf(seasonA, seasonB))
        coEvery { tvShows.getEpisodes(any<GetEpisodesRequest>()) } coAnswers {
            val season = firstArg<GetEpisodesRequest>().seasonId!!
            if (season in slow) withContext(NonCancellable) { delay(100) }
            if (season in failing) error("episodes of $season failed")
            successQueryResult(listOf(if (season == seasonA.id) episodeA else episodeB))
        }
        coEvery { extrasService.getExtras(any()) } coAnswers {
            val season = firstArg<UUID>()
            if (season in slow) withContext(NonCancellable) { delay(100) }
            if (season == seasonA.id) extrasA else extrasB
        }
    }

    @After
    fun tearDown() {
        store.clear()
        WholphinDispatchers.reset()
    }

    private fun season(number: Int) =
        BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.SEASON, indexNumber = number, seriesId = seriesId)

    private fun episode(season: BaseItemDto) =
        BaseItemDto(
            id = UUID.randomUUID(),
            type = BaseItemKind.EPISODE,
            indexNumber = 1,
            seriesId = seriesId,
            seasonId = season.id,
            parentId = season.id,
            parentIndexNumber = season.indexNumber,
        )

    private fun played() =
        UserItemDataDto(
            playbackPositionTicks = 0,
            playCount = 1,
            isFavorite = false,
            played = true,
            key = episodeA.id.toString(),
            itemId = episodeA.id,
        )

    private fun TestScope.model(initialSeason: BaseItemDto? = null): SeriesViewModel {
        val management = mockk<MediaManagementService>(relaxed = true)
        every { management.deletedItemFlow } returns MutableSharedFlow()
        val trailers = mockk<TrailerService>()
        every { trailers.getRemoteTrailers(any()) } returns emptyList()
        val model =
            SeriesViewModel(
                api = api,
                context = mockk(relaxed = true),
                serverRepository = mockk(relaxed = true),
                navigationManager = navigation,
                itemPlaybackRepository = mockk(relaxed = true),
                themeSongPlayer = mockk(relaxed = true),
                favoriteWatchManager = favoriteWatchManager,
                peopleFavorites = mockk(relaxed = true),
                trailerService = trailers,
                extrasService = extrasService,
                streamChoiceService = mockk(relaxed = true),
                serverReportService = mockk(relaxed = true),
                userPreferencesService = mockk(relaxed = true),
                backdropService = mockk(relaxed = true),
                seerrService = mockk(relaxed = true),
                mediaManagementService = management,
                seriesId = seriesId,
                seasonEpisodeIds = initialSeason?.let { SeasonEpisodeIds(it.id, it.indexNumber, null, null) },
                seriesPageType = SeriesPageType.OVERVIEW,
            )
        store.put("series", model)
        return model
    }

    /** As both pages do it: load the season, then move the tab. */
    private fun SeriesViewModel.choose(season: BaseItemDto) {
        loadEpisodes(season.id, season.indexNumber)
        position.value = SeriesOverviewPosition(if (season.id == seasonA.id) 0 else 1, 0)
    }

    private fun SeriesViewModel.shownSeason() = (state.value.episodes as? EpisodeList.Success)?.seasonId

    @Test
    fun `late episodes, errors and extras of an earlier choice cannot replace the newest season`() =
        runTest(dispatcher) {
            val model = model()
            advanceUntilIdle()
            assertEquals(seasonA.id, model.shownSeason())

            fun switch(first: BaseItemDto, last: BaseItemDto, fails: Boolean) {
                slow.clear()
                slow += first.id
                failing.clear()
                if (fails) failing += first.id
                model.choose(first)
                runCurrent()
                model.choose(last)
                advanceUntilIdle()
                assertEquals(last.id, model.shownSeason())
                assertSame(if (last == seasonA) extrasA else extrasB, model.state.value.extras)
                assertEquals(last.indexNumber!! - 1, model.position.value.seasonTabIndex)
            }

            switch(seasonA, seasonB, fails = false)
            switch(seasonB, seasonA, fails = true)
            switch(seasonB, seasonA, fails = false)
        }

    @Test
    fun `a late initial list and its extras keep a season chosen meanwhile`() =
        runTest(dispatcher) {
            slow += seasonA.id
            val model = model(initialSeason = seasonA)
            runCurrent()
            slow.clear()
            model.choose(seasonB)
            advanceUntilIdle()
            assertEquals(seasonB.id, model.shownSeason())
            assertSame(extrasB, model.state.value.extras)
            assertEquals(1, model.position.value.seasonTabIndex)
            assertTrue(model.state.value.series is DataLoadingState.Success)
        }

    @Test
    fun `an initial episode failure cannot cover the newly selected season with an error`() =
        runTest(dispatcher) {
            slow += seasonA.id
            failing += seasonA.id
            val model = model(initialSeason = seasonA)
            runCurrent()
            model.choose(seasonB)
            advanceUntilIdle()
            assertTrue(model.state.value.series is DataLoadingState.Success)
            assertEquals(seasonB.id, model.shownSeason())
            assertSame(extrasB, model.state.value.extras)
        }

    @Test
    fun `deleting the last episode of a previous season cannot close a new season`() =
        runTest(dispatcher) {
            val model = model()
            advanceUntilIdle()
            coEvery { tvShows.getEpisodes(match<GetEpisodesRequest> { it.seasonId == seasonA.id }) } coAnswers {
                delay(100)
                successQueryResult(emptyList())
            }
            model.deleteItem(BaseItem(episodeA))
            runCurrent()
            model.choose(seasonB)
            advanceUntilIdle()
            assertEquals(seasonB.id, model.shownSeason())
            verify(exactly = 0) { navigation.goBack() }
        }

    @Test
    fun `marking an episode watched refreshes its season only while that season is on screen`() =
        runTest(dispatcher) {
            coEvery { favoriteWatchManager.setWatched(any(), any()) } coAnswers {
                delay(100)
                played()
            }
            val model = model()
            advanceUntilIdle()

            // Same season: the row shows the new watched state (TV behavior stays).
            model.setWatched(episodeA.id, true, 0)
            advanceUntilIdle()
            val listA = (model.state.value.episodes as EpisodeList.Success).episodes
            assertEquals(true, listA.getBlocking(0)?.played)
            coVerify(exactly = 1) { library.getItem(episodeA.id, any()) }

            // Another season chosen while the change is on its way: its list stays untouched.
            model.setWatched(episodeA.id, true, 0)
            runCurrent()
            model.choose(seasonB)
            advanceUntilIdle()
            val listB = (model.state.value.episodes as EpisodeList.Success).episodes
            assertEquals(seasonB.id, model.shownSeason())
            assertEquals(episodeB.id, listB.getBlocking(0)?.id)
            coVerify(exactly = 1) { library.getItem(episodeA.id, any()) }
        }
}
