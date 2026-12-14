package app.chilifin.desktop.remote

import app.chilifin.shared.auth.Session
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.remote.ReceiverState
import app.chilifin.shared.remote.RemoteRejection
import app.chilifin.shared.store.StoredServer
import app.chilifin.shared.store.StoredUser
import app.chilifin.shared.remote.RemoteCommand
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.RawResponse
import org.jellyfin.sdk.api.sockets.SocketApi
import org.jellyfin.sdk.api.sockets.SocketApiState
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.api.OutboundWebSocketMessage
import org.jellyfin.sdk.model.api.PlayCommand
import org.jellyfin.sdk.model.api.PlayMessage
import org.jellyfin.sdk.model.api.PlayRequest
import org.jellyfin.sdk.model.api.PlaystateCommand
import org.jellyfin.sdk.model.api.PlaystateMessage
import org.jellyfin.sdk.model.api.PlaystateRequest
import org.jellyfin.sdk.model.serializer.toUUID
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.reflect.KClass
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

const val ME = "11111111-1111-1111-1111-111111111111"
const val SOMEONE_ELSE = "99999999-9999-9999-9999-999999999999"

/** ApiClient without network: records requests, answers 204 (and "[]" for GET /Sessions); websocket from tests. */
class FakeRemoteApi : ApiClient() {
    override val baseUrl = "http://jellyfin.test:8096"
    override val accessToken = "test-token"
    override val clientInfo = ClientInfo("ChiliFin", "test")
    override val deviceInfo = DeviceInfo("pc-device", "PC")
    override val httpClientOptions = HttpClientOptions()
    val messages = MutableSharedFlow<OutboundWebSocketMessage>(extraBufferCapacity = 16)

    @Volatile var subscribers = 0
    val requests: MutableList<Pair<String, Map<String, Any?>>> = java.util.Collections.synchronizedList(mutableListOf())

    override val webSocket: SocketApi = object : SocketApi {
        override val state = MutableStateFlow<SocketApiState>(SocketApiState.Connected)
        override fun subscribeAll(): Flow<OutboundWebSocketMessage> = messages
        override fun <T : OutboundWebSocketMessage> subscribe(messageType: KClass<T>): Flow<T> = flow {
            synchronized(this@FakeRemoteApi) { subscribers++ }
            try {
                messages.collect { if (messageType.isInstance(it)) emit(messageType.javaObjectType.cast(it)) }
            } finally {
                synchronized(this@FakeRemoteApi) { subscribers-- }
            }
        }
    }

    override fun update(baseUrl: String?, accessToken: String?, clientInfo: ClientInfo, deviceInfo: DeviceInfo) = Unit

    override suspend fun request(
        method: HttpMethod,
        pathTemplate: String,
        pathParameters: Map<String, Any?>,
        queryParameters: Map<String, Any?>,
        requestBody: Any?,
    ): RawResponse {
        requests += "$method $pathTemplate" to queryParameters
        return if (method == HttpMethod.GET) RawResponse("[]".encodeToByteArray(), 200, emptyMap()) else RawResponse(ByteArray(0), 204, emptyMap())
    }

    fun capabilities() = requests.filter { it.first == "POST /Sessions/Capabilities" }.map { it.second["supportsMediaControl"] }
}

fun testRemoteSession(api: ApiClient) = Session(StoredServer("server-1", "Test", "http://jellyfin.test:8096"), StoredUser(ME, "tester"), api)

/** The remote control end to end on a fake socket, with a single "UI" thread like Swing's. */
class DesktopRemoteTest {
    private val ui = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val api = FakeRemoteApi()
    private val session = testRemoteSession(api)
    private val host = FakeRemoteHost(session)
    private val movieId = "33333333-3333-3333-3333-333333333301"
    private val otherMovieId = "33333333-3333-3333-3333-333333333302"
    private val remote = DesktopRemote(session, host, ui = ui, io = ui)

    init {
        host.items[movieId] = MediaItem(movieId, "Movie", ItemKind.MOVIE)
        host.items[otherMovieId] = MediaItem(otherMovieId, "Other movie", ItemKind.MOVIE)
    }

    @AfterTest
    fun cleanUp() {
        runBlocking { remote.close(1_000) }
        ui.close()
    }

    private fun play(from: String, item: String = movieId) =
        PlayMessage(PlayRequest(listOf(item.toUUID()), 0, PlayCommand.PLAY_NOW, from.toUUID()), UUID.randomUUID())

    private fun playstate(command: PlaystateCommand, ticks: Long? = null, from: String = ME) =
        PlaystateMessage(PlaystateRequest(command, ticks, from.replace("-", "")), UUID.randomUUID())

    /** Receiving on, item lookups held until the returned gate opens (a slow server). */
    private fun receivingWithSlowLookup(): CompletableDeferred<Unit> {
        val gate = CompletableDeferred<Unit>()
        host.loadGate = { if (it == movieId) gate.await() }
        onUi { remote.setReceiving(true) }
        waitUntil { api.subscribers == 2 }
        return gate
    }

    private fun settle() = runBlocking { delay(300) }

    private fun onUi(block: () -> Unit) = runBlocking { withContext(ui) { block() } }

