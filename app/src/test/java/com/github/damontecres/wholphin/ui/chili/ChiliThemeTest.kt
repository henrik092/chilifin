package com.github.damontecres.wholphin.ui.chili

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Player
import app.chilifin.shared.theme.PlayerTheme
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.CurrentUser
import com.github.damontecres.wholphin.data.MostRecentServerSharedPreferences
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.JellyfinServer
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.preferences.AppPreference
import com.github.damontecres.wholphin.preferences.AppThemeColors
import com.github.damontecres.wholphin.ui.handy.BildLage
import com.github.damontecres.wholphin.ui.handy.HandyDesignZiel
import com.github.damontecres.wholphin.ui.handy.HandyNavigator
import com.github.damontecres.wholphin.ui.handy.HandyThema
import com.github.damontecres.wholphin.ui.handy.LocalHandyNavigator
import com.github.damontecres.wholphin.ui.handy.SpielerAnzeige
import com.github.damontecres.wholphin.ui.handy.SpielerSpruenge
import com.github.damontecres.wholphin.ui.handy.SpielerTempo
import com.github.damontecres.wholphin.ui.handy.Steuerung
import com.github.damontecres.wholphin.ui.performClickEnter
import com.github.damontecres.wholphin.ui.playback.overlay.PlaybackButton
import com.github.damontecres.wholphin.ui.playback.overlay.StaticSeekBarImpl
import com.github.damontecres.wholphin.ui.preferences.ComposablePreference
import com.github.damontecres.wholphin.ui.theme.ChiliTheme
import com.github.damontecres.wholphin.ui.theme.ChiliThemeHost
import com.github.damontecres.wholphin.ui.theme.LocalChiliTheme
import com.github.damontecres.wholphin.ui.theme.LocalTheme
import com.github.damontecres.wholphin.ui.theme.WholphinTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.ApiClientFactory
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.RawResponse
import org.jellyfin.sdk.api.client.util.ApiSerializer
import org.jellyfin.sdk.api.sockets.SocketApi
import org.jellyfin.sdk.createJellyfin
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "de-rDE-w420dp-h900dp")
class ChiliThemeTest {
    @get:Rule
    val compose = createComposeRule()

    private val server = JellyfinServer(UUID.randomUUID(), "Test", "https://one.invalid", null)
    private val user = JellyfinUser(id = UUID.randomUUID(), name = "Test", serverId = server.id, accessToken = "one")
    private val account = CurrentUser(server, user)
    private val current = MutableStateFlow<CurrentUser?>(account)

    // Keep the real SDK operation and serialization. Only the transport is synthetic.
    private class Device : ApiClient() {
        override val baseUrl = "https://example.invalid"
        override val accessToken = "fixture"
        override val clientInfo = ClientInfo("ChiliFin", "test")
        override val deviceInfo = DeviceInfo("test", "test")
        override val httpClientOptions = HttpClientOptions()
        override val webSocket: SocketApi get() = error("Unexpected socket")
        override fun update(baseUrl: String?, accessToken: String?, clientInfo: ClientInfo, deviceInfo: DeviceInfo) =
            error("Expected a separate client for each session")

        val posts = mutableListOf<String>()
        var remote: PlayerTheme? = null
        var online = true
        var reads = 0

        override suspend fun request(
            method: HttpMethod,
            pathTemplate: String,
            pathParameters: Map<String, Any?>,
            queryParameters: Map<String, Any?>,
            requestBody: Any?,
        ): RawResponse {
            if (!online) throw IOException("Offline")
            val body = ApiSerializer.encodeRequestBody(requestBody)
            if (body != null) {
                posts += body
                return RawResponse(ByteArray(0), 204, emptyMap())
            }
            reads++
            val prefs = remote?.let { ""","theme":"${it.name}"""" }.orEmpty()
            val json = """{
                "Id":"default","Client":"ChiliFin.Theme","RememberIndexing":false,
                "PrimaryImageHeight":250,"PrimaryImageWidth":250,"ScrollDirection":"Horizontal",
                "ShowBackdrop":true,"ShowSidebar":false,"SortOrder":"Ascending",
                "RememberSorting":false,"CustomPrefs":{"other":"keep"$prefs}
            }"""
            return RawResponse(json.encodeToByteArray(), 200, emptyMap())
        }
    }

    private fun repository(vararg clients: Pair<CurrentUser, Device>): ServerRepository {
        val factory = mockk<ApiClientFactory>()
        for ((session, device) in clients) {
            every { factory.create(session.server.url, session.user.accessToken, any(), any(), any(), any()) } returns device
        }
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
        return repository
    }

