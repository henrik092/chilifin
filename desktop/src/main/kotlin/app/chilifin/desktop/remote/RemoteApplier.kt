package app.chilifin.desktop.remote

import app.chilifin.shared.auth.Session
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.remote.RemoteCommand
import app.chilifin.shared.remote.RemoteDecision
import app.chilifin.shared.remote.RemoteRejection
import app.chilifin.shared.runCatchingCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive

/** Why an accepted command did nothing. */
enum class IgnoreReason { NOT_SIGNED_IN, NO_PLAYER, NOT_FOUND, NOT_PLAYABLE, NOT_READY, NO_NEXT, NO_PREVIOUS, CANCELLED }

/** What became of an incoming command; the remote dialog shows the last one. */
sealed interface IncomingResult {
    data class Done(val command: RemoteCommand) : IncomingResult
    data class Rejected(val reason: RemoteRejection) : IncomingResult
    data class Ignored(val command: RemoteCommand, val reason: IgnoreReason) : IncomingResult
}

/** The app as remote commands see it. All calls on the UI thread. */
interface RemoteHost {
    /** Whether [session] is still the signed-in account (not the sign-in page, not another account). */
    fun isCurrent(session: Session): Boolean

    /** The item with [session]'s permissions; throws if it does not exist or may not be seen. */
    suspend fun loadItem(session: Session, itemId: String): MediaItem

    /** Opens the player for [item], or switches the open player of [session] to it. */
    suspend fun play(session: Session, item: MediaItem, startSeconds: Double)

    /** The open player of [session] playing a server title, or null. */
    fun player(session: Session): RemotePlayer?

    /** Whether a server title plays for [session] or its player is still opening. */
    fun playerOpen(session: Session): Boolean = player(session) != null

    fun closePlayer(session: Session)
}

/** The few player actions remote commands use. */
interface RemotePlayer {
    /** Waits until the title plays (or failed); false on failure or after [timeoutMillis]; 0 only checks the current state. */
    suspend fun awaitReady(timeoutMillis: Long): Boolean
    fun setPaused(paused: Boolean)
    fun togglePause()
    fun seekTo(seconds: Double)
    fun rewind()
    fun fastForward()

    /** false if there is no next episode. */
    fun next(): Boolean

    /** false if there is no previous episode. */
    fun previous(): Boolean
}

/**
 * Carries out checked remote commands for one account ([session]) on the PC player. Commands come
 * one after the other; a command for a player that is still loading waits for it (at most
 * [readyTimeoutMillis]), so a seek right after a start is not lost.
 *
 * Nothing starts without the account being signed in and shown: every command first checks
 * [RemoteHost.isCurrent], "Play" again after loading the item (the account can change meanwhile)
 * and only plays what the item lookup with this account's permissions returns.
 *
 * The caller can withdraw a command while it waits (receiving switched off, a newer "Play" or
 * "Stop"): by cancelling the coroutine and through `wanted`, which is checked again right before
 * the player is started or acted on.
 *
 * A player that did not get ready is not waited for again: further commands for it only check
 * its current state, so quick inputs do not pile up behind one timeout after another.
 */
class RemoteApplier(
    private val session: Session,
    private val host: RemoteHost,
    private val readyTimeoutMillis: Long = 15_000,
) {
    /** The player that last did not get ready in time; not waited for again. */
    private var notReady: RemotePlayer? = null

    suspend fun apply(decision: RemoteDecision, wanted: () -> Boolean = { true }): IncomingResult = when (decision) {
        is RemoteDecision.Reject -> IncomingResult.Rejected(decision.reason)
        is RemoteDecision.Accept -> run(decision.command, wanted)
    }

    private suspend fun run(command: RemoteCommand, wanted: () -> Boolean): IncomingResult {
        fun ignored(reason: IgnoreReason) = IncomingResult.Ignored(command, reason)

        /** Checked again after every wait: withdrawn, cancelled or another account. */
        suspend fun stillAllowed(): IgnoreReason? = when {
            !currentCoroutineContext().isActive || !wanted() -> IgnoreReason.CANCELLED
            !host.isCurrent(session) -> IgnoreReason.NOT_SIGNED_IN
            else -> null
        }
        stillAllowed()?.let { return ignored(it) }
        when (command) {
            is RemoteCommand.Play -> {
                val item = runCatchingCancellable { host.loadItem(session, command.itemId) }.getOrNull()
                    ?: return ignored(stillAllowed() ?: IgnoreReason.NOT_FOUND)
                if (item.kind !in PLAYABLE) return ignored(IgnoreReason.NOT_PLAYABLE)
                // Receiving may have been switched off, a newer command may have come in or the
                // account may have changed while the item loaded.
                stillAllowed()?.let { return ignored(it) }
                notReady = null
                host.play(session, item, command.startSeconds)
            }
            RemoteCommand.Stop -> {
                // Also closes a player that is still opening, so a start is never left running.
                if (!host.playerOpen(session)) return ignored(IgnoreReason.NO_PLAYER)
                host.closePlayer(session)
            }
            else -> {
                val waiting = host.player(session) ?: return ignored(IgnoreReason.NO_PLAYER)
                val ready = waiting.awaitReady(if (waiting === notReady) 0 else readyTimeoutMillis)
                if (!ready) {
                    notReady = waiting
                    return ignored(stillAllowed() ?: IgnoreReason.NOT_READY)
                }
                if (notReady === waiting) notReady = null
                // The page may have closed or the account changed while waiting.
                stillAllowed()?.let { return ignored(it) }
                val player = host.player(session) ?: return ignored(IgnoreReason.NO_PLAYER)
                when (command) {
                    RemoteCommand.Pause -> player.setPaused(true)
                    RemoteCommand.Resume -> player.setPaused(false)
                    RemoteCommand.TogglePause -> player.togglePause()
                    is RemoteCommand.Seek -> player.seekTo(command.seconds)
                    RemoteCommand.Rewind -> player.rewind()
                    RemoteCommand.FastForward -> player.fastForward()
                    RemoteCommand.Next -> if (!player.next()) return ignored(IgnoreReason.NO_NEXT)
                    RemoteCommand.Previous -> if (!player.previous()) return ignored(IgnoreReason.NO_PREVIOUS)
                    is RemoteCommand.Play, RemoteCommand.Stop -> Unit
                }
            }
        }
        return IncomingResult.Done(command)
    }

    companion object {
        /** What the PC player can play; series, seasons and folders need a choice first. */
        val PLAYABLE = setOf(ItemKind.MOVIE, ItemKind.EPISODE, ItemKind.VIDEO, ItemKind.MUSIC_VIDEO)
    }
}
