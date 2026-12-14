package app.chilifin.desktop.discover

import app.chilifin.desktop.discover.DiscoverHarness.Companion.API_KEY_PLUGIN
import app.chilifin.shared.discover.SeerrLogin
import app.chilifin.shared.discover.SeerrProblem
import app.chilifin.shared.discover.SeerrRequestResult
import app.chilifin.shared.discover.SeerrRow
import app.chilifin.shared.discover.SeerrSource
import app.chilifin.shared.model.MediaItem
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopDiscoverTest {
    private fun rows(h: DiscoverHarness) = SeerrRow.entries.forEach { h.seerr.routes["GET " + it.pathForTest()] = list(movie(it.ordinal + 1, it.name)) }

    private fun SeerrRow.pathForTest() = when (this) {
        SeerrRow.TRENDING -> "discover/trending"
        SeerrRow.POPULAR_MOVIES -> "discover/movies"
        SeerrRow.POPULAR_TV -> "discover/tv"
        SeerrRow.UPCOMING_MOVIES -> "discover/movies/upcoming"
        SeerrRow.UPCOMING_TV -> "discover/tv/upcoming"
    }

    private fun ready(h: DiscoverHarness) {
        rows(h)
        h.discover.open()
        assertIs<DiscoverConnection.Ready>(h.discover.connection.value)
    }

    @Test
    fun `nothing goes to Jellyfin's plugin or Seerr before the user asks`() {
        val h = DiscoverHarness(API_KEY_PLUGIN)
        h.discover.searchFromTab("   ")
        assertEquals(DiscoverConnection.Idle, h.discover.connection.value)
        assertTrue(h.jellyfin.paths.isEmpty())
        assertTrue(h.seerr.requests.isEmpty())
    }

    @Test
    fun `opening connects once through the plugin and loads every list once`() {
        val h = DiscoverHarness(API_KEY_PLUGIN)
        ready(h)
        h.discover.open()
        assertEquals(listOf("/wholphin/seerrsettings"), h.jellyfin.paths)
        assertEquals(1, h.seerr.count("GET discover/trending"))
        assertEquals(SeerrRow.entries.toSet(), h.discover.rows.value.filterValues { it is Loaded.Ready }.keys)
        assertTrue(h.seerr.requests.all { it.headers["X-Api-Key"] == "key-1" && it.url.startsWith("$SEERR/api/v1/") })
    }

    @Test
    fun `a late search answer does not replace the newer search`() {
        val h = DiscoverHarness(API_KEY_PLUGIN)
        ready(h)
        h.seerr.routes["GET search"] = { query: String -> list(movie(query.length, query.substringBefore('&'))) }
        val old = CompletableDeferred<Unit>()
        h.seerr.gates["GET search?query=alt&page=1&language=de"] = old
        h.discover.searchFromTab("alt")
        h.discover.searchFromTab("neu")
        old.complete(Unit)
        val shown = h.discover.tabSearch.value!!
        assertEquals("neu", shown.query)
        assertEquals("query=neu", assertIs<Loaded.Ready<List<app.chilifin.shared.discover.SeerrTitle>>>(shown.result).value.single().title)
    }

    @Test
    fun `details of an earlier title do not land in the dialog of the next one`() {
        val h = DiscoverHarness(API_KEY_PLUGIN)
        ready(h)
        val first = (h.discover.rows.value.getValue(SeerrRow.TRENDING) as Loaded.Ready).value.single()
        val second = (h.discover.rows.value.getValue(SeerrRow.POPULAR_MOVIES) as Loaded.Ready).value.single()
        h.seerr.routes["GET movie/${first.id}"] = movieDetails(first.id)
        h.seerr.routes["GET movie/${second.id}"] = movieDetails(second.id)
        val late = CompletableDeferred<Unit>()
        h.seerr.gates["GET movie/${first.id}"] = late
        h.discover.showDetails(first)
        h.discover.showDetails(second)
        late.complete(Unit)
        val d = h.discover.detail.value!!
        assertEquals(second.key, d.title.key)
        assertEquals(second.id, assertIs<Loaded.Ready<app.chilifin.shared.discover.SeerrDetails>>(d.details).value.title.id)
    }

    @Test
    fun `after an account change pending answers are dropped and nothing new starts`() {
        val h = DiscoverHarness(API_KEY_PLUGIN)
        rows(h)
        val pending = CompletableDeferred<Unit>()
        h.seerr.gates["GET discover/trending"] = pending
        h.discover.open()
        h.discover.close()
        pending.complete(Unit)
        assertEquals(Loaded.Loading, h.discover.rows.value[SeerrRow.TRENDING])
        val before = h.seerr.requests.size
        h.discover.retry()
        h.discover.searchFromTab("x")
        assertEquals(before, h.seerr.requests.size)
    }

    @Test
    fun `a request needs the confirmation and goes out once`() {
        val h = DiscoverHarness(API_KEY_PLUGIN)
        ready(h)
        val title = (h.discover.rows.value.getValue(SeerrRow.TRENDING) as Loaded.Ready).value.single()
        h.seerr.routes["GET movie/${title.id}"] = movieDetails(title.id)
        h.discover.showDetails(title)
        h.discover.sendRequest()
        assertEquals(0, h.seerr.count("POST request"))
        h.discover.askToConfirm()
        assertTrue(h.discover.detail.value!!.confirming)
        val slow = CompletableDeferred<Unit>()
        h.seerr.gates["POST request"] = slow
        h.discover.sendRequest()
        h.discover.sendRequest()
        h.discover.askToConfirm()
        assertTrue(h.discover.detail.value!!.sending)
        slow.complete(Unit)
        assertEquals(1, h.seerr.count("POST request"))
        assertEquals(SeerrRequestResult.SENT, h.discover.detail.value!!.result)
        assertEquals(false, h.discover.detail.value!!.confirming)
    }

    @Test
    fun `without Seerr settings the search tab shows no Seerr results and sends nothing to Seerr`() {
        val h = DiscoverHarness(plugin = null)
        h.discover.searchFromTab("film")
        assertEquals(DiscoverConnection.NotConfigured, h.discover.connection.value)
        assertNull(h.discover.tabSearch.value)
        assertTrue(h.seerr.requests.isEmpty())
    }

    @Test
    fun `an expired sign-in made on this PC is dropped and must be repeated`() {
        val h = DiscoverHarness(plugin = null)
        rows(h)
        h.seerr.routes["GET discover/trending"] = 401
        h.discover.signIn(SeerrLogin.Jellyfin(SEERR, "me", "pw"))
        assertEquals(DiscoverConnection.Failed(SeerrProblem.SIGN_IN, SeerrSource.MANUAL), h.discover.connection.value)
        // The same account on a new page: the sign-in is gone.
        val again = DiscoverHarness(plugin = null, logins = h.logins)
        again.discover.open()
        assertEquals(DiscoverConnection.NotConfigured, again.discover.connection.value)
    }

    @Test
    fun `a sign-in made on this PC is not used by another account`() {
        val h = DiscoverHarness(plugin = null, user = "aaaaaaaa-0000-0000-0000-000000000001")
        rows(h)
        h.discover.signIn(SeerrLogin.Jellyfin(SEERR, "me", "pw"))
        assertIs<DiscoverConnection.Ready>(h.discover.connection.value)
        val other = DiscoverHarness(plugin = null, logins = h.logins, user = "bbbbbbbb-0000-0000-0000-000000000002")
        other.discover.open()
        assertEquals(DiscoverConnection.NotConfigured, other.discover.connection.value)
    }

    @Test
    fun `open in library uses the signed-in account and reports a missing item`() {
        val id = "0123456789abcdef0123456789abcdef"
        val h = DiscoverHarness(API_KEY_PLUGIN, library = mutableMapOf(id to DiscoverHarness.item(id)))
        ready(h)
        val title = (h.discover.rows.value.getValue(SeerrRow.TRENDING) as Loaded.Ready).value.single()
        h.seerr.routes["GET movie/${title.id}"] = movieDetails(title.id, status = 5, jellyfin = id)
        h.discover.showDetails(title)
        val opened = mutableListOf<MediaItem>()
        h.discover.openInLibrary { opened += it }
        assertEquals(listOf(id), opened.map { it.id })
        assertNull(h.discover.detail.value)
        h.library.clear()
        h.discover.showDetails(title)
        h.discover.openInLibrary { opened += it }
        assertEquals(1, opened.size)
        assertEquals(LibraryLookup.NOT_FOUND, h.discover.detail.value!!.library)
    }

    private fun allReady(h: DiscoverHarness) = SeerrRow.entries.all { h.discover.rows.value[it] is Loaded.Ready }

    @Test
    fun `late list answers of an earlier attempt neither replace the new lists nor drop a working sign-in`() {
        val h = DiscoverHarness(plugin = null)
        rows(h)
        val late = CompletableDeferred<Unit>()
        h.seerr.gatesOnce["GET discover/trending"] = late
        h.discover.signIn(SeerrLogin.Jellyfin(SEERR, "me", "pw"))
        // "Try again": the same sign-in on this PC, the lists load again and arrive.
        h.discover.retry()
        assertIs<DiscoverConnection.Ready>(h.discover.connection.value)
        assertTrue(allReady(h))
        val fresh = h.discover.rows.value
        // Now the first attempt's answer arrives: Seerr rejected that session back then.
        h.seerr.routes["GET discover/trending"] = 401
        late.complete(Unit)
        assertEquals(fresh, h.discover.rows.value)
        assertIs<DiscoverConnection.Ready>(h.discover.connection.value)
        // The sign-in is still kept for the account (it talks to the same fake Seerr).
        rows(h)
        val again = DiscoverHarness(plugin = null, logins = h.logins)
        again.discover.open()
        assertIs<DiscoverConnection.Ready>(again.discover.connection.value)
    }

    @Test
    fun `a late list answer does not replace the lists loaded again`() {
        val h = DiscoverHarness(API_KEY_PLUGIN)
        rows(h)
        val late = CompletableDeferred<Unit>()
        h.seerr.gatesOnce["GET discover/trending"] = late
        h.discover.open()
        assertEquals(Loaded.Loading, h.discover.rows.value[SeerrRow.TRENDING])
        h.discover.reloadRows()
        assertTrue(allReady(h))
        val fresh = h.discover.rows.value
        h.seerr.routes["GET discover/trending"] = 500
        late.complete(Unit)
        assertEquals(fresh, h.discover.rows.value)
        assertIs<DiscoverConnection.Ready>(h.discover.connection.value)
    }

    @Test
    fun `a late answer of the same search typed again does not replace the newer one`() {
        val h = DiscoverHarness(API_KEY_PLUGIN)
        ready(h)
        h.seerr.routes["GET search"] = list(movie(1, "Film"))
        val late = CompletableDeferred<Unit>()
        h.seerr.gatesOnce["GET search"] = late
        h.discover.searchPage("film")
        h.discover.searchPage("film")
        val fresh = assertIs<Loaded.Ready<List<app.chilifin.shared.discover.SeerrTitle>>>(h.discover.pageSearch.value!!.result)
        h.seerr.routes["GET search"] = 401
        late.complete(Unit)
        assertEquals(fresh, h.discover.pageSearch.value!!.result)
        assertIs<DiscoverConnection.Ready>(h.discover.connection.value)
    }

    /** Opens the first trending title and confirms its request, without sending yet. */
    private fun confirmed(h: DiscoverHarness) {
        val title = (h.discover.rows.value.getValue(SeerrRow.TRENDING) as Loaded.Ready).value.single()
        h.seerr.routes["GET movie/${title.id}"] = movieDetails(title.id)
        h.discover.showDetails(title)
        h.discover.askToConfirm()
        assertTrue(h.discover.detail.value!!.confirming)
    }

    private fun assertDetached(h: DiscoverHarness) {
        val d = h.discover.detail.value!!
        assertEquals(SeerrRequestResult.OWNER_CHANGED, d.result)
        assertNull(h.discover.offer(d))
        assertFalse(h.discover.canRequest(d))
        h.discover.askToConfirm()
        h.discover.sendRequest()
        assertFalse(h.discover.detail.value!!.confirming)
        assertEquals(0, h.seerr.count("POST request"))
    }

    @Test
    fun `a plugin removed during the detail check cannot receive the confirmed request`() {
        val h = DiscoverHarness(API_KEY_PLUGIN)
        ready(h)
        confirmed(h)
        val late = CompletableDeferred<Unit>()
        h.seerr.gatesOnce["GET movie/1"] = late
        h.discover.sendRequest()
        assertTrue(h.discover.detail.value!!.sending)
        h.jellyfin.pluginSettings = null
        late.complete(Unit)
        assertDetached(h)
        assertEquals(DiscoverConnection.NotConfigured, h.discover.connection.value)
    }

    @Test
    fun `a parallel sign-in error cancels a send even if a different user connects before details return`() {
        val h = DiscoverHarness()
        rows(h)
        h.discover.signIn(SeerrLogin.Jellyfin(SEERR, "first", "pw"))
        confirmed(h)
        val late = CompletableDeferred<Unit>()
        h.seerr.gatesOnce["GET movie/1"] = late
        h.discover.sendRequest()
        assertTrue(h.discover.detail.value!!.sending)
        h.seerr.routes["GET search"] = 401
        h.discover.searchPage("another title")
        assertIs<DiscoverConnection.Failed>(h.discover.connection.value)
        h.seerr.routes["GET auth/me"] = """{"id":8,"displayName":"Second","permissions":32}"""
        h.discover.signIn(SeerrLogin.Jellyfin(SEERR, "second", "pw"))
        val second = assertIs<DiscoverConnection.Ready>(h.discover.connection.value)
        assertEquals(8, second.connection.user.id)
        late.complete(Unit)
        assertEquals(0, h.seerr.count("POST request"))
        assertEquals(second, h.discover.connection.value)
        assertNull(h.discover.detail.value)
    }

    @Test
    fun `retrying the same connection cancels a confirmed but still pending send`() {
        val h = DiscoverHarness()
        rows(h)
        h.discover.signIn(SeerrLogin.Jellyfin(SEERR, "me", "pw"))
        confirmed(h)
        val late = CompletableDeferred<Unit>()
        h.seerr.gatesOnce["GET movie/1"] = late
        h.discover.sendRequest()
        assertTrue(h.discover.detail.value!!.sending)
        h.discover.retry()
        assertIs<DiscoverConnection.Ready>(h.discover.connection.value)
        late.complete(Unit)
        assertEquals(0, h.seerr.count("POST request"))
        confirmed(h)
        h.discover.sendRequest()
        assertEquals(1, h.seerr.count("POST request"))
    }

    @Test
    fun `a confirmed request is not sent once the plugin settings are gone`() {
        val h = DiscoverHarness(API_KEY_PLUGIN)
        ready(h)
        confirmed(h)
        h.jellyfin.pluginSettings = null
        h.discover.sendRequest()
        assertEquals(0, h.seerr.count("POST request"))
        assertEquals(DiscoverConnection.NotConfigured, h.discover.connection.value)
        assertDetached(h)
    }

    @Test
    fun `a confirmed request is not sent once the plugin leads to another Seerr`() {
        val h = DiscoverHarness(API_KEY_PLUGIN)
        ready(h)
        confirmed(h)
        h.jellyfin.pluginSettings = """{"serverUrl":"http://other-seerr.test:5055","login":{"type":"ApiKey","apiKey":"key-2"}}"""
        h.discover.sendRequest()
        assertEquals(0, h.seerr.count("POST request"))
        // Connected again, to the Seerr the plugin names now; the old dialog cannot request there.
        assertEquals("http://other-seerr.test:5055", assertIs<DiscoverConnection.Ready>(h.discover.connection.value).connection.address)
        assertDetached(h)
    }

    @Test
    fun `a changed Seerr user drops the sign-in made on this PC instead of reconnecting with it`() {
        val h = DiscoverHarness(plugin = null)
        rows(h)
        h.discover.signIn(SeerrLogin.Jellyfin(SEERR, "me", "pw"))
        assertIs<DiscoverConnection.Ready>(h.discover.connection.value)
        confirmed(h)
        h.seerr.routes["GET auth/me"] = """{"id":8,"displayName":"Someone else","permissions":32}"""
        h.discover.sendRequest()
        assertEquals(0, h.seerr.count("POST request"))
        assertEquals(DiscoverConnection.NotConfigured, h.discover.connection.value)
        assertDetached(h)
        val again = DiscoverHarness(plugin = null, logins = h.logins)
        again.discover.open()
        assertEquals(DiscoverConnection.NotConfigured, again.discover.connection.value)
    }
}
