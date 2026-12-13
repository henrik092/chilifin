package com.github.damontecres.wholphin.services

// chillfin: own file, not from Wholphin. Keeps the websocket that remote control (plan step 2.6)
// depends on alive; fix for the review finding "remote control dies after a user switch or a
// short pause/resume" (2026-12-06, docs/decisions.md).

import com.github.damontecres.wholphin.services.hilt.IoCoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.api.sockets.SocketConnection
import org.jellyfin.sdk.api.sockets.SocketConnectionFactory
import org.jellyfin.sdk.api.sockets.SocketConnectionState
import org.jellyfin.sdk.api.sockets.subscribe
import org.jellyfin.sdk.model.api.GeneralCommandType
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.PlayMessage
import org.jellyfin.sdk.model.api.PlayRequest
import timber.log.Timber
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Holds one subscription to Jellyfin's websocket for the whole life of the app process and passes
 * the remote "Play" commands on ([anfragen]). [FernsteuerungEmpfaenger] acts on them only while
 * the app is in the foreground.
 *
 * Why a subscription for the whole process: the SDK (1.7.1, `DefaultSocketApi`) closes the
 * connection as soon as its count of subscriptions drops to 0, but it opens a connection only when
 * its shared message flow starts, and that flow keeps running for 5 s after the last subscriber
 * left. Wholphin's [ServerEventListener] and the player cancel and renew their subscriptions on
 * every user switch and on pause/resume. If the count passed through 0 and a new subscription came
 * within those 5 s, the connection stayed closed until the app was restarted, and the TV could no
 * longer be remote-controlled. With this anchor the count never reaches 0 while the app lives; a
 * new user or token reconnects through the SDK itself (`ApiClient.update` →
 * `notifyApiClientUpdate`).
 *
 * Trade-off: the connection also stays open while the app is in the background (on the phone a
 * keep-alive message every 30 s), and the server lists the device as remote-controllable then;
 * a "Play" sent to it in that state is ignored. If Android cuts the network of the app in the
 * background, the SDK keeps retrying with growing pauses (up to 5 minutes); [imVordergrund]
 * reconnects at once when the app comes back, so remote control does not wait for that pause.
 */
@Singleton
class FernsteuerungsVerbindung
    @Inject
    constructor(
        private val api: ApiClient,
        @param:IoCoroutineScope private val scope: CoroutineScope,
        private val verbindungen: ServerTrennungMeldenFabrik,
    ) {
        private val _anfragen = MutableSharedFlow<PlayRequest>(extraBufferCapacity = 4)

        /** Remote "Play" commands; not replayed, so a command that arrives in the background is dropped. */
        val anfragen: SharedFlow<PlayRequest> = _anfragen.asSharedFlow()

        private val gestartet = AtomicBoolean(false)

        /** Starts the subscription once; later calls do nothing. */
        fun starten() {
            if (gestartet.compareAndSet(false, true)) scope.launch { halten() }
        }

        /** The app is in the foreground again: reconnect at once if the connection was lost. */
        fun imVordergrund() {
            scope.launch {
                try {
                    if (verbindungen.sofortNeuVerbinden()) Timber.i("chillfin: websocket reconnected on resume")
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.w(ex, "chillfin: reconnect on resume failed")
                }
            }
        }

        /** While the TV is visible, check the server's view even if the socket looks open locally. */
        suspend fun tvVerbindungPruefen() {
            delay(3.seconds)
            while (currentCoroutineContext().isActive) {
                try {
                    if (api.accessToken != null) {
                        val device = api.deviceInfo.id
                        verbindungen.pruefen {
                            ensureRemoteCapabilities(
                                available = {
                                    api.sessionApi.getSessions(deviceId = device).content.any {
                                        it.deviceId == device && it.supportsRemoteControl &&
                                            it.supportsMediaControl && MediaType.VIDEO in it.playableMediaTypes
                                    }
                                },
                                register = { api.registerRemoteCapabilities() },
                            )
                        }
                    }
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.w(ex, "ChiliFin: could not check TV remote availability")
                }
                delay(15.seconds)
            }
        }

        private suspend fun halten() {
            while (currentCoroutineContext().isActive) {
                try {
                    // Each attempt in its own child job: the SDK counts a subscription down only when
                    // the job that collected it ends, so a retry in the same job would count twice.
                    coroutineScope {
                        launch {
                            api.webSocket.subscribe<PlayMessage>().collect { nachricht ->
                                val anfrage = nachricht.data ?: return@collect
                                Timber.i("chillfin: remote play request %s", anfrage)
                                if (!_anfragen.tryEmit(anfrage)) Timber.w("chillfin: remote play request dropped")
                            }
                        }
                    }
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.e(ex, "chillfin: remote control subscription failed, retrying")
                }
                // Longer than the SDK's 5 s, so a new subscription starts a fresh connection.
                delay(6.seconds)
            }
        }
    }

/** The server closed the websocket on its side (e.g. while restarting). */
class ServerHatGetrennt : Exception("Server closed the websocket")

