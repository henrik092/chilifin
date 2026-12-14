package app.chilifin.desktop.player

import app.chilifin.shared.auth.Session
import app.chilifin.shared.browse.PlayQueue
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/** Whether [this] queue belongs to [session], starts at [item] and matches the player's offline mode. */
internal fun PlayQueue.isAcceptedBy(session: Session?, item: MediaItem, offline: Boolean): Boolean =
    belongsTo(session) && this.item.id.equals(item.id, ignoreCase = true) && isOffline == offline

/** Parameters for moving the player to another entry in a queue or series list. */
internal data class QueueMove(
    val item: MediaItem,
    val queue: PlayQueue?,
    val startSeconds: Double?,
    val carryTracks: Boolean,
    val automaticEpisode: Boolean,
)

/**
 * Computes how moving from [current] to [targetItem] in [targetQueue] starts playback:
 * playlists and shuffled collections start each occurrence from 0 (even duplicates), while online
 * and offline series lists resume each episode normally like the web player.
 */
internal fun planQueueMove(
    current: MediaItem?,
    targetItem: MediaItem,
    targetQueue: PlayQueue?,
    automatic: Boolean,
): QueueMove {
    val inPlaylist = targetQueue?.isPlaylist == true
    val linked = linkedEpisodes(current, targetItem, inPlaylist)
    return QueueMove(
        item = targetItem,
        queue = targetQueue,
        startSeconds = if (inPlaylist) 0.0 else null,
        carryTracks = linked,
        automaticEpisode = automatic && linked,
    )
}

/**
 * Validates a click on entry [index] of [shown]: it must match the exact list still on screen,
 * the signed-in account, the player's offline mode and a different position (so duplicate titles in
 * playlists can still be chosen by their own position).
 */
internal fun pickQueueTarget(
    currentQueue: PlayQueue?,
    shown: PlayQueue,
    index: Int,
    session: Session?,
    offline: Boolean,
): PlayQueue? {
    if (currentQueue !== shown || !shown.belongsTo(session) || shown.isOffline != offline) return null
    return shown.select(index)
}

/**
 * Loads the episode list for a normal series playback (online or from local downloads) without
 * blocking the start of playback. Every [begin] invalidates in-flight lookups with a new token, so
 * a late answer after a title change, playlist switch, account change or shutdown is dropped.
 */
internal class EpisodeQueueLoader(
    private val scope: CoroutineScope,
    private val session: Session?,
    private val offline: Boolean,
    private val loadOnline: suspend (Session, MediaItem) -> PlayQueue?,
    private val loadOffline: suspend (Session, MediaItem) -> PlayQueue?,
    private val isActiveSession: () -> Boolean = { true },
) {
    private val token = AtomicLong(0L)
    @Volatile private var closed = false
    private var job: Job? = null

    val currentToken: Long get() = token.get()

    /** Starts a new title or local playback and cancels any in-flight episode lookup. */
    fun begin(): Long {
        val next = token.incrementAndGet()
        job?.cancel()
        job = null
        return next
    }

    /** Stops all episode lookups permanently when the player closes. */
    fun close() {
        closed = true
        token.incrementAndGet()
        job?.cancel()
        job = null
    }

    fun isCurrent(playToken: Long): Boolean = !closed && token.get() == playToken && isActiveSession()

    /**
     * Loads the episode list for [item] under [playToken]. [apply] is only called when [playToken]
     * is still current and [close] was not called; [apply] also receives a live currency check to
     * guard atomic UI updates against a concurrent [begin] or account switch.
     */
    fun load(
        item: MediaItem,
        playToken: Long,
        apply: (queue: PlayQueue?, isCurrent: () -> Boolean) -> Unit,
    ) {
        if (!isCurrent(playToken) || item.kind != ItemKind.EPISODE) return
        val active = session ?: return
        job?.cancel()
        job = scope.launch {
            val queue = runCatchingCancellable {
                if (offline) loadOffline(active, item) else loadOnline(active, item)
            }.getOrNull()
            val valid = queue?.takeIf {
                it.isAcceptedBy(active, item, offline) && isActiveSession()
            }
            if (!isCurrent(playToken)) return@launch
            apply(valid) { isCurrent(playToken) }
        }
    }
}
