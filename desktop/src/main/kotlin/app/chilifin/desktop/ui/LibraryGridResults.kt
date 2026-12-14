package app.chilifin.desktop.ui

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.chilifin.shared.browse.LibraryQuery
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.model.Page
import app.chilifin.shared.runCatchingCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One result set and scroll position for one query. Accessed by the UI thread. */
internal class LibraryGridResults(val query: LibraryQuery = LibraryQuery()) {
    val grid = LazyGridState()
    var items by mutableStateOf<List<MediaItem>>(emptyList())
        private set
    var total by mutableIntStateOf(-1)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    var retryAttempt by mutableIntStateOf(0)
        private set

    private val requestLock = Mutex()
    private var loadedTick: Int? = null
    private var nextIndex = 0
    private var serverTotal = 0
    private var hidden = 0

    fun retry() {
        retryAttempt++
    }

    suspend fun load(
        refreshTick: Int,
        awaitMore: suspend () -> Unit,
        fetch: suspend (start: Int, limit: Int) -> Page<MediaItem>,
    ) = requestLock.withLock {
        if (loadedTick != refreshTick) {
            // Membership and ordering can change after viewing or favoriting an item.
            // Replace the loaded prefix together so subsequent offsets still match the server.
            // Bound individual requests even after scrolling through a large library. Keep the
            // previous list intact until the whole replacement has loaded successfully.
            val replacement = mutableListOf<MediaItem>()
            var count: Int
            var consumed = 0
            do {
                val limit = (nextIndex - consumed).coerceIn(PAGE_SIZE, REFRESH_LIMIT)
                val page = request(consumed, limit, fetch) ?: return@withLock
                replacement.addAll(page.items)
                count = page.totalCount
                consumed += page.consumed
            } while (consumed < nextIndex && consumed < count)
            items = replacement.distinctBy { it.id }
            nextIndex = consumed
            serverTotal = count
            hidden = consumed - replacement.size
            total = (count - hidden).coerceAtLeast(items.size)
            loadedTick = refreshTick
        }
        val knownIds = items.mapTo(mutableSetOf()) { it.id }
        while (nextIndex < serverTotal) {
            // A whole page of non-video playlists leaves no visible tile to scroll to.
            if (error == null && items.isNotEmpty()) awaitMore()
            val page = request(nextIndex, PAGE_SIZE, fetch) ?: break
            items = items + page.items.filter { knownIds.add(it.id) }
            // A server-side insertion can repeat a tile. Offsets still count all returned rows.
            nextIndex += page.consumed
            serverTotal = page.totalCount
            hidden += page.consumed - page.items.size
            total = (serverTotal - hidden).coerceAtLeast(items.size)
        }
    }

    private suspend fun request(
        start: Int,
        limit: Int,
        fetch: suspend (Int, Int) -> Page<MediaItem>,
    ): Page<MediaItem>? {
        loading = true
        error = null
        return try {
            runCatchingCancellable {
                val page = fetch(start, limit)
                currentCoroutineContext().ensureActive()
                check(page.consumed > 0 || start >= page.totalCount) { "Jellyfin returned an incomplete library page" }
                page
            }.onFailure { error = it }.getOrNull()
        } finally {
            loading = false
        }
    }

    private companion object {
        const val PAGE_SIZE = 60
        const val REFRESH_LIMIT = 4 * PAGE_SIZE
    }
}
