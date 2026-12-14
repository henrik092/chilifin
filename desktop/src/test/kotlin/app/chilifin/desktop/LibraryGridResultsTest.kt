package app.chilifin.desktop

import app.chilifin.desktop.ui.LibraryGridResults
import app.chilifin.desktop.ui.Page
import app.chilifin.desktop.ui.Tab
import app.chilifin.player.browse.LibraryRules
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.LibraryType
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.model.Page as MediaPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame

class LibraryGridResultsTest {
    private val a = MediaItem("a", "Movie A", ItemKind.MOVIE)
    private val b = MediaItem("b", "Movie B", ItemKind.MOVIE)
    private val c = MediaItem("c", "Movie C", ItemKind.MOVIE)

    @Test
    fun `a late reply cannot replace results after changing filters twice`() = runBlocking {
        val page = Page.Grid("library", "Movies", LibraryType.MOVIES, Tab.LIBRARY)
        val original = page.results
        val pending = CompletableDeferred<MediaPage<MediaItem>>()
        val oldLoad = launch(start = CoroutineStart.UNDISPATCHED) {
            original.load(0, awaitMore = { error("No further page expected") }) { _, _ -> pending.await() }
        }

        page.changeQuery { it.change { f -> f.copy(watched = LibraryRules.UNWATCHED) } }
        page.changeQuery { it.change { f -> f.copy(watched = "") } }
        val current = page.results
        assertNotSame(original.grid, current.grid)
        current.load(0, awaitMore = { error("No further page expected") }) { start, _ ->
            MediaPage(listOf(b), start, 1)
        }
        pending.complete(MediaPage(listOf(a), 0, 1))
        oldLoad.join()

        assertSame(current, page.results)
        assertEquals(listOf(b), page.results.items)
    }

    @Test
    fun `a failed append retries the same offset and duplicate ids still advance it`() = runBlocking {
        val results = LibraryGridResults()
        val offsets = mutableListOf<Int>()
        val unavailable = IllegalStateException("Unavailable")
        val fetch: suspend (Int, Int) -> MediaPage<MediaItem> = { start, _ ->
            offsets += start
            when (start) {
                0 -> MediaPage(listOf(a), start, 3)
                1 -> if (offsets.size == 2) throw unavailable else MediaPage(listOf(a), start, 3)
                2 -> MediaPage(listOf(c), start, 3)
                else -> error("Unexpected offset")
            }
        }

        results.load(0, awaitMore = {}, fetch = fetch)
        assertSame(unavailable, results.error)
        assertEquals(listOf(a), results.items)
        results.retry()
        results.load(0, awaitMore = { check(offsets.last() == 1) }, fetch = fetch)

        assertEquals(listOf(0, 1, 1, 2), offsets)
        assertEquals(listOf(a, c), results.items)
        assertNull(results.error)
    }

    @Test
    fun `a long grid refresh uses bounded pages and never mixes new and old offsets after failure`() = runBlocking {
        val results = LibraryGridResults()
        val original = List(625) { a.copy(id = it.toString()) }
        val updated = original.drop(1)
        val offline = IllegalStateException("Disconnected")
        val offsets = mutableListOf<Int>()
        results.load(0, awaitMore = {}) { start, limit ->
            MediaPage(original.drop(start).take(limit), start, original.size)
        }
        results.load(1, awaitMore = {}) { start, limit ->
            if (start > 0) throw offline
            MediaPage(updated.take(limit), start, updated.size)
        }
        assertSame(offline, results.error)
        assertEquals(original, results.items)
        results.retry()
        results.load(1, awaitMore = {}) { start, limit ->
            offsets += start
            MediaPage(updated.drop(start).take(limit), start, updated.size)
        }
        assertEquals(listOf(0, 240, 480), offsets)
        assertEquals(updated, results.items)
        assertEquals(updated.size, results.total)
        assertNull(results.error)
    }

    @Test
    fun `refresh after cancelled paging replaces changed filter membership`() = runBlocking {
        val results = LibraryGridResults()
        val oldLoad = launch(start = CoroutineStart.UNDISPATCHED) {
            results.load(0, awaitMore = {}) { start, _ ->
                if (start == 0) MediaPage(listOf(a, b), start, 3) else awaitCancellation()
            }
        }
        oldLoad.cancelAndJoin()
        assertFalse(results.loading)
        assertNull(results.error)
        assertEquals(listOf(a, b), results.items)

        results.load(1, awaitMore = { error("No further page expected") }) { start, _ ->
            assertEquals(0, start)
            MediaPage(listOf(b, c), start, 2)
        }

        assertEquals(listOf(b, c), results.items)
        assertEquals(2, results.total)
    }
}
