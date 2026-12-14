package com.github.damontecres.wholphin.ui.detail.discover

import com.github.damontecres.wholphin.api.seerr.SeerrApiClient
import com.github.damontecres.wholphin.api.seerr.model.MediaInfo
import com.github.damontecres.wholphin.api.seerr.model.MediaRequest
import com.github.damontecres.wholphin.api.seerr.model.MovieDetails
import com.github.damontecres.wholphin.api.seerr.model.PublicSettings
import com.github.damontecres.wholphin.api.seerr.model.Season
import com.github.damontecres.wholphin.api.seerr.model.TvDetails
import com.github.damontecres.wholphin.api.seerr.model.User
import com.github.damontecres.wholphin.services.SeerrRequestOwner
import com.github.damontecres.wholphin.services.SeerrRequestSession
import com.github.damontecres.wholphin.services.SeerrServerRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class SeerrRequestsTest {
    private val user = User(id = 7, permissions = 32 or 4096) // Standard and 4K TV
    private val manager = user.copy(permissions = 16)
    private val owner = SeerrRequestOwner(10, "https://seerr.example.invalid", user.id)
    private val other = MediaRequest(41, 1, requestedBy = User(9))
    private val mine = MediaRequest(42, 1, requestedBy = user)
    private val uhd = mine.copy(id = 43, is4k = true, seasons = listOf(Season(seasonNumber = 1, status = 1)))
    private val page: SeerrRequestPage = SeerrRequestPage(owner, details(listOf(other, mine, uhd)))
    private val client = mockk<SeerrApiClient>(relaxed = true)
    private val writes = client.requestApi
    private val repo = mockk<SeerrServerRepository>()
    private val defaults = RequestOverrides(null, null, null)

    private fun details(requests: List<MediaRequest> = page.requests) =
        TvDetails(id = 101, seasons = (1..5).map { Season(seasonNumber = it) }, mediaInfo = MediaInfo(requests = requests))

    private fun login(asUser: User = user) {
        coEvery { client.usersApi.authMeGet() } returns asUser
        coEvery { client.settingsApi.settingsPublicGet() } returns PublicSettings(series4kEnabled = true)
        coEvery { repo.requestSession(owner) } returns SeerrRequestSession(owner, client, asUser)
        coEvery { client.tvApi.tvTvIdGet(101) } returns details()
    }

    @Test
    fun `movies and shows cancel exactly the selected pending request even after a reorder`() = runTest {
        login()
        val reordered = MediaInfo(requests = listOf(uhd, other, mine))
        coEvery { client.moviesApi.movieMovieIdGet(101) } returns MovieDetails(id = 101, mediaInfo = reordered)
        assertEquals(listOf(mine, uhd), cancellableRequests(user, page.requests, manage = true))
        repo.cancelRequest(page.copy(isSeries = false), mine, manage = true)
        repo.cancelRequest(page, uhd, manage = true)
        coVerify(exactly = 1) { writes.requestRequestIdDelete("42") }
        coVerify(exactly = 1) { writes.requestRequestIdDelete("43") }
        coVerify(exactly = 0) { writes.requestRequestIdDelete("41") }
    }

    @Test
    fun `only explicit TV management can remove another user's request`() = runTest {
        login(manager)
        assertEquals(listOf(mine, uhd), cancellableRequests(manager, page.requests))
        assertEquals(listOf(mine, uhd, other), cancellableRequests(manager, page.requests, manage = true))
        stale { repo.cancelRequest(page, other) }
        repo.cancelRequest(page, other, manage = true)
        coEvery { client.usersApi.authMeGet() } returns user
        stale { repo.cancelRequest(page, other, manage = true) }
        coVerify(exactly = 1) { writes.requestRequestIdDelete("41") }

        val orphan = other.copy(requestedBy = null)
        assertEquals(listOf(orphan), cancellableRequests(manager, listOf(orphan), manage = true))
        assertEquals(emptyList<MediaRequest>(), cancellableRequests(user, listOf(orphan), manage = true))
    }

    @Test
    fun `a 4K edit targets the matching pending request and sends only the selected seasons`() = runTest {
        login()
        repo.submitRequest(page, true, listOf(2, 5), defaults)
        coVerify(exactly = 1) {
            writes.requestRequestIdPut("43", match { it.is4k == true && it.seasons == listOf(2, 5) })
        }
        coVerify(exactly = 0) { writes.requestPost(any()) }
    }

    @Test
    fun `stale or ambiguous targets and a login change during validation cause no writes`() = runTest {
        login()
        stale { repo.cancelRequest(page, other, manage = true) }
        stale { repo.submitRequest(page.copy(requests = listOf(mine, mine.copy(id = 99))), false, listOf(1), defaults) }
        for (changed in listOf(
            mine.copy(status = 2),
            mine.copy(type = "movie"),
            mine.copy(media = MediaInfo(tmdbId = 102)),
            mine.copy(requestedBy = User(9)),
            mine.copy(is4k = true),
            mine.copy(seasons = listOf(Season(seasonNumber = 3))),
        )) {
            coEvery { client.tvApi.tvTvIdGet(101) } returns details(listOf(changed))
            stale { repo.cancelRequest(page, mine, manage = true) }
            stale { repo.submitRequest(page, false, listOf(1), defaults) }
        }
        for (invalid in listOf(
            TvDetails(id = 102),
            details(listOf(mine, other.copy(id = mine.id))),
        )) {
            coEvery { client.tvApi.tvTvIdGet(101) } returns invalid
            stale { repo.cancelRequest(page, mine) }
            stale { repo.submitRequest(page, false, listOf(1), defaults) }
        }
        login()
        coEvery { client.usersApi.authMeGet() } returns user.copy(id = 8)
        stale { repo.submitRequest(page, false, listOf(1), defaults) }
        login()
        coEvery { repo.requestSession(owner) } returns SeerrRequestSession(owner, client, user) andThen null
        stale { repo.cancelRequest(page, mine) }
        coVerify(exactly = 0) {
            writes.requestRequestIdDelete(any())
            writes.requestRequestIdPut(any(), any())
            writes.requestPost(any())
        }
    }

    @Test
    fun `edits respect the current permissions for quality and overrides`() = runTest {
        login()
        coEvery { client.usersApi.authMeGet() } returns user.copy(permissions = 32)
        stale { repo.submitRequest(page, true, listOf(2), defaults) }
        login()
        coEvery { client.settingsApi.settingsPublicGet() } returns PublicSettings(series4kEnabled = false)
        stale { repo.submitRequest(page, true, listOf(2), defaults) }
        stale { repo.submitRequest(page, false, listOf(1), RequestOverrides(1, 21, null)) }
        coEvery { client.usersApi.authMeGet() } returns user.copy(permissions = 524288) // TV only
        stale { repo.submitRequest(page.copy(isSeries = false), false, emptyList(), defaults) }
        coVerify(exactly = 0) { writes.requestPost(any()) }
        coVerify(exactly = 0) { writes.requestRequestIdPut(any(), any()) }
    }

    @Test
    fun `a season locked by another request cannot be added or silently removed`() = runTest {
        login()
        val taken = other.copy(is4k = true, status = 2, seasons = listOf(Season(seasonNumber = 2, status = 2)))
        coEvery { client.tvApi.tvTvIdGet(101) } returns details(listOf(uhd, taken))
        stale { repo.submitRequest(page, true, listOf(1, 2), defaults) }

        val occupied = taken.copy(seasons = taken.seasons.orEmpty() + Season(seasonNumber = 1, status = 5))
        val locked = details(listOf(uhd, occupied))
        coEvery { client.tvApi.tvTvIdGet(101) } returns locked
        stale { repo.submitRequest(page, true, listOf(3), defaults) }
        coEvery { client.tvApi.tvTvIdGet(101) } returns details()
        stale { repo.submitRequest(SeerrRequestPage(owner, locked), true, listOf(3), defaults) }
        coVerify(exactly = 0) { writes.requestRequestIdPut(any(), any()) }
    }

    @Test
    fun `a changed destination invalidates a season edit even when the request ID matches`() = runTest {
        login(user.copy(permissions = 2))
        for (moved in listOf(uhd.copy(serverId = 4), uhd.copy(profileId = 7), uhd.copy(rootFolder = "/tv"))) {
            coEvery { client.tvApi.tvTvIdGet(101) } returns details(listOf(moved))
            stale { repo.submitRequest(page, true, listOf(2), defaults) }
        }
        coVerify(exactly = 0) { writes.requestRequestIdPut(any(), any()) }
    }

    private suspend fun stale(action: suspend () -> Unit) {
        try {
            action()
            throw AssertionError("Expected the outdated choice to be rejected")
        } catch (_: StaleRequest) {
            // Expected.
        }
    }
}
