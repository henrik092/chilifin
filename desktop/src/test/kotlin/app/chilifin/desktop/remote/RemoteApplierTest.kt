package app.chilifin.desktop.remote

import app.chilifin.shared.auth.Session
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.remote.RemoteCommand
import app.chilifin.shared.remote.RemoteDecision
import app.chilifin.shared.remote.RemoteRejection
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.system.measureTimeMillis
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Records what remote commands do to the app; [current] says whether the account is still open.
 * [loadGate] can hold an item lookup (a slow server); [loads] counts the lookups started.
 */
class FakeRemoteHost(private val session: Session) : RemoteHost {
    @Volatile var current = true
    val items: MutableMap<String, MediaItem> = java.util.concurrent.ConcurrentHashMap()
    val log: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
    @Volatile var player: FakeRemotePlayer? = null
    var onLoad: () -> Unit = {}
    @Volatile var loadGate: suspend (String) -> Unit = {}
    @Volatile var loads = 0

    override fun isCurrent(session: Session) = current && session === this.session

    override suspend fun loadItem(session: Session, itemId: String): MediaItem {
        onLoad()
        loads++
        loadGate(itemId)
        return items[itemId] ?: error("404")
    }

    override suspend fun play(session: Session, item: MediaItem, startSeconds: Double) {
        log += "play ${item.id} at $startSeconds"
    }

    override fun player(session: Session): RemotePlayer? = player

    override fun closePlayer(session: Session) {
        log += "close"
        player = null
    }
}

class FakeRemotePlayer(private val log: MutableList<String>) : RemotePlayer {
    var ready = true
    var hasNext = true
    var hasPrevious = false

    /** A player that is not ready makes the caller wait the whole timeout, like a stuck start. */
    var waitsWhenNotReady = false

    override suspend fun awaitReady(timeoutMillis: Long): Boolean {
        if (!ready && waitsWhenNotReady) delay(timeoutMillis)
        return ready
    }
    override fun setPaused(paused: Boolean) { log += "paused $paused" }
    override fun togglePause() { log += "toggle" }
    override fun seekTo(seconds: Double) { log += "seek $seconds" }
    override fun rewind() { log += "rewind" }
    override fun fastForward() { log += "forward" }
    override fun next(): Boolean = hasNext.also { if (it) log += "next" }
    override fun previous(): Boolean = hasPrevious.also { if (it) log += "previous" }
}

class RemoteApplierTest {
    private val session = testRemoteSession(FakeRemoteApi())
    private val host = FakeRemoteHost(session)
    private val applier = RemoteApplier(session, host)
    private val movie = MediaItem(id = "m1", name = "Movie", kind = ItemKind.MOVIE)

    private fun apply(command: RemoteCommand) = runBlocking { applier.apply(RemoteDecision.Accept(command)) }

    @Test
    fun `play loads the item with the account's rights and starts it`() {
        host.items["m1"] = movie
        assertEquals(IncomingResult.Done(RemoteCommand.Play("m1", 12.0)), apply(RemoteCommand.Play("m1", 12.0)))
        assertEquals(listOf("play m1 at 12.0"), host.log)
    }

    @Test
    fun `play never starts without the account open, for unknown or folder items`() {
        val play = RemoteCommand.Play("m1", 0.0)
        host.current = false
        assertEquals(IncomingResult.Ignored(play, IgnoreReason.NOT_SIGNED_IN), apply(play))
        host.current = true
        assertEquals(IncomingResult.Ignored(play, IgnoreReason.NOT_FOUND), apply(play))
        host.items["m1"] = movie.copy(kind = ItemKind.SERIES)
        assertEquals(IncomingResult.Ignored(play, IgnoreReason.NOT_PLAYABLE), apply(play))
        // The account changes while the item loads.
        host.items["m1"] = movie
        host.onLoad = { host.current = false }
        assertEquals(IncomingResult.Ignored(play, IgnoreReason.NOT_SIGNED_IN), apply(play))
        assertTrue(host.log.isEmpty())
    }

