package app.chilifin.desktop.remote

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import app.chilifin.desktop.player.PlayerController
import app.chilifin.desktop.ui.AppState
import app.chilifin.shared.auth.Session
import app.chilifin.shared.browse.BrowseService
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.remote.ReceiverState
import app.chilifin.shared.remote.RemoteCommand
import app.chilifin.shared.remote.RemoteDecision
import app.chilifin.shared.remote.RemoteEvent
import app.chilifin.shared.remote.RemoteReceiver
import app.chilifin.shared.remote.RemoteSender
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.swing.SwingUtilities
import kotlin.coroutines.CoroutineContext

/**
 * Remote control of one signed-in account on the PC: [sender] controls the account's other
 * devices, [receiver] lets them control this PC. Created per session and closed when the account
 * changes or the window closes (see [rememberDesktopRemote]); nothing carries over to another
 * account.
 *
 * Receiving is off until the user switches it on in the remote dialog ([setReceiving]) and stays
 * on only for this account while the app runs; it is not saved, so every start begins with it off.
 *
 * Incoming commands are carried out one after the other, in the order they came in, so a seek
 * right after a start finds the new player. An accepted "Play" or "Stop" (and switching receiving
 * off) withdraws what is still waiting: the running command is cancelled (e.g. a start whose item
 * is still loading never opens the player) and queued ones are dropped, so they cannot pile up.
 */
