package app.chilifin.shared.remote

import app.chilifin.shared.Call
import app.chilifin.shared.Ids
import app.chilifin.shared.auth.Session
import app.chilifin.shared.store.StoredServer
import app.chilifin.shared.store.StoredUser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.RawResponse
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.util.ApiSerializer
import org.jellyfin.sdk.api.sockets.SocketApi
import org.jellyfin.sdk.api.sockets.SocketApiState
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.api.OutboundWebSocketMessage
import kotlin.reflect.KClass

const val OTHER_USER = "99999999-9999-9999-9999-999999999999"
const val PC_DEVICE = "pc-device"

/** Websocket without network: tests push messages; counts subscriptions like the SDK does. */
class FakeSocketApi : SocketApi {
    override val state = MutableStateFlow<SocketApiState>(SocketApiState.Connected)
    val messages = MutableSharedFlow<OutboundWebSocketMessage>(extraBufferCapacity = 64)
    var active = 0
        private set
    var started = 0
        private set

    override fun subscribeAll(): Flow<OutboundWebSocketMessage> = messages

    override fun <T : OutboundWebSocketMessage> subscribe(messageType: KClass<T>): Flow<T> = flow {
        active++
        started++
        try {
            messages.collect { if (messageType.isInstance(it)) emit(messageType.javaObjectType.cast(it)) }
        } finally {
            active--
        }
    }
}

/**
 * ApiClient without network for the remote tests. GET /Sessions answers [sessions]; [answer] can
 * replace any answer (Int = status, String = JSON body, Throwable = thrown); everything else 204.
 */
class RemoteFakeApi(deviceId: String = PC_DEVICE) : ApiClient() {
    override val baseUrl: String = "http://jellyfin.test:8096"
    override val accessToken: String = "test-token"
    override val clientInfo = ClientInfo("ChiliFin", "test")
    override val deviceInfo = DeviceInfo(deviceId, "PC")
    override val httpClientOptions = HttpClientOptions()
    val socket = FakeSocketApi()
    override val webSocket: SocketApi get() = socket

    val calls = mutableListOf<Call>()
    var sessions: () -> String = { "[]" }
    var answer: suspend (Call) -> Any? = { null }

    override fun update(baseUrl: String?, accessToken: String?, clientInfo: ClientInfo, deviceInfo: DeviceInfo) =
        throw NotImplementedError()

    override suspend fun request(
        method: HttpMethod,
        pathTemplate: String,
        pathParameters: Map<String, Any?>,
        queryParameters: Map<String, Any?>,
        requestBody: Any?,
    ): RawResponse {
        val call = Call(method, pathTemplate, pathParameters, queryParameters, ApiSerializer.encodeRequestBody(requestBody))
        calls += call
        val result = answer(call) ?: if (method == HttpMethod.GET && pathTemplate == "/Sessions") sessions() else 204
        return when (result) {
            is Int -> if (result in 200..299) RawResponse(ByteArray(0), result, emptyMap()) else throw InvalidStatusException(result)
            is String -> RawResponse(result.encodeToByteArray(), 200, emptyMap())
            is Throwable -> throw result
            else -> error("bad answer $result")
        }
    }

    fun posts(path: String) = calls.filter { it.method == HttpMethod.POST && it.path == path }
    fun gets(path: String) = calls.filter { it.method == HttpMethod.GET && it.path == path }
}

fun remoteSession(api: RemoteFakeApi, user: String = Ids.USER) =
    Session(StoredServer("server-1", "Test server", api.baseUrl), StoredUser(user, "tester"), api)

/** One entry of GET /Sessions in Jellyfin's shape. */
fun sessionJson(
    id: String,
    device: String,
    user: String = Ids.USER,
    name: String = "Fire TV",
    client: String = "ChiliFin",
    controllable: Boolean = true,
    video: Boolean = true,
    active: Boolean = true,
    lastActivity: String = "2026-12-13T10:00:00.0000000Z",
    nowPlaying: String? = null,
    positionTicks: Long = 0,
    paused: Boolean = false,
): String = """
    {"Id":"$id","UserId":"$user","UserName":"tester","DeviceId":"$device","DeviceName":"$name","Client":"$client",
     "IsActive":$active,"SupportsMediaControl":$controllable,"SupportsRemoteControl":$controllable,
     "HasCustomDeviceName":false,"PlayableMediaTypes":[${if (video) "\"Video\"" else "\"Audio\""}],
     "LastActivityDate":"$lastActivity","LastPlaybackCheckIn":"$lastActivity","LastPausedDate":"$lastActivity","AdditionalUsers":[],"SupportedCommands":[],
     "NowPlayingQueue":[],"NowPlayingQueueFullItems":[],
     "PlayState":{"PositionTicks":$positionTicks,"CanSeek":true,"IsPaused":$paused,"IsMuted":false,
       "RepeatMode":"RepeatNone","PlaybackOrder":"Default"}
     ${nowPlaying?.let { ",\"NowPlayingItem\":$it" } ?: ""}}
""".trimIndent()

fun sessionsJson(vararg sessions: String) = sessions.joinToString(",", "[", "]")
