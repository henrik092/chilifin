package app.chilifin.desktop.discover

import app.chilifin.shared.auth.Session
import app.chilifin.shared.discover.DiscoverService
import app.chilifin.shared.discover.SeerrDeviceLogins
import app.chilifin.shared.discover.SeerrHttpRequest
import app.chilifin.shared.discover.SeerrHttpResponse
import app.chilifin.shared.discover.SeerrTransport
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.store.StoredServer
import app.chilifin.shared.store.StoredUser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.RawResponse
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.sockets.SocketApi
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo

/** Made-up Seerr address; the transport below is a fake, nothing leaves the test. */
internal const val SEERR = "http://seerr.test:5055"

/** Jellyfin without network: only the companion plugin's Seerr settings, or 404. */
internal class FakeJellyfin(var pluginSettings: String? = null) : ApiClient() {
    override val baseUrl = "http://jellyfin.test:8096"
    override val accessToken = "test-token"
    override val clientInfo = ClientInfo("chilifin", "test")
    override val deviceInfo = DeviceInfo("device-1", "test device")
    override val httpClientOptions = HttpClientOptions()
    override val webSocket: SocketApi get() = throw NotImplementedError()
    val paths = mutableListOf<String>()

    override fun update(baseUrl: String?, accessToken: String?, clientInfo: ClientInfo, deviceInfo: DeviceInfo) = throw NotImplementedError()

    override suspend fun request(
        method: HttpMethod,
        pathTemplate: String,
        pathParameters: Map<String, Any?>,
        queryParameters: Map<String, Any?>,
        requestBody: Any?,
    ): RawResponse {
        paths += pathTemplate
        val body = pluginSettings.takeIf { pathTemplate == "/wholphin/seerrsettings" } ?: throw InvalidStatusException(404)
        return RawResponse(body.encodeToByteArray(), 200, emptyMap())
    }
}

/**
 * Seerr without network. [routes]: "GET search" → JSON or Int status, by method and path after
 * `/api/v1/` without query. [gates] hold an answer back until the test completes them,
 * [gatesOnce] only the next request of that key. A held answer is already on its way: cancelling
 * the caller does not stop it (as a real HTTP answer that arrives late), so the caller itself has
 * to drop it. The route is looked up when the answer is released.
 */
internal class FakeSeerr : SeerrTransport {
    val routes = mutableMapOf<String, Any>(
        "GET auth/me" to """{"id":7,"displayName":"Tester","permissions":32}""",
        "GET settings/public" to """{"movie4kEnabled":false,"series4kEnabled":false,"cacheImages":false}""",
        "POST auth/jellyfin" to "{}",
        "POST request" to "{}",
    )
    val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
    val gatesOnce = mutableMapOf<String, CompletableDeferred<Unit>>()
    val requests = mutableListOf<SeerrHttpRequest>()

    fun key(r: SeerrHttpRequest) = r.method + " " + r.url.substringAfter("/api/v1/").substringBefore('?')

    override suspend fun send(request: SeerrHttpRequest): SeerrHttpResponse {
        requests += request
        val query = request.url.substringAfter('?', "")
        // A gate per path and query ("GET search?query=a") or per path.
        val gate = gatesOnce.remove(key(request)) ?: gates[key(request) + "?" + query] ?: gates[key(request)]
        if (gate != null) withContext(NonCancellable) { gate.await() }
        return when (val answer = routes[key(request)] ?: 404) {
            is Int -> SeerrHttpResponse(answer, "{}")
            is String -> SeerrHttpResponse(200, answer)
            is Function1<*, *> -> {
                @Suppress("UNCHECKED_CAST")
                SeerrHttpResponse(200, (answer as (String) -> String)(query))
            }
            else -> error("bad answer")
        }
    }

    fun count(key: String) = requests.count { key(it) == key }
}

internal fun movie(id: Int, title: String, status: Int? = null, jellyfin: String? = null) =
    """{"id":$id,"mediaType":"movie","title":"$title","posterPath":"/p$id.jpg"""" +
        (if (status != null) ""","mediaInfo":{"status":$status${jellyfin?.let { ""","jellyfinMediaId":"$it"""" } ?: ""}}""" else "") + "}"

internal fun list(vararg entries: String) = """{"results":[${entries.joinToString(",")}]}"""

internal fun movieDetails(id: Int, status: Int = 1, jellyfin: String? = null) =
    """{"id":$id,"title":"Movie $id","runtime":90,"mediaInfo":{"status":$status,"status4k":1${jellyfin?.let { ""","jellyfinMediaId":"$it"""" } ?: ""},"requests":[]}}"""

internal class DiscoverHarness(
    plugin: String? = null,
    val logins: SeerrDeviceLogins = SeerrDeviceLogins(),
    user: String = "11111111-1111-1111-1111-111111111111",
    val library: MutableMap<String, MediaItem> = mutableMapOf(),
) {
    val jellyfin = FakeJellyfin(plugin)
    val seerr = FakeSeerr()
    val session = Session(StoredServer("server-1", "Test", jellyfin.baseUrl), StoredUser(user, "tester"), jellyfin)
    val discover = DesktopDiscover(
        service = DiscoverService(session, { seerr }, logins),
        language = "de",
        findInLibrary = { id -> library[id] },
        ui = Dispatchers.Unconfined,
        io = Dispatchers.Unconfined,
    )

    companion object {
        const val API_KEY_PLUGIN = """{"serverUrl":"$SEERR","login":{"type":"ApiKey","apiKey":"key-1"}}"""
        fun item(id: String) = MediaItem(id = id, name = "In library", kind = ItemKind.MOVIE)
    }
}
