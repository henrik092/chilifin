package com.github.damontecres.wholphin.services

// chillfin: own test for the remote control connection (fix B1 after the review of step 2.6),
// not from Wholphin. Runs the SDK's real DefaultSocketApi against a fake connection.

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.RawResponse
import org.jellyfin.sdk.api.sockets.DefaultSocketApi
import org.jellyfin.sdk.api.sockets.SocketApi
import org.jellyfin.sdk.api.sockets.SocketConnection
import org.jellyfin.sdk.api.sockets.SocketConnectionFactory
import org.jellyfin.sdk.api.sockets.SocketConnectionState
import org.jellyfin.sdk.api.sockets.SocketReconnectPolicy
import org.jellyfin.sdk.api.sockets.subscribe
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.api.GeneralCommandMessage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Connection without a network: connects at once, remembers the token, server can close it. */
private class FalscheVerbindung : SocketConnection {
    val zustand = MutableStateFlow<SocketConnectionState>(SocketConnectionState.Disconnected())
    override val state: StateFlow<SocketConnectionState> = zustand
    val verbindungen = AtomicInteger(0)
    val trennungen = AtomicInteger(0)

    @Volatile
    var token: String? = null

    /** No network: every connect fails. */
    @Volatile
    var offline = false
    var silent = false

    override suspend fun connect(
        url: String,
        clientName: String,
        clientVersion: String,
        deviceId: String,
        deviceName: String,
        accessToken: String,
    ): Boolean {
        token = accessToken
        verbindungen.incrementAndGet()
        if (silent) {
            zustand.value = SocketConnectionState.Connecting
            awaitCancellation()
        }
        if (offline) {
            zustand.value = SocketConnectionState.Connecting
            zustand.value = SocketConnectionState.Disconnected(java.io.IOException("offline"))
            return false
        }
        zustand.value = SocketConnectionState.Message(nachricht("KeepAlive"))
        return true
    }

    override suspend fun send(message: String): Boolean = zustand.value is SocketConnectionState.Message

    override suspend fun disconnect() {
        trennungen.incrementAndGet()
        zustand.value = SocketConnectionState.Disconnected()
    }

    /** The server closes the connection cleanly (close code 1000). */
    fun serverSchliesst() {
        zustand.value = SocketConnectionState.Disconnected()
    }

    val verbunden get() = zustand.value is SocketConnectionState.Message
}

private fun nachricht(
    typ: String,
    daten: String? = null,
) = buildString {
    append("{\"MessageType\":\"$typ\",\"MessageId\":\"${UUID.randomUUID()}\"")
    if (daten != null) append(",\"Data\":$daten")
    append("}")
}

private class TestApiClient(
    fabrik: SocketConnectionFactory,
    pause: Duration = 100.milliseconds,
) : ApiClient() {
    override var baseUrl: String? = "http://server"
    override var accessToken: String? = "token-1"
    override var clientInfo = ClientInfo("ChiliFin", "1")
    override var deviceInfo = DeviceInfo("geraet", "Geraet")
    override val httpClientOptions = HttpClientOptions()
    override val webSocket: SocketApi =
        DefaultSocketApi(this, SocketReconnectPolicy.DelayReconnect(pause), fabrik)

    override fun update(
        baseUrl: String?,
        accessToken: String?,
        clientInfo: ClientInfo,
        deviceInfo: DeviceInfo,
    ) {
        this.baseUrl = baseUrl
        this.accessToken = accessToken
        this.clientInfo = clientInfo
        this.deviceInfo = deviceInfo
        (webSocket as DefaultSocketApi).notifyApiClientUpdate()
    }

    override suspend fun request(
        method: HttpMethod,
        pathTemplate: String,
        pathParameters: Map<String, Any?>,
        queryParameters: Map<String, Any?>,
        requestBody: Any?,
    ): RawResponse = error("no HTTP in this test")
}

class FernsteuerungsVerbindungTest {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @After
    fun aufraeumen() {
        scope.cancel()
    }

    private suspend fun warten(
        bis: () -> Boolean,
        text: String,
    ) {
        try {
            withTimeout(3.seconds) { while (!bis()) delay(20) }
        } catch (ex: Exception) {
            throw AssertionError("timed out: $text", ex)
        }
    }

    /** A listener like Wholphin's ServerEventListener: subscribes until its job is cancelled. */
    private fun zuhoerer(api: ApiClient) = scope.launch { api.webSocket.subscribe<GeneralCommandMessage>().collect { } }

