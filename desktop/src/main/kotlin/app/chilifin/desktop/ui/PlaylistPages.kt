package app.chilifin.desktop.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.chilifin.shared.browse.CollectionPlayback
import app.chilifin.shared.browse.LibraryQuery
import app.chilifin.shared.browse.PlayQueue
import app.chilifin.shared.browse.PlaylistAccess
import app.chilifin.shared.browse.PlaylistEntry
import app.chilifin.shared.browse.PlaylistFailure
import app.chilifin.shared.browse.PlaylistOrder
import app.chilifin.player.browse.PlaylistMoves
import app.chilifin.shared.browse.PlaylistService
import app.chilifin.shared.browse.cleanPlaylistName
import app.chilifin.shared.browse.playlistFailureOf
import app.chilifin.shared.browse.toQueueEntry
import app.chilifin.shared.browse.visibleEntries
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.runCatchingCancellable
import kotlin.random.Random

/** The last result of a playlist action, shown as one line until the next action. */
sealed interface PlaylistNotice {
    data class Added(val title: String, val playlist: String) : PlaylistNotice
    data class Created(val playlist: String) : PlaylistNotice
    data class Removed(val title: String) : PlaylistNotice
    data class Failed(val failure: PlaylistFailure) : PlaylistNotice
    data object ReadOnly : PlaylistNotice
    data object NameInvalid : PlaylistNotice
    data object NothingToPlay : PlaylistNotice
}

/** The user's video playlists (PlaylistService.videoPlaylists), with "New playlist". */
class PlaylistsPage internal constructor(
    val service: PlaylistService,
    tab: Tab,
    internal val actions: PlaylistActions,
) : Page(tab) {
    val playlists = Loader { service.videoPlaylists() }
    val list = LazyListState()

    /** The name field of "New playlist" is open. */
    var creating by mutableStateOf(false)
    var newName by mutableStateOf("")

    /** Grows when the list must be read again (after a change). */
    var reloads by mutableIntStateOf(0)
        internal set
}

/**
 * One playlist: its entries in the playlist's order, a filter and a view order. Filter and order
 * change only what is shown and played; the playlist on the server keeps its order.
 */
class PlaylistPage internal constructor(
    val playlistId: String,
    val name: String,
    val service: PlaylistService,
    tab: Tab,
    internal val actions: PlaylistActions,
) : Page(tab) {
    val entries = Loader { service.entries(playlistId) }
    val access = Loader { service.access(playlistId) }
    val list = LazyListState()
    var filter by mutableStateOf("")
    var order by mutableStateOf(PlaylistOrder.ORIGINAL)

    /** The entry whose removal waits for the user's confirmation. */
    var confirmRemove by mutableStateOf<PlaylistEntry?>(null)

    var reloads by mutableIntStateOf(0)
        internal set

    val accountKey: String get() = service.owner.key

    /** Adding and removing are offered: the server did not say the playlist is read only. */
    val mayChange: Boolean get() = access.value?.mayChange ?: true

    internal fun destination(entry: PlaylistEntry, delta: Int): Int? {
        val all = entries.value ?: return null
        if (entry.entryId == null || access.value !in setOf(PlaylistAccess.OWNER, PlaylistAccess.EDITOR)) return null
        return PlaylistMoves.destination(all.indexOf(entry), delta, all.size, order == PlaylistOrder.ORIGINAL, filter)
    }

    /** What the page shows, in the chosen order. */
    fun visible(): List<PlaylistEntry> = visibleEntries(entries.value.orEmpty(), filter, order)

    /** Position (1-based) of each entry in the playlist's own order, also when sorted or filtered. */
    fun positions(): Map<String, Int> = entries.value.orEmpty().withIndex().associate { (i, e) -> e.key to i + 1 }

    /** How often the video of [entry] is in the playlist. */
    fun copiesOf(entry: PlaylistEntry): Int = entries.value.orEmpty().count { it.item.id == entry.item.id }

    /** The shown, playable entries from [entry] on; null when it cannot be played. */
    fun queueFrom(entry: PlaylistEntry): PlayQueue? =
        PlayQueue.startingAt(accountKey, visible().map { it.toQueueEntry() }, entry.key)

    /** The shown, playable entries from the first one. */
    fun queueAll(): PlayQueue? = PlayQueue.fromStart(accountKey, visible().map { it.toQueueEntry() })

    /** The shown, playable entries in random order. */
    fun queueShuffled(random: Random = Random.Default): PlayQueue? =
        PlayQueue.shuffled(accountKey, visible().map { it.toQueueEntry() }, random)
}

