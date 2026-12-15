package app.chilifin.desktop.ui

import app.chilifin.desktop.ui.screens.EnglishPlaylistStrings
import app.chilifin.desktop.ui.screens.GermanPlaylistStrings
import app.chilifin.desktop.ui.screens.text
import app.chilifin.shared.auth.Session
import app.chilifin.shared.browse.CollectionPlayback
import app.chilifin.shared.browse.PlayQueue
import app.chilifin.shared.browse.PlaylistAccess
import app.chilifin.shared.browse.PlaylistFailure
import app.chilifin.shared.browse.PlaylistOrder
import app.chilifin.shared.browse.PlaylistService
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.store.StoredServer
import app.chilifin.shared.store.StoredUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.jellyfin.sdk.api.client.HttpMethod
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Playlist changes as the PC app makes them: wired like AppState wires them, against a fake
 * Jellyfin, with the background and UI threads run step by step by the test.
 */
class PlaylistActionsTest {
    private val playlistId = "66666666-6666-6666-6666-666666666601"
    private val items = "/Playlists/{playlistId}/Items"

    private fun entry(json: String, entryId: String) = json.trimEnd().removeSuffix("}") + ""","PlaylistItemId":"$entryId"}"""

    /** Apollo 11 twice (e1, e3) and episode 1 (e2). */
    private fun playlistApi() = FakeBrowseApi().apply {
        routes["GET $items"] = TestItems.result(
            entry(TestItems.movie(), "e1"), entry(TestItems.episode(TestItems.EP1, 1), "e2"), entry(TestItems.movie(), "e3"),
        )
        routes["GET /Playlists/{playlistId}/Users"] = "[]"
        routes["DELETE $items"] = 204
        routes["POST $items"] = 204
    }

    private class Harness(val api: FakeBrowseApi) {
        val session = Session(StoredServer("server-1", "Test server", api.baseUrl), StoredUser(TestItems.USER, "tester"), api)
        val service = PlaylistService(session)
        var current = true
        val background = ArrayDeque<suspend () -> Unit>()
        val ui = ArrayDeque<() -> Unit>()
        val actions = PlaylistActions(service, { background += it }, { ui += it }, { current })

        suspend fun runBackground() {
            while (background.isNotEmpty()) {
                try {
                    background.removeFirst().invoke()
                } catch (e: CancellationException) {
                    // Cancelled like the app's background job; its finally block already ran.
                }
            }
        }

        fun runUi() {
            while (ui.isNotEmpty()) ui.removeFirst().invoke()
        }

        suspend fun settle() {
            runBackground()
            runUi()
        }

        suspend fun page(): PlaylistPage = PlaylistPage("66666666-6666-6666-6666-666666666601", "Movie night", service, Tab.LIBRARY, actions).also {
            it.entries.refresh()
            it.access.refresh()
        }
    }

    @Test
    fun `moves the selected copy exactly once in server order`() = runBlocking {
        val h = Harness(playlistApi())
        val path = "$items/{itemId}/Move/{newIndex}"
        h.api.routes["POST $path"] = 204
        val page = h.page()
        val second = page.entries.value!!.last()
        assertFalse(page.actions.move(page, second, 1))
        page.filter = "Apollo"
        assertFalse(page.actions.move(page, second, -1))
        page.filter = ""
        page.order = PlaylistOrder.TITLE
        assertFalse(page.actions.move(page, second, -1))
        page.order = PlaylistOrder.ORIGINAL
        assertTrue(page.actions.move(page, second, -1))
        assertFalse(page.actions.move(page, second, -1))
        h.settle()
        val call = h.api.writes.single()
        assertEquals(path, call.path)
        assertEquals("e3", call.pathParameters["itemId"])
        assertEquals("1", call.pathParameters["newIndex"].toString())
        assertEquals(listOf("e1", "e3", "e2"), page.entries.value!!.map { it.entryId })
        page.access.updateValue { PlaylistAccess.READ_ONLY }
        assertFalse(page.actions.move(page, second, 1))
    }

    @Test
    fun `a double click removes exactly the clicked copy and nothing else`() = runBlocking {
        val h = Harness(playlistApi())
        val page = h.page()
        val second = page.entries.value!!.single { it.entryId == "e3" }
        assertTrue(page.actions.remove(page, second))
        assertFalse(page.actions.remove(page, second), "a second click while the first runs is ignored")
        assertTrue(page.actions.busy)
        h.settle()
        val deletes = h.api.callsTo(HttpMethod.DELETE, items)
        assertEquals(1, deletes.size)
        assertEquals(listOf("e3"), (deletes.single().query["entryIds"] as Collection<*>).map { it.toString() })
        assertEquals(listOf("e1", "e2"), page.entries.value!!.map { it.entryId }, "the other copy stays")
        assertEquals(PlaylistNotice.Removed("Apollo 11"), page.actions.notice)
        assertFalse(page.actions.busy)
        assertEquals(1, page.reloads, "the page reads the list again after a change")
        assertEquals(1, h.api.writes.size)
    }

