package app.chilifin.shared

import app.chilifin.player.browse.LibraryFilter
import app.chilifin.player.browse.LibraryRules
import app.chilifin.shared.browse.BrowseService
import app.chilifin.shared.browse.DetailExtras
import app.chilifin.shared.browse.LibraryQuery
import app.chilifin.shared.browse.PlayedState
import app.chilifin.shared.browse.canMarkPlayed
import app.chilifin.shared.browse.withPlayed
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.HttpMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Watched toggle, favorites page and detail extras of [BrowseService] against a fake server. */
class ItemActionsTest {
    private val trailerId = "66666666-6666-6666-6666-666666666601"
    private val extraId = "66666666-6666-6666-6666-666666666602"
    private val similarId = "66666666-6666-6666-6666-666666666603"
    private val playedPath = "/UserPlayedItems/{itemId}"

    private fun video(id: String, name: String, type: String) =
        """{"Name":"$name","Id":"$id","Type":"$type","MediaType":"Video","RunTimeTicks":1200000000}"""

    private val similarMovie = """
        {"Name":"Similar documentary","Id":"$similarId","Type":"Movie","ProductionYear":2020,
         "UserData":${Fixtures.userData(similarId)}}
    """.trimIndent()

    @Test
    fun `marking watched and unwatched sends the target value for the current user and returns the confirmed state`() = runTest {
        val api = FakeApiClient().apply {
            routes["POST $playedPath"] = Fixtures.userData(Ids.MOVIE, played = true)
            routes["DELETE $playedPath"] = Fixtures.userData(Ids.EP2)
        }
        val s = BrowseService(testSession(api))
        assertEquals(PlayedState(played = true, positionTicks = 0, playedPercentage = null), s.setPlayed(Ids.MOVIE, true))
        assertEquals(PlayedState(played = false, positionTicks = 0, playedPercentage = null), s.setPlayed(Ids.EP2, false))
        val calls = api.callsTo(playedPath)
        assertEquals(listOf(HttpMethod.POST, HttpMethod.DELETE), calls.map { it.method })
        assertEquals(listOf(Ids.MOVIE, Ids.EP2), calls.map { it.pathParameters["itemId"].toString() })
        assertEquals(listOf(Ids.USER, Ids.USER), calls.map { it.query["userId"].toString() })
        // No date is sent: Jellyfin stores "now", as on the phone and the web.
        assertNull(calls.first().query["datePlayed"])
        assertEquals(2, api.calls.size)
    }

    @Test
    fun `a rejected watched change fails instead of reporting a state`() = runTest {
        val api = FakeApiClient().apply { routes["POST $playedPath"] = 500 }
        assertFailsWith<Exception> { BrowseService(testSession(api)).setPlayed(Ids.MOVIE, true) }
        assertEquals(1, api.calls.size)
    }

    @Test
    fun `the confirmed state replaces watched mark and position but keeps the favorite`() {
        val started = MediaItem(Ids.MOVIE, "Apollo 11", ItemKind.MOVIE, positionTicks = 500, playedPercentage = 12.0, isFavorite = true)
        val marked = started.withPlayed(PlayedState(played = true, positionTicks = 0, playedPercentage = null))
        assertTrue(marked.played)
        assertEquals(0, marked.positionTicks)
        assertNull(marked.playedPercentage)
        assertTrue(marked.isFavorite)
        assertFalse(marked.isResumable)
    }

    @Test
    fun `only single videos offer the one-click watched toggle`() {
        val markable = listOf(ItemKind.MOVIE, ItemKind.EPISODE, ItemKind.VIDEO, ItemKind.MUSIC_VIDEO)
        ItemKind.entries.forEach { kind ->
            assertEquals(kind in markable, MediaItem("x", "x", kind).canMarkPlayed, kind.name)
        }
    }

