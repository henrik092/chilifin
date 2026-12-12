package com.github.damontecres.wholphin.ui.chili

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.requestFocus
import app.chilifin.shared.theme.PlayerTheme
import com.github.damontecres.wholphin.data.CurrentUser
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.JellyfinServer
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.preferences.AppPreference
import com.github.damontecres.wholphin.preferences.AppThemeColors
import com.github.damontecres.wholphin.ui.handy.HandyDesignZiel
import com.github.damontecres.wholphin.ui.handy.HandyNavigator
import com.github.damontecres.wholphin.ui.handy.HandyThema
import com.github.damontecres.wholphin.ui.handy.LocalHandyNavigator
import com.github.damontecres.wholphin.ui.performClickEnter
import com.github.damontecres.wholphin.ui.preferences.ComposablePreference
import com.github.damontecres.wholphin.ui.theme.ChiliTheme
import com.github.damontecres.wholphin.ui.theme.ChiliThemeHost
import com.github.damontecres.wholphin.ui.theme.LocalChiliTheme
import com.github.damontecres.wholphin.ui.theme.LocalTheme
import com.github.damontecres.wholphin.ui.theme.WholphinTheme
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.ApiClientFactory
import org.jellyfin.sdk.createJellyfin
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "de-rDE-w420dp-h900dp")
class ChiliThemeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun offlineChoiceFollowsTheSignedInAccount() {
        val server = JellyfinServer(UUID.randomUUID(), "Test", "https://example.invalid", null)
        val user = JellyfinUser(id = UUID.randomUUID(), name = "Test", serverId = server.id, accessToken = null)
        val account = CurrentUser(server, user)
        val current = MutableStateFlow<CurrentUser?>(account)
        val api = mockk<ApiClient>()
        coEvery { api.request(any(), any(), any(), any(), any()) } throws IOException("Offline")
        val factory = mockk<ApiClientFactory>()
        every { factory.create(server.url, null, any(), any(), any(), any()) } returns api
        val sdk =
            createJellyfin {
                context = RuntimeEnvironment.getApplication()
                clientInfo = ClientInfo("ChiliFin", "test")
                deviceInfo = DeviceInfo("test", "test")
                apiClientFactory = factory
                socketConnectionFactory = mockk()
            }
        val repository = mockk<ServerRepository>()
        every { repository.current } returns current
        every { repository.jellyfin } returns sdk
        lateinit var state: ChiliTheme
        lateinit var palette: AppThemeColors
        compose.setContent {
            ChiliThemeHost(repository, AppThemeColors.BLUE) {
                state = LocalChiliTheme.current
                palette = LocalTheme.current
            }
        }
        compose.runOnIdle {
            assertEquals(AppThemeColors.BLUE, palette)
            state.select(PlayerTheme.RED)
        }
        compose.runOnIdle {
            assertEquals(AppThemeColors.RED, palette)
            assertEquals(true, state.failed)
            current.value = CurrentUser(server, user.copy(id = UUID.randomUUID()))
        }
        compose.runOnIdle {
            assertEquals(AppThemeColors.BLUE, palette)
            current.value = account
        }
        compose.runOnIdle { assertEquals(AppThemeColors.RED, palette) }
    }

    @Test
    fun phoneSelectionChangesThePalette() {
        val theme = mutableStateOf<PlayerTheme?>(null)
        var accent = Color.Unspecified
        compose.setContent {
            CompositionLocalProvider(
                LocalHandyNavigator provides HandyNavigator(mutableListOf(), LocalContext.current),
                LocalChiliTheme provides ChiliTheme(theme.value, false) { theme.value = it },
            ) {
                HandyThema {
                    accent = MaterialTheme.colorScheme.primary
                    HandyDesignZiel.Inhalt()
                }
            }
        }
        compose.onNodeWithText("Türkis").assertIsSelected()
        compose.onNodeWithText("Rot").performScrollTo().performClick()
        compose.onNodeWithText("Rot").assertIsSelected()
        compose.runOnIdle { assertEquals(Color(PlayerTheme.RED.accent), accent) }
    }

    @Test
    fun tvDesignMenuRoutesChoicesToTheAccount() {
        var selection: PlayerTheme? = null
        compose.setContent {
            CompositionLocalProvider(LocalChiliTheme provides ChiliTheme(PlayerTheme.TURQUOISE, false) { selection = it }) {
                WholphinTheme {
                    ComposablePreference(
                        preference = AppPreference.ThemeColors,
                        value = AppThemeColors.PURPLE,
                        onValueChange = { error("Unexpected device-wide preference write") },
                        onNavigate = {},
                    )
                }
            }
        }
        compose.onNodeWithText("Türkis", substring = true).requestFocus().performClickEnter()
        compose.onNodeWithText("Blau").requestFocus().performClickEnter()
        compose.runOnIdle { assertEquals(PlayerTheme.BLUE, selection) }
    }
}
