package app.chilifin.shared

import app.chilifin.player.browse.LibraryFilter
import app.chilifin.player.browse.LibraryOption
import app.chilifin.player.browse.LibraryScope
import app.chilifin.shared.auth.Session
import app.chilifin.shared.browse.BrowseService
import app.chilifin.shared.browse.LibraryQuery
import app.chilifin.shared.browse.scope
import app.chilifin.shared.model.LibraryType
import app.chilifin.shared.store.StoredServer
import app.chilifin.shared.store.StoredUser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The PC library grid sends the shared [app.chilifin.player.browse.LibraryRules] query. */
class LibraryFilterServiceTest {
    private fun movie(id: String, name: String) = Fixtures.movie
        .replace(Ids.MOVIE, id)
        .replace("\"Name\":\"Apollo 11\"", "\"Name\":\"$name\"")

    private val first = "33333333-3333-3333-3333-3333333333a1"
    private val second = "33333333-3333-3333-3333-3333333333a2"

    private val everything = LibraryFilter(
        sort = "PremiereDate", descending = true, kind = "Movie", watched = "no", favorite = true,
        genre = "g-1", tag = "Anime", year = "1999", rating = "7", quality = "4k",
        audio = "ger", subtitle = "eng", letter = "M",
    )

    @Test
    fun `every web filter reaches the server and only the offset changes between pages`() = runTest {
        val api = FakeApiClient()
        val s = BrowseService(testSession(api))
        api.routes["GET /Items"] = Fixtures.result(movie(first, "Matrix"), total = 2)
        val page1 = s.folderPage(Ids.MOVIES, LibraryType.MOVIES, startIndex = 0, limit = 1, query = LibraryQuery(everything))
        api.routes["GET /Items"] = Fixtures.result(movie(second, "Memento"), total = 2, start = 1)
        val page2 = s.folderPage(Ids.MOVIES, LibraryType.MOVIES, startIndex = 1, limit = 1, query = LibraryQuery(everything))

        assertEquals(listOf("Matrix"), page1.items.map { it.name })
        assertEquals(listOf("Memento"), page2.items.map { it.name })
        assertTrue(page1.hasMore)
        assertFalse(page2.hasMore)

        val (q1, q2) = api.callsTo("/Items").map { it.query }
        assertEquals(q1 - "startIndex", q2 - "startIndex")
        assertEquals(0, q1["startIndex"])
        assertEquals(1, q2["startIndex"])

        val url = api.callsTo("/Items").first().let { api.createUrl(it.path, it.pathParameters, it.query) }
        listOf(
            "userId=${Ids.USER}", "parentId=${Ids.MOVIES}", "recursive=true", "includeItemTypes=Movie",
            "sortBy=PremiereDate&sortBy=SortName", "sortOrder=Descending&sortOrder=Ascending", "isPlayed=false",
            "isFavorite=true", "genreIds=g-1", "tags=Anime", "years=1999", "minCommunityRating=7.0",
            "is4K=true", "audioLanguages=ger", "subtitleLanguages=eng", "nameStartsWith=M",
            "limit=1", "enableUserData=true", "enableTotalRecordCount=true",
        ).forEach { assertTrue(url.contains(it), "$it in $url") }
        assertFalse(url.contains("isHd"), url)
    }

    @Test
    fun `a filter the library cannot use is not sent`() = runTest {
        val api = FakeApiClient().apply { routes["GET /Items"] = Fixtures.result() }
        val s = BrowseService(testSession(api))
        // Shows have no play count; the type is not one a show library offers.
        s.folderPage(Ids.SHOWS, LibraryType.SHOWS, 0, query = LibraryQuery(LibraryFilter(sort = "PlayCount", descending = true, kind = "Movie")))
        val q = api.calls.single().query
        assertEquals("[Series]", q["includeItemTypes"].toString())
        assertEquals("[SortName]", q["sortBy"].toString())
        assertEquals("[Ascending]", q["sortOrder"].toString())
    }

    @Test
    fun `a plain folder lists its children and searches below only with a filter`() = runTest {
        val api = FakeApiClient().apply { routes["GET /Items"] = Fixtures.result() }
        val s = BrowseService(testSession(api))
        s.folderPage(Ids.MOVIES, LibraryType.MIXED, 0)
        s.folderPage(Ids.MOVIES, LibraryType.MIXED, 0, query = LibraryQuery(LibraryFilter(watched = "no")))
        val (plain, filtered) = api.calls.map { it.query }
        assertEquals(false, plain["recursive"])
        assertNull(plain["includeItemTypes"])
        assertEquals(true, filtered["recursive"])
        assertEquals(BrowseService.OPENABLE_KINDS, filtered["includeItemTypes"])
    }

