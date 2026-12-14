package app.chilifin.shared

import app.chilifin.shared.auth.ServerInfo
import app.chilifin.shared.auth.SessionManager
import app.chilifin.shared.auth.SignInError
import app.chilifin.shared.browse.BrowseService
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import app.chilifin.shared.store.AppSettings
import app.chilifin.shared.store.MemorySettingsStore
import app.chilifin.shared.store.accountKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.ApiClientFactory
import org.jellyfin.sdk.createJellyfin
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionManagerTest {
    private val routes = mutableMapOf<String, Any>()
    private val created = mutableListOf<FakeApiClient>()
    private val jellyfin = createJellyfin {
        clientInfo = ClientInfo("chilifin", "test")
        deviceInfo = DeviceInfo("device-1", "test")
        apiClientFactory = ApiClientFactory { baseUrl, token, _, _, _, _ ->
            FakeApiClient(baseUrl, token, routes).also { created += it }
        }
    }
    private val store = MemorySettingsStore(AppSettings(deviceId = "device-1"))
    private val server = ServerInfo("server-1", "Test", "http://jellyfin.test:8096", "12.4.0")
    private val key = accountKey("server-1", Ids.USER)

    private fun savedToken() = store.loadAccounts().find(key)?.token

    @Test
    fun `password sign-in stores user and token, restore and sign-out`() = runTest {
        routes["POST /Users/AuthenticateByName"] = Fixtures.authResult
        val m = SessionManager(jellyfin, store)
        val s = m.signIn(server, "tester", "pw")
        assertEquals(Ids.USER, s.user.id)
        assertEquals("secret-token-123", savedToken())
        assertEquals(key, store.loadAccounts().active)
        assertNull(store.loadToken(), "no token in the file of single-account versions")
        assertEquals("server-1", store.loadSettings()?.server?.id)
        assertEquals("secret-token-123", s.api.accessToken)
        val body = created.first().callsTo("/Users/AuthenticateByName").single().body!!
        assertEquals("""{"Username":"tester","Pw":"pw"}""", body)

        val restored = SessionManager(jellyfin, store).restore()
        assertEquals(Ids.USER, restored?.user?.id)

        routes["POST /Sessions/Logout"] = 204
        m.signOut()
        assertNull(savedToken())
        assertTrue(store.loadAccounts().accounts.isEmpty())
        assertEquals(1, created.sumOf { it.callsTo("/Sessions/Logout").size }, "server session ended")
        assertNull(m.session.value)
        assertNull(SessionManager(jellyfin, store).restore())
        assertEquals("server-1", m.lastServer()?.id, "server stays for the next sign-in")
    }

    @Test
    fun `revoked token on a restored session forgets credentials but keeps the server`() = runTest {
        routes["POST /Users/AuthenticateByName"] = Fixtures.authResult
        SessionManager(jellyfin, store).signIn(server, "tester", "pw")
        val manager = SessionManager(jellyfin, store)
        val session = assertNotNull(manager.restore())
        routes["GET /UserViews"] = 401

        assertFailsWith<InvalidStatusException> { BrowseService(session).libraries() }

        assertNull(manager.session.value)
        assertNull(savedToken())
        assertTrue(store.loadAccounts().accounts.isEmpty())
        assertNull(store.loadSettings()?.user)
        assertEquals(server.id, manager.lastServer()?.id)
        assertNull(SessionManager(jellyfin, store).restore())
    }

    @Test
    fun `permission errors and old sessions do not sign out the active session`() = runTest {
        routes["POST /Users/AuthenticateByName"] = Fixtures.authResult
        val manager = SessionManager(jellyfin, store)
        val old = manager.signIn(server, "tester", "pw")
        routes["GET /UserViews"] = 403
        assertFailsWith<InvalidStatusException> { BrowseService(old).libraries() }
        assertEquals(old, manager.session.value)
        assertNotNull(savedToken())

        val current = manager.signIn(server, "tester", "pw")
        routes["GET /UserViews"] = 401
        assertFailsWith<InvalidStatusException> { BrowseService(old).libraries() }
        assertEquals(current, manager.session.value)
        assertNotNull(savedToken())
        assertFailsWith<InvalidStatusException> { BrowseService(current).libraries() }
        assertNull(manager.session.value)
    }

    @Test
    fun `wrong password`() = runTest {
        routes["POST /Users/AuthenticateByName"] = 401
        assertFailsWith<SignInError.WrongCredentials> { SessionManager(jellyfin, store).signIn(server, "tester", "bad") }
        assertTrue(store.loadAccounts().accounts.isEmpty())
        assertNull(store.loadToken())
    }

    @Test
    fun `a cancelled sign-in stays a cancellation, not an unreachable server`() = runTest {
        routes["POST /Users/AuthenticateByName"] = { throw CancellationException("page closed") }
        assertFailsWith<CancellationException> { SessionManager(jellyfin, store).signIn(server, "tester", "pw") }
    }

    @Test
    fun `quick connect waits for confirmation`() = runTest {
        routes["GET /QuickConnect/Enabled"] = "true"
        routes["POST /QuickConnect/Initiate"] = Fixtures.quickConnect(false)
        routes["GET /QuickConnect/Connect"] = Fixtures.quickConnect(false)
        val m = SessionManager(jellyfin, store)
        val code = m.startQuickConnect(server)
        assertEquals("123456", code.code)
        assertNull(m.pollQuickConnect(server, code))
        routes["GET /QuickConnect/Connect"] = Fixtures.quickConnect(true)
        routes["POST /Users/AuthenticateWithQuickConnect"] = Fixtures.authResult
        val s = assertNotNull(m.pollQuickConnect(server, code))
        assertEquals("tester", s.user.name)
        assertEquals("secret-token-123", savedToken())
    }

    @Test
    fun `quick connect disabled`() = runTest {
        routes["GET /QuickConnect/Enabled"] = "false"
        assertFailsWith<SignInError.QuickConnectDisabled> { SessionManager(jellyfin, store).startQuickConnect(server) }
    }
}
