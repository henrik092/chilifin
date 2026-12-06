package com.github.damontecres.wholphin.services

// chillfin: own file, not from Wholphin. Keeps the websocket that remote control (plan step 2.6)
// depends on alive; fix for the review finding "remote control dies after a user switch or a
// short pause/resume" (2026-12-06, docs/decisions.md).

import com.github.damontecres.wholphin.services.hilt.IoCoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.sockets.SocketConnection
import org.jellyfin.sdk.api.sockets.SocketConnectionFactory
import org.jellyfin.sdk.api.sockets.SocketConnectionState
import org.jellyfin.sdk.api.sockets.subscribe
import org.jellyfin.sdk.model.api.PlayMessage
import org.jellyfin.sdk.model.api.PlayRequest
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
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
 * a "Play" sent to it in that state is ignored.
 */
@Singleton
class FernsteuerungsVerbindung
    @Inject
    constructor(
        private val api: ApiClient,
        @param:IoCoroutineScope private val scope: CoroutineScope,
    ) {
        private val _anfragen = MutableSharedFlow<PlayRequest>(extraBufferCapacity = 4)

        /** Remote "Play" commands; not replayed, so a command that arrives in the background is dropped. */
        val anfragen: SharedFlow<PlayRequest> = _anfragen.asSharedFlow()

        private val gestartet = AtomicBoolean(false)

        /** Starts the subscription once; later calls do nothing. */
        fun starten() {
            if (gestartet.compareAndSet(false, true)) scope.launch { halten() }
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
 */
class ServerTrennungMelden(
    private val innen: SocketConnection,
    scope: CoroutineScope,
) : SocketConnection {
    @Volatile
    private var trennungErwartet = true

    private val _state = MutableStateFlow(innen.state.value)
    override val state: StateFlow<SocketConnectionState> = _state.asStateFlow()

    init {
        // Unconfined: pass every state on in the thread that set it, without an extra hop that
        // could merge two quick messages.
        scope.launch(Dispatchers.Unconfined) {
            innen.state.collect { zustand ->
                if (zustand is SocketConnectionState.Message) trennungErwartet = false
                _state.value = zustandMelden(zustand, trennungErwartet)
                if (zustand is SocketConnectionState.Disconnected) trennungErwartet = true
            }
        }
    }

    override suspend fun connect(
        url: String,
        clientName: String,
        clientVersion: String,
        deviceId: String,
        deviceName: String,
        accessToken: String,
    ): Boolean {
        // Connecting closes an old socket first; that close is expected.
        trennungErwartet = true
        return innen.connect(url, clientName, clientVersion, deviceId, deviceName, accessToken)
    }

    override suspend fun send(message: String): Boolean = innen.send(message)

    override suspend fun disconnect() {
        trennungErwartet = true
        innen.disconnect()
    }
}

/** [SocketConnectionFactory] that wraps every connection in [ServerTrennungMelden]. */
class ServerTrennungMeldenFabrik(
    private val innen: SocketConnectionFactory,
) : SocketConnectionFactory {
    override fun create(
        clientOptions: HttpClientOptions,
        scope: CoroutineScope,
    ): SocketConnection = ServerTrennungMelden(innen.create(clientOptions, scope), scope)
}
