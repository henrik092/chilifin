package app.chilifin.shared

import app.chilifin.player.browse.LibraryFilter
import app.chilifin.player.browse.LibraryRules
import app.chilifin.shared.browse.BrowseService
import app.chilifin.shared.browse.HomeRow
import app.chilifin.shared.browse.LibraryQuery
import app.chilifin.shared.browse.firstRegularSeason
import app.chilifin.shared.browse.groupSearchResults
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.Library
import app.chilifin.shared.model.LibraryType
import app.chilifin.shared.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.HttpMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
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
    fun `hiding a series preserves other preferences and refuses unreadable removals`() = runTest {
        val api = api()
        val service = BrowseService(testSession(api))
        val path = "/DisplayPreferences/{displayPreferencesId}"
        val now = "2026-12-15T10:00:00"
        val plain = Ids.SERIES.replace("-", "")
        fun respond(value: String) {
            api.routes["GET $path"] = """{
                "Id":"default","Client":"ChiliFin","RememberIndexing":false,
                "PrimaryImageHeight":250,"PrimaryImageWidth":250,"ScrollDirection":"Horizontal",
                "ShowBackdrop":true,"ShowSidebar":false,"SortOrder":"Ascending",
                "RememberSorting":false,"CustomPrefs":{"other":"keep","removeNextUp":"$value"}
            }"""
        }
        respond("broken")
        assertFailsWith<kotlinx.serialization.SerializationException> { service.hideFromNextUp(Ids.SERIES, now) }
        assertTrue(api.calls.none { it.method == HttpMethod.POST })
        respond("""{\"value\":{\"$plain\":\"2026-01-01T10:00\"}}""")
        api.routes["POST $path"] = 204
        service.hideFromNextUp(plain, now)
        val post = api.calls.single { it.method == HttpMethod.POST }
        assertEquals("ChiliFin", post.query["client"])
        val body = assertNotNull(post.body)
        assertTrue(body.contains(""""other":"keep""""))
        assertTrue(body.contains(Ids.SERIES) && body.contains(now))
        assertFalse(body.contains(plain))
    }

    @Test
    fun `next up returns after another episode of the same series was played`() = runTest {
        val removed = app.chilifin.shared.browse.NextUpRemovals(mapOf(Ids.SERIES.replace("-", "") to "2026-01-01T10:00:00.000"))
        val episode = MediaItem(Ids.EP2, "Two", ItemKind.EPISODE, seriesId = Ids.SERIES)
        assertTrue(removed.filter(listOf(episode)) { "2026-01-01T10:00" }.isEmpty())
        assertEquals(listOf(episode), removed.filter(listOf(episode)) { "2026-01-01T10:00:01" })
    }

    @Test
    fun `older aliases cannot undo a more recent Next up removal`() = runTest {
        val removed = app.chilifin.shared.browse.NextUpRemovals(
            mapOf(Ids.SERIES to "2026-01-01T10:01", Ids.SERIES.replace("-", "") to "2026-01-01T10:00"),
        )
        val episode = MediaItem(Ids.EP2, "Two", ItemKind.EPISODE, seriesId = Ids.SERIES)
        assertTrue(removed.filter(listOf(episode)) { "2026-01-01T10:00:30" }.isEmpty())
    }

    @Test
    fun `libraries hide music`() = runTest {
        val libs = BrowseService(testSession(api())).libraries()
        assertEquals(listOf("Movies", "Shows"), libs.map { it.name })
        assertEquals(listOf(LibraryType.MOVIES, LibraryType.SHOWS), libs.map { it.type })
    }

    @Test
    fun `home video libraries are browsable and their latest row asks only for videos`() = runTest {
        val homeId = "22222222-2222-2222-2222-222222222204"
        val videoId = "66666666-6666-6666-6666-666666666611"
        val photoId = "66666666-6666-6666-6666-666666666612"
        val a = api().apply {
            routes["GET /UserViews"] = Fixtures.result(
                """{"Name":"Home Videos","Id":"$homeId","Type":"CollectionFolder","CollectionType":"homevideos"}""",
            )
            routes["GET /Items/Latest"] = """[
                {"Name":"Clip","Id":"$videoId","Type":"Video","MediaType":"Video"},
                {"Name":"Snapshot","Id":"$photoId","Type":"Photo","MediaType":"Photo"}
            ]"""
        }
        val service = BrowseService(testSession(a))
        val lib = service.libraries().single()
        assertEquals(Library(homeId, "Home Videos", LibraryType.HOME_VIDEOS), lib)
        val latest = service.latest(lib)
        assertEquals(listOf(videoId), latest.map { it.id })
        assertEquals("[Video]", a.callsTo("/Items/Latest").single().query["includeItemTypes"].toString())
    }

    @Test
    fun `a cancelled home row cancels the home page instead of showing an error row`() = runTest {
        val api = api().apply { routes["GET /UserItems/Resume"] = { throw CancellationException("page closed") } }
        assertFailsWith<CancellationException> { BrowseService(testSession(api)).home() }
    }

    @Test
    fun `home has resume, next up and one latest row per library`() = runTest {
        val rows = BrowseService(testSession(api())).home()
        assertEquals(listOf(HomeRow.Kind.RESUME, HomeRow.Kind.NEXT_UP, HomeRow.Kind.LATEST, HomeRow.Kind.LATEST), rows.map { it.kind })
        assertEquals("Apollo 11", rows[0].items.single().name)
        assertEquals("Shows", rows[3].library?.name)
    }

    @Test
    fun `continue watching and next up do not wait for the library list`() = runTest {
        // Next up is usually the slowest home request on the server. Waiting for the library list
        // first would add its 100 ms: 400 ms instead of 300 ms.
        val a = api().apply {
            beforeResponse = { call -> delay(if (call.path == "/Shows/NextUp" || call.path == "/UserItems/Resume") 300 else 100) }
        }
        BrowseService(testSession(a)).home()
        assertEquals(300, testScheduler.currentTime)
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
    fun `movie library page asks recursively for movies and collections sorted by name`() = runTest {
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
        // Same types as the web client (LibraryRules): grouped collections show in a movie library.
        assertEquals("[Movie, BoxSet]", q["includeItemTypes"].toString())
        assertEquals("[SortName]", q["sortBy"].toString())
        assertEquals("[Ascending]", q["sortOrder"].toString())
        assertNull(q["isFavorite"])
        assertNull(q["isPlayed"])
    }

    @Test
    fun `folder paging sends combined favorite and watched filters with the selected order`() = runTest {
        val favoriteMovie = Fixtures.movie.replace("\"IsFavorite\":false", "\"IsFavorite\":true")
        val a = api().apply { routes["GET /Items"] = Fixtures.result(favoriteMovie, total = 130, start = 60) }
        val s = BrowseService(testSession(a))
        val query = LibraryQuery(
            LibraryFilter(sort = LibraryRules.RATING, descending = true, watched = LibraryRules.UNWATCHED, favorite = true),
        )
        val page = s.folderPage(Ids.MOVIES, LibraryType.MOVIES, startIndex = 60, limit = 10, query = query)
        assertTrue(page.items.single().isFavorite)
        assertEquals(130, page.totalCount)
        val q = a.callsTo("/Items").single().query
        assertEquals(60, q["startIndex"])
        assertEquals(10, q["limit"])
        assertEquals(true, q["isFavorite"])
        assertEquals(false, q["isPlayed"])
        assertEquals("[CommunityRating, SortName]", q["sortBy"].toString())
        assertEquals("[Descending, Ascending]", q["sortOrder"].toString())

        s.folderPage(
            Ids.SHOWS, LibraryType.SHOWS, startIndex = 0,
            query = LibraryQuery(
                LibraryFilter(sort = LibraryRules.DATE_ADDED, descending = false, watched = LibraryRules.WATCHED),
            ),
        )
        val reverse = a.callsTo("/Items").last().query
        assertEquals(true, reverse["isPlayed"])
        assertNull(reverse["isFavorite"])
        assertEquals("[DateCreated, SortName]", reverse["sortBy"].toString())
        assertEquals("[Ascending, Ascending]", reverse["sortOrder"].toString())
    }

    @Test
    fun `favorite writes use the current user and return the server value`() = runTest {
        val path = "/UserFavoriteItems/{itemId}"
        val a = api().apply {
            routes["POST $path"] = Fixtures.userData(Ids.MOVIE).replace("\"IsFavorite\":false", "\"IsFavorite\":true")
            routes["DELETE $path"] = Fixtures.userData(Ids.SERIES)
        }
        val s = BrowseService(testSession(a))
        assertTrue(s.setFavorite(Ids.MOVIE, true))
        assertFalse(s.setFavorite(Ids.SERIES, false))
        val calls = a.callsTo(path)
        assertEquals(listOf(HttpMethod.POST, HttpMethod.DELETE), calls.map { it.method })
        assertEquals(listOf(Ids.MOVIE, Ids.SERIES), calls.map { it.pathParameters["itemId"].toString() })
        assertEquals(listOf(Ids.USER, Ids.USER), calls.map { it.query["userId"].toString() })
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

    private fun played(id: String, name: String, at: String?) = """
        {"Name":"$name","Id":"$id","Type":"Movie","UserData":{"PlaybackPositionTicks":0,"PlayCount":1,"IsFavorite":false,
         "Played":true,"Key":"$id","ItemId":"$id"${at?.let { ",\"LastPlayedDate\":\"$it\"" } ?: ""}}}
    """.trimIndent()

    @Test
    fun `history reads the rest in one request after a first page of played items`() = runTest {
        val first = Fixtures.result(
            played("66666666-6666-6666-6666-666666666601", "A", "2026-12-07T16:37:09.59Z"),
            played("66666666-6666-6666-6666-666666666602", "B", "2026-12-06T10:00:00Z"),
        )
        // An item without a date before a played one (Jellyfin can sort a movie by an alternate
        // version's date) is skipped, not taken as the end of the history.
        val rest = Fixtures.result(
            played("66666666-6666-6666-6666-666666666605", "no date", null),
            played("66666666-6666-6666-6666-666666666603", "C", "2026-12-01T08:00:00Z"),
            played("66666666-6666-6666-6666-666666666604", "never", null),
            played("66666666-6666-6666-6666-666666666606", "never 2", null),
        )
        val a = FakeApiClient()
        var n = 0
        a.routes["GET /Items"] = { listOf(first, rest)[minOf(n++, 1)] }
        val history = BrowseService(testSession(a)).history(pageSize = 2)
        assertEquals(listOf("A", "B", "C"), history.map { it.name })
        // The SDK turns Jellyfin's UTC time into the device's local time.
        val local = java.time.ZonedDateTime.parse("2026-12-07T16:37:09.59Z")
            .withZoneSameInstant(java.time.ZoneId.systemDefault()).toLocalDateTime()
        assertEquals(local, java.time.LocalDateTime.parse(history[0].lastPlayed))
        val calls = a.callsTo("/Items")
        assertEquals(listOf(0, 2), calls.map { it.query["startIndex"] }, "the rest of the history in one request")
        assertEquals(listOf(2, 198), calls.map { it.query["limit"] })
        assertEquals("[DatePlayed]", calls[0].query["sortBy"].toString())
    }

    @Test
    fun `a short history ends with the first page`() = runTest {
        val items = listOf(
            played("66666666-6666-6666-6666-666666666601", "A", "2026-12-07T16:37:09Z"),
            played("66666666-6666-6666-6666-666666666602", "B", "2026-12-06T10:00:00Z"),
        ) + (10..19).map { played("66666666-6666-6666-6666-6666666666$it", "never $it", null) }
        val a = FakeApiClient()
        a.routes["GET /Items"] = { Fixtures.result(*items.toTypedArray()) }
        val history = BrowseService(testSession(a)).history(pageSize = 12)
        assertEquals(listOf("A", "B"), history.map { it.name })
        assertEquals(1, a.callsTo("/Items").size, "ten items without a date end the history")
    }

    @Test
    fun `history stops at the maximum`() = runTest {
        val a = FakeApiClient()
        a.routes["GET /Items"] = {
            Fixtures.result(
                played("66666666-6666-6666-6666-666666666601", "A", "2026-12-07T16:37:09Z"),
                played("66666666-6666-6666-6666-666666666602", "B", "2026-12-07T16:30:00Z"),
            )
        }
        assertEquals(3, BrowseService(testSession(a)).history(max = 3, pageSize = 2).size)
        assertEquals(2, a.callsTo("/Items").size)
    }
}