/**
 * What the SDK gets to see of a [SocketConnectionState]. A clean close that ChiliFin did not ask
 * for ([trennungErwartet] false) is reported as an error, because the SDK reconnects only after a
 * disconnect with an error.
 */
internal fun zustandMelden(
    zustand: SocketConnectionState,
    trennungErwartet: Boolean,
): SocketConnectionState =
    if (zustand is SocketConnectionState.Disconnected && zustand.error == null && !trennungErwartet) {
        SocketConnectionState.Disconnected(ServerHatGetrennt())
    } else {
        zustand
    }

/**
 * Wraps the SDK's websocket connection. If the server closes the connection cleanly (close code
 * 1000, as Jellyfin does when it shuts down), the SDK's own connection reports a disconnect
 * without an error and the SDK never reconnects. Without [FernsteuerungsVerbindung] an app
 * pause/resume used to repair that by chance; with a subscription for the whole process it would
 * stay closed. This wrapper reports such a close as an error, so the SDK's reconnect policy
 * (growing pauses up to 5 minutes) takes over. Closes the SDK asks for are passed on unchanged.
 *
 * It also remembers the credentials of the last connect, so [sofortNeuVerbinden] can reconnect
 * without waiting for the SDK's pause. When the SDK's own delayed reconnect comes later with the
 * same credentials while the connection is up, it is answered without opening a second socket.
 */
class ServerTrennungMelden(
    innen: SocketConnection,
    private val scope: CoroutineScope,
    /** A clean close this soon after a connect may belong to the socket that connect replaced. */
    private val kurzNachVerbinden: Duration = 10.seconds,
    /** How long such a close waits for a message of the new socket before it counts. */
    private val pruefzeit: Duration = 45.seconds,
    private val connectTimeout: Duration = 20.seconds,
    private val newSocket: (() -> SocketConnection)? = null,
    private val onConnect: (ServerTrennungMelden) -> Unit = {},
) : SocketConnection {
    @Volatile
    private var innen = innen

    @Volatile
    private var trennungErwartet = true

    private data class Anmeldung(
        val url: String,
        val clientName: String,
        val clientVersion: String,
        val deviceId: String,
        val deviceName: String,
        val accessToken: String,
    )

    /** Credentials of the last connect; null after a disconnect the SDK asked for. */
    @Volatile
    private var letzte: Anmeldung? = null

    private val verbindenSperre = Mutex()

    /**
     * True while [sofortNeuVerbinden] tries on its own. Its steps are not shown to the SDK until it
     * succeeds: a failure would make the SDK start a second chain of delayed retries next to the
     * one it already has.
     */
    @Volatile
    private var eigenerVersuch = false

    /** Time of the last connect ([System.nanoTime]). */
    @Volatile
    private var verbundenAm = Long.MIN_VALUE

    /** A clean close right after a connect, waiting to see whether the new socket still talks. */
    @Volatile
    private var verdacht: Job? = null

    private val _state = MutableStateFlow(innen.state.value)
    override val state: StateFlow<SocketConnectionState> = _state.asStateFlow()

    private var listener = observe(innen)

    private fun observe(socket: SocketConnection): Job =
        // Unconfined: pass every state on in the thread that set it, without an extra hop that
        // could merge two quick messages.
        scope.launch(Dispatchers.Unconfined) {
            socket.state.collect { zustand ->
                if (eigenerVersuch) {
                    if (zustand is SocketConnectionState.Message) {
                        eigenerVersuch = false
                    } else {
                        if (zustand is SocketConnectionState.Disconnected && zustand.error != null) eigenerVersuch = false
                        return@collect
                    }
                }
                if (zustand is SocketConnectionState.Message) {
                    trennungErwartet = false
                    verdacht?.cancel()
                    verdacht = null
                }
                val gemeldet = zustandMelden(zustand, trennungErwartet)
                if (gemeldet !== zustand && System.nanoTime() - verbundenAm < kurzNachVerbinden.inWholeNanoseconds) {
                    // The SDK's connection sets its state to "disconnected" also when the socket a
                    // connect replaced reports its close late, after the new one got its first
                    // message. Reporting that as an error would make the SDK reconnect and close the
                    // healthy new socket, possibly again and again. So wait for a message of the new
                    // socket (keep-alive within about 30 s); only without one it counts.
                    trennungErwartet = true
                    verdacht?.cancel()
                    verdacht =
                        scope.launch {
                            delay(pruefzeit)
                            if (innen.state.value is SocketConnectionState.Disconnected) _state.value = gemeldet
                        }
                    return@collect
                }
                _state.value = gemeldet
                if (zustand is SocketConnectionState.Disconnected) trennungErwartet = true
            }
        }

    override suspend fun connect(
        url: String,
        clientName: String,
        clientVersion: String,
        deviceId: String,
        deviceName: String,
        accessToken: String,
    ): Boolean = verbinden(Anmeldung(url, clientName, clientVersion, deviceId, deviceName, accessToken), eigener = false)

    private suspend fun verbinden(
        anmeldung: Anmeldung,
        eigener: Boolean,
        ersetzen: Boolean = false,
    ): Boolean =
        verbindenSperre.withLock {
            // A session check or resume must never revive a signed-out or replaced connection.
            if (eigener && anmeldung !== letzte) return@withLock false
            if (!ersetzen && anmeldung == letzte && innen.state.value is SocketConnectionState.Message) {
                // Already up with these credentials (after sofortNeuVerbinden); no second socket.
                return@withLock true
            }
            // Connecting closes an old socket first; that close is expected.
            trennungErwartet = true
            verdacht?.cancel()
            verdacht = null
            verbundenAm = System.nanoTime()
            // An attempt of the SDK itself is always shown to it, so its retries go on.
            eigenerVersuch = eigener
            if (ersetzen) replaceSocket()
            // A fresh identity invalidates any server check still in flight.
            letzte = anmeldung.copy()
            onConnect(this)
            // The SDK waits for the first message after the HTTP upgrade without a deadline.
            // A silent peer must not hold the connection lock indefinitely.
            try {
                withTimeoutOrNull(connectTimeout) {
                    with(anmeldung) { innen.connect(url, clientName, clientVersion, deviceId, deviceName, accessToken) }
                } ?: run {
                    val retryPending = (_state.value as? SocketConnectionState.Disconnected)?.error != null
                    resetAttempt()
                    if (!eigener || !retryPending) {
                        _state.value = SocketConnectionState.Disconnected(SocketTimeoutException("No Jellyfin websocket response"))
                    }
                    false
                }
            } catch (ex: CancellationException) {
                resetAttempt()
                throw ex
            }
        }

    private suspend fun resetAttempt() {
        replaceSocket()
        eigenerVersuch = false
    }

    // Detach the old listener before closing its socket. A delayed onFailure must not reset
    // the replacement. Finish the swap even if the foreground check is cancelled on pause.
    private suspend fun replaceSocket() {
        val replacement = newSocket?.invoke() ?: return
        withContext(NonCancellable) {
            listener.cancelAndJoin()
            innen.disconnect()
            innen = replacement
            listener = observe(replacement)
        }
    }

    /**
     * Reconnects with the last credentials if the connection was lost without the SDK asking for
     * it. Returns true if it tried.
     */
    suspend fun sofortNeuVerbinden(): Boolean {
        val anmeldung = letzte ?: return false
        if (innen.state.value !is SocketConnectionState.Disconnected) return false
        verbinden(anmeldung, eigener = true)
        return true
    }

    /** A last received message can survive a silent network loss. Only replace that same
     * connection if the server no longer lists it as controllable. */
    internal suspend fun pruefen(steuerbar: suspend () -> Boolean) {
        val anmeldung = letzte ?: return
        if (innen.state.value is SocketConnectionState.Connecting || steuerbar()) return
        verbinden(anmeldung, eigener = true, ersetzen = true)
    }

    override suspend fun send(message: String): Boolean = innen.send(message)

    override suspend fun disconnect() {
        verbindenSperre.withLock {
            trennungErwartet = true
            eigenerVersuch = false
            letzte = null
            verdacht?.cancel()
            verdacht = null
            innen.disconnect()
        }
    }
}