class DesktopRemote(
    val session: Session,
    host: RemoteHost,
    ui: CoroutineContext = SwingUi,
    io: CoroutineContext = Dispatchers.IO,
) {
    private val scope = CoroutineScope(SupervisorJob() + ui)
    val sender = RemoteSender(session, scope, io = io)
    val receiver = RemoteReceiver(session, scope)
    private val applier = RemoteApplier(session, host)
    private var listening: Job? = null
    private var closed = false

    /** Accepted commands not started yet, oldest first. Only touched on the UI thread. */
    private val waiting = ArrayDeque<RemoteEvent>()
    private val wake = Channel<Unit>(Channel.CONFLATED)

    /** The command being carried out. */
    private var running: Job? = null

    private val _incoming = MutableStateFlow<IncomingResult?>(null)

    /** What became of the last incoming command while receiving is on. */
    val incoming: StateFlow<IncomingResult?> = _incoming.asStateFlow()

    val receiving: StateFlow<ReceiverState> get() = receiver.state

    /** Only from an explicit choice of the user. */
    fun setReceiving(on: Boolean) {
        if (closed) return
        if (!on) {
            receiver.disable()
            withdraw()
            _incoming.value = null
            return
        }
        if (listening == null) {
            listening = scope.launch { receiver.events.collect(::accept) }
            scope.launch { work() }
        }
        receiver.enable()
    }

    private fun accept(event: RemoteEvent) {
        if (!receiver.isCurrent(event)) return
        if (event.withdrawsEarlier()) withdraw()
        waiting.addLast(event)
        wake.trySend(Unit)
    }

    /** Cancels the running command and drops the queued ones. */
    private fun withdraw() {
        waiting.clear()
        running?.cancel()
    }

    private suspend fun work() {
        while (true) {
            val event = waiting.removeFirstOrNull()
            if (event == null) {
                wake.receive()
                continue
            }
            if (!receiver.isCurrent(event)) continue
            val job = scope.async {
                try {
                    applier.apply(event.decision) { receiver.isCurrent(event) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    println("remote control: command failed (${e::class.simpleName})")
                    null
                }
            }
            running = job
            job.join()
            if (running === job) running = null
            // A withdrawn command reports nothing; the newer one does.
            if (job.isCancelled) continue
            val result = job.await() ?: continue
            if (receiver.isCurrent(event)) _incoming.value = result
        }
    }

    /** Ends everything; tells the server at most [timeoutMillis] that this PC is no target any more. */
    suspend fun close(timeoutMillis: Long = 3_000) {
        if (closed) return
        closed = true
        withdraw()
        sender.close()
        try {
            receiver.close(timeoutMillis)
        } finally {
            scope.cancel()
        }
    }

    /** [close] without waiting (account change). */
    fun dispose() {
        if (closed) return
        scope.launch(NonCancellable) { close() }
    }
}

/** An accepted "Play" or "Stop" makes everything before it moot; rejected commands never do. */
private fun RemoteEvent.withdrawsEarlier(): Boolean {
    val command = (decision as? RemoteDecision.Accept)?.command
    return command is RemoteCommand.Play || command == RemoteCommand.Stop
}

/** The remote control of the signed-in account, for screens that offer "Play on …". */
val LocalDesktopRemote = staticCompositionLocalOf<DesktopRemote?> { null }

/** The open remote control, so the window can close it before the app exits. */
@Volatile
private var active: DesktopRemote? = null

/**
 * One [DesktopRemote] per signed-in session of [app]; the previous one is closed on an account
 * change and when the window content goes away. Call it once, at the top of the window content.
 */
@Composable
fun rememberDesktopRemote(app: AppState): DesktopRemote? {
    val session = app.session
    val remote = remember(session) { session?.let { DesktopRemote(it, AppRemoteHost(app)) } }
    DisposableEffect(remote) {
        if (remote != null) active = remote
        onDispose {
            if (active === remote) active = null
            remote?.dispose()
        }
    }
    return remote
}

/** For the window's close handler (it runs on the UI thread inside runBlocking). */
suspend fun closeActiveRemote(timeoutMillis: Long = 2_000) {
    active?.close(timeoutMillis)
}

/** Runs coroutines on Swing's event thread, where Compose state lives. */
internal object SwingUi : CoroutineDispatcher() {
    override fun isDispatchNeeded(context: CoroutineContext): Boolean = !SwingUtilities.isEventDispatchThread()

    override fun dispatch(context: CoroutineContext, block: Runnable) = SwingUtilities.invokeLater(block)
}

/** [RemoteHost] on top of the app's state: the player page, the back stack stays as it is. */
internal class AppRemoteHost(private val app: AppState) : RemoteHost {
    private var adapter: Pair<PlayerController, RemotePlayer>? = null

    override fun isCurrent(session: Session): Boolean = app.session === session

    override suspend fun loadItem(session: Session, itemId: String): MediaItem = BrowseService(session).item(itemId)

    override suspend fun play(session: Session, item: MediaItem, startSeconds: Double) {
        // A player page that is just opening attaches its controller first.
        waitFor(2_000) { app.playRequest == null || app.player != null }
        if (app.session !== session) return
        val open = app.player
        if (open != null && app.playRequest?.item != null && app.playRequest?.offline != true) {
            open.interaction()
            open.play(item, startSeconds)
            return
        }
        if (app.playRequest != null) {
            // A local file, downloaded episode or failed start cannot switch to a stream. Close it
            // and let the page leave before the new one opens.
            app.closePlayer()
            waitFor(2_000) { app.player == null }
            delay(100)
            if (app.session !== session) return
        }
        app.play(item, startSeconds)
        // Commands run one after the other: a pause sent right after the start must find the
        // new page's controller instead of "nothing is playing".
        waitFor(2_000) { app.player != null || app.playRequest == null }
    }

    override fun player(session: Session): RemotePlayer? {
        val controller = app.player?.takeIf { app.session === session && app.playRequest?.item != null } ?: return null
        adapter?.takeIf { it.first === controller }?.let { return it.second }
        return PlayerRemote(controller).also { adapter = controller to it }
    }

    // A page that is just opening has no controller yet but must be closable all the same.
    override fun playerOpen(session: Session): Boolean = app.session === session && app.playRequest?.item != null

    override fun closePlayer(session: Session) {
        if (app.session === session) app.closePlayer()
    }

    private suspend fun waitFor(timeoutMillis: Long, condition: () -> Boolean) {
        withTimeoutOrNull(timeoutMillis) { while (!condition()) delay(50) }
    }
}

/** [RemotePlayer] on the PC's [PlayerController]; every command counts as activity (still watching). */
internal class PlayerRemote(private val controller: PlayerController) : RemotePlayer {
    override suspend fun awaitReady(timeoutMillis: Long): Boolean {
        if (timeoutMillis <= 0) return controller.ui.value.let { it.error == null && it.plan != null && !it.loading }
        val ui = withTimeoutOrNull(timeoutMillis) { controller.ui.first { it.error != null || (it.plan != null && !it.loading) } }
        return ui != null && ui.error == null
    }

    override fun setPaused(paused: Boolean) {
        controller.interaction()
        controller.mpv.setPaused(paused)
    }

    override fun togglePause() {
        controller.interaction()
        controller.mpv.togglePause()
    }

    override fun seekTo(seconds: Double) {
        controller.interaction()
        controller.mpv.seekTo(seconds)
    }

    override fun rewind() {
        controller.interaction()
        controller.seekBack()
    }

    override fun fastForward() {
        controller.interaction()
        controller.seekForward()
    }

    override fun next(): Boolean {
        if (controller.ui.value.nextEpisode == null) return false
        controller.interaction()
        controller.playNext()
        return true
    }

    override fun previous(): Boolean {
        if (controller.ui.value.previousEpisode == null) return false
        controller.interaction()
        controller.playPrevious()
        return true
    }
}
