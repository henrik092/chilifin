package app.chilifin.desktop.ui

import app.chilifin.shared.auth.Session
import app.chilifin.shared.browse.BrowseService
import app.chilifin.shared.store.StoredServer
import app.chilifin.shared.store.StoredUser
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.RawResponse
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.sockets.SocketApi
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo

/** One request the code under test sent. */
internal data class FakeCall(val method: HttpMethod, val path: String, val pathParameters: Map<String, Any?>, val query: Map<String, Any?>)

/**
 * Jellyfin without network for the PC app's browse flows: answers from [routes]
 * ("POST /UserPlayedItems/{itemId}" → JSON, a status code as Int, or a function giving JSON) and
 * records every call. [beforeResponse] can hold an answer back to simulate a slow server.
 */
internal class FakeBrowseApi(val routes: MutableMap<String, Any> = mutableMapOf()) : ApiClient() {
    override val baseUrl: String = "http://jellyfin.test:8096"
    override val accessToken: String = "test-token"
    override val clientInfo = ClientInfo("chilifin", "test")
    override val deviceInfo = DeviceInfo("device-1", "test device")
    override val httpClientOptions = HttpClientOptions()
    override val webSocket: SocketApi get() = throw NotImplementedError("no sockets in tests")

    val calls = mutableListOf<FakeCall>()
    var beforeResponse: suspend (FakeCall) -> Unit = {}

    override fun update(baseUrl: String?, accessToken: String?, clientInfo: ClientInfo, deviceInfo: DeviceInfo) =
        throw NotImplementedError("create a new FakeBrowseApi instead")

    override suspend fun request(
        method: HttpMethod,
        pathTemplate: String,
        pathParameters: Map<String, Any?>,
        queryParameters: Map<String, Any?>,
        requestBody: Any?,
    ): RawResponse {
        val call = FakeCall(method, pathTemplate, pathParameters, queryParameters)
        calls += call
        beforeResponse(call)
        return when (val answer = routes["$method $pathTemplate"] ?: 404) {
            is Int -> if (answer in 200..299) RawResponse(ByteArray(0), answer, emptyMap()) else throw InvalidStatusException(answer)
            is String -> RawResponse(answer.encodeToByteArray(), 200, emptyMap())
            is Function0<*> -> RawResponse((answer() as String).encodeToByteArray(), 200, emptyMap())
            else -> error("bad route answer $answer")
        }
    }

    fun callsTo(method: HttpMethod, path: String) = calls.filter { it.method == method && it.path == path }

    /** Calls that could change data on the server. */
    val writes: List<FakeCall> get() = calls.filter { it.method != HttpMethod.GET }

    fun browse(userId: String = TestItems.USER) =
        BrowseService(Session(StoredServer("server-1", "Test server", baseUrl), StoredUser(userId, "tester"), this))
}

/** Neutral sample answers in the shape of Jellyfin 10.10+/12 responses. */
internal object TestItems {
    const val USER = "11111111-1111-1111-1111-111111111111"
    const val OTHER_USER = "11111111-1111-1111-1111-111111111112"
    const val MOVIE = "33333333-3333-3333-3333-333333333301"
    const val SERIES = "44444444-4444-4444-4444-444444444400"
    const val SEASON = "44444444-4444-4444-4444-444444444401"
    const val EP1 = "55555555-5555-5555-5555-555555555501"
    const val EP2 = "55555555-5555-5555-5555-555555555502"

    fun userData(id: String, played: Boolean = false, position: Long = 0, favorite: Boolean = false) = """
        {"PlaybackPositionTicks":$position,"PlayCount":${if (played) 1 else 0},"IsFavorite":$favorite,
         "Played":$played,"Key":"$id","ItemId":"$id"}
    """.trimIndent()

    fun movie(played: Boolean = false, position: Long = 0, favorite: Boolean = false) = """
        {"Name":"Apollo 11","Id":"$MOVIE","Type":"Movie","ProductionYear":2019,"RunTimeTicks":56400000000,
         "UserData":${userData(MOVIE, played, position, favorite)},"MediaType":"Video"}
    """.trimIndent()

    fun episode(id: String, index: Int, played: Boolean = false) = """
        {"Name":"Episode $index","Id":"$id","Type":"Episode","IndexNumber":$index,"ParentIndexNumber":1,
         "SeriesId":"$SERIES","SeriesName":"Test Show","SeasonId":"$SEASON","RunTimeTicks":14400000000,
         "UserData":${userData(id, played)},"MediaType":"Video"}
    """.trimIndent()

    val series = """{"Name":"Test Show","Id":"$SERIES","Type":"Series","IsFolder":true}"""

    fun result(vararg items: String) = """{"Items":[${items.joinToString(",")}],"TotalRecordCount":${items.size},"StartIndex":0}"""
}
