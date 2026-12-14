package app.chilifin.desktop.ui

import app.chilifin.player.browse.LibraryFilter
import app.chilifin.player.browse.LibraryRules
import app.chilifin.player.browse.LibraryScope
import app.chilifin.shared.browse.BrowseService
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.LibraryType
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.model.Page as MediaPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame

class LibraryFilterPageTest {
    private val a = MediaItem("a", "Alien", ItemKind.MOVIE)
    private val b = MediaItem("b", "Brazil", ItemKind.MOVIE)

    @Test
    fun `quick filter changes keep only the newest result set and a late reply cannot replace it`() = runBlocking {
        val page = Page.Grid("library", "Movies", LibraryType.MOVIES, Tab.LIBRARY)
        val first = page.results
        val late = CompletableDeferred<MediaPage<MediaItem>>()
        val oldLoad = launch(start = CoroutineStart.UNDISPATCHED) {
            first.load(0, awaitMore = { error("no second page") }) { _, _ -> late.await() }
        }

        page.changeQuery { it.change { f -> f.copy(genre = "g-1") } }
        page.changeQuery { it.change { f -> f.copy(letter = "B", sort = LibraryRules.RELEASE, descending = true) } }
        val current = page.results
        assertEquals(LibraryFilter(genre = "g-1", letter = "B", sort = LibraryRules.RELEASE, descending = true), current.query.filter)

        current.load(0, awaitMore = { error("no second page") }) { start, _ -> MediaPage(listOf(b), start, 1) }
        late.complete(MediaPage(listOf(a), 0, 1))
        oldLoad.join()

        assertSame(current, page.results)
        assertEquals(listOf(b), page.results.items)
        assertEquals(listOf(a), first.items, "the old set may finish, but it is no longer shown")
    }

    @Test
    fun `a change to the same filter keeps the loaded results`() {
        val page = Page.Grid("library", "Movies", LibraryType.MOVIES, Tab.LIBRARY)
        page.changeQuery { it.change { f -> f.copy(quality = "4k") } }
        val loaded = page.results
        page.changeQuery { it.change { f -> f.copy(quality = "4k") } }
        assertSame(loaded, page.results)
        page.changeQuery { it.change { f -> f.copy(quality = "") } }
        assertNotEquals(loaded, page.results)
    }

    @Test
    fun `every offered sort and type has an English and a German label`() {
        val offered = LibraryScope.entries.flatMap { scope ->
            LibraryRules.kinds(scope, BrowseService.OPENABLE_KINDS).flatMap { LibraryRules.sorts(scope, it) } + LibraryRules.sorts(scope)
        }.toSet()
        assertEquals(LibraryRules.SORTS.toSet(), offered)
        for (labels in listOf(EnglishLibraryFilterLabels, GermanLibraryFilterLabels)) {
            // "Runtime" is the English word itself; every other key would only show when a label is missing.
            (LibraryRules.SORTS - LibraryRules.RUNTIME).forEach { assertNotEquals(it, labels.sort(it), "${labels::class.simpleName} sort $it") }
            LibraryScope.entries.flatMap { LibraryRules.kinds(it) }.toSet()
                .filter { it != "Video" && it != "Series" && it != "Playlist" }
                .forEach { assertNotEquals(it, labels.kind(it), "${labels::class.simpleName} kind $it") }
        }
        assertEquals("Neueste Folge", GermanStrings.filters.sort(LibraryRules.LAST_EPISODE_ADDED))
        assertEquals("Laufzeit", GermanStrings.filters.sort(LibraryRules.RUNTIME))
        assertEquals("Filters (2)", EnglishStrings.filters.filtersActive(2))
        assertSame(GermanLibraryFilterLabels, GermanStrings.filters)
    }
}
