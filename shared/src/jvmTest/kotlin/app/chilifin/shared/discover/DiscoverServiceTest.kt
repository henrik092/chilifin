package app.chilifin.shared.discover

import app.chilifin.shared.FakeApiClient
import app.chilifin.shared.discover.SeerrJsonFixtures.REQUEST
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DiscoverServiceTest {
    private val f = SeerrJsonFixtures
    private val pluginPath = "GET /wholphin/seerrsettings"

    private fun seerr(user: String = f.user(), settings: String = f.settings()) = FakeSeerr(
        mutableMapOf(
            "GET auth/me" to user,
            "GET settings/public" to settings,
            "POST auth/local" to "{}",
            "POST auth/jellyfin" to "{}",
            "POST request" to "{}",
        ),
    )

    private class Setup(val api: FakeApiClient, val seerr: FakeSeerr, val logins: SeerrDeviceLogins, val service: DiscoverService)

    private fun setup(seerr: FakeSeerr = seerr(), logins: SeerrDeviceLogins = SeerrDeviceLogins(), user: String = "11111111-1111-1111-1111-111111111111"): Setup {
        val api = FakeApiClient()
        return Setup(api, seerr, logins, DiscoverService(seerrSession(api, user), { seerr }, logins))
    }

    @Test
    fun `without plugin settings and without a sign-in nothing goes to Seerr`() = runTest {
        val s = setup()
        assertEquals(SeerrSetup.NotConfigured, s.service.connect())
        assertEquals(1, s.api.callsTo("/wholphin/seerrsettings").size)
        assertTrue(s.seerr.requests.isEmpty())
    }

    @Test
    fun `plugin API key is used as header to Seerr only, the Jellyfin token never`() = runTest {
        val s = setup()
        s.api.routes[pluginPath] = """{"serverUrl":"$SEERR/api/v1","login":{"type":"ApiKey","apiKey":"key-1"}}"""
        val ready = assertIs<SeerrSetup.Ready>(s.service.connect())
        assertEquals(SeerrSource.SERVER, ready.connection.source)
        assertEquals(SEERR, ready.connection.address)
        assertEquals(7, ready.connection.owner.seerrUserId)
        assertTrue(s.seerr.requests.all { it.url.startsWith("$SEERR/api/v1/") && it.headers["X-Api-Key"] == "key-1" })
        assertTrue(s.seerr.requests.none { r -> "test-token" in r.url || r.headers.values.any { "test-token" in it } || "key-1" in r.url })
        assertTrue(s.seerr.posts("auth/local").isEmpty())
    }

    @Test
    fun `plugin Seerr login signs in with the given user`() = runTest {
        val s = setup()
        s.api.routes[pluginPath] = """{"serverUrl":"$SEERR","login":{"type":"Local","local":{"username":"agent","password":"pw"}}}"""
        assertIs<SeerrSetup.Ready>(s.service.connect())
        val login = s.seerr.posts("auth/local").single()
        assertEquals("""{"email":"agent","password":"pw"}""", login.body)
        assertFalse(login.headers.containsKey("X-Api-Key"))
    }

    @Test
    fun `a failing plugin does not hide a sign-in made on this device`() = runTest {
        val logins = SeerrDeviceLogins()
        val first = setup(logins = logins)
        assertIs<SeerrSetup.Ready>(first.service.signIn(SeerrLogin.Jellyfin(SEERR, "me", "pw")))
        first.api.routes[pluginPath] = 500
        assertEquals(SeerrSource.MANUAL, assertIs<SeerrSetup.Ready>(first.service.connect()).connection.source)
        // Without that sign-in the plugin's failure is reported, not "not set up".
        val other = setup(logins = SeerrDeviceLogins())
        other.api.routes[pluginPath] = 500
        assertEquals(SeerrSetup.Failed(SeerrProblem.ANSWER, SeerrSource.SERVER), other.service.connect())
    }

    @Test
    fun `sign-ins on this device belong to one Jellyfin account`() = runTest {
        val logins = SeerrDeviceLogins()
        val a = setup(logins = logins, user = "aaaaaaaa-0000-0000-0000-000000000001")
        val ready = assertIs<SeerrSetup.Ready>(a.service.signIn(SeerrLogin.Jellyfin(SEERR, "me", "pw")))
        assertEquals("""{"username":"me","password":"pw"}""", a.seerr.posts("auth/jellyfin").single().body)
        val b = setup(logins = logins, user = "bbbbbbbb-0000-0000-0000-000000000002")
        assertEquals(SeerrSetup.NotConfigured, b.service.connect())
        // A page of account A cannot be used by account B's service.
        assertFailsWith<IllegalStateException> { b.service.row(ready.connection, SeerrRow.TRENDING, "en") }
        a.service.forget(ready.connection)
        assertEquals(SeerrSetup.NotConfigured, a.service.connect())
    }

    @Test
    fun `wrong sign-in and bad addresses are reported without sending to another address`() = runTest {
        val s = setup(seerr().also { it.routes["POST auth/jellyfin"] = 401 })
        assertEquals(SeerrSetup.Failed(SeerrProblem.SIGN_IN, SeerrSource.MANUAL), s.service.signIn(SeerrLogin.Jellyfin(SEERR, "me", "wrong")))
        val before = s.seerr.requests.size
        assertEquals(SeerrSetup.Failed(SeerrProblem.ADDRESS, SeerrSource.MANUAL), s.service.signIn(SeerrLogin.Jellyfin("http://me:pw@evil.test", "me", "pw")))
        assertEquals(before, s.seerr.requests.size)
    }

    private suspend fun ready(s: Setup): SeerrConnection =
        assertIs<SeerrSetup.Ready>(s.service.signIn(SeerrLogin.ApiKey(SEERR, "key"))).connection

    @Test
    fun `a movie request is checked against Seerr's current state and sent once`() = runTest {
        val s = setup()
        s.seerr.routes["GET movie/11"] = f.movieDetails(11)
        val c = ready(s)
        val shown = s.service.details(c, SeerrMediaType.MOVIE, 11, "de")
        assertEquals(SeerrRequestResult.SENT, s.service.request(c, shown, false, emptySet(), "de"))
        assertEquals("""{"mediaType":"movie","mediaId":11,"is4k":false}""", s.seerr.posts("request").single().body)
        // In the meantime someone else requested it: nothing is sent.
        s.seerr.routes["GET movie/11"] = f.movieDetails(11, requests = "[${f.request(1, by = 99)}]")
        assertEquals(SeerrRequestResult.NOTHING_LEFT, s.service.request(c, shown, false, emptySet(), "de"))
        assertEquals(1, s.seerr.posts("request").size)
    }

    @Test
    fun `a changed Seerr user, a lost permission or 4K switched off send nothing`() = runTest {
        val s = setup()
        s.seerr.routes["GET movie/11"] = f.movieDetails(11)
        val c = ready(s)
        val shown = s.service.details(c, SeerrMediaType.MOVIE, 11, "en")
        s.seerr.routes["GET auth/me"] = f.user(id = 8)
        assertEquals(SeerrRequestResult.OWNER_CHANGED, s.service.request(c, shown, false, emptySet(), "en"))
        s.seerr.routes["GET auth/me"] = f.user(permissions = 0)
        assertEquals(SeerrRequestResult.NOT_ALLOWED, s.service.request(c, shown, false, emptySet(), "en"))
        s.seerr.routes["GET auth/me"] = f.user(permissions = REQUEST or SeerrJsonFixtures.REQUEST_4K)
        s.seerr.routes["GET settings/public"] = f.settings(movie4k = false)
        assertEquals(SeerrRequestResult.NOT_ALLOWED, s.service.request(c, shown, true, emptySet(), "en"))
        assertTrue(s.seerr.posts("request").isEmpty())
    }

    @Test
    fun `a series request sends only the picked seasons that are still open`() = runTest {
        val s = setup()
        s.seerr.routes["GET tv/5"] = f.tvDetails(5, mapOf(1 to 5, 2 to null, 3 to null))
        val c = ready(s)
        val shown = s.service.details(c, SeerrMediaType.TV, 5, "en")
        // Season 3 was requested by someone else after the page loaded.
        s.seerr.routes["GET tv/5"] = f.tvDetails(5, mapOf(1 to 5, 2 to null, 3 to null), "[${f.request(1, by = 99, seasons = listOf(3))}]")
        assertEquals(SeerrRequestResult.SENT, s.service.request(c, shown, false, setOf(0, 1, 2, 3), "en"))
        assertEquals("""{"mediaType":"tv","mediaId":5,"is4k":false,"seasons":[2]}""", s.seerr.posts("request").single().body)
        assertEquals(SeerrRequestResult.NOTHING_LEFT, s.service.request(c, shown, false, setOf(3), "en"))
        assertEquals(1, s.seerr.posts("request").size)
    }

    @Test
    fun `lists and search ask Seerr with the language and an encoded query`() = runTest {
        val s = setup()
        s.seerr.routes["GET discover/trending"] = f.list(f.movieResult(1, "One"))
        s.seerr.routes["GET search"] = f.list(f.tvResult(2, "Two"))
        val c = ready(s)
        assertEquals(listOf("movie:1"), s.service.row(c, SeerrRow.TRENDING, "de").map { it.key })
        assertEquals(listOf("tv:2"), s.service.search(c, "  a b ", "de").map { it.key })
        assertTrue(s.seerr.requests.any { it.url == "$SEERR/api/v1/search?query=a%20b&page=1&language=de" })
        assertTrue(s.service.search(c, "   ", "de").isEmpty())
    }

    @Test
    fun `errors name no address or key`() {
        listOf(SeerrHttpException(500), SeerrUnreachableException(), SeerrAddressException(), SeerrFormatException("list")).forEach {
            assertFalse("seerr.test" in it.message.orEmpty() || "key" in it.message.orEmpty(), it.message)
        }
        assertEquals(SeerrProblem.SIGN_IN, DiscoverService.problemOf(SeerrHttpException(403)))
        assertEquals(SeerrProblem.UNREACHABLE, DiscoverService.problemOf(SeerrUnreachableException()))
    }

    @Test
    fun `a server-provided connection sends nothing once the plugin settings are gone or lead elsewhere`() = runTest {
        val s = setup()
        s.seerr.routes["GET movie/11"] = f.movieDetails(11)
        val plugin = """{"serverUrl":"$SEERR","login":{"type":"ApiKey","apiKey":"key-1"}}"""
        s.api.routes[pluginPath] = plugin
        val c = assertIs<SeerrSetup.Ready>(s.service.connect()).connection
        val shown = s.service.details(c, SeerrMediaType.MOVIE, 11, "de")
        s.api.routes.remove(pluginPath)
        assertEquals(SeerrRequestResult.OWNER_CHANGED, s.service.request(c, shown, false, emptySet(), "de"))
        s.api.routes[pluginPath] = """{"serverUrl":"http://other-seerr.test:5055","login":{"type":"ApiKey","apiKey":"key-2"}}"""
        assertEquals(SeerrRequestResult.OWNER_CHANGED, s.service.request(c, shown, false, emptySet(), "de"))
        // The same address, but the plugin's key now belongs to another Seerr user.
        s.api.routes[pluginPath] = """{"serverUrl":"$SEERR","login":{"type":"ApiKey","apiKey":"key-2"}}"""
        s.seerr.routes["GET auth/me"] = f.user(id = 8)
        assertEquals(SeerrRequestResult.OWNER_CHANGED, s.service.request(c, shown, false, emptySet(), "de"))
        // Jellyfin cannot tell right now: an error, nothing sent.
        s.api.routes[pluginPath] = 500
        assertFailsWith<Exception> { s.service.request(c, shown, false, emptySet(), "de") }
        assertTrue(s.seerr.posts("request").isEmpty())
        // Unchanged settings: sent once, to the plugin's Seerr.
        s.api.routes[pluginPath] = plugin
        s.seerr.routes["GET auth/me"] = f.user()
        assertEquals(SeerrRequestResult.SENT, s.service.request(c, shown, false, emptySet(), "de"))
        assertEquals("$SEERR/api/v1/request", s.seerr.posts("request").single().url)
    }

    @Test
    fun `a sign-in on this device that was dropped sends nothing`() = runTest {
        val s = setup()
        s.seerr.routes["GET movie/11"] = f.movieDetails(11)
        val c = ready(s)
        val shown = s.service.details(c, SeerrMediaType.MOVIE, 11, "de")
        s.service.forget(c)
        assertEquals(SeerrRequestResult.OWNER_CHANGED, s.service.request(c, shown, false, emptySet(), "de"))
        assertTrue(s.seerr.posts("request").isEmpty())
    }
}