/**
 * Playlist changes of one signed-in account, each started by one click and confirmed by the
 * server before the page shows it:
 *
 * - One change at a time per page or dialog ([busy]); clicks while it runs are ignored, so a
 *   double click cannot add or remove twice.
 * - Removal takes exactly one entry id. A read-only playlist sends nothing ([PlaylistNotice.ReadOnly]);
 *   before adding, the playlist's access is checked first.
 * - After every change, also an uncertain one, the page reads the list again. A confirmed removal
 *   is applied at once through [Loader.updateValue], so an older read cannot bring it back.
 * - When the account changed in the meantime ([isCurrent] false) a late answer is dropped.
 *
 * [runInBackground] must not be cancelled with the page; results reach Compose state through
 * [onUiThread].
 */
internal class PlaylistActions(
    val service: PlaylistService,
    private val runInBackground: (suspend () -> Unit) -> Unit,
    private val onUiThread: (() -> Unit) -> Unit,
    private val isCurrent: () -> Boolean,
) {
    var busy by mutableStateOf(false)
        private set
    var notice by mutableStateOf<PlaylistNotice?>(null)

    private fun <T> launch(work: suspend () -> T, settle: (Result<T>?) -> Unit): Boolean {
        if (busy || !isCurrent()) return false
        busy = true
        notice = null
        runInBackground {
            var result: Result<T>? = null
            try {
                result = runCatchingCancellable { work() }
            } finally {
                val completed = result
                onUiThread {
                    busy = false
                    if (isCurrent()) settle(completed)
                }
            }
        }
        return true
    }

    fun move(page: PlaylistPage, entry: PlaylistEntry, delta: Int): Boolean {
        if (page.service !== service) return false
        val target = page.destination(entry, delta) ?: return false
        val before = page.entries.value ?: return false
        return launch({ service.moveEntry(page.playlistId, checkNotNull(entry.entryId), target) }) { result ->
            if (result?.isSuccess == true) {
                page.entries.updateValue { list ->
                    if (list != before) list else list.toMutableList().apply { remove(entry); add(target, entry) }
                }
            } else if (result != null) {
                val failure = playlistFailureOf(result.exceptionOrNull()!!)
                notice = PlaylistNotice.Failed(failure)
                if (failure == PlaylistFailure.FORBIDDEN) page.access.updateValue { PlaylistAccess.READ_ONLY }
            }
            page.reloads++
        }
    }

    /** Removes the single entry [entry] from [page], after the user confirmed it. */
    fun remove(page: PlaylistPage, entry: PlaylistEntry): Boolean {
        val entryId = entry.entryId ?: return false
        if (page.service !== service || page.entries.value?.contains(entry) != true) return false
        if (!page.mayChange) {
            notice = PlaylistNotice.ReadOnly
            return false
        }
        return launch({ service.removeEntry(page.playlistId, entryId) }) { r ->
            when {
                r == null -> Unit
                r.isSuccess -> {
                    page.entries.updateValue { list -> list.filterNot { it.key == entry.key } }
                    notice = PlaylistNotice.Removed(entry.item.name)
                }
                else -> {
                    val failure = playlistFailureOf(r.exceptionOrNull()!!)
                    notice = PlaylistNotice.Failed(failure)
                    if (failure == PlaylistFailure.FORBIDDEN) page.access.updateValue { PlaylistAccess.READ_ONLY }
                }
            }
            page.reloads++
        }
    }

    /**
     * Creates a playlist named [name], with [item] as its first entry when given. [onCreated]
     * gets the new id once the server confirmed it.
     */
    fun create(name: String, item: MediaItem? = null, onCreated: (id: String, name: String) -> Unit = { _, _ -> }): Boolean {
        val clean = cleanPlaylistName(name)
        if (clean == null) {
            notice = PlaylistNotice.NameInvalid
            return false
        }
        return launch({ service.create(clean, listOfNotNull(item?.id)) }) { r ->
            val id = r?.getOrNull()
            notice = when {
                id != null && item != null -> PlaylistNotice.Added(item.name, clean)
                id != null -> PlaylistNotice.Created(clean)
                r == null -> null
                else -> PlaylistNotice.Failed(playlistFailureOf(r.exceptionOrNull()!!))
            }
            if (id != null) onCreated(id, clean)
        }
    }

    /** Appends [item] to [playlist] if the user may change it. [onAdded] runs after the server confirmed. */
    fun add(playlist: MediaItem, item: MediaItem, onAdded: () -> Unit = {}): Boolean =
        launch({
            if (!service.access(playlist.id).mayChange) {
                false
            } else {
                service.add(playlist.id, listOf(item.id))
                true
            }
        }) { r ->
            notice = when {
                r == null -> null
                r.getOrNull() == true -> PlaylistNotice.Added(item.name, playlist.name)
                r.isSuccess -> PlaylistNotice.ReadOnly
                else -> PlaylistNotice.Failed(playlistFailureOf(r.exceptionOrNull()!!))
            }
            if (r?.getOrNull() == true) onAdded()
        }
}