    @Test
    fun `sdk without the anchor - a quick re-subscribe after the last one ended stays without connection`() =
        runBlocking {
            val verbindung = FalscheVerbindung()
            val api = TestApiClient({ _, _ -> verbindung })
            val erster = zuhoerer(api)
            warten({ verbindung.verbunden }, "first connection")
            erster.cancel()
            warten({ !verbindung.verbunden }, "disconnect at count 0")
            // Within the SDK's 5 s: no new connection. This is the bug seen on the stick.
            zuhoerer(api)
            delay(1.seconds)
            assertEquals(1, verbindung.verbindungen.get())
            assertTrue(!verbindung.verbunden)
        }

    @Test
    fun `with the anchor a re-subscribe and a user switch keep the connection`() =
        runBlocking {
            val verbindung = FalscheVerbindung()
            val fabrik = ServerTrennungMeldenFabrik { _, _ -> verbindung }
            val api = TestApiClient(fabrik)
            FernsteuerungsVerbindung(api, scope, fabrik).starten()
            warten({ verbindung.verbunden }, "connection of the anchor")

            // Wholphin's listener renews its subscription (user switch, pause/resume).
            val erster = zuhoerer(api)
            delay(100)
            erster.cancel()
            zuhoerer(api)
            delay(300)
            assertEquals(0, verbindung.trennungen.get())
            assertTrue(verbindung.verbunden)

            // New user: the SDK reconnects with the new token by itself.
            api.update(accessToken = "token-2")
            warten({ verbindung.token == "token-2" && verbindung.verbunden }, "reconnect with the new token")
        }

    @Test
    fun `the anchor passes play commands on`() =
        runBlocking {
            val verbindung = FalscheVerbindung()
            val fabrik = ServerTrennungMeldenFabrik { _, _ -> verbindung }
            val api = TestApiClient(fabrik)
            val anker = FernsteuerungsVerbindung(api, scope, fabrik)
            anker.starten()
            anker.starten() // a second call must not subscribe twice
            warten({ verbindung.verbunden }, "connection of the anchor")
            val item = UUID.fromString("00000000-0000-0000-0000-00000000000a")
            val empfangen = async(start = CoroutineStart.UNDISPATCHED) { anker.anfragen.first() }
            verbindung.zustand.value =
                SocketConnectionState.Message(
                    nachricht(
                        "Play",
                        "{\"ItemIds\":[\"$item\"],\"PlayCommand\":\"PlayNow\"," +
                            "\"ControllingUserId\":\"00000000-0000-0000-0000-0000000000ff\"}",
                    ),
                )
            val anfrage = withTimeout(3.seconds) { empfangen.await() }
            assertEquals(listOf(item), anfrage.itemIds)
        }

    @Test
    fun `sdk alone does not reconnect after the server closed cleanly`() =
        runBlocking {
            val verbindung = FalscheVerbindung()
            val api = TestApiClient({ _, _ -> verbindung })
            zuhoerer(api)
            warten({ verbindung.verbunden }, "first connection")
            verbindung.serverSchliesst()
            delay(1.seconds)
            assertEquals(1, verbindung.verbindungen.get())
        }

    @Test
    fun `with the wrapper the sdk reconnects after the server closed cleanly`() =
        runBlocking {
            val verbindung = FalscheVerbindung()
            // No grace time after the connect: the close here is the server's, not a late one.
            val api = TestApiClient(ServerTrennungMeldenFabrik(kurzNachVerbinden = Duration.ZERO) { _, _ -> verbindung })
            zuhoerer(api)
            warten({ verbindung.verbunden }, "first connection")
            verbindung.serverSchliesst()
            warten({ verbindung.verbindungen.get() == 2 && verbindung.verbunden }, "reconnect after the server closed")
        }

    @Test
    fun `with the wrapper a disconnect the sdk asked for stays a plain disconnect`() =
        runBlocking {
            val verbindung = FalscheVerbindung()
            val api = TestApiClient(ServerTrennungMeldenFabrik { _, _ -> verbindung })
            val erster = zuhoerer(api)
            warten({ verbindung.verbunden }, "first connection")
            erster.cancel()
            warten({ verbindung.trennungen.get() == 1 }, "disconnect at count 0")
            delay(500)
            assertEquals(1, verbindung.verbindungen.get())
        }

    @Test
    fun `back in the foreground a lost connection comes back without the sdk's pause`() =
        runBlocking {
            val verbindung = FalscheVerbindung()
            val fabrik = ServerTrennungMeldenFabrik { _, _ -> verbindung }
            // A pause as long as the SDK's 5 minutes after many failed attempts.
            val api = TestApiClient(fabrik, pause = 1.hours)
            val anker = FernsteuerungsVerbindung(api, scope, fabrik)
            anker.starten()
            warten({ verbindung.verbunden }, "connection of the anchor")
            // Android cuts the network of the app in the background.
            verbindung.zustand.value = SocketConnectionState.Disconnected(java.io.IOException("Software caused connection abort"))
            delay(300)
            assertEquals(1, verbindung.verbindungen.get())
            anker.imVordergrund()
            warten({ verbindung.verbunden && verbindung.verbindungen.get() == 2 }, "reconnect on resume")
            assertEquals("token-1", verbindung.token)
        }

