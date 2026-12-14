package app.chilifin.shared.browse

import app.chilifin.shared.auth.Session
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import kotlin.random.Random

/**
 * Where a [PlayQueue] came from. Playlists and mixed collections can hold the same video twice and
 * start every move from the beginning; series lists resume each episode normally, and offline
 * series lists only hold local downloads.
 */
enum class PlayQueueKind {
    PLAYLIST,
    SERIES,
    OFFLINE_SERIES,
}

/**
 * One position of a [PlayQueue]. [key] tells two positions with the same video apart (a playlist
 * entry id, otherwise a key unique within the list).
 */
data class QueueEntry(val key: String, val item: MediaItem)

fun PlaylistEntry.toQueueEntry(): QueueEntry = QueueEntry(key, item)

/**
 * A fixed list of videos the player plays one after the other, and the position being played.
 * The player moves with [next] and [previous]; both are null at the ends, so the last video
 * never jumps back to the first and the first never jumps to the last, in whatever order the
 * list was built (original, by title, reversed or shuffled).
 *
 * The position is an index, not a video id: a playlist may hold the same video twice, and both
 * entries play. [accountKey] is the account the queue was built for ([Session.key]); a
 * player must not use the queue for another account.
 */
data class PlayQueue(
    val accountKey: String,
    val entries: List<QueueEntry>,
    val index: Int,
    val kind: PlayQueueKind = PlayQueueKind.PLAYLIST,
) {
    init {
        require(entries.isNotEmpty()) { "empty queue" }
        require(index in entries.indices) { "index $index outside 0..${entries.lastIndex}" }
        require(entries.all { it.item.isPlayable }) { "queue holds an item that cannot be played" }
    }

    val current: QueueEntry get() = entries[index]
    val item: MediaItem get() = current.item
    val size: Int get() = entries.size

    /** Playlists and shuffled collections start each occurrence at 0; series resume normally. */
    val isPlaylist: Boolean get() = kind == PlayQueueKind.PLAYLIST

    /** Local downloads only; never accepted by an online player and never backed by network streams. */
    val isOffline: Boolean get() = kind == PlayQueueKind.OFFLINE_SERIES

    val isSeries: Boolean get() = kind == PlayQueueKind.SERIES || kind == PlayQueueKind.OFFLINE_SERIES

    val hasNext: Boolean get() = index < entries.lastIndex
    val hasPrevious: Boolean get() = index > 0

    /** The video after the current one, null at the end. */
    val nextItem: MediaItem? get() = entries.getOrNull(index + 1)?.item

    /** The video before the current one, null at the start. */
    val previousItem: MediaItem? get() = entries.getOrNull(index - 1)?.item

    fun next(): PlayQueue? = if (hasNext) copy(index = index + 1) else null
    fun previous(): PlayQueue? = if (hasPrevious) copy(index = index - 1) else null

    /** Moves to another position in this list; null for the current position or outside the list. */
    fun select(targetIndex: Int): PlayQueue? =
        if (targetIndex in entries.indices && targetIndex != index) copy(index = targetIndex) else null

    /** Whether the queue was built for the account of [session]. */
    fun belongsTo(session: Session?): Boolean = session != null && session.key == accountKey

    /**
     * The same queue with the confirmed state of one video (watched, position) wherever it
     * appears, so a later position starts from what the server now knows.
     */
    fun updateItem(itemId: String, transform: (MediaItem) -> MediaItem): PlayQueue =
        copy(entries = entries.map { if (it.item.id == itemId) it.copy(item = transform(it.item)) else it })

    companion object {
        /**
         * A queue of the playable entries of [visible] in their visible order, starting at the
         * entry with [startKey]; null when that entry cannot be played or is not there.
         */
        fun startingAt(accountKey: String, visible: List<QueueEntry>, startKey: String): PlayQueue? {
            val playable = visible.filter { it.item.isPlayable }
            val index = playable.indexOfFirst { it.key == startKey }
            if (index < 0) return null
            return PlayQueue(accountKey, playable, index)
        }

        /** A queue of the playable entries of [visible] from the first one; null if none can be played. */
        fun fromStart(accountKey: String, visible: List<QueueEntry>): PlayQueue? {
            val playable = visible.filter { it.item.isPlayable }
            if (playable.isEmpty()) return null
            return PlayQueue(accountKey, playable, 0)
        }

        /** The playable entries of [visible] in random order; null if none can be played. */
        fun shuffled(accountKey: String, visible: List<QueueEntry>, random: Random = Random.Default): PlayQueue? {
            val playable = visible.filter { it.item.isPlayable }
            if (playable.isEmpty()) return null
            return PlayQueue(accountKey, playable.shuffled(random), 0)
        }

        /**
         * A series episode list positioned at [currentItemId]; null when [currentItemId] is not
         * among the playable episodes of [episodes].
         */
        fun series(
            accountKey: String,
            episodes: List<MediaItem>,
            currentItemId: String,
            offline: Boolean = false,
        ): PlayQueue? {
            val playable = episodes.filter { it.kind == ItemKind.EPISODE && it.isPlayable }
            val index = playable.indexOfFirst { it.id.equals(currentItemId, ignoreCase = true) }
            if (index < 0) return null
            val kind = if (offline) PlayQueueKind.OFFLINE_SERIES else PlayQueueKind.SERIES
            val entries = playable.mapIndexed { i, ep -> QueueEntry("#$i:${ep.id}", ep) }
            return PlayQueue(accountKey, entries, index, kind)
        }
    }
}
