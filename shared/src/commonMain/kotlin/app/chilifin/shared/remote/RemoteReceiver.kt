package app.chilifin.shared.remote

import app.chilifin.shared.auth.Session
import app.chilifin.shared.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.api.sockets.SocketApiState
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.PlayMessage
import org.jellyfin.sdk.model.api.PlaystateMessage

/** State of receiving remote commands on this device. */
enum class ReceiverState {
    /** Off (the default): the server does not list this device as controllable. */
    OFF,

    /** Registering and connecting the websocket. */
    CONNECTING,

    /** The server lists this device as controllable for the account's other devices. */
    READY,

    /** Connection lost or not confirmed by the server; trying again. */
    RETRYING,
}

/**
 * An incoming command, already checked against the account ([decideRemote]). [generation]
 * belongs to one enabled period; [RemoteReceiver.isCurrent] says whether it may still act.
 */
data class RemoteEvent(val generation: Int, val decision: RemoteDecision)

/**
 * Receives Jellyfin's "Play" and "Playstate" commands for [session], only while [enable]d.
 *
 * Off by default: no websocket subscription and no capabilities, so the server does not offer
 * this device as a target. Commands only come through the SDK's websocket of this account's own
 * API client (no local port, no other input). Each one is checked with [decideRemote] (sender of
 * the same account) before it reaches [events].
 *
 * Lifecycle and robustness, as on Android (`FernsteuerungsVerbindung`):
 * - The SDK (1.7.1) opens its websocket when the first subscription starts and closes it when the
 *   count drops to 0, but keeps its shared flow 5 s longer; a new subscription in that window
 *   would stay without a connection. So a new subscription waits [restartGapMillis] (6 s) after
 *   the previous one ended (quick off/on, retries).
 * - The SDK does not reconnect after a clean close of the server (restart). A check every
 *   [checkMillis] asks the server whether it still lists this device as controllable; if not, it
 *   registers again and, if that does not help, starts a fresh subscription.
 * - [disable] drops events that are still queued ([isCurrent] false) and tells the server
 *   (best effort) that this device no longer accepts remote control.
 *
 * Threading: call from one thread and give a [scope] whose dispatcher runs on it. [events] has a
 * single collector.
 */
class RemoteReceiver(
    private val session: Session,
    private val scope: CoroutineScope,
    private val now: () -> Long = monotonicMillis(),
    private val restartGapMillis: Long = 6_000,
    private val firstCheckMillis: Long = 3_000,
    private val checkMillis: Long = 30_000,
) {
    private val api get() = session.api

    private val _state = MutableStateFlow(ReceiverState.OFF)
    val state: StateFlow<ReceiverState> = _state.asStateFlow()

    private val channel = Channel<RemoteEvent>(Channel.UNLIMITED)

    /** Checked commands in the order they came in. One collector. */
    val events: Flow<RemoteEvent> = channel.receiveAsFlow()

    private var generation = 0
    private var job: Job? = null
    private var lastEnded: Long? = null
    private var registered = false
    private var closed = false
    private val capabilities = Mutex()

    val enabled: Boolean get() = job != null

    /** Whether [event] came in during the current enabled period. */
    fun isCurrent(event: RemoteEvent): Boolean = !closed && job != null && event.generation == generation

    /** Starts receiving (only on an explicit choice of the user). */
    fun enable() {
        if (closed || job != null) return
        val gen = ++generation
        _state.value = ReceiverState.CONNECTING
        job = scope.launch { run(gen) }
    }

    /** Stops receiving; queued events are dropped and the server is told (best effort). */
    fun disable() {
        if (!stop()) return
        scope.launch { unregister(5_000) }
    }

    /**
     * [disable]s for good. Tells the server in the caller's context (not through [scope]), so it
     * also works while the UI thread waits for it at window close; at most [timeoutMillis].
     */
    suspend fun close(timeoutMillis: Long = 3_000) {
        if (closed) return
        val tell = stop()
        closed = true
        channel.close()
        if (tell) unregister(timeoutMillis)
    }

    /** Ends the subscription; true if the server was told this device accepts remote control. */
    private fun stop(): Boolean {
        val running = job ?: return false
        job = null
        generation++
        running.cancel()
        lastEnded = now()
        _state.value = ReceiverState.OFF
        return registered.also { registered = false }
    }

    private suspend fun unregister(timeoutMillis: Long) = withContext(NonCancellable) {
        withTimeoutOrNull(timeoutMillis) { runCatchingCancellable { register(false) } }
    }

    private fun setState(gen: Int, value: ReceiverState) {
        if (gen == generation && job != null) _state.value = value
    }

    private suspend fun run(gen: Int) {
        while (true) {
            lastEnded?.let { delay((restartGapMillis - (now() - it)).coerceAtLeast(0)) }
            try {
                register(true)
                coroutineScope {
                    launch {
                        api.webSocket.subscribe(PlayMessage::class).collect { m ->
                            m.data?.let { emit(gen, decideRemote(it, session.userId)) }
                        }
                    }
                    launch {
                        api.webSocket.subscribe(PlaystateMessage::class).collect { m ->
                            m.data?.let { emit(gen, decideRemote(it, session.userId)) }
                        }
                    }
                    launch { watch(gen) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                println("remote control: receiving failed, retrying (${e::class.simpleName})")
            } finally {
                lastEnded = now()
            }
            setState(gen, ReceiverState.RETRYING)
        }
    }

    private fun emit(gen: Int, decision: RemoteDecision) {
        if (gen == generation) channel.trySend(RemoteEvent(gen, decision))
    }

    /** Confirms with the server that this device is listed; throws to start a fresh subscription. */
    private suspend fun watch(gen: Int) {
        delay(firstCheckMillis)
        while (true) {
            if (api.webSocket.state.value !is SocketApiState.Connecting) {
                val listed = runCatchingCancellable { listed() }.getOrNull()
                when {
                    listed == true -> setState(gen, ReceiverState.READY)
                    // The server cannot be asked; the SDK reconnects by itself.
                    listed == null -> setState(gen, ReceiverState.RETRYING)
                    else -> {
                        // A lost registration can hide a healthy socket: register again first.
                        register(true)
                        if (listed()) setState(gen, ReceiverState.READY) else throw NotListed()
                    }
                }
            }
            delay(checkMillis)
        }
    }

    private suspend fun listed(): Boolean {
        val own = api.deviceInfo.id
        return api.sessionApi.getSessions(deviceId = own).content.any {
            it.deviceId == own && it.userId == session.userId &&
                it.supportsRemoteControl && it.supportsMediaControl &&
                MediaType.VIDEO in it.playableMediaTypes.orEmpty()
        }
    }

    private suspend fun register(on: Boolean) = capabilities.withLock {
        // Marked before the call: a cancelled call may still have reached the server.
        if (on) registered = true
        api.sessionApi.postCapabilities(
            playableMediaTypes = if (on) listOf(MediaType.VIDEO) else emptyList(),
            supportedCommands = emptyList(),
            supportsMediaControl = on,
        )
    }

    private class NotListed : Exception("the server does not list this device as controllable")
}
