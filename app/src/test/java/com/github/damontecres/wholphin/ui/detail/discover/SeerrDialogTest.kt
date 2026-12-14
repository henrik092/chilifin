package com.github.damontecres.wholphin.ui.detail.discover

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.requestFocus
import com.github.damontecres.wholphin.api.seerr.model.MediaRequest
import com.github.damontecres.wholphin.api.seerr.model.MovieDetails
import com.github.damontecres.wholphin.api.seerr.model.Season
import com.github.damontecres.wholphin.api.seerr.model.User
import com.github.damontecres.wholphin.data.model.RequestStatus
import com.github.damontecres.wholphin.data.model.SeerrAvailability
import com.github.damontecres.wholphin.services.SeerrRequestOwner
import com.github.damontecres.wholphin.ui.handy.CancelRequestDialog
import com.github.damontecres.wholphin.ui.performClickEnter
import com.github.damontecres.wholphin.ui.theme.WholphinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "en-w960dp-h540dp-land-mdpi")
class SeerrDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `TV cancellation requires an explicit selection on the same page`() {
        val user = User(id = 7, permissions = 16)
        val mine = MediaRequest(42, 1, requestedBy = user, is4k = true)
        val other = MediaRequest(41, 1, requestedBy = User(9, username = "Alex"))
        val page = mutableStateOf(SeerrRequestPage(SeerrRequestOwner(1, "test", 7), 12, true, listOf(other, mine)))
        val cancelled = mutableListOf<Int>()
        lateinit var open: () -> Unit
        compose.setContent {
            WholphinTheme {
                open = checkNotNull(rememberCancelRequest(page.value, user) { _, target -> cancelled += target.id })
            }
        }
        compose.runOnIdle { open() }
        compose.onNodeWithText("Back").requestFocus().performClickEnter()
        compose.onNodeWithText("Cancel request?").assertDoesNotExist()
        compose.runOnIdle { open() }
        compose.onNodeWithText("#41 · Standard · Alex").assertExists()
        compose.runOnIdle { page.value = page.value.copy(requests = listOf(mine)) }
        compose.onNodeWithText("Cancel request?").assertDoesNotExist()
        compose.runOnIdle { open() }
        compose.onNodeWithText("#42 · 4K · Mine").requestFocus().performClickEnter()
        compose.runOnIdle { assertEquals(listOf(42), cancelled) }
    }

    @Test
    fun `switching to 4K submits the selected 4K season and profile`() {
        fun pending(number: Int) =
            RequestSeason(Season(seasonNumber = number), RequestStatus.PENDING, SeerrAvailability.PENDING, true)
        val saved = MediaRequest(43, 1, requestedBy = User(7), is4k = true, serverId = 4, profileId = 23, rootFolder = "/series")
        val page = SeerrRequestPage(SeerrRequestOwner(1, "test", 7), 12, true, listOf(saved))
        val data = SeerrRequestData(
            server4kId = 4,
            profiles = listOf(SeerrProfile(21, "Standard", true)),
            profiles4k = listOf(SeerrProfile(22, "4K", true), SeerrProfile(23, "Saved UHD", false)),
            rootFolders4k = listOf(SeerrRootFolder(1, "/default", "", true), SeerrRootFolder(2, "/series", "", false)),
        )
        var sent: TvRequest? = null
        compose.setContent {
            WholphinTheme {
                RequestSeasons(12, "Series", listOf(pending(1)), listOf(pending(3)), data, true, true, { sent = it }, page = page)
            }
        }
        compose.onNodeWithText("Request in 4K").requestFocus().performClickEnter()
        compose.onNodeWithText("Saved UHD", substring = true).assertExists()
        compose.onNodeWithText("/series", substring = true).assertExists()
        compose.onNodeWithText("Season 3", substring = true).assertExists()
        compose.onAllNodesWithText("Submit")[0].requestFocus().performClickEnter()
        compose.runOnIdle { assertEquals(TvRequest(data, 12, listOf(3), true, 23, "/series"), sent) }
    }

    @Test
    fun `failed options never submit a movie with defaults`() {
        var sent = 0
        compose.setContent {
            WholphinTheme {
                RequestDialog({ error("offline") }, {}) { data, modifier ->
                    RequestMovie(data, true, false, MovieDetails(id = 123), { sent++ }, modifier)
                }
            }
        }
        compose.onNodeWithText("Quality profiles could not be loaded", substring = true).assertExists()
        compose.runOnIdle { assertEquals(0, sent) }
    }

    @Test
    fun `a phone with two qualities requires a choice before confirming a cancellation`() {
        val normal = MediaRequest(42, 1, seasons = listOf(Season(seasonNumber = 1)))
        val uhd = normal.copy(id = 43, is4k = true, seasons = listOf(Season(seasonNumber = 4), Season(seasonNumber = 3)))
        val cancelled = mutableListOf<Int>()
        compose.setContent {
            WholphinTheme { CancelRequestDialog(listOf(normal, uhd), { cancelled += it.id }, {}) }
        }
        compose.onNodeWithText("Cancel request").assertIsNotEnabled()
        compose.onNodeWithText("#42 · Standard · Season 1").assertExists()
        compose.onNodeWithText("#43 · 4K · Seasons 3, 4").performClick()
        compose.onNodeWithText("Cancel request").performClick()
        compose.runOnIdle { assertEquals(listOf(43), cancelled) }
    }
}