    @Test
    fun `home videos browse folders level by level, sort in place and filter videos recursively`() = runTest {
        val api = FakeApiClient().apply { routes["GET /Items"] = Fixtures.result() }
        val s = BrowseService(testSession(api))
        s.folderPage(Ids.MOVIES, LibraryType.HOME_VIDEOS, 0)
        s.folderPage(
            Ids.MOVIES, LibraryType.HOME_VIDEOS, 0,
            query = LibraryQuery(LibraryFilter(sort = "DateCreated", descending = true)),
        )
        s.folderPage(Ids.MOVIES, LibraryType.HOME_VIDEOS, 0, query = LibraryQuery(LibraryFilter(watched = "no")))
        val (level, sorted, filtered) = api.calls.map { it.query }

        assertEquals(false, level["recursive"])
        assertEquals(listOf("Video", "Folder", "PhotoAlbum"), level["includeItemTypes"])
        assertEquals(false, sorted["recursive"])
        assertEquals(listOf("Video", "Folder", "PhotoAlbum"), sorted["includeItemTypes"])
        assertEquals("[DateCreated, SortName]", sorted["sortBy"].toString())
        assertEquals("[Descending, Ascending]", sorted["sortOrder"].toString())
        assertEquals(true, filtered["recursive"])
        assertEquals(listOf("Video"), filtered["includeItemTypes"])
        assertEquals(false, filtered["isPlayed"])
    }

    @Test
    fun `favorites take the type filter but never a type the PC cannot open`() = runTest {
        val api = FakeApiClient().apply { routes["GET /Items"] = Fixtures.result() }
        val s = BrowseService(testSession(api))
        s.favoritesPage(0, query = LibraryQuery(LibraryFilter(kind = "Series", letter = "a")))
        s.favoritesPage(0, query = LibraryQuery(LibraryFilter(kind = "Person")))
        val (series, person) = api.calls.map { it.query }
        assertEquals("[Series]", series["includeItemTypes"].toString())
        assertEquals("A", series["nameStartsWith"])
        assertEquals(true, series["isFavorite"])
        assertEquals("[Movie, Series, Episode, BoxSet, Video, MusicVideo, Playlist]", person["includeItemTypes"].toString())
    }

    @Test
    fun `filter lists come from the server, also without languages from an older server`() = runTest {
        val api = FakeApiClient()
        api.routes["GET /Items/Filters2"] = """
            {"Genres":[{"Name":"Drama","Id":"g-1"},{"Name":"No id"}],"Tags":["Anime","","Anime"],
             "AudioLanguages":[{"Name":"German","Value":"ger"},{"Name":"","Value":"jpn"},{"Name":"x","Value":""}],
             "SubtitleLanguages":[{"Name":"English","Value":"eng"}],"SomethingNew":1}
        """.trimIndent()
        val options = BrowseService(testSession(api)).filterOptions(Ids.MOVIES)
        assertEquals(listOf(LibraryOption("g-1", "Drama")), options.genres)
        assertEquals(listOf(LibraryOption("Anime", "Anime")), options.tags)
        assertEquals(listOf(LibraryOption("ger", "German"), LibraryOption("jpn", "jpn")), options.audio)
        assertEquals(listOf(LibraryOption("eng", "English")), options.subtitle)
        val q = api.calls.single().query
        assertEquals(Ids.USER, q["userId"].toString())
        assertEquals(Ids.MOVIES, q["parentId"].toString())

        api.routes["GET /Items/Filters2"] = """{"Genres":[],"Tags":["Kids"]}"""
        val old = BrowseService(testSession(api)).filterOptions(Ids.MOVIES)
        assertTrue(old.audio.isEmpty() && old.subtitle.isEmpty() && old.genres.isEmpty())
        assertEquals(listOf("Kids"), old.tags.map { it.value })
    }

    @Test
    fun `after an account switch the grid asks as the new user`() = runTest {
        val api = FakeApiClient().apply { routes["GET /Items"] = Fixtures.result() }
        val other = "99999999-9999-9999-9999-999999999999"
        val second = Session(StoredServer("server-1", "Test server", api.baseUrl!!), StoredUser(other, "second"), api)
        BrowseService(testSession(api)).folderPage(Ids.MOVIES, LibraryType.MOVIES, 0)
        BrowseService(second).folderPage(Ids.MOVIES, LibraryType.MOVIES, 0)
        assertEquals(listOf(Ids.USER, other), api.calls.map { it.query["userId"].toString() })
    }

    @Test
    fun `PC library types map to the shared rule sets`() {
        assertEquals(LibraryScope.MOVIES, LibraryType.MOVIES.scope)
        assertEquals(LibraryScope.SHOWS, LibraryType.SHOWS.scope)
        assertEquals(LibraryScope.HOME_VIDEOS, LibraryType.HOME_VIDEOS.scope)
        assertEquals(LibraryScope.COLLECTIONS, LibraryType.COLLECTIONS.scope)
        assertEquals(LibraryScope.MUSIC_VIDEOS, LibraryType.MUSIC_VIDEOS.scope)
        listOf(LibraryType.MIXED, LibraryType.OTHER).forEach { assertEquals(LibraryScope.FOLDER, it.scope) }
    }
}