    private fun waitUntil(condition: () -> Boolean) = runBlocking {
        withTimeout(5_000) { while (!condition()) delay(10) }
    }

    @Test
    fun `receiving is off until switched on and does nothing meanwhile`() {
        runBlocking { delay(200) }
        assertEquals(ReceiverState.OFF, remote.receiving.value)
        assertEquals(0, api.subscribers)
        assertTrue(api.requests.isEmpty(), "no capabilities, no websocket while off")
        api.messages.tryEmit(play(ME))
        runBlocking { delay(200) }
        assertTrue(host.log.isEmpty())
    }

    @Test
    fun `switched on it plays what the own account sends and rejects others`() {
        onUi { remote.setReceiving(true) }
        waitUntil { api.subscribers == 2 }
        assertEquals(listOf<Any?>(true), api.capabilities())
        api.messages.tryEmit(play(SOMEONE_ELSE))
        waitUntil { remote.incoming.value != null }
        assertEquals(IncomingResult.Rejected(RemoteRejection.FOREIGN_CONTROLLER), remote.incoming.value)
        api.messages.tryEmit(play(ME))
        waitUntil { host.log.isNotEmpty() }
        assertEquals(listOf("play $movieId at 0.0"), host.log)

        onUi { remote.setReceiving(false) }
        waitUntil { api.subscribers == 0 && api.capabilities().size == 2 }
        assertEquals(listOf<Any?>(true, false), api.capabilities())
        assertEquals(ReceiverState.OFF, remote.receiving.value)
        api.messages.tryEmit(play(ME))
        runBlocking { delay(200) }
        assertEquals(1, host.log.size)
    }

    @Test
    fun `switching receiving off while the item loads never starts it`() {
        val gate = receivingWithSlowLookup()
        api.messages.tryEmit(play(ME))
        waitUntil { host.loads == 1 }
        onUi { remote.setReceiving(false) }
        gate.complete(Unit)
        settle()
        assertEquals(emptyList(), host.log)
        assertEquals(null, remote.incoming.value)
    }

    @Test
    fun `stop while the item loads cancels the start, drops queued commands and closes`() {
        host.player = FakeRemotePlayer(host.log) // something else already plays
        val gate = receivingWithSlowLookup()
        api.messages.tryEmit(play(ME))
        waitUntil { host.loads == 1 }
        // Quick inputs meant for the title that is still loading, then stop.
        repeat(5) { api.messages.tryEmit(playstate(PlaystateCommand.SEEK, 50_000_000L * (it + 1))) }
        api.messages.tryEmit(playstate(PlaystateCommand.STOP))
        waitUntil { host.log.isNotEmpty() }
        gate.complete(Unit)
        settle()
        assertEquals(listOf("close"), host.log, "no start before or after the stop, no stale seeks")
        assertEquals(IncomingResult.Done(RemoteCommand.Stop), remote.incoming.value)
    }

    @Test
    fun `a newer play replaces a start that is still loading`() {
        val gate = receivingWithSlowLookup()
        api.messages.tryEmit(play(ME))
        waitUntil { host.loads == 1 }
        api.messages.tryEmit(play(ME, otherMovieId))
        waitUntil { host.log.isNotEmpty() }
        gate.complete(Unit)
        settle()
        assertEquals(listOf("play $otherMovieId at 0.0"), host.log)
        assertEquals(IncomingResult.Done(RemoteCommand.Play(otherMovieId, 0.0)), remote.incoming.value)
    }

    @Test
    fun `commands after a start still run after it, in order`() {
        host.player = FakeRemotePlayer(host.log)
        val gate = receivingWithSlowLookup()
        api.messages.tryEmit(play(ME))
        waitUntil { host.loads == 1 }
        api.messages.tryEmit(playstate(PlaystateCommand.SEEK, 50_000_000))
        api.messages.tryEmit(playstate(PlaystateCommand.PAUSE))
        // A foreign stop is rejected and must not withdraw anything.
        api.messages.tryEmit(playstate(PlaystateCommand.STOP, from = SOMEONE_ELSE))
        api.messages.tryEmit(playstate(PlaystateCommand.FAST_FORWARD))
        settle()
        assertEquals(emptyList(), host.log, "everything waits for the start")
        gate.complete(Unit)
        waitUntil { remote.incoming.value == IncomingResult.Done(RemoteCommand.FastForward) }
        assertEquals(listOf("play $movieId at 0.0", "seek 5.0", "paused true", "forward"), host.log)
    }

    @Test
    fun `closing (account change, window end) ends receiving and tells the server`() {
        onUi { remote.setReceiving(true) }
        waitUntil { api.subscribers == 2 }
        runBlocking { withContext(ui) { remote.close(1_000) } }
        // The cancelled subscriptions end on the UI thread right after.
        waitUntil { api.subscribers == 0 }
        assertEquals(listOf<Any?>(true, false), api.capabilities())
        onUi { remote.setReceiving(true) }
        runBlocking { delay(200) }
        assertEquals(0, api.subscribers, "a closed remote never starts again")
        assertFalse(remote.sender.play(movieId, 0.0))
    }
}
