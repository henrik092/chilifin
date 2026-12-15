package app.chilifin.desktop.ui

import app.chilifin.shared.browse.BrowseService
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.jellyfin.sdk.api.client.HttpMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The watched toggle of the PC app as the user meets it: wired like AppState wires it, against a
 * fake Jellyfin, with the background and UI threads run step by step by the test.
 */
class WatchedActionsTest {
    private val playedPath = "/UserPlayedItems/{itemId}"

    private class Harness(val api: FakeBrowseApi, val browse: BrowseService = api.browse()) {
        val stack = mutableListOf<Page>()
        var current = true
        var settled = 0
        val background = ArrayDeque<suspend () -> Unit>()
        val ui = ArrayDeque<() -> Unit>()
        val actions = WatchedActions(
            owner = browse,
            write = browse::setPlayed,
            runInBackground = { background += it },
            onUiThread = { ui += it },
            isCurrent = { current },
            onConfirmed = { id, state -> stack.applyPlayed(id, state) },
            onSettled = { _, _ -> settled++ },
        )

        /** Runs the queued writes; a cancelled one ends like the app's background job would. */
        suspend fun runBackground() {
            while (background.isNotEmpty()) {
                try {
                    background.removeFirst().invoke()
                } catch (e: CancellationException) {
                    // The job was cancelled (window closing); its finally block already ran.
                }
            }
        }

        fun runUi() {
            while (ui.isNotEmpty()) ui.removeFirst().invoke()
        }

        suspend fun movieOnPage(): Page.Movie = Page.Movie(TestItems.MOVIE, browse, Tab.LIBRARY).also {
            it.item.refresh()
            stack += it
        }

        suspend fun seriesOnPage(): Page.Series = Page.Series(TestItems.SERIES, TestItems.SEASON, browse, Tab.LIBRARY).also { page ->
            page.series.refresh()
            page.toPlay.refresh()
            page.episodes[TestItems.SEASON] = Loader { browse.episodes(TestItems.SERIES, TestItems.SEASON) }
            page.episodes.getValue(TestItems.SEASON).refresh()
            stack += page
        }
    }

    private fun movieApi() = FakeBrowseApi().apply {
        routes["GET /Items/{itemId}"] = TestItems.movie()
        routes["POST $playedPath"] = TestItems.userData(TestItems.MOVIE, played = true)
    }

    @Test
    fun `a double click sends one request and the page shows the confirmed state`() = runBlocking {
        val h = Harness(movieApi())
        val page = h.movieOnPage()
        val shown = page.item.value!!
        assertFalse(shown.played)

        assertTrue(h.actions.toggle(shown))
        assertFalse(h.actions.toggle(shown), "a second click while saving is ignored")
        assertEquals(WatchedSave.SAVING, h.actions.state(TestItems.MOVIE))
        assertTrue(h.api.writes.isEmpty(), "nothing is written before the background step runs")

        h.runBackground()
        assertEquals(WatchedSave.SAVING, h.actions.state(TestItems.MOVIE), "state changes only on the UI thread")
        h.runUi()

        assertEquals(1, h.api.writes.size)
        assertEquals(HttpMethod.POST, h.api.writes.single().method)
        assertEquals(TestItems.USER, h.api.writes.single().query["userId"].toString())
        assertNull(h.actions.state(TestItems.MOVIE))
        assertTrue(page.item.value!!.played)
        assertEquals(1, h.settled, "other pages reload once")
    }

    @Test
    fun `the request sends the opposite of what the page shows`() = runBlocking {
        val api = movieApi().apply {
            routes["GET /Items/{itemId}"] = TestItems.movie(played = true, favorite = true)
            routes["DELETE $playedPath"] = TestItems.userData(TestItems.MOVIE, played = false, favorite = true)
        }
        val h = Harness(api)
        val page = h.movieOnPage()
        h.actions.toggle(page.item.value!!)
        h.runBackground()
        h.runUi()
        assertEquals(listOf(HttpMethod.DELETE), api.writes.map { it.method })
        assertFalse(page.item.value!!.played)
        assertTrue(page.item.value!!.isFavorite, "the favorite stays untouched")
    }