    @Test
    fun `favorites page asks for favorites across all libraries with the selected order and watched filter`() = runTest {
        val favorite = Fixtures.movie.replace("\"IsFavorite\":false", "\"IsFavorite\":true")
        val api = FakeApiClient().apply { routes["GET /Items"] = Fixtures.result(favorite, total = 61, start = 60) }
        val s = BrowseService(testSession(api))
        val page = s.favoritesPage(
            startIndex = 60, limit = 30,
            query = LibraryQuery(
                LibraryFilter(sort = LibraryRules.DATE_ADDED, descending = true, watched = LibraryRules.UNWATCHED),
            ),
        )
        assertTrue(page.items.single().isFavorite)
        assertEquals(61, page.totalCount)
        assertFalse(page.hasMore)
        val q = api.callsTo("/Items").single().query
        assertEquals(true, q["isFavorite"])
        assertEquals(true, q["recursive"])
        assertNull(q["parentId"])
        assertEquals(false, q["isPlayed"])
        assertEquals(60, q["startIndex"])
        assertEquals(30, q["limit"])
        assertEquals("[Movie, Series, Episode, BoxSet, Video, MusicVideo, Playlist]", q["includeItemTypes"].toString())
        assertEquals("[DateCreated, SortName]", q["sortBy"].toString())
        assertEquals("[Descending, Ascending]", q["sortOrder"].toString())

        s.favoritesPage(startIndex = 0)
        val byName = api.callsTo("/Items").last().query
        assertEquals("[SortName]", byName["sortBy"].toString())
        assertEquals("[Ascending]", byName["sortOrder"].toString())
        assertNull(byName["isPlayed"])
        assertTrue(api.calls.all { it.method == HttpMethod.GET }, "reading favorites must not change anything")
    }

    @Test
    fun `detail extras load trailers, extras and similar titles as playable or openable items`() = runTest {
        val api = FakeApiClient().apply {
            routes["GET /Items/{itemId}/LocalTrailers"] = "[${video(trailerId, "Official trailer", "Trailer")}]"
            routes["GET /Items/{itemId}/SpecialFeatures"] =
                "[${video(extraId, "Behind the scenes", "Video")},${video(trailerId, "Official trailer", "Trailer")}]"
            routes["GET /Items/{itemId}/Similar"] = Fixtures.result(similarMovie, Fixtures.movie)
        }
        val extras = BrowseService(testSession(api)).detailExtras(Ids.MOVIE, similarLimit = 12)
        assertEquals(listOf(trailerId), extras.trailers.map { it.id })
        assertTrue(extras.trailers.single().isPlayable, "a local trailer goes straight to the player")
        assertEquals(ItemKind.VIDEO, extras.trailers.single().kind)
        assertEquals(listOf(trailerId, extraId), extras.videos.map { it.id }, "trailers first, each video once")
        assertEquals(listOf(similarId), extras.similar.map { it.id }, "the title itself is not similar to itself")
        assertFalse(extras.anyFailed)
        val similarQuery = api.callsTo("/Items/{itemId}/Similar").single()
        assertEquals(Ids.MOVIE, similarQuery.pathParameters["itemId"].toString())
        assertEquals(Ids.USER, similarQuery.query["userId"].toString())
        assertEquals(12, similarQuery.query["limit"])
        assertEquals(Ids.USER, api.callsTo("/Items/{itemId}/LocalTrailers").single().query["userId"].toString())
        assertTrue(api.calls.all { it.method == HttpMethod.GET }, "opening a detail page must not change anything")
    }

    @Test
    fun `a failing part of the detail extras leaves the others`() = runTest {
        val api = FakeApiClient().apply {
            routes["GET /Items/{itemId}/LocalTrailers"] = 500
            routes["GET /Items/{itemId}/SpecialFeatures"] = "[]"
            routes["GET /Items/{itemId}/Similar"] = Fixtures.result(similarMovie)
        }
        val extras = BrowseService(testSession(api)).detailExtras(Ids.SERIES)
        assertEquals(
            DetailExtras(similar = extras.similar, trailersFailed = true),
            extras,
        )
        assertEquals(1, extras.similar.size)
        assertTrue(extras.anyFailed)
    }

    @Test
    fun `closing the page cancels the detail extras instead of showing them as failed`() = runTest {
        val api = FakeApiClient().apply {
            routes["GET /Items/{itemId}/LocalTrailers"] = "[]"
            routes["GET /Items/{itemId}/SpecialFeatures"] = { throw CancellationException("page closed") }
            routes["GET /Items/{itemId}/Similar"] = Fixtures.result()
        }
        assertFailsWith<CancellationException> { BrowseService(testSession(api)).detailExtras(Ids.MOVIE) }
    }
}
