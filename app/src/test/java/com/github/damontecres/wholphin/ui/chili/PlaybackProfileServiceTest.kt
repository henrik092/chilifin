package com.github.damontecres.wholphin.ui.chili

import android.app.Application
import android.os.Looper
import androidx.datastore.core.DataStore
import com.github.damontecres.wholphin.data.CurrentUser
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.JellyfinServer
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.data.model.JellyfinUserPreferences
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.updatePlaybackPreferences
import com.github.damontecres.wholphin.services.UserPreferencesService
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class PlaybackProfileServiceTest {
    private val server = JellyfinServer(UUID.randomUUID(), "Test", "https://one.invalid", null)
    private val user = JellyfinUser(id = UUID.randomUUID(), name = "Test", serverId = server.id, accessToken = "one")
    private val account = CurrentUser(server, user)
    private val otherUser = CurrentUser(server, user.copy(id = UUID.randomUUID(), accessToken = "two"))
    private val current = MutableStateFlow<CurrentUser?>(account)

    // The real SDK operations and serialization with a synthetic transport that keeps CustomPrefs.
    private class Device : ApiClient() {
        override val baseUrl = "https://example.invalid"
        override val accessToken = "fixture"
        override val clientInfo = ClientInfo("ChiliFin", "test")
        override val deviceInfo = DeviceInfo("test", "test")
        override val httpClientOptions = HttpClientOptions()
        override val webSocket: SocketApi get() = error("Unexpected socket")

        override fun update(
            baseUrl: String?,
            accessToken: String?,
            clientInfo: ClientInfo,
            deviceInfo: DeviceInfo,
        ) = error("Expected a separate client for each session")

        var online = true
        var reads = 0
        val posts = mutableListOf<Map<String, String?>>()
        var remote = mapOf<String, String?>("other" to "keep")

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
                val prefs = Json.parseToJsonElement(body).jsonObject.getValue("CustomPrefs").jsonObject
                remote = prefs.mapValues { it.value.jsonPrimitive.contentOrNull }
                posts += remote
                return RawResponse(ByteArray(0), 204, emptyMap())
            }
            reads++
            val json =
                buildJsonObject {
                    put("Id", "default")
                    put("Client", "ChiliFin.Playback")
                    put("RememberIndexing", false)
                    put("PrimaryImageHeight", 250)
                    put("PrimaryImageWidth", 250)
                    put("ScrollDirection", "Horizontal")
                    put("ShowBackdrop", true)
                    put("ShowSidebar", false)
                    put("SortOrder", "Ascending")
                    put("RememberSorting", false)
                    put("CustomPrefs", buildJsonObject { remote.forEach { (k, v) -> put(k, JsonPrimitive(v)) } })
                }
            return RawResponse(json.toString().encodeToByteArray(), 200, emptyMap())
        }
    }

    private class Store(
        start: AppPreferences,
    ) : DataStore<AppPreferences> {
        val state = MutableStateFlow(start)
        var writes = 0
        override val data: Flow<AppPreferences> = state

        override suspend fun updateData(transform: suspend (t: AppPreferences) -> AppPreferences): AppPreferences {
            writes++
            return transform(state.value).also { state.value = it }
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
        every { repository.currentUserFlow } returns current.map { it?.user }
        return repository
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun choicesStayWithTheirAccountAndOnlyEditedFieldsAreUploaded() {
        val first = Device().apply { online = false }
        val second = Device()
        val repository = repository(account to first, otherUser to second)
        val service = PlaybackProfileService(RuntimeEnvironment.getApplication(), repository)

        val a = service.current()!!
        assertSame(a, service.current())
        assertTrue(service.select(mapOf("back" to "20")))
        idle()
        assertEquals(mapOf("back" to "20"), service.valuesNow())
        assertTrue(a.failed.value)
        assertTrue(a.pending.value)

        current.value = otherUser
        val b = service.current()!!
        assertNotSame(a, b)
        assertEquals(emptyMap<String, String>(), service.valuesNow())
        assertEquals(emptyMap<String, String>(), runBlocking { service.values.first() })

        // A late choice from the first account's screen stays with the first account.
        service.select(mapOf("forward" to "45"), a)
        idle()
        assertEquals(emptyMap<String, String>(), service.valuesNow())
        assertTrue(second.posts.isEmpty())

        service.select(mapOf("delay" to "20"))
        idle()
        assertEquals("20", second.remote["delay"])
        assertEquals("keep", second.remote["other"])
        assertFalse(second.remote.containsKey("back"))
        assertFalse(second.remote.containsKey("forward"))
        assertFalse(b.pending.value)

        // Back online and signed in again: the first account's own edits upload with its own client.
        first.online = true
        current.value = account
        assertSame(a, service.current())
        assertEquals(mapOf("back" to "20", "forward" to "45"), service.valuesNow())
        service.refreshNow(a)
        idle()
        assertEquals("20", first.remote["back"])
        assertEquals("45", first.remote["forward"])
        assertFalse(first.remote.containsKey("delay"))
        assertFalse(a.pending.value)

        // After a restart each account starts from its own cache.
        val restarted = PlaybackProfileService(RuntimeEnvironment.getApplication(), repository)
        assertEquals(mapOf("back" to "20", "forward" to "45"), restarted.valuesNow())
        current.value = otherUser
        assertEquals(mapOf("delay" to "20"), restarted.valuesNow())
        current.value = null
        assertEquals(emptyMap<String, String>(), restarted.valuesNow())
        // Opening a download without signing in must use its owner, never the active account.
        assertEquals("20", restarted.cachedValues(account.server.id, account.user.id)["back"])
        assertEquals("20", restarted.cachedValues(otherUser.server.id, otherUser.user.id)["delay"])
        assertFalse("back" in restarted.cachedValues(otherUser.server.id, otherUser.user.id))
        assertFalse(restarted.select(mapOf("back" to "30")))
    }

    @Test
    fun signingInReadsButNeverUploadsDefaults() {
        val device = Device().apply { remote = mapOf("forward" to "15") }
        val service = PlaybackProfileService(RuntimeEnvironment.getApplication(), repository(account to device))
        val sync = service.current()!!
        service.refreshNow(sync)
        idle()
        assertTrue(device.reads > 0)
        assertTrue(device.posts.isEmpty())
        assertEquals(mapOf("forward" to "15"), service.valuesNow())
    }

    @Test
    fun deviceSettingsAreOnlyOverlaidForPlayersAndNeverWritten() {
        val devicePrefs =
            AppPreferences.getDefaultInstance().updatePlaybackPreferences {
                skipBackMs = 10_000
                autoPlayNextDelaySeconds = 15
            }
        val store = Store(devicePrefs)
        val repository = repository(account to Device().apply { online = false }, otherUser to Device().apply { online = false })
        val profile = PlaybackProfileService(RuntimeEnvironment.getApplication(), repository)
        val service = UserPreferencesService(repository, store, profile)
        profile.select(mapOf("back" to "30", "audio" to "de", "subtitles" to "off"))
        idle()

        val prefs = runBlocking { service.flow.first() }
        assertEquals(devicePrefs, prefs.appPreferences)
        assertEquals(30_000, prefs.forPlayback().appPreferences.playbackPreferences.skipBackMs)
        assertEquals(15, prefs.forPlayback().appPreferences.playbackPreferences.autoPlayNextDelaySeconds)
        assertEquals("ger", prefs.userPreferences?.preferredAudioLanguage)
        assertEquals(devicePrefs, store.state.value)
        assertEquals(0, store.writes)

        // Another account on the same device sees only the device settings.
        current.value = otherUser
        val other = runBlocking { service.flow.first() }
        assertEquals(devicePrefs, other.forPlayback().appPreferences)
        assertEquals(JellyfinUserPreferences(), other.userPreferences)
        assertEquals(0, store.writes)
    }
}
