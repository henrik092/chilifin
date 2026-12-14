package app.chilifin.shared.remote

import org.jellyfin.sdk.model.UUID
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.SessionInfoDto

/**
 * One session of the signed-in account that can be controlled: a concrete app on a device. Commands
 * only ever go to [sessionId]; if that session goes away or no longer belongs to the account,
 * nothing is sent (no fallback to another session of the same device). Holds no address, endpoint
 * or token, so it is safe to show and keep in UI state.
 */
data class RemoteTarget(
    val sessionId: String,
    val deviceId: String,
    val name: String,
)

/** Readable name of a target, e.g. "ChiliFin – Fire TV". */
fun remoteTargetName(client: String?, device: String?): String {
    val c = client?.trim().orEmpty()
    val d = device?.trim().orEmpty()
    return when {
        c.isNotEmpty() && d.isNotEmpty() -> "$c – $d"
        d.isNotEmpty() -> d
        c.isNotEmpty() -> c
        else -> "?"
    }
}

/**
 * Whether [session] can receive remote commands from this device signed in as [userId]:
 *
 * - it belongs to the same account (an admin may see other users' sessions; they are never
 *   offered, so accounts stay strictly apart),
 * - it is not this device itself ([ownDeviceId], the account's own device id),
 * - the server reports it as remote- and media-controllable and active right now (only while the
 *   client there holds its websocket), and it plays video.
 */
fun isRemoteTarget(session: SessionInfoDto, userId: UUID, ownDeviceId: String?): Boolean {
    val device = session.deviceId
    return session.id != null &&
        !device.isNullOrBlank() &&
        device != ownDeviceId &&
        session.userId == userId &&
        session.isActive &&
        session.supportsMediaControl &&
        session.supportsRemoteControl &&
        MediaType.VIDEO in session.playableMediaTypes.orEmpty()
}

/**
 * The suitable sessions, sorted by name. Sessions on the same device with the same name cannot be
 * told apart, so only the most recently active one of those is offered; different apps on one
 * device (e.g. two clients sharing a device id) are listed separately.
 */
fun remoteTargets(sessions: List<SessionInfoDto>, userId: UUID, ownDeviceId: String?): List<RemoteTarget> =
    sessions
        .filter { isRemoteTarget(it, userId, ownDeviceId) }
        .map { it to RemoteTarget(it.id!!, it.deviceId!!, remoteTargetName(it.client, it.deviceName)) }
        .groupBy { (_, t) -> t.deviceId to t.name }
        .map { (_, list) -> list.maxBy { (s, _) -> activity(s) }.second }
        .sortedWith(compareBy({ it.name.lowercase() }, { it.sessionId }))

/**
 * The session of [target] if it is still a suitable target of the account [userId]: same session
 * id and device, same account, controllable. Null if it went away, signed out or another account
 * signed in there.
 */
fun remoteSessionOf(
    sessions: List<SessionInfoDto>,
    target: RemoteTarget,
    userId: UUID,
    ownDeviceId: String?,
): SessionInfoDto? =
    sessions.firstOrNull { it.id == target.sessionId && it.deviceId == target.deviceId && isRemoteTarget(it, userId, ownDeviceId) }

// ISO date-time strings of the same server compare in time order; keeps commonMain free of java.time.
private fun activity(session: SessionInfoDto): String = session.lastActivityDate.toString()