/**
 * "Shuffle" of a collection: reads its videos once per click and hands a shuffled queue to
 * [play]. A click while it reads is ignored; a late answer for another account is dropped.
 */
internal class CollectionShuffle(
    private val playback: CollectionPlayback,
    private val runInBackground: (suspend () -> Unit) -> Unit,
    private val onUiThread: (() -> Unit) -> Unit,
    private val isCurrent: () -> Boolean,
    private val random: Random = Random.Default,
) {
    var busy by mutableStateOf(false)
        private set
    var notice by mutableStateOf<PlaylistNotice?>(null)

    fun start(collectionId: String, query: LibraryQuery = LibraryQuery(), play: (PlayQueue) -> Unit): Boolean {
        if (busy || !isCurrent()) return false
        busy = true
        notice = null
        runInBackground {
            var result: Result<PlayQueue?>? = null
            try {
                result = runCatchingCancellable { playback.shuffledQueue(playback.videos(collectionId, query = query), random) }
            } finally {
                val completed = result
                onUiThread {
                    busy = false
                    if (!isCurrent() || completed == null) return@onUiThread
                    val queue = completed.getOrNull()
                    notice = when {
                        completed.isFailure -> PlaylistNotice.Failed(PlaylistFailure.OTHER)
                        queue == null -> PlaylistNotice.NothingToPlay
                        else -> null
                    }
                    if (queue != null) play(queue)
                }
            }
        }
        return true
    }
}

private fun AppState.uiThread(block: () -> Unit) = javax.swing.SwingUtilities.invokeLater(block)

internal fun AppState.playlistActions(service: PlaylistService) = PlaylistActions(
    service = service,
    runInBackground = { block -> background(block) },
    onUiThread = { block -> uiThread(block) },
    isCurrent = { session === service.owner },
)

internal fun AppState.collectionShuffle(playback: CollectionPlayback) = CollectionShuffle(
    playback = playback,
    runInBackground = { block -> background(block) },
    onUiThread = { block -> uiThread(block) },
    isCurrent = { session === playback.owner },
)

/** Opens the list of the user's video playlists in the current tab. */
fun AppState.openPlaylists() {
    val s = session ?: return
    val service = PlaylistService(s)
    push(PlaylistsPage(service, currentTab, playlistActions(service)))
}

/** Opens playlist [id] named [name] in the current tab. */
fun AppState.openPlaylist(id: String, name: String) {
    val s = session ?: return
    val service = PlaylistService(s)
    push(PlaylistPage(id, name, service, currentTab, playlistActions(service)))
}

/** Opens [playlist] (an item of kind PLAYLIST, e.g. from search or favorites). */
fun AppState.openPlaylist(playlist: MediaItem) = openPlaylist(playlist.id, playlist.name)

/**
 * Hands [queue] to the player only while its account is still signed in; [play] is the
 * integration point (e.g. `AppState.playQueue`).
 */
fun AppState.playQueueIfCurrent(queue: PlayQueue?, play: (PlayQueue) -> Unit): Boolean {
    if (queue == null || !queue.belongsTo(session)) return false
    play(queue)
    return true
}
