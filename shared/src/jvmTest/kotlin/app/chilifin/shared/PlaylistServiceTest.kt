package app.chilifin.shared

import app.chilifin.player.browse.LibraryFilter
import app.chilifin.player.browse.LibraryRules
import app.chilifin.shared.browse.BrowseService
import app.chilifin.shared.browse.CollectionPlayback
import app.chilifin.shared.browse.LibraryQuery
import app.chilifin.shared.browse.PlaylistAccess
import app.chilifin.shared.browse.PlaylistFailure
import app.chilifin.shared.browse.PlaylistOrder
import app.chilifin.shared.browse.PlaylistService
import app.chilifin.shared.browse.cleanPlaylistName
import app.chilifin.shared.browse.playlistFailureOf
import app.chilifin.shared.browse.visibleEntries
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.LibraryType
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaylistServiceTest {
    private val list = "66666666-6666-6666-6666-666666666601"
    private val items = "/Playlists/{playlistId}/Items"

    private fun playlist(id: String, name: String, mediaType: String) =
        """{"Name":"$name","Id":"$id","Type":"Playlist","MediaType":"$mediaType","ChildCount":2,"IsFolder":true}"""

    private fun entry(json: String, entryId: String?) =
        if (entryId == null) json else json.trimEnd().removeSuffix("}") + ""","PlaylistItemId":"$entryId"}"""

    private val apollo get() = Fixtures.movie
    private val ep1 get() = Fixtures.episode(Ids.EP1, 1)

    private fun writes(api: FakeApiClient) = api.calls.filter { it.method != HttpMethod.GET }

    @Test
    fun `lists video playlists by name and leaves audio playlists out`() = runTest {
        val api = FakeApiClient().apply {
            routes["GET /Items"] = Fixtures.result(
                playlist(list, "Movie night", "Video"),
                playlist("66666666-6666-6666-6666-666666666602", "Songs", "Audio"),
                playlist("66666666-6666-6666-6666-666666666603", "Empty", "Unknown"),
            )
        }
        val result = PlaylistService(testSession(api)).videoPlaylists()
        assertEquals(listOf("Movie night", "Empty"), result.map { it.name })
        assertTrue(result.all { it.kind == ItemKind.PLAYLIST })
        val q = api.callsTo("/Items").single().query
        assertEquals(true, q["recursive"])
        assertEquals(Ids.USER, q["userId"].toString())
        assertTrue(q["includeItemTypes"].toString().contains("Playlist"))
        assertTrue(writes(api).isEmpty())
    }

    @Test
    fun `a video twice in a playlist stays two entries with their own entry ids`() = runTest {
        val api = FakeApiClient().apply {
            routes["GET $items"] = Fixtures.result(entry(apollo, "e1"), entry(ep1, "e2"), entry(apollo, "e3"), entry(ep1, null))
        }
        val entries = PlaylistService(testSession(api)).entries(list)
        assertEquals(listOf("e1", "e2", "e3", null), entries.map { it.entryId })
        assertEquals(listOf(Ids.MOVIE, Ids.EP1, Ids.MOVIE, Ids.EP1), entries.map { it.item.id })
        assertEquals(4, entries.map { it.key }.toSet().size, "keys must be unique")
        assertFalse(entries.last().canRemove, "an entry without id cannot be removed")
        assertEquals(list, api.callsTo(items).single().pathParameters["playlistId"].toString())
    }

    @Test
    fun `entries are read page by page up to the total`() = runTest {
        val api = FakeApiClient()
        api.routes["GET $items"] = {
            when (api.callsTo(items).last().query["startIndex"]) {
                0 -> Fixtures.result(entry(apollo, "e1"), entry(ep1, "e2"), total = 3)
                2 -> Fixtures.result(entry(apollo, "e3"), total = 3, start = 2)
                else -> error("unexpected page")
            }
        }
        val entries = PlaylistService(testSession(api)).entries(list, pageSize = 2)
        assertEquals(listOf("e1", "e2", "e3"), entries.map { it.entryId })
        assertEquals(2, api.callsTo(items).size)
    }

    @Test
    fun `a server sending the same entry id twice gets unique keys and no removable copy`() = runTest {
        val api = FakeApiClient().apply { routes["GET $items"] = Fixtures.result(entry(apollo, "e1"), entry(apollo, "e1")) }
        val entries = PlaylistService(testSession(api)).entries(list)
        assertEquals(2, entries.map { it.key }.toSet().size)
        assertTrue(entries.none { it.canRemove })
        assertTrue(entries.all { it.entryId == null })
    }

    @Test
    fun `entries stay read only when a duplicate could be beyond the loading limit`() = runTest {
        val api = FakeApiClient().apply {
            routes["GET $items"] = Fixtures.result(entry(apollo, "e1"), entry(ep1, "e2"), total = 3)
        }
        val entries = PlaylistService(testSession(api)).entries(list, pageSize = 2, max = 2)
        assertEquals(2, entries.size)
        assertTrue(entries.none { it.canRemove })
    }

    @Test
    fun `removing sends exactly the one entry id and nothing else`() = runTest {
        val api = FakeApiClient().apply { routes["DELETE $items"] = 204 }
        PlaylistService(testSession(api)).removeEntry(list, "e3")
        val call = writes(api).single()
        assertEquals(HttpMethod.DELETE, call.method)
        assertEquals(items, call.path)
        assertEquals(list, call.pathParameters["playlistId"].toString())
        assertEquals(listOf("e3"), (call.query["entryIds"] as Collection<*>).map { it.toString() })
    }

    @Test
    fun `a blank entry id is refused before anything is sent`() = runTest {
        val api = FakeApiClient()
        assertFailsWith<IllegalArgumentException> { PlaylistService(testSession(api)).removeEntry(list, " ") }
        assertTrue(api.calls.isEmpty())
    }

    @Test
    fun `creating makes a private video playlist of the user with the trimmed name`() = runTest {
        val api = FakeApiClient().apply { routes["POST /Playlists"] = """{"Id":"$list"}""" }
        val id = PlaylistService(testSession(api)).create("  Movie   night ", listOf(Ids.MOVIE))
        assertEquals(list, id)
        val body = writes(api).single().body!!
        assertTrue(body.contains("\"Name\":\"Movie night\""), body)
        assertTrue(body.contains("\"IsPublic\":false"), body)
        assertTrue(body.contains("\"MediaType\":\"Video\""), body)
        assertTrue(body.contains(Ids.MOVIE), body)
        assertTrue(body.contains(Ids.USER), body)
    }

    @Test
    fun `an empty or too long name is refused before anything is sent`() = runTest {
        val api = FakeApiClient()
        val service = PlaylistService(testSession(api))
        assertFailsWith<IllegalArgumentException> { service.create("   ") }
        assertFailsWith<IllegalArgumentException> { service.create("x".repeat(201)) }
        assertTrue(api.calls.isEmpty())
        assertNull(cleanPlaylistName(""))
        assertEquals("a b", cleanPlaylistName(" a \t b "))
    }

    @Test
    fun `adding appends the title as the user`() = runTest {
        val api = FakeApiClient().apply { routes["POST $items"] = 204 }
        PlaylistService(testSession(api)).add(list, listOf(Ids.MOVIE))
        val call = writes(api).single()
        assertEquals(list, call.pathParameters["playlistId"].toString())
        assertEquals(listOf(Ids.MOVIE), (call.query["ids"] as Collection<*>).map { it.toString() })
        assertEquals(Ids.USER, call.query["userId"].toString())
    }

    @Test
    fun `access follows what Jellyfin answers to owner and user questions`() = runTest {
        suspend fun access(users: Any, self: Any?): PlaylistAccess {
            val api = FakeApiClient()
            api.routes["GET /Playlists/{playlistId}/Users"] = users
            if (self != null) api.routes["GET /Playlists/{playlistId}/Users/{userId}"] = self
            return PlaylistService(testSession(api)).access(list).also { assertTrue(writes(api).isEmpty()) }
        }
        assertEquals(PlaylistAccess.OWNER, access("[]", null))
        assertEquals(PlaylistAccess.EDITOR, access(403, """{"UserId":"${Ids.USER}","CanEdit":true}"""))
        assertEquals(PlaylistAccess.READ_ONLY, access(403, """{"UserId":"${Ids.USER}","CanEdit":false}"""))
        assertEquals(PlaylistAccess.READ_ONLY, access(403, 404))
        assertEquals(PlaylistAccess.UNKNOWN, access(403, 500))
        assertEquals(PlaylistAccess.UNKNOWN, access(404, null))
        assertEquals(PlaylistAccess.UNKNOWN, access(500, null))
        assertFalse(PlaylistAccess.READ_ONLY.mayChange)
        assertTrue(PlaylistAccess.UNKNOWN.mayChange)
    }

    @Test
    fun `failures map to what the user is told`() {
        assertEquals(PlaylistFailure.FORBIDDEN, playlistFailureOf(InvalidStatusException(403)))
        assertEquals(PlaylistFailure.NOT_FOUND, playlistFailureOf(InvalidStatusException(404)))
        assertEquals(PlaylistFailure.OTHER, playlistFailureOf(InvalidStatusException(500)))
        assertEquals(PlaylistFailure.OTHER, playlistFailureOf(RuntimeException("offline")))
    }

    @Test
    fun `filter and order change only the view`() = runTest {
        val api = FakeApiClient().apply {
            routes["GET $items"] = Fixtures.result(entry(ep1, "e1"), entry(apollo, "e2"), entry(Fixtures.episode(Ids.EP2, 2), "e3"))
        }
        val entries = PlaylistService(testSession(api)).entries(list)
        assertEquals(listOf("e1", "e2", "e3"), visibleEntries(entries, "", PlaylistOrder.ORIGINAL).map { it.entryId })
        assertEquals(listOf("e3", "e2", "e1"), visibleEntries(entries, "", PlaylistOrder.REVERSE).map { it.entryId })
        assertEquals(listOf("e2", "e1", "e3"), visibleEntries(entries, "", PlaylistOrder.TITLE).map { it.entryId })
        // The series name matches too.
        assertEquals(listOf("e3", "e1"), visibleEntries(entries, " test SHOW", PlaylistOrder.REVERSE).map { it.entryId })
        assertEquals(listOf("e2"), visibleEntries(entries, "apollo", PlaylistOrder.ORIGINAL).map { it.entryId })
        assertEquals(listOf("e1", "e2", "e3"), entries.map { it.entryId }, "the loaded list stays in playlist order")
    }

    @Test
    fun `collection shuffle reads the children in order and keeps only playable videos`() = runTest {
        val api = FakeApiClient().apply {
            routes["GET /Items"] = Fixtures.result(apollo, """{"Name":"Test Show","Id":"${Ids.SERIES}","Type":"Series","IsFolder":true}""", ep1)
        }
        val playback = CollectionPlayback(testSession(api))
        val videos = playback.videos("77777777-7777-7777-7777-777777777701")
        assertEquals(listOf(Ids.MOVIE, Ids.EP1), videos.map { it.id })
        val q = api.callsTo("/Items").single().query
        assertEquals("77777777-7777-7777-7777-777777777701", q["parentId"].toString())
        assertTrue(writes(api).isEmpty())
        val query = LibraryQuery(LibraryFilter(watched = LibraryRules.UNWATCHED))
        val parent = q.getValue("parentId").toString()
        playback.videos(parent, query = query)
        val filtered = api.callsTo("/Items").last().query
        assertEquals(false, filtered["isPlayed"])
        BrowseService(testSession(api)).folderPage(parent, LibraryType.MIXED, 0, 200, query)
        assertEquals(api.callsTo("/Items").last().query, filtered)
        val queue = playback.shuffledQueue(videos, kotlin.random.Random(7))!!
        assertEquals(videos.map { it.id }.sorted(), queue.entries.map { it.item.id }.sorted())
        assertNull(playback.shuffledQueue(emptyList()))
    }
}