    @Test
    fun `player commands act on the open player only once it is ready`() {
        assertEquals(IncomingResult.Ignored(RemoteCommand.Pause, IgnoreReason.NO_PLAYER), apply(RemoteCommand.Pause))
        val player = FakeRemotePlayer(host.log).also { host.player = it }
        player.ready = false
        assertEquals(IncomingResult.Ignored(RemoteCommand.Seek(5.0), IgnoreReason.NOT_READY), apply(RemoteCommand.Seek(5.0)))
        player.ready = true
        listOf(
            RemoteCommand.Pause, RemoteCommand.Resume, RemoteCommand.TogglePause, RemoteCommand.Seek(90.0),
            RemoteCommand.Rewind, RemoteCommand.FastForward, RemoteCommand.Next,
        ).forEach { assertEquals(IncomingResult.Done(it), apply(it)) }
        assertEquals(IncomingResult.Ignored(RemoteCommand.Previous, IgnoreReason.NO_PREVIOUS), apply(RemoteCommand.Previous))
        player.hasNext = false
        assertEquals(IncomingResult.Ignored(RemoteCommand.Next, IgnoreReason.NO_NEXT), apply(RemoteCommand.Next))
        assertEquals(IncomingResult.Done(RemoteCommand.Stop), apply(RemoteCommand.Stop))
        assertEquals(IncomingResult.Ignored(RemoteCommand.Stop, IgnoreReason.NO_PLAYER), apply(RemoteCommand.Stop))
        assertEquals(
            listOf("paused true", "paused false", "toggle", "seek 90.0", "rewind", "forward", "next", "close"),
            host.log,
        )
    }

    @Test
    fun `a start withdrawn while the item loads never reaches the player`() {
        host.items["m1"] = movie
        var wanted = true
        // A lookup that does not react to cancellation: the check before the start must catch it.
        host.onLoad = { wanted = false }
        val play = RemoteCommand.Play("m1", 0.0)
        val result = runBlocking { applier.apply(RemoteDecision.Accept(play)) { wanted } }
        assertEquals(IncomingResult.Ignored(play, IgnoreReason.CANCELLED), result)
        assertTrue(host.log.isEmpty())
        // Withdrawn before it began: not even the item is looked up.
        host.onLoad = {}
        val loadsBefore = host.loads
        assertEquals(
            IncomingResult.Ignored(play, IgnoreReason.CANCELLED),
            runBlocking { applier.apply(RemoteDecision.Accept(play)) { false } },
        )
        assertEquals(loadsBefore, host.loads)
    }

    @Test
    fun `stop closes a player that is still opening`() {
        val opening = object : RemoteHost by host {
            override fun playerOpen(session: Session) = true
        }
        val result = runBlocking { RemoteApplier(session, opening).apply(RemoteDecision.Accept(RemoteCommand.Stop)) }
        assertEquals(IncomingResult.Done(RemoteCommand.Stop), result)
        assertEquals(listOf("close"), host.log)
    }

    @Test
    fun `a player that did not get ready is not waited for again by quick commands`() {
        val quick = RemoteApplier(session, host, readyTimeoutMillis = 400)
        val player = FakeRemotePlayer(host.log).also { it.ready = false; it.waitsWhenNotReady = true; host.player = it }
        fun apply(command: RemoteCommand) = runBlocking { quick.apply(RemoteDecision.Accept(command)) }
        val first = measureTimeMillis {
            assertEquals(IncomingResult.Ignored(RemoteCommand.Seek(5.0), IgnoreReason.NOT_READY), apply(RemoteCommand.Seek(5.0)))
        }
        assertTrue(first >= 400, "the first command waits for the player ($first ms)")
        val more = measureTimeMillis {
            repeat(5) { assertEquals(IncomingResult.Ignored(RemoteCommand.Pause, IgnoreReason.NOT_READY), apply(RemoteCommand.Pause)) }
        }
        assertTrue(more < 300, "later commands do not wait again ($more ms)")
        // Once it is ready, commands act again at once.
        player.ready = true
        assertEquals(IncomingResult.Done(RemoteCommand.Pause), apply(RemoteCommand.Pause))
        // A new start may take its time again.
        host.items["m1"] = movie
        assertEquals(IncomingResult.Done(RemoteCommand.Play("m1", 0.0)), apply(RemoteCommand.Play("m1", 0.0)))
        player.ready = false
        val again = measureTimeMillis { apply(RemoteCommand.Seek(1.0)) }
        assertTrue(again >= 400, "after a new start the player is waited for again ($again ms)")
        assertEquals(listOf("paused true", "play m1 at 0.0"), host.log)
    }

    @Test
    fun `rejected commands are only reported`() {
        val result = runBlocking { applier.apply(RemoteDecision.Reject(RemoteRejection.FOREIGN_CONTROLLER)) }
        assertEquals(IncomingResult.Rejected(RemoteRejection.FOREIGN_CONTROLLER), result)
        assertTrue(host.log.isEmpty())
    }
}
