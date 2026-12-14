package app.chilifin.shared.offline

import app.chilifin.shared.auth.Session
import app.chilifin.shared.runCatchingCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** One activation's progress sync. Only the newest request number matters, but every title must be kept. */
internal class OfflineSync(
    private val session: Session,
    private val journal: OfflineProgressJournal,
    private val store: OfflineAccountStore,
) {
    private val requested = MutableStateFlow(0L)
    private val completed = MutableStateFlow(0L)
    private val items = mutableSetOf<String>()
    private var refreshFinished = false

    fun request(itemId: String? = null, refreshAll: Boolean = false): Long = synchronized(items) {
        if (itemId != null) items += itemId.lowercase()
        if (refreshAll) refreshFinished = true
        ++requested.value
    }

    /** A manual caller waits only for its own request. Tests can also wait for later requests. */
    suspend fun await(request: Long? = null) {
        completed.first { it >= (request ?: requested.value) }
    }

    fun close() {
        completed.value = Long.MAX_VALUE
    }

    /** Both collectors belong to the activation and stop with it. Never hold the lock over I/O. */
    suspend fun run(bundleMs: Long, log: (String) -> Unit, recount: () -> Unit): Nothing = coroutineScope {
        // Keep showing new pending positions even while a previous run is waiting for the server.
        launch { requested.collect { recount() } }
        requested.collect { signal ->
            if (signal <= completed.value) return@collect
            delay(bundleMs)
            val (number, ids, refresh) = synchronized(items) {
                Triple(requested.value, items.toSet(), refreshFinished).also {
                    items.clear()
                    refreshFinished = false
                }
            }
            withTimeoutOrNull(120_000L) {
                runCatchingCancellable {
                    val finished = if (refresh) {
                        val individual = ids + journal.pending().map { it.itemId.lowercase() }
                        store.entries().filter { it.isDone && it.itemId.lowercase() !in individual }.map { it.itemId }
                    } else emptyList()
                    journal.sync(session.api, session.userId, ids)
                    if (finished.isNotEmpty()) journal.refreshDownloaded(session.api, session.userId, finished)
                }
            } ?: log("progress sync did not finish")
            runCatchingCancellable { journal.prune(store.entries().map { it.itemId }.toSet()) }
            recount()
            completed.update { maxOf(it, number) }
        }
    }
}