    @Test
    fun `a delayed sdk reconnect with the same credentials does not open a second socket`() =
        runBlocking {
            val verbindung = FalscheVerbindung()
            val fabrik = ServerTrennungMeldenFabrik { _, _ -> verbindung }
            val api = TestApiClient(fabrik, pause = 300.milliseconds)
            zuhoerer(api)
            warten({ verbindung.verbunden }, "first connection")
            verbindung.zustand.value = SocketConnectionState.Disconnected(java.io.IOException("lost"))
            assertTrue(fabrik.sofortNeuVerbinden())
            assertEquals(2, verbindung.verbindungen.get())
            // The SDK's own reconnect after 300 ms finds the connection up.
            delay(700)
            assertEquals(2, verbindung.verbindungen.get())
            assertTrue(verbindung.verbunden)
        }

    @Test
    fun `a failed reconnect on resume is not shown to the sdk, a successful one is`() =
        runBlocking {
            val verbindung = FalscheVerbindung()
            val huelle = ServerTrennungMelden(verbindung, scope)
            huelle.connect("http://server", "ChiliFin", "1", "geraet", "Geraet", "token-1")
            warten({ huelle.state.value is SocketConnectionState.Message }, "first connection")
            val verloren = SocketConnectionState.Disconnected(java.io.IOException("lost"))
            verbindung.zustand.value = verloren
            warten({ huelle.state.value === verloren }, "loss passed on")

            verbindung.offline = true
            assertTrue(huelle.sofortNeuVerbinden())
            delay(100)
            // The SDK still sees the old loss, so it does not start a second chain of retries.
            assertTrue(huelle.state.value === verloren)

            verbindung.offline = false
            assertTrue(huelle.sofortNeuVerbinden())
            warten({ huelle.state.value is SocketConnectionState.Message }, "success passed on")
            assertEquals(3, verbindung.verbindungen.get())
        }

    @Test
    fun `no reconnect on resume after a disconnect the sdk asked for`() =
        runBlocking {
            val verbindung = FalscheVerbindung()
            val fabrik = ServerTrennungMeldenFabrik { _, _ -> verbindung }
            val api = TestApiClient(fabrik)
            val erster = zuhoerer(api)
            warten({ verbindung.verbunden }, "first connection")
            erster.cancel()
            warten({ verbindung.trennungen.get() == 1 }, "disconnect at count 0")
            assertTrue(!fabrik.sofortNeuVerbinden())
            assertEquals(1, verbindung.verbindungen.get())
        }

    @Test
    fun `a late close of the replaced socket does not tear down the new one`() =
        runBlocking {
            val verbindung = FalscheVerbindung()
            val huelle = ServerTrennungMelden(verbindung, scope, kurzNachVerbinden = 2.seconds, pruefzeit = 400.milliseconds)
            huelle.connect("http://server", "ChiliFin", "1", "geraet", "Geraet", "token-1")
            warten({ huelle.state.value is SocketConnectionState.Message }, "first connection")
            // User switch: the SDK connects again; the old socket's close arrives after the new
            // socket's first message.
            huelle.connect("http://server", "ChiliFin", "1", "geraet", "Geraet", "token-2")
            verbindung.zustand.value = SocketConnectionState.Disconnected()
            delay(100)
            assertTrue("not reported as a loss", huelle.state.value is SocketConnectionState.Message)
            // The new socket's keep-alive arrives: the close is forgotten.
            verbindung.zustand.value = SocketConnectionState.Message(nachricht("KeepAlive"))
            delay(600)
            assertTrue(huelle.state.value is SocketConnectionState.Message)
        }

    @Test
    fun `a clean close right after a connect counts when no message follows`() =
        runBlocking {
            val verbindung = FalscheVerbindung()
            val huelle = ServerTrennungMelden(verbindung, scope, kurzNachVerbinden = 2.seconds, pruefzeit = 300.milliseconds)
            huelle.connect("http://server", "ChiliFin", "1", "geraet", "Geraet", "token-1")
            warten({ huelle.state.value is SocketConnectionState.Message }, "first connection")
            verbindung.serverSchliesst()
            warten({ (huelle.state.value as? SocketConnectionState.Disconnected)?.error is ServerHatGetrennt }, "reported after the wait")
        }