    @Test
    fun offlineChoiceFollowsTheSignedInAccount() {
        val otherUser = CurrentUser(server, user.copy(id = UUID.randomUUID(), accessToken = "two"))
        val otherServer = server.copy(id = UUID.randomUUID(), url = "https://two.invalid")
        val elsewhere = CurrentUser(otherServer, user.copy(serverId = otherServer.id))
        val first = Device().apply { online = false }
        val second = Device()
        val third = Device()
        val repository = repository(account to first, otherUser to second, elsewhere to third)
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
            assertTrue(state.failed)
            current.value = otherUser
        }
        compose.runOnIdle {
            assertEquals(AppThemeColors.BLUE, palette)
            assertTrue(second.reads > 0)
            current.value = elsewhere
        }
        compose.runOnIdle {
            assertEquals(AppThemeColors.BLUE, palette)
            assertTrue(third.reads > 0)
            first.online = true
            current.value = account
        }
        compose.runOnIdle {
            assertEquals(AppThemeColors.RED, palette)
            assertTrue(first.posts.single().contains(""""theme":"RED""""))
            assertTrue(first.posts.single().contains(""""other":"keep""""))
            assertTrue(second.posts.isEmpty() && third.posts.isEmpty())
        }
    }

    @Test
    fun cachedOfflineStartupDoesNotLeakAcrossSignOut() {
        current.value = null
        val context = RuntimeEnvironment.getApplication()
        runBlocking { MostRecentServerSharedPreferences(context).save(account) }
        context.getSharedPreferences("chilifin-themes", Context.MODE_PRIVATE).edit()
            .putString("${server.id}:${user.id}", "ORANGE").apply()
        val device = Device()
        val repository = repository(account to device)
        var theme: PlayerTheme? = null
        compose.setContent {
            ChiliThemeHost(repository, AppThemeColors.BLUE) { theme = LocalChiliTheme.current.theme }
        }
        compose.runOnIdle {
            assertEquals(PlayerTheme.ORANGE, theme)
            assertEquals(0, device.reads)
            current.value = account
        }
        compose.runOnIdle {
            assertTrue(device.reads > 0)
            current.value = null
        }
        compose.runOnIdle { assertEquals(null, theme) }
    }

    @Test
    fun visiblePausedPlayerRefreshesWithoutRestartingAndStopsWhenHidden() {
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        owner.lifecycle.currentState = Lifecycle.State.STARTED
        val device = Device().apply { remote = PlayerTheme.TURQUOISE }
        val repository = repository(account to device)
        var starts = 0
        var tvTint = Color.Unspecified
        var materialTint = Color.Unspecified
        var phoneAccent = Color.Unspecified
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                ChiliThemeHost(repository, AppThemeColors.BLUE) {
                    tvTint = androidx.tv.material3.MaterialTheme.colorScheme.surfaceTint
                    materialTint = MaterialTheme.colorScheme.surfaceTint
                    HandyThema {
                        remember { ++starts }
                        phoneAccent = MaterialTheme.colorScheme.primary
                    }
                }
            }
        }
        compose.runOnIdle {
            assertEquals(Color(PlayerTheme.TURQUOISE.accent), tvTint)
            assertEquals(tvTint, materialTint)
            assertEquals(tvTint, phoneAccent)
            device.remote = PlayerTheme.BOLD_BLUE
        }
        compose.mainClock.advanceTimeBy(61_000)
        compose.runOnIdle {
            assertEquals(Color(PlayerTheme.BOLD_BLUE.accent), phoneAccent)
            device.remote = PlayerTheme.ORANGE
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
        }
        compose.runOnIdle {
            assertEquals(Color(PlayerTheme.ORANGE.accent), phoneAccent)
            owner.lifecycle.currentState = Lifecycle.State.CREATED
        }
        val reads = device.reads
        compose.mainClock.advanceTimeBy(61_000)
        compose.runOnIdle {
            assertEquals(reads, device.reads)
            device.remote = PlayerTheme.GREEN
            owner.lifecycle.currentState = Lifecycle.State.STARTED
        }
        compose.runOnIdle {
            assertEquals(Color(PlayerTheme.GREEN.accent), phoneAccent)
            assertEquals(1, starts)
            assertTrue(device.posts.isEmpty())
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun visibleControlsRepaintAndKeepTvFocus() {
        val theme = mutableStateOf(PlayerTheme.ORANGE)
        val player = mockk<Player>()
        every { player.isCommandAvailable(any()) } returns true
        every { player.addListener(any()) } returns Unit
        every { player.removeListener(any()) } returns Unit
        val display = SpielerAnzeige("Test", null, emptyList(), null, emptyList(), null, false)
        compose.setContent {
            CompositionLocalProvider(LocalChiliTheme provides ChiliTheme(theme.value, false) {}) {
                Column {
                    WholphinTheme {
                        PlaybackButton(
                            iconRes = R.drawable.baseline_pause_24,
                            onClick = { error("Unexpected pause") },
                            onControllerInteraction = {},
                            modifier = Modifier.testTag("focus"),
                        )
                        StaticSeekBarImpl(0.5f, 60_000, 0.8f, Modifier.testTag("tv"))
                    }
                    Column(Modifier.height(500.dp).testTag("phone")) {
                        HandyThema {
                            Steuerung(
                                player, display, SpielerTempo(1f, true) {}, false, false, 30_000, 60_000, false, BildLage(null, true),
                                SpielerSpruenge.STANDARD, null, emptyList(), {}, null, {}, null,
                                onPlayPause = { error("Unexpected pause") },
                                onSprung = {}, onZiehen = {}, onZiehenFertig = {}, onTon = {}, onUntertitel = {},
                                onNaechste = {}, onVorherige = {}, onWarteschlange = null, onZurueck = {}, onVollbild = {},
                            )
                        }
                    }
                }
            }
        }
        compose.onNodeWithTag("focus").requestFocus()
        for (choice in listOf(PlayerTheme.ORANGE, PlayerTheme.TURQUOISE, PlayerTheme.OLED_BLACK)) {
            compose.runOnIdle { theme.value = choice }
            compose.onNodeWithTag("focus").assertIsFocused()
            for (tag in listOf("tv", "focus", "phone")) {
                val pixels = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
                var accent = 0
                var foreground = 0
                for (y in 0 until pixels.height) {
                    for (x in 0 until pixels.width) {
                        when (pixels[x, y].toArgb()) {
                            choice.accent.toInt() -> accent++
                            choice.onAccent.toInt() -> foreground++
                        }
                    }
                }
                assertTrue("$tag: ${choice.name} accent missing", accent > 10)
                if (tag != "tv") assertTrue("$tag: ${choice.name} icon missing", foreground > 5)
            }
        }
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
        compose.onNodeWithText("OLED-Schwarz").assertExists()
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
