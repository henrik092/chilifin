package com.github.damontecres.wholphin.services

import com.github.damontecres.wholphin.api.seerr.model.PublicSettings
import com.github.damontecres.wholphin.api.seerr.model.User
import com.github.damontecres.wholphin.data.model.SeerrServer
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeerrGenreImageTest {
    @Test
    fun `genre backdrop uses the TV preset for TMDB and the Seerr image proxy`() =
        runTest {
            assertEquals(
                "https://image.tmdb.org/t/p/w1280_and_h720_multi_faces/action.jpg",
                service(cacheImages = false).createGenreBackdropUrl("/action.jpg"),
            )
            assertEquals(
                "https://seerr.example/imageproxy/tmdb/t/p/w1280_and_h720_multi_faces/action.jpg",
                service(cacheImages = true).createGenreBackdropUrl("/action.jpg"),
            )
            assertNull(service(cacheImages = false).createGenreBackdropUrl(null))
        }

    private fun service(cacheImages: Boolean): SeerrService {
        val settings = mockk<PublicSettings>()
        every { settings.cacheImages } returns cacheImages
        val server = CurrentSeerr(SeerrServer(url = "https://seerr.example/"), mockk(), User(id = 1), settings)
        val repository = mockk<SeerrServerRepository> { every { current } returns flowOf(server) }
        return SeerrService(mockk(), repository, mockk())
    }
}
