package com.github.damontecres.wholphin.ui.handy

import androidx.lifecycle.ViewModelStore
import com.github.damontecres.wholphin.api.seerr.MoviesApi
import com.github.damontecres.wholphin.api.seerr.RequestApi
import com.github.damontecres.wholphin.api.seerr.SeerrApiClient
import com.github.damontecres.wholphin.api.seerr.TvApi
import com.github.damontecres.wholphin.api.seerr.model.MediaInfo
import com.github.damontecres.wholphin.api.seerr.model.MediaRequest
import com.github.damontecres.wholphin.api.seerr.model.MovieDetails
import com.github.damontecres.wholphin.api.seerr.model.PageInfo
import com.github.damontecres.wholphin.api.seerr.model.TvDetails
import com.github.damontecres.wholphin.api.seerr.model.User
import com.github.damontecres.wholphin.services.SeerrRequestOwner
import com.github.damontecres.wholphin.services.SeerrRequestSession
import com.github.damontecres.wholphin.services.SeerrServerRepository
import com.github.damontecres.wholphin.services.SeerrService
import com.github.damontecres.wholphin.util.DataLoadingState
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.configure
import com.github.damontecres.wholphin.util.reset
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HandySeerrAnfragenTest {
    private val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()
    private val repository = mockk<SeerrServerRepository>()
    private val requests = mockk<RequestApi>()
    private val tv = mockk<TvApi>()
    private val movies = mockk<MoviesApi>()
    private val owner = SeerrRequestOwner(1, "https://seerr.example.invalid", 7)
    private val series = MediaRequest(id = 1, status = 1, type = "tv", media = MediaInfo(tmdbId = 42))

    @Before
    fun setUp() {
        WholphinDispatchers.configure(dispatcher)
        val client = mockk<SeerrApiClient>()
        every { client.requestApi } returns requests
        every { client.tvApi } returns tv
        every { client.moviesApi } returns movies
        val session = SeerrRequestSession(owner, client, User(id = 7))
        coEvery { repository.requestSession() } returns session
        coEvery { repository.requestSession(owner) } returns session
        coEvery { requests.requestGet(take = 20, skip = 0, requestedBy = 7) } returns
            mockk {
                every { pageInfo } returns PageInfo(page = 1, pages = 2)
                every { results } returns listOf(series, series.copy(id = 2, type = "movie"), series.copy(id = 3, is4k = true))
            }
        coEvery { tv.tvTvIdGet(tvId = 42) } coAnswers {
            delay(100)
            TvDetails(id = 42, name = "Series")
        }
        coEvery { movies.movieMovieIdGet(movieId = 42) } returns MovieDetails(id = 42, title = "Movie")
    }

    @After
    fun tearDown() {
        store.clear()
        WholphinDispatchers.reset()
    }

    private fun openPage(): HandySeerrAnfragenViewModel {
        val service = SeerrService(mockk(), repository, mockk())
        return HandySeerrAnfragenViewModel(service, repository, HandySeerrAenderungen()).also { store.put("requests", it) }
    }

    @Test
    fun `share title lookups only within a page and skip shifted requests before loading details`() =
        runTest(dispatcher) {
            coEvery { requests.requestGet(take = 20, skip = 3, requestedBy = 7) } returns
                mockk {
                    every { pageInfo } returns PageInfo(page = 2, pages = 2)
                    every { results } returns listOf(series.copy(id = 2, type = "movie"), series.copy(id = 4), series.copy(id = 5, media = null))
                }
            val vm = openPage()
            advanceUntilIdle()
            coVerify(exactly = 1) { tv.tvTvIdGet(tvId = 42) }
            vm.mehr()
            advanceUntilIdle()
            val rows = (vm.zustand.value.liste as DataLoadingState.Success).data
            assertEquals(listOf(1, 2, 3, 4, 5), rows.map { it.anfrage.id })
            assertEquals(listOf("Series", "Movie", "Series", "Series", null), rows.map { it.item?.title })
            coVerify(exactly = 2) { tv.tvTvIdGet(tvId = 42) }
            coVerify(exactly = 1) { movies.movieMovieIdGet(movieId = 42) }
        }

    @Test
    fun `a page finishing after a change of account cannot publish the previous requests`() =
        runTest(dispatcher) {
            val vm = openPage()
            runCurrent()
            coVerify(exactly = 1) { tv.tvTvIdGet(tvId = 42) }
            coEvery { repository.requestSession(owner) } returns null
            advanceUntilIdle()
            assertTrue(vm.zustand.value.ohneNutzer)
            assertTrue((vm.zustand.value.liste as DataLoadingState.Success).data.isEmpty())
        }
}
