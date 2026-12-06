package app.chillfin.shared

import app.chillfin.shared.browse.BrowseService
import app.chillfin.shared.browse.HomeRow
import app.chillfin.shared.browse.firstRegularSeason
import app.chillfin.shared.browse.groupSearchResults
import app.chillfin.shared.model.ItemKind
import app.chillfin.shared.model.LibraryType
import app.chillfin.shared.model.MediaItem
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BrowseServiceTest {
    private fun api() = FakeApiClient().apply {
        routes["GET /UserViews"] = Fixtures.views
        routes["GET /UserItems/Resume"] = Fixtures.result(Fixtures.movie)
        routes["GET /Shows/NextUp"] = Fixtures.result(Fixtures.episode(Ids.EP2, 2))
        routes["GET /Items/Latest"] = "[${Fixtures.movie}]"
    }

    @Test
    fun `libraries hide music`() = runTest {
        val libs = BrowseService(testSession(api())).libraries()
        assertEquals(listOf("Movies", "Shows"), libs.map { it.name })
        assertEquals(listOf(LibraryType.MOVIES, LibraryType.SHOWS), libs.map { it.type })
    }

    @Test
    fun `home has resume, next up and one latest row per library`() = runTest {
        val rows = BrowseService(testSession(api())).home()
        assertEquals(listOf(HomeRow.Kind.RESUME, HomeRow.Kind.NEXT_UP, HomeRow.Kind.LATEST, HomeRow.Kind.LATEST), rows.map { it.kind })
        assertEquals("Apollo 11", rows[0].items.single().name)
        assertEquals("Shows", rows[3].library?.name)
    }

    @Test
    fun `a failing row does not fail the home page`() = runTest {
        val a = api().apply { routes["GET /Shows/NextUp"] = 500 }
        val rows = BrowseService(testSession(a)).home()
        val nextUp = rows.single { it.kind == HomeRow.Kind.NEXT_UP }
        assertNotNull(nextUp.error)
        assertTrue(nextUp.items.isEmpty())
        assertEquals(1, rows.single { it.kind == HomeRow.Kind.RESUME }.items.size)
    }

    @Test
    fun `movie library page asks recursively for movies sorted by name`() = runTest {
        val a = api().apply { routes["GET /Items"] = Fixtures.result(Fixtures.movie, total = 130, start = 60) }
        val s = BrowseService(testSession(a))
        val lib = s.libraries().first()
        val page = s.libraryPage(lib, startIndex = 60)
        assertEquals(130, page.totalCount)
        assertTrue(page.hasMore)
        val q = a.callsTo("/Items").single().query
        assertEquals(60, q["startIndex"])
        assertEquals(true, q["recursive"])
        assertEquals(Ids.MOVIES, q["parentId"].toString())
        assertEquals("[Movie]", q["includeItemTypes"].toString())
    }

    @Test
    fun `next episode is the one after the current`() = runTest {
        val a = api().apply {
            routes["GET /Shows/{seriesId}/Episodes"] = Fixtures.result(Fixtures.episode(Ids.EP2, 2), Fixtures.episode(Ids.EP3, 3))
        }
        val s = BrowseService(testSession(a))
        val current = s.nextUp().single()
        assertEquals(Ids.EP3, s.nextEpisode(current)?.id)
        assertEquals(Ids.EP2, a.callsTo("/Shows/{seriesId}/Episodes").single().query["startItemId"].toString())
        // Last episode: the list holds only the current one.
        a.routes["GET /Shows/{seriesId}/Episodes"] = Fixtures.result(Fixtures.episode(Ids.EP3, 3))
        assertNull(s.nextEpisode(current.copy(id = Ids.EP3)))
    }

    @Test
    fun `unwatched series starts with episode 1 of season 1, not the specials`() = runTest {
        val a = api().apply {
            routes["GET /Shows/NextUp"] = Fixtures.result()
            routes["GET /Shows/{seriesId}/Seasons"] =
                Fixtures.result(Fixtures.season(Ids.SPECIALS, 0), Fixtures.season(Ids.SEASON1, 1), Fixtures.season(Ids.SEASON2, 2))
            routes["GET /Shows/{seriesId}/Episodes"] = Fixtures.result(Fixtures.episode(Ids.EP1, 1))
        }
        val ep = BrowseService(testSession(a)).episodeToPlay(Ids.SERIES)
        assertEquals(Ids.EP1, ep?.id)
        assertEquals(Ids.SEASON1, a.callsTo("/Shows/{seriesId}/Episodes").single().query["seasonId"].toString())
    }

    @Test
    fun `all episodes of a season`() = runTest {
        val a = api().apply {
            routes["GET /Shows/{seriesId}/Episodes"] = Fixtures.result(
                Fixtures.episode(Ids.EP1, 1), Fixtures.episode(Ids.EP2, 2), Fixtures.episode(Ids.EP3, 3),
            )
        }
        val eps = BrowseService(testSession(a)).episodes(Ids.SERIES, Ids.SEASON1)
        assertEquals(listOf(1, 2, 3), eps.map { it.indexNumber })
        val q = a.calls.single().query
        assertNull(q["limit"], "no limit: the page shows every episode of the season")
    }

    @Test
    fun `search groups by kind`() = runTest {
        val a = api().apply { routes["GET /Items"] = Fixtures.result(Fixtures.episode(Ids.EP1, 1), Fixtures.movie) }
        val s = BrowseService(testSession(a))
        assertTrue(s.search("  ").isEmpty())
        assertTrue(a.calls.isEmpty(), "blank search does not ask the server")
        val groups = groupSearchResults(s.search("apollo"))
        assertEquals(listOf(ItemKind.MOVIE, ItemKind.EPISODE), groups.map { it.first })
        assertEquals("apollo", a.calls.single().query["searchTerm"])
    }

    @Test
    fun `first regular season ignores specials unless they are all there is`() {
        val specials = MediaItem("s0", "Specials", ItemKind.SEASON, indexNumber = 0)
        val s2 = MediaItem("s2", "Season 2", ItemKind.SEASON, indexNumber = 2)
        val s1 = MediaItem("s1", "Season 1", ItemKind.SEASON, indexNumber = 1)
        assertEquals("s1", firstRegularSeason(listOf(specials, s2, s1))?.id)
        assertEquals("s0", firstRegularSeason(listOf(specials))?.id)
        assertNull(firstRegularSeason(emptyList()))
    }
}
