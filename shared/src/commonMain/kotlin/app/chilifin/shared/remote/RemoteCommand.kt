package app.chilifin.shared.remote

import app.chilifin.shared.model.TICKS_PER_SECOND
import org.jellyfin.sdk.model.UUID
import org.jellyfin.sdk.model.api.PlayCommand
import org.jellyfin.sdk.model.api.PlayRequest
import org.jellyfin.sdk.model.api.PlaystateCommand
import org.jellyfin.sdk.model.api.PlaystateRequest
import org.jellyfin.sdk.model.serializer.toUUID
import org.jellyfin.sdk.model.serializer.toUUIDOrNull

/** Jellyfin's empty id: no controlling user. */
private val NO_USER: UUID = "00000000-0000-0000-0000-000000000000".toUUID()

/** A remote command, reduced to what ChiliFin's players can do. Carries no URL or token. */
sealed interface RemoteCommand {
    /** Start [itemId] at [startSeconds] (0 = from the start). */
    data class Play(val itemId: String, val startSeconds: Double) : RemoteCommand
    data object Pause : RemoteCommand
    data object Resume : RemoteCommand
    data object TogglePause : RemoteCommand
    data object Stop : RemoteCommand
    data class Seek(val seconds: Double) : RemoteCommand

    /** Jump back by the account's "back" seconds. */
    data object Rewind : RemoteCommand

    /** Jump ahead by the account's "forward" seconds. */
    data object FastForward : RemoteCommand
    data object Next : RemoteCommand
    data object Previous : RemoteCommand
}

/** Why an incoming command was not accepted. */
enum class RemoteRejection {
    /** Sent by another account (a server admin can control other users' sessions). */
    FOREIGN_CONTROLLER,

    /** "Play" without a sender: never starts playback (see [decideRemote]). */
    UNKNOWN_CONTROLLER,

    /** A command ChiliFin does not support (queue, shuffle, volume ...) or a malformed one. */
    UNSUPPORTED,
}

sealed interface RemoteDecision {
    data class Accept(val command: RemoteCommand) : RemoteDecision
    data class Reject(val reason: RemoteRejection) : RemoteDecision
}

/**
 * Checks and translates Jellyfin's "Play" message for the account [ownUserId].
 *
 * Sender check: Jellyfin fills `ControllingUserId` from the sending session when the command
 * comes from a signed-in client (web, phone, TV). A different user is rejected. Without a sender
 * (the empty id: a call with an API key, no client session) "Play" is rejected too: starting
 * playback on a PC needs a known sender of the same account.
 *
 * - Only "play now" starts something; queue commands (next, last, instant mix) and shuffle need a
 *   queue the PC player does not have.
 * - With several items the one at `StartIndex` is started; the start position belongs to it.
 * - Media source and track indices are ignored: the PC picks them as for a local start.
 */
fun decideRemote(request: PlayRequest, ownUserId: UUID): RemoteDecision {
    when (request.controllingUserId) {
        ownUserId -> Unit
        NO_USER -> return RemoteDecision.Reject(RemoteRejection.UNKNOWN_CONTROLLER)
        else -> return RemoteDecision.Reject(RemoteRejection.FOREIGN_CONTROLLER)
    }
    if (request.playCommand != PlayCommand.PLAY_NOW) return RemoteDecision.Reject(RemoteRejection.UNSUPPORTED)
    val ids = request.itemIds.orEmpty()
    if (ids.isEmpty()) return RemoteDecision.Reject(RemoteRejection.UNSUPPORTED)
    val index = (request.startIndex ?: 0).coerceIn(0, ids.lastIndex)
    val seconds = (request.startPositionTicks ?: 0L).coerceAtLeast(0L).toDouble() / TICKS_PER_SECOND
    return RemoteDecision.Accept(RemoteCommand.Play(ids[index].toString(), seconds))
}

/**
 * Checks and translates Jellyfin's "Playstate" message for the account [ownUserId].
 *
 * Sender check: a sender of another account is rejected. Jellyfin sends this id as 32 hex digits
 * without dashes; both forms are accepted. A command without a sender (none or the empty id: an
 * API key, no client session) is accepted, as
 * it only controls playback that is already running on this PC and that the user started here.
 * An unreadable sender id counts as a foreign one.
 */
fun decideRemote(request: PlaystateRequest, ownUserId: UUID): RemoteDecision {
    val sender = request.controllingUserId?.trim()?.takeIf { it.isNotEmpty() }?.lowercase()
    if (sender != null && sender.toUUIDOrNull().let { it != ownUserId && it != NO_USER }) {
        return RemoteDecision.Reject(RemoteRejection.FOREIGN_CONTROLLER)
    }
    val command = when (request.command) {
        PlaystateCommand.PAUSE -> RemoteCommand.Pause
        PlaystateCommand.UNPAUSE -> RemoteCommand.Resume
        PlaystateCommand.PLAY_PAUSE -> RemoteCommand.TogglePause
        PlaystateCommand.STOP -> RemoteCommand.Stop
        PlaystateCommand.NEXT_TRACK -> RemoteCommand.Next
        PlaystateCommand.PREVIOUS_TRACK -> RemoteCommand.Previous
        PlaystateCommand.REWIND -> RemoteCommand.Rewind
        PlaystateCommand.FAST_FORWARD -> RemoteCommand.FastForward
        PlaystateCommand.SEEK -> request.seekPositionTicks
            ?.let { RemoteCommand.Seek(it.coerceAtLeast(0L).toDouble() / TICKS_PER_SECOND) }
    } ?: return RemoteDecision.Reject(RemoteRejection.UNSUPPORTED)
    return RemoteDecision.Accept(command)
}