    @Test
    fun `a newly ambiguous id blocks both copies and an old removal confirmation`() = runBlocking {
        val h = Harness(playlistApi())
        val page = h.page()
        val previous = page.entries.value!!.first()
        h.api.routes["GET $items"] = TestItems.result(entry(TestItems.movie(), "e1"), entry(TestItems.movie(), "e1"))
        page.entries.refresh()
        assertFalse(page.actions.remove(page, previous))
        page.entries.value!!.forEachIndexed { index, entry ->
            assertFalse(page.actions.remove(page, entry))
            assertFalse(page.actions.move(page, entry, if (index == 0) 1 else -1))
        }
        h.settle()
        assertTrue(h.api.writes.isEmpty())
    }

    @Test
    fun `an older read that finishes later cannot bring a removed entry back`() = runBlocking {
        val h = Harness(playlistApi())
        val page = h.page()
        val gate = CompletableDeferred<Unit>()
        h.api.beforeResponse = { call -> if (call.method == HttpMethod.GET && call.path == items) gate.await() }
        val staleRead = launch(start = CoroutineStart.UNDISPATCHED) { page.entries.refresh() }
        h.api.beforeResponse = {}
        page.actions.remove(page, page.entries.value!!.first { it.entryId == "e1" })
        h.settle()
        gate.complete(Unit)
        staleRead.join()
        assertEquals(listOf("e2", "e3"), page.entries.value!!.map { it.entryId })
    }

    @Test
    fun `a refused removal keeps the entry, says why and offers no further removal`() = runBlocking {
        val h = Harness(playlistApi().apply { routes["DELETE $items"] = 403 })
        val page = h.page()
        val first = page.entries.value!!.first()
        page.actions.remove(page, first)
        h.settle()
        assertEquals(3, page.entries.value!!.size)
        assertEquals(PlaylistNotice.Failed(PlaylistFailure.FORBIDDEN), page.actions.notice)
        assertFalse(page.mayChange)
        assertFalse(page.actions.remove(page, first), "nothing is sent to a read-only playlist")
        assertEquals(PlaylistNotice.ReadOnly, page.actions.notice)
        assertEquals(1, h.api.callsTo(HttpMethod.DELETE, items).size)
    }

    @Test
    fun `a read-only playlist sends nothing`() = runBlocking {
        val h = Harness(
            playlistApi().apply {
                routes["GET /Playlists/{playlistId}/Users"] = 403
                routes["GET /Playlists/{playlistId}/Users/{userId}"] = """{"UserId":"${TestItems.USER}","CanEdit":false}"""
            },
        )
        val page = h.page()
        assertEquals(PlaylistAccess.READ_ONLY, page.access.value)
        assertFalse(page.actions.remove(page, page.entries.value!!.first()))
        h.settle()
        assertTrue(h.api.writes.isEmpty())
    }

    @Test
    fun `a late answer after an account switch changes nothing`() = runBlocking {
        val h = Harness(playlistApi())
        val page = h.page()
        page.actions.remove(page, page.entries.value!!.first())
        h.runBackground()
        h.current = false
        h.runUi()
        assertEquals(3, page.entries.value!!.size)
        assertNull(page.actions.notice)
        assertFalse(page.actions.busy)
        assertFalse(page.actions.remove(page, page.entries.value!!.first()), "the old account's page sends nothing more")
    }

    @Test
    fun `adding checks the playlist's access first and sends nothing to a read-only one`() = runBlocking {
        val api = playlistApi().apply {
            routes["GET /Playlists/{playlistId}/Users"] = 403
            routes["GET /Playlists/{playlistId}/Users/{userId}"] = 404
        }
        val h = Harness(api)
        val playlist = MediaItem(playlistId, "Shared list", ItemKind.PLAYLIST)
        val movie = MediaItem(TestItems.MOVIE, "Apollo 11", ItemKind.MOVIE)
        var added = false
        h.actions.add(playlist, movie) { added = true }
        h.settle()
        assertEquals(PlaylistNotice.ReadOnly, h.actions.notice)
        assertFalse(added)
        assertTrue(api.writes.isEmpty())

        api.routes["GET /Playlists/{playlistId}/Users"] = "[]"
        h.actions.add(playlist, movie) { added = true }
        assertFalse(h.actions.add(playlist, movie), "one change at a time")
        h.settle()
        assertTrue(added)
        assertEquals(PlaylistNotice.Added("Apollo 11", "Shared list"), h.actions.notice)
        assertEquals(1, api.callsTo(HttpMethod.POST, items).size)
    }

