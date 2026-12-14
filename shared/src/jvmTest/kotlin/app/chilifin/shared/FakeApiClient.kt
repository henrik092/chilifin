package app.chilifin.shared

import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.RawResponse
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.util.ApiSerializer
import org.jellyfin.sdk.api.sockets.SocketApi
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import java.util.concurrent.CopyOnWriteArrayList

/** One request the code under test made. */
data class Call(
    val method: HttpMethod,
    val path: String,
    val pathParameters: Map<String, Any?>,
    val query: Map<String, Any?>,
    val body: String?,
)

/**
 * ApiClient without network: answers from [routes] ("GET /Users/{userId}/Views" → JSON or a
 * status code as Int) and records every call. Unknown routes answer 404.
 */
class FakeApiClient(
    override val baseUrl: String? = "http://jellyfin.test:8096",
    override val accessToken: String? = "test-token",
    val routes: MutableMap<String, Any> = mutableMapOf(),
) : ApiClient() {
    override val clientInfo = ClientInfo("chilifin", "test")
    override val deviceInfo = DeviceInfo("device-1", "test device")
    override val httpClientOptions = HttpClientOptions()
    override val webSocket: SocketApi get() = throw NotImplementedError("no sockets in tests")

    val calls = CopyOnWriteArrayList<Call>()
    var beforeResponse: suspend (Call) -> Unit = {}

    override fun update(baseUrl: String?, accessToken: String?, clientInfo: ClientInfo, deviceInfo: DeviceInfo) =
        throw NotImplementedError("create a new FakeApiClient instead")

    override suspend fun request(
        method: HttpMethod,
        pathTemplate: String,
        pathParameters: Map<String, Any?>,
        queryParameters: Map<String, Any?>,
        requestBody: Any?,
    ): RawResponse {
        val call = Call(method, pathTemplate, pathParameters, queryParameters, ApiSerializer.encodeRequestBody(requestBody))
        calls += call
        beforeResponse(call)
        return when (val answer = routes["$method $pathTemplate"] ?: 404) {
            is Int -> if (answer in 200..299) RawResponse(ByteArray(0), answer, emptyMap()) else throw InvalidStatusException(answer)
            is String -> RawResponse(answer.encodeToByteArray(), 200, emptyMap())
            is Function0<*> -> RawResponse((answer() as String).encodeToByteArray(), 200, emptyMap())
            else -> error("bad route answer $answer")
        }
    }

    fun callsTo(path: String) = calls.filter { it.path == path }
}
