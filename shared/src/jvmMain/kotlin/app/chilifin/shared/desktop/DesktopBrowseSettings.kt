package app.chilifin.shared.desktop

import app.chilifin.player.browse.LibraryFilter
import app.chilifin.player.browse.LibraryRules
import app.chilifin.player.browse.LibraryScope
import app.chilifin.shared.browse.BrowseService
import app.chilifin.shared.browse.LibraryQuery
import app.chilifin.shared.runCatchingCancellable
import app.chilifin.shared.store.BrowseSettings
import app.chilifin.shared.store.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Window lifetime. The UI can immediately reopen the same grid, even before the writer
 * catches up. Persist all changed accounts in one atomic settings update. A slow write
 * may finish after a switch, but it never replaces the next account or a newer selection.
 */
class DesktopBrowseSettings(private val store: SettingsStore, scope: CoroutineScope) {
    private val saved = runCatchingCancellable { store.loadSettings()?.browsing }.getOrNull().orEmpty().toMutableMap()
    private val pending = mutableMapOf<String, BrowseSettings>()
    private val writer = Mutex()
    private val requests = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch { for (request in requests) flush() }
    }

    @Synchronized
    fun current(owner: String): BrowseSettings = saved[owner] ?: BrowseSettings()

    fun query(owner: String, id: String, type: LibraryScope): LibraryQuery {
        val raw = current(owner).filters[id] ?: return LibraryQuery()
        return LibraryQuery(LibraryRules.clean(LibraryFilter.of(raw), type, BrowseService.OPENABLE_KINDS))
    }

    fun select(owner: String, id: String, query: LibraryQuery) {
        val values = query.filter.toMap().mapValues { it.value.toString() }
        update(owner) { old ->
            val filters = if (query == LibraryQuery()) old.filters - id else old.filters + (id to values)
            old.copy(filters = filters)
        }
    }

    fun home(owner: String, order: List<String>, hidden: List<String>) {
        update(owner) { it.copy(homeOrder = order.distinct(), hiddenRows = hidden.distinct()) }
    }

    @Synchronized
    private fun update(owner: String, edit: (BrowseSettings) -> BrowseSettings) {
        val old = current(owner)
        val next = edit(old)
        if (next == old) return
        saved[owner] = next
        pending[owner] = next
        requests.trySend(Unit)
    }

    /** Also called during shutdown. Keep a failed batch for the next change or close. */
    suspend fun flush() = writer.withLock {
        val batch = synchronized(this) { pending.toMap() }
        if (batch.isEmpty()) return@withLock
        runCatchingCancellable {
            store.updateSettings { settings -> settings.copy(browsing = settings.browsing + batch) }
        }.onSuccess {
            synchronized(this) {
                for ((owner, value) in batch) if (pending[owner] === value) pending.remove(owner)
            }
        }.onFailure { System.err.println("Could not save library choices.") }
        Unit
    }
}