    @Test
    fun `a failed change keeps the shown state, reports it and can be tried again`() = runBlocking {
        val api = movieApi().apply { routes["POST $playedPath"] = 503 }
        val h = Harness(api)
        val page = h.movieOnPage()
        h.actions.toggle(page.item.value!!)
        h.runBackground()
        h.runUi()

        assertEquals(WatchedSave.FAILED, h.actions.state(TestItems.MOVIE))
        assertFalse(page.item.value!!.played)
        assertEquals(1, h.settled, "an uncertain write still lets the pages reconcile")

        api.routes["POST $playedPath"] = TestItems.userData(TestItems.MOVIE, played = true)
        assertTrue(h.actions.toggle(page.item.value!!), "the button stays usable after a failure")
        h.runBackground()
        h.runUi()
        assertEquals(2, api.writes.size)
        assertNull(h.actions.state(TestItems.MOVIE))
        assertTrue(page.item.value!!.played)
    }

    @Test
    fun `an answer that arrives after an account change is dropped`() = runBlocking {
        val h = Harness(movieApi())
        val page = h.movieOnPage()
        h.actions.toggle(page.item.value!!)
        h.runBackground()
        h.current = false
        h.runUi()
        assertFalse(page.item.value!!.played)
        assertEquals(0, h.settled)
    }

    @Test
    fun `a page read that started before the write cannot bring back the old state`() = runBlocking {
        val api = movieApi()
        val h = Harness(api)
        val page = h.movieOnPage()
        val gate = CompletableDeferred<Unit>()
        api.beforeResponse = { call -> if (call.method == HttpMethod.GET) gate.await() }
        // A refresh (e.g. after closing the player) is still waiting for its old answer.
        val staleRead = launch(start = CoroutineStart.UNDISPATCHED) { page.item.refresh() }

        h.actions.toggle(page.item.value!!)
        h.runBackground()
        h.runUi()
        assertTrue(page.item.value!!.played)

        gate.complete(Unit)
        staleRead.join()
        assertTrue(page.item.value!!.played, "the late read must not show 'unwatched' again")
    }

    @Test
    fun `an episode change reaches every open view of it`() = runBlocking {
        val api = FakeBrowseApi().apply {
            routes["GET /Items/{itemId}"] = TestItems.series
            routes["GET /Shows/NextUp"] = TestItems.result(TestItems.episode(TestItems.EP1, 1))
            routes["GET /Shows/{seriesId}/Episodes"] =
                TestItems.result(TestItems.episode(TestItems.EP1, 1), TestItems.episode(TestItems.EP2, 2))
            routes["POST $playedPath"] = TestItems.userData(TestItems.EP1, played = true)
        }
        val h = Harness(api)
        // The same series twice in the back stack, e.g. opened again from "similar titles".
        val first = h.seriesOnPage()
        val second = h.seriesOnPage()
        val episode = first.episodes.getValue(TestItems.SEASON).value!!.first()

        h.actions.toggle(episode)
        assertFalse(h.actions.toggle(second.episodes.getValue(TestItems.SEASON).value!!.first()), "one shared saving state")
        h.runBackground()
        h.runUi()

        listOf(first, second).forEach { page ->
            val episodes = page.episodes.getValue(TestItems.SEASON).value!!
            assertTrue(episodes.single { it.id == TestItems.EP1 }.played)
            assertFalse(episodes.single { it.id == TestItems.EP2 }.played, "other episodes stay as they are")
            assertTrue(page.toPlay.value!!.played)
        }
        assertEquals(1, api.writes.size)
    }

    @Test
    fun `series and seasons are never marked with one click`() = runBlocking {
        val h = Harness(movieApi())
        assertFalse(h.actions.toggle(MediaItem(TestItems.SERIES, "Test Show", ItemKind.SERIES)))
        assertFalse(h.actions.toggle(MediaItem(TestItems.SEASON, "Season 1", ItemKind.SEASON)))
        assertTrue(h.background.isEmpty())
        assertTrue(h.api.calls.isEmpty())
    }

