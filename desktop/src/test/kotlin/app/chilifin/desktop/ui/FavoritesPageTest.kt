package app.chilifin.desktop.ui

import app.chilifin.player.browse.LibraryRules
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

/** The favorites page and the detail rows of the PC app against a fake Jellyfin. */
class FavoritesPageTest {
    private fun favoritesApi(vararg items: String) = FakeBrowseApi().apply {
        routes["GET /Items"] = TestItems.result(*items)
    }

    private suspend fun Page.Favorites.load(api: FakeBrowseApi, refreshTick: Int) {
        val browse = api.browse()
        results.load(refreshTick, awaitMore = { error("one page only") }) { start, limit ->
            browse.favoritesPage(start, limit, results.query)
        }
    }

    @Test
    fun `a page of unsupported music playlists does not hide later video entries`() = runBlocking {
        val audio = """{"Name":"Audio","Id":"${TestItems.MOVIE}","Type":"Playlist","MediaType":"Audio"}"""
        val video = """{"Name":"Shows","Id":"${TestItems.MOVIE}","Type":"Playlist","MediaType":"Video"}"""
        val page = Page.Favorites()
        val offsets = mutableListOf<Int>()
        val browse = favoritesApi(audio).browse()
        val videos = favoritesApi(video).browse()
        for (tick in 0..1) {
            page.results.load(tick, awaitMore = { error("no visible tile yet") }) { start, limit ->
                offsets.add(start)
                (if (start == 0) browse else videos).favoritesPage(start, limit).copy(totalCount = 2)
            }
            assertEquals(listOf("Shows"), page.results.items.map { it.name })
            assertEquals(1, page.results.total)
        }
        assertEquals(listOf(0, 1, 0, 1), offsets)
        assertTrue(browse.search("audio").isEmpty())
        assertEquals("Shows", app.chilifin.shared.browse.groupSearchResults(videos.search("shows")).single().second.single().name)
    }

    @Test
    fun `the favorites tab opens its own page and only reads`() = runBlocking {
        val api = favoritesApi(TestItems.movie(favorite = true))
        val page = Page.Favorites()
        assertEquals(Tab.FAVORITES, page.tab)
        page.load(api, refreshTick = 0)
        assertEquals(listOf(TestItems.MOVIE), page.results.items.map { it.id })
        assertEquals(1, page.results.total)
        assertEquals(true, api.calls.single().query["isFavorite"])
        assertTrue(api.writes.isEmpty())
    }

    @Test
    fun `a favorite removed elsewhere disappears with the next refresh`() = runBlocking {
        val api = favoritesApi(TestItems.movie(favorite = true))
        val page = Page.Favorites()
        page.load(api, refreshTick = 0)
        api.routes["GET /Items"] = TestItems.result()
        page.load(api, refreshTick = 1)
        assertTrue(page.results.items.isEmpty())
        assertEquals(0, page.results.total)
    }

    @Test
    fun `changing the watched filter starts a new result set and sends the filter`() = runBlocking {
        val api = favoritesApi(TestItems.movie(favorite = true))
        val page = Page.Favorites()
        val before = page.results
        page.changeQuery { it.change { f -> f.copy(watched = LibraryRules.WATCHED) } }
        assertNotSame(before, page.results)
        page.load(api, refreshTick = 0)
        assertEquals(true, api.calls.single().query["isPlayed"])
    }

    @Test
    fun `a failing favorites page keeps the error for retry`() = runBlocking {
        val api = FakeBrowseApi().apply { routes["GET /Items"] = 500 }
        val page = Page.Favorites()
        page.load(api, refreshTick = 0)
        assertTrue(page.results.error != null)
        assertTrue(page.results.items.isEmpty())
    }

    @Test
    fun `labels follow the language of the app strings`() {
        assertEquals("Favoriten", GermanStrings.browse.favorites)
        assertEquals("Als gesehen markieren", GermanStrings.browse.markWatched)
        assertEquals("Favorites", EnglishStrings.browse.favorites)
        assertEquals("Mark as unwatched", stringsFor("en").browse.markUnwatched)
        assertEquals("Ähnliche Titel", stringsFor("de").browse.similar)
        listOf(EnglishBrowseLabels, GermanBrowseLabels).forEach { labels ->
            listOf(
                labels.favorites, labels.favoritesEmpty, labels.errorFavorites, labels.markWatched, labels.markUnwatched,
                labels.savingWatched, labels.errorWatched, labels.trailersAndExtras, labels.trailer, labels.similar,
                labels.errorDetailExtras, labels.errorVideo,
            ).forEach { assertTrue(it.isNotBlank()) }
        }
    }

    @Test
    fun `detail rows load once per refresh and never write`() = runBlocking {
        val api = FakeBrowseApi().apply {
            routes["GET /Items/{itemId}"] = TestItems.movie()
            routes["GET /Items/{itemId}/LocalTrailers"] = "[]"
            routes["GET /Items/{itemId}/SpecialFeatures"] = "[]"
            routes["GET /Items/{itemId}/Similar"] = TestItems.result(TestItems.episode(TestItems.EP1, 1))
        }
        val page = Page.Movie(TestItems.MOVIE, api.browse(), Tab.HOME)
        page.extras.refresh()
        assertEquals(listOf(TestItems.EP1), page.extras.value!!.similar.map { it.id })
        assertEquals(3, api.calls.size)
        assertTrue(api.writes.isEmpty())
    }
}