    @Test
    fun `server lost the TV while the socket still shows the last message`() =
        runBlocking {
            val socket = FalscheVerbindung()
            val fabrik = ServerTrennungMeldenFabrik { _, _ -> socket }
            val api = TestApiClient(fabrik)
            zuhoerer(api)
            warten({ socket.verbunden }, "first connection")
            fabrik.create(HttpClientOptions(), scope)
            fabrik.pruefen { true }
            assertEquals(1, socket.verbindungen.get())
            fabrik.pruefen { false }
            assertEquals(2, socket.verbindungen.get())
            assertEquals("token-1", socket.token)
            fabrik.pruefen { true }
            assertEquals(2, socket.verbindungen.get())
        }

    @Test
    fun `failed replacement of a seemingly live socket triggers an SDK retry without another TV check`() =
        runBlocking {
            val first = FalscheVerbindung()
            val replacement = FalscheVerbindung().apply { offline = true }
            val factory = ServerTrennungMeldenFabrik { _, _ -> if (first.verbunden) replacement else first }
            val api = TestApiClient(factory, pause = 300.milliseconds)
            zuhoerer(api)
            warten({ first.verbunden }, "first connection")
            factory.pruefen { false }
            assertEquals(1, replacement.verbindungen.get())
            replacement.offline = false
            warten({ replacement.verbunden && replacement.verbindungen.get() == 2 }, "SDK retry after failed replacement")
        }

    @Test
    fun `recover missed capabilities before replacing a socket and ignore late failure of its predecessor`() =
        runBlocking {
            val old = FalscheVerbindung()
            val replacement = FalscheVerbindung()
            val wrapper = ServerTrennungMelden(old, scope, newSocket = { replacement })
            wrapper.connect("http://server", "ChiliFin", "1", "tv", "TV", "first")
            var registered = false
            wrapper.pruefen {
                ensureRemoteCapabilities({ registered }, { registered = true })
            }
            assertTrue(registered && old.verbunden)
            assertEquals(0, replacement.verbindungen.get())
            wrapper.pruefen { ensureRemoteCapabilities({ false }, {}) }
            assertTrue(replacement.verbunden)
            old.zustand.value = SocketConnectionState.Disconnected(java.io.IOException("late failure"))
            assertTrue(wrapper.state.value is SocketConnectionState.Message)
            replacement.zustand.value = SocketConnectionState.Disconnected(java.io.IOException("real failure"))
            assertTrue(wrapper.state.value is SocketConnectionState.Disconnected)
        }

    @Test
    fun `a silent websocket cannot block the next connection`() =
        runBlocking {
            val silent = FalscheVerbindung().apply { silent = true }
            val replacement = FalscheVerbindung()
            val wrapper = ServerTrennungMelden(silent, scope, connectTimeout = 100.milliseconds, newSocket = { replacement })
            withTimeout(3.seconds) {
                assertTrue(!wrapper.connect("http://server", "ChiliFin", "1", "tv", "TV", "first"))
                assertTrue((wrapper.state.value as SocketConnectionState.Disconnected).error is java.net.SocketTimeoutException)
                assertEquals(1, silent.trennungen.get())
                val loss = wrapper.state.value
                replacement.silent = true
                assertTrue(wrapper.sofortNeuVerbinden())
                assertTrue(wrapper.state.value === loss)
                replacement.silent = false
                assertTrue(wrapper.connect("http://server", "ChiliFin", "1", "tv", "TV", "first"))
                assertTrue(replacement.verbunden)
            }
        }

    @Test
    fun `a late session response cannot reconnect after disconnect or replace a new socket`() =
        runBlocking {
            val socket = FalscheVerbindung()
            val wrapper = ServerTrennungMelden(socket, scope)
            wrapper.connect("http://server", "ChiliFin", "1", "tv", "TV", "first")
            wrapper.pruefen {
                wrapper.connect("http://server", "ChiliFin", "1", "tv", "TV", "second")
                false
            }
            assertEquals("second", socket.token)
            wrapper.pruefen {
                wrapper.disconnect()
                false
            }
            assertTrue(!socket.verbunden)
            assertEquals(2, socket.verbindungen.get())
        }

    @Test
    fun `state rule - only an unexpected clean close becomes an error`() {
        val sauber = SocketConnectionState.Disconnected()
        val fehler = SocketConnectionState.Disconnected(IllegalStateException("x"))
        assertTrue((zustandMelden(sauber, trennungErwartet = false) as SocketConnectionState.Disconnected).error is ServerHatGetrennt)
        assertEquals(sauber, zustandMelden(sauber, trennungErwartet = true))
        assertEquals(fehler, zustandMelden(fehler, trennungErwartet = false))
        assertEquals(SocketConnectionState.Connecting, zustandMelden(SocketConnectionState.Connecting, trennungErwartet = false))
    }
}