/** [SocketConnectionFactory] that wraps every connection in [ServerTrennungMelden]. */
class ServerTrennungMeldenFabrik(
    private val kurzNachVerbinden: Duration = 10.seconds,
    private val innen: SocketConnectionFactory,
) : SocketConnectionFactory {
    /** Track the socket in use. Temporary API clients can create unused sockets. */
    @Volatile
    private var zuletzt: ServerTrennungMelden? = null

    override fun create(
        clientOptions: HttpClientOptions,
        scope: CoroutineScope,
    ): SocketConnection =
        ServerTrennungMelden(
            innen.create(clientOptions, scope),
            scope,
            kurzNachVerbinden,
            newSocket = { innen.create(clientOptions, scope) },
        ) { zuletzt = it }

    internal suspend fun pruefen(steuerbar: suspend () -> Boolean) {
        zuletzt?.pruefen(steuerbar)
    }

    /** See [ServerTrennungMelden.sofortNeuVerbinden]. */
    suspend fun sofortNeuVerbinden(): Boolean = zuletzt?.sofortNeuVerbinden() ?: false
}

internal suspend fun ApiClient.registerRemoteCapabilities() {
    sessionApi.postCapabilities(
        playableMediaTypes = listOf(MediaType.VIDEO),
        supportedCommands =
            listOf(
                GeneralCommandType.DISPLAY_MESSAGE,
                GeneralCommandType.SEND_STRING,
            ),
        supportsMediaControl = true,
    )
}

/** A missed registration can hide a healthy socket. Check again before replacing it. */
internal suspend fun ensureRemoteCapabilities(
    available: suspend () -> Boolean,
    register: suspend () -> Unit,
): Boolean {
    if (available()) return true
    register()
    return available()
}