    @Test
    fun `creating needs a usable name and reports the new playlist`() = runBlocking {
        val api = playlistApi().apply { routes["POST /Playlists"] = """{"Id":"$playlistId"}""" }
        val h = Harness(api)
        assertFalse(h.actions.create("   "))
        assertEquals(PlaylistNotice.NameInvalid, h.actions.notice)
        assertTrue(api.writes.isEmpty())
        var created: String? = null
        val movie = MediaItem(TestItems.MOVIE, "Apollo 11", ItemKind.MOVIE)
        h.actions.create(" Movie night ", movie) { id, _ -> created = id }
        h.settle()
        assertEquals(playlistId, created)
        assertEquals(PlaylistNotice.Added("Apollo 11", "Movie night"), h.actions.notice)
    }

    @Test
    fun `the page plays what it shows, from the clicked copy, and stops at the end`() = runBlocking {
        val h = Harness(playlistApi())
        val page = h.page()
        page.order = PlaylistOrder.REVERSE
        val q = assertNotNull(page.queueFrom(page.entries.value!!.single { it.entryId == "e3" }))
        assertEquals(listOf("e3", "e2", "e1"), q.entries.map { it.key })
        assertEquals(0, q.index)
        val end = q.next()!!.next()!!
        assertNull(end.next())
        assertEquals(h.session.key, q.accountKey)
        page.filter = "episode"
        assertEquals(listOf("e2"), page.queueAll()!!.entries.map { it.key })
        assertEquals(mapOf("e1" to 1, "e2" to 2, "e3" to 3), page.positions(), "positions stay those of the playlist")
        assertEquals(2, page.copiesOf(page.entries.value!!.first()))
    }

    @Test
    fun `collection shuffle reads once per click and drops a late answer for another account`() = runBlocking {
        val api = FakeBrowseApi().apply {
            routes["GET /Items"] = TestItems.result(TestItems.movie(), TestItems.series, TestItems.episode(TestItems.EP1, 1))
        }
        val h = Harness(api)
        var current = true
        val background = ArrayDeque<suspend () -> Unit>()
        val ui = ArrayDeque<() -> Unit>()
        val shuffle = CollectionShuffle(CollectionPlayback(h.session), { background += it }, { ui += it }, { current }, Random(3))
        val played = mutableListOf<PlayQueue>()
        assertTrue(shuffle.start("77777777-7777-7777-7777-777777777701") { played += it })
        assertFalse(shuffle.start("77777777-7777-7777-7777-777777777701") { played += it })
        while (background.isNotEmpty()) background.removeFirst().invoke()
        while (ui.isNotEmpty()) ui.removeFirst().invoke()
        assertEquals(1, played.size)
        assertEquals(setOf(TestItems.MOVIE, TestItems.EP1), played.single().entries.map { it.item.id }.toSet())
        assertEquals(1, api.calls.size)

        shuffle.start("77777777-7777-7777-7777-777777777701") { played += it }
        while (background.isNotEmpty()) background.removeFirst().invoke()
        current = false
        while (ui.isNotEmpty()) ui.removeFirst().invoke()
        assertEquals(1, played.size, "the other account's player gets nothing")
        assertTrue(api.writes.isEmpty())
    }

    @Test
    fun `every notice has an English and a German text`() {
        val notices = listOf(
            PlaylistNotice.Added("A", "B"), PlaylistNotice.Created("B"), PlaylistNotice.Removed("A"),
            PlaylistNotice.ReadOnly, PlaylistNotice.NameInvalid, PlaylistNotice.NothingToPlay,
        ) + PlaylistFailure.entries.map { PlaylistNotice.Failed(it) }
        notices.forEach { n ->
            val en = EnglishPlaylistStrings.text(n)
            val de = GermanPlaylistStrings.text(n)
            assertTrue(!en.isNullOrBlank() && !de.isNullOrBlank(), n.toString())
            if (n !is PlaylistNotice.Created) assertNotEquals(en, de, n.toString())
        }
        PlaylistOrder.entries.forEach { assertTrue(GermanPlaylistStrings.order(it).isNotBlank()) }
    }
}