    @Test
    fun `only confirmation starts a group change and episode writes cannot overlap it`() = runBlocking {
        val api = movieApi().apply { routes["POST $playedPath"] = { TestItems.userData(TestItems.SERIES, played = true) } }
        val h = Harness(api)
        val show = MediaItem(TestItems.SERIES, "Test Show", ItemKind.SERIES)
        val episode = MediaItem(TestItems.EP1, "Episode 1", ItemKind.EPISODE)
        assertTrue(h.actions.confirmedGroup(show) { h.browse.setPlayed(show.id, true) })
        assertFalse(h.actions.toggle(episode))
        assertEquals(WatchedSave.SAVING, h.actions.state(episode.id))
        h.runBackground()
        h.runUi()
        assertEquals(show.id, api.writes.single().pathParameters["itemId"].toString())
        assertNull(h.actions.state(show.id))
        assertNull(h.actions.state(episode.id))
        assertTrue(h.actions.toggle(episode))
        assertEquals(WatchedSave.SAVING, h.actions.state(show.id, group = true))
        assertFalse(h.actions.confirmedGroup(show) { error("must wait for episode") })
    }

    @Test
    fun `removal explicitly clears a resume point only once`() = runBlocking {
        val api = movieApi().apply { routes["DELETE $playedPath"] = { TestItems.userData(TestItems.MOVIE, played = false) } }
        val h = Harness(api)
        val item = MediaItem(TestItems.MOVIE, "Test", ItemKind.MOVIE, positionTicks = 500)
        assertTrue(h.actions.removeFromHome(item, null))
        assertFalse(h.actions.removeFromHome(item, null))
        h.runBackground()
        h.runUi()
        assertEquals("DELETE", api.writes.single().method.toString())
        assertNull(h.actions.state(item.id))
    }

    @Test
    fun `a failed Next up preference write stays visible after clearing the episode`() = runBlocking {
        val api = movieApi().apply { routes["DELETE $playedPath"] = { TestItems.userData(TestItems.EP1) } }
        val h = Harness(api)
        val item = MediaItem(TestItems.EP1, "One", ItemKind.EPISODE, seriesId = TestItems.SERIES)
        var cleared = false
        assertTrue(h.actions.removeFromHome(item) {
            cleared = api.writes.single().method.toString() == "DELETE"
            error("preferences unavailable")
        })
        h.runBackground()
        h.runUi()
        assertTrue(cleared)
        assertEquals(item, h.actions.failedRemoval)
        assertNull(h.actions.state(item.id))
        h.actions.dismissRemovalError(item)
        assertNull(h.actions.failedRemoval)
    }

    @Test
    fun `different items save independently`() = runBlocking {
        val api = movieApi().apply { routes["POST $playedPath"] = { TestItems.userData(TestItems.MOVIE, played = true) } }
        val h = Harness(api)
        assertTrue(h.actions.toggle(MediaItem(TestItems.EP1, "Episode 1", ItemKind.EPISODE)))
        assertTrue(h.actions.toggle(MediaItem(TestItems.EP2, "Episode 2", ItemKind.EPISODE)))
        h.runBackground()
        h.runUi()
        assertEquals(listOf(TestItems.EP1, TestItems.EP2), api.writes.map { it.pathParameters["itemId"].toString() })
        assertNull(h.actions.state(TestItems.EP1))
        assertNull(h.actions.state(TestItems.EP2))
    }

    @Test
    fun `a write cancelled while the window closes clears saving and lets the pages reconcile`() = runBlocking {
        val api = movieApi().apply { routes["POST $playedPath"] = { throw CancellationException("window closed") } }
        val h = Harness(api)
        val page = h.movieOnPage()
        h.actions.toggle(page.item.value!!)
        h.runBackground()
        h.runUi()
        assertNull(h.actions.state(TestItems.MOVIE))
        assertFalse(page.item.value!!.played)
        assertEquals(1, h.settled)
    }
}
