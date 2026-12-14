package app.chilifin.shared

import app.chilifin.shared.auth.PinCipher
import app.chilifin.shared.auth.ServerInfo
import app.chilifin.shared.auth.Session
import app.chilifin.shared.auth.SessionManager
import app.chilifin.shared.auth.SignInError
import app.chilifin.shared.browse.BrowseService
import app.chilifin.shared.desktop.DesktopPinCipher
import app.chilifin.shared.desktop.JsonFileSettingsStore
import app.chilifin.shared.store.AppSettings
import app.chilifin.shared.store.MemorySettingsStore
import app.chilifin.shared.store.PinLock
import app.chilifin.shared.store.SettingsStore
import app.chilifin.shared.store.StoredAccount
import app.chilifin.shared.store.StoredAccounts
import app.chilifin.shared.store.StoredServer
import app.chilifin.shared.store.StoredUser
import app.chilifin.shared.store.accountKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.ApiClientFactory
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.createJellyfin
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Saved accounts of the PC app: takeover, separation, switching, sign-out, PIN, Quick Connect approval. */
class AccountsTest {
    private val routes = mutableMapOf<String, Any>()

    /** Every API client the session manager created, with the device id it was given. */
    private val created = mutableListOf<Pair<String, FakeApiClient>>()
    private val jellyfin = createJellyfin {
        clientInfo = ClientInfo("chilifin", "test")
        deviceInfo = DeviceInfo("install-1", "ChiliFin on test")
        apiClientFactory = ApiClientFactory { baseUrl, token, _, deviceInfo, _, _ ->
            FakeApiClient(baseUrl, token, routes).also { created += deviceInfo.id to it }
        }
    }
    private val server = ServerInfo("server-1", "Test", "http://jellyfin.test:8096", "12.4.0")
    private val storedServer = StoredServer("server-1", "Test", "http://jellyfin.test:8096")
    private val otherUser = "55555555-5555-5555-5555-555555555555"
    private val keyA = accountKey("server-1", Ids.USER)
    private val keyB = accountKey("server-1", otherUser)
    private val root: Path = Files.createTempDirectory("chilifin-accounts-test")
    private val dir = root.resolve("chilifin")
    private val fastPins = DesktopPinCipher(iterations = 1_000)
    private var nextDevice = 0

    @AfterTest
    fun cleanUp() {
        check(root.toFile().deleteRecursively()) { "Could not delete test directory: $root" }
    }

    private fun manager(store: SettingsStore, pins: PinCipher? = fastPins) =
        SessionManager(jellyfin, store, pins) { "device-${++nextDevice}" }

    private fun auth(name: String, id: String, token: String) = """
        {"User":{"Name":"$name","Id":"$id","HasPassword":true,"HasConfiguredPassword":true,"HasConfiguredEasyPassword":false},
         "AccessToken":"$token","ServerId":"server-1"}
    """.trimIndent()

    /** Device id of the client that made the last call to [path]. */
    private fun deviceOfLast(path: String) = created.last { (_, api) -> api.callsTo(path).isNotEmpty() }.first

    private fun calls(path: String) = created.flatMap { it.second.callsTo(path) }

    private suspend fun signInAs(m: SessionManager, name: String, id: String, token: String): Session {
        routes["POST /Users/AuthenticateByName"] = auth(name, id, token)
        return m.signIn(server, name, "pw")
    }

    @Test
    fun `an update takes over the single sign-in with its device id, without signing out`() {
        Files.createDirectories(dir)
        Files.writeString(
            dir.resolve("settings.json"),
            """{"deviceId":"install-1","server":{"id":"server-1","name":"Test","address":"http://jellyfin.test:8096"},
               "user":{"id":"${Ids.USER}","name":"tester"},"volume":41,"themes":{"$keyA":"RED"}}""",
        )
        Files.writeString(dir.resolve("session.json"), """{"accessToken":"legacy-token"}""")

        val session = assertNotNull(manager(JsonFileSettingsStore(dir)).restore(), "still signed in after the update")
        assertEquals("legacy-token", session.api.accessToken)
        assertEquals(keyA, session.key)
        assertEquals("install-1", created.last().first, "the token belongs to the installation's device id")
        assertFalse(Files.exists(dir.resolve("session.json")), "old token file removed after the takeover")
        val settings = assertNotNull(JsonFileSettingsStore(dir).loadSettings())
        assertNull(settings.user)
        assertEquals("server-1", settings.server?.id)
        assertEquals(41, settings.volume)
        assertEquals(mapOf(keyA to "RED"), settings.themes, "per-account settings stay")
        assertFalse(Files.readString(dir.resolve("settings.json")).contains("legacy-token"))
        if ("posix" in dir.fileSystem.supportedFileAttributeViews()) {
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(dir.resolve("accounts.json"))))
        }

        // The next start uses the saved account and keeps the device id.
        val again = assertNotNull(manager(JsonFileSettingsStore(dir)).restore())
        assertEquals("legacy-token", again.api.accessToken)
        assertEquals("install-1", created.last().first)
        assertTrue(Files.list(dir).use { s -> s.noneMatch { it.fileName.toString().endsWith(".tmp") } })
    }

    @Test
    fun `a failed takeover keeps the old files and the session for this start`() {
        val memory = MemorySettingsStore(
            AppSettings("install-1", server = storedServer, user = StoredUser(Ids.USER, "tester")),
            token = "legacy-token",
        )
        val failing = object : SettingsStore by memory {
            override fun saveAccounts(accounts: StoredAccounts) {
                throw IOException("disk full")
            }
        }
        val session = assertNotNull(manager(failing).restore())
        assertEquals("legacy-token", session.api.accessToken)
        assertEquals("legacy-token", memory.loadToken(), "old token kept for the next try")
        assertNotNull(memory.loadSettings()?.user)
    }

    @Test
    fun `a plain token of an older version never replaces a PIN-protected account`() {
        val lock = fastPins.lock("pin-token", "1234", keyA)
        val locked = StoredAccount(storedServer, StoredUser(Ids.USER, "tester"), "device-a", lock = lock)
        val store = MemorySettingsStore(
            AppSettings("install-1", server = storedServer, user = StoredUser(Ids.USER, "tester")),
            token = "legacy-token",
            accounts = StoredAccounts(listOf(locked), active = keyA),
        )
        assertNull(manager(store).restore(), "a locked account waits for its PIN")
        assertEquals(locked, store.loadAccounts().find(keyA))
        assertNull(store.loadToken(), "no plain token left behind")
    }

    @Test
    fun `each account has its own device id, switching keeps both and old answers change nothing`() = runTest {
        val m = manager(MemorySettingsStore(AppSettings("install-1")))
        val a = signInAs(m, "tester", Ids.USER, "token-a")
        val deviceA = deviceOfLast("/Users/AuthenticateByName")
        m.leave()
        assertNull(m.session.value)
        val b = signInAs(m, "other", otherUser, "token-b")
        val deviceB = deviceOfLast("/Users/AuthenticateByName")
        assertNotEquals(deviceA, deviceB)
        assertNotEquals("install-1", deviceA)
        assertEquals(listOf(keyA, keyB), m.accounts.value.map { it.key })
        assertSame(b, m.session.value)

        val back = m.switchTo(keyA)
        assertEquals("token-a", back.api.accessToken)
        assertEquals(Ids.USER, back.user.id)
        assertEquals(deviceA, created.last().first)
        assertNotEquals(a.key, b.key, "theme and player settings are keyed per account")

        // A late 401 for B (no longer active) neither signs out A nor deletes B.
        routes["GET /UserViews"] = 401
        assertFailsWith<InvalidStatusException> { BrowseService(b).libraries() }
        assertSame(back, m.session.value)
        assertEquals(2, m.accounts.value.size)

        // Signing in again as A gets a new device id (a name says nothing about the account) and
        // ends A's old server session once the new sign-in is saved.
        m.leave()
        routes["POST /Sessions/Logout"] = 204
        signInAs(m, "Tester", Ids.USER, "token-a2")
        val deviceA2 = deviceOfLast("/Users/AuthenticateByName")
        assertNotEquals(deviceA, deviceA2)
        assertEquals(2, m.accounts.value.size)
        val ended = created.single { it.second.callsTo("/Sessions/Logout").isNotEmpty() }
        assertEquals(deviceA to "token-a", ended.first to ended.second.accessToken)
        assertEquals("token-a2", m.session.value?.api?.accessToken)
    }

    @Test
    fun `sign-out removes only the current account, also when the server does not answer`() = runTest {
        val store = MemorySettingsStore(AppSettings("install-1"))
        val m = manager(store)
        signInAs(m, "tester", Ids.USER, "token-a")
        signInAs(m, "other", otherUser, "token-b")
        routes["POST /Sessions/Logout"] = 500
        m.signOut()
        assertNull(m.session.value)
        assertEquals(listOf(keyA), store.loadAccounts().accounts.map { it.key })
        assertNull(store.loadAccounts().active)
        assertEquals(deviceOfLast("/Sessions/Logout"), created.first { it.second.accessToken == "token-b" }.first)
        assertNull(manager(store).restore(), "the next start shows the account picker")
        assertEquals(listOf(keyA), manager(store).also { it.restore() }.accounts.value.map { it.key })
    }

    @Test
    fun `a delayed logout leaves a newly opened account active`() = runTest {
        val store = MemorySettingsStore(AppSettings("install-1"))
        val m = manager(store)
        signInAs(m, "tester", Ids.USER, "token-a")
        val sent = CompletableDeferred<Unit>()
        val reply = CompletableDeferred<Unit>()
        routes["POST /Sessions/Logout"] = 204
        created.last().second.beforeResponse = { call ->
            if (call.path == "/Sessions/Logout") {
                sent.complete(Unit)
                reply.await()
            }
        }
        val logout = launch { m.signOut() }
        sent.await()
        assertNull(m.session.value)
        val next = signInAs(m, "other", otherUser, "token-b")
        reply.complete(Unit)
        logout.join()
        assertSame(next, m.session.value)
        assertEquals(keyB, store.loadAccounts().active)
    }

    @Test
    fun `removing a saved account ends its session when the token is readable`() = runTest {
        val store = MemorySettingsStore(AppSettings("install-1"))
        val m = manager(store)
        signInAs(m, "tester", Ids.USER, "token-a")
        m.setPin("1234")
        m.leave()
        signInAs(m, "other", otherUser, "token-b")
        m.leave()
        routes["POST /Sessions/Logout"] = 204

        m.forget(keyB)
        assertEquals(1, calls("/Sessions/Logout").size)
        assertEquals("token-b", created.last { it.second.callsTo("/Sessions/Logout").isNotEmpty() }.second.accessToken)

        m.forget(keyA)
        assertEquals(1, calls("/Sessions/Logout").size, "a PIN-protected token is not readable")
        assertTrue(store.loadAccounts().accounts.isEmpty())
        assertTrue(m.accounts.value.isEmpty())
    }

    @Test
    fun `a PIN leaves only the encrypted token on disk and opens only with the right PIN`() = runTest {
        val m = manager(JsonFileSettingsStore(dir).also { it.loadOrCreateSettings() })
        signInAs(m, "tester", Ids.USER, "secret-token-123")
        m.setPin("4711")
        val file = Files.readString(dir.resolve("accounts.json"))
        assertFalse(file.contains("secret-token-123"), "no plain token with a PIN")
        assertTrue(m.accounts.value.single().locked)
        assertFailsWith<IllegalArgumentException> { m.setPin("12") }
        m.leave()

        val next = manager(JsonFileSettingsStore(dir))
        assertNull(next.restore(), "a locked account is not opened at start")
        assertFailsWith<SignInError.WrongPin> { next.unlock(keyA, "0000") }
        assertNull(next.session.value)
        assertFailsWith<SignInError.AccountChanged> { next.switchTo(keyA) }
        val session = next.unlock(keyA, "4711")
        assertEquals("secret-token-123", session.api.accessToken)

        next.setPin(null)
        assertTrue(Files.readString(dir.resolve("accounts.json")).contains("secret-token-123"))
        assertFalse(next.accounts.value.single().locked)
    }

    @Test
    fun `a PIN lock is bound to its account`() {
        val lock = fastPins.lock("token", "1234", keyA)
        assertEquals("token", fastPins.unlock(lock, "1234", keyA))
        assertNull(fastPins.unlock(lock, "1234", keyB))
        assertNull(fastPins.unlock(lock, "4321", keyA))
        assertNotEquals(lock.salt, fastPins.lock("token", "1234", keyA).salt, "fresh salt every time")
    }

    @Test
    fun `an unlock is not applied when the account changed while the PIN was checked`() = runTest {
        val store = MemorySettingsStore(AppSettings("install-1"))
        val lock = fastPins.lock("token-a", "1234", keyA)
        store.saveAccounts(StoredAccounts(listOf(StoredAccount(storedServer, StoredUser(Ids.USER, "tester"), "device-a", lock = lock))))
        val removing = object : PinCipher by fastPins {
            override fun unlock(lock: PinLock, pin: String, accountKey: String): String? =
                fastPins.unlock(lock, pin, accountKey).also { store.saveAccounts(StoredAccounts()) }
        }
        val m = manager(store, removing)
        m.restore()
        assertFailsWith<SignInError.AccountChanged> { m.unlock(keyA, "1234") }
        assertNull(m.session.value)
    }

    @Test
    fun `quick connect sign-in uses the device id of its request`() = runTest {
        val m = manager(MemorySettingsStore(AppSettings("install-1")))
        routes["GET /QuickConnect/Enabled"] = "true"
        routes["POST /QuickConnect/Initiate"] = Fixtures.quickConnect(false)
        routes["GET /QuickConnect/Connect"] = Fixtures.quickConnect(true)
        routes["POST /Users/AuthenticateWithQuickConnect"] = Fixtures.authResult
        val code = m.startQuickConnect(server)
        assertEquals(code.deviceId, deviceOfLast("/QuickConnect/Initiate"))
        val session = assertNotNull(m.pollQuickConnect(server, code))
        assertEquals(code.deviceId, deviceOfLast("/Users/AuthenticateWithQuickConnect"))
        assertEquals(code.deviceId, created.last().first, "the session keeps that device id")
        assertEquals(keyA, session.key)
    }

    @Test
    fun `approving a Quick Connect code needs six digits, the current account and never signs out`() = runTest {
        val store = MemorySettingsStore(AppSettings("install-1"))
        val m = manager(store)
        val session = signInAs(m, "tester", Ids.USER, "token-a")

        assertFailsWith<SignInError.QuickConnectCodeInvalid> { m.approveQuickConnect(session, "12a456") }
        assertFailsWith<SignInError.QuickConnectCodeInvalid> { m.approveQuickConnect(session, "12345") }
        assertTrue(calls("/QuickConnect/Authorize").isEmpty(), "nothing sent for an invalid code")

        routes["POST /QuickConnect/Authorize"] = "true"
        m.approveQuickConnect(session, "123 456")
        val call = calls("/QuickConnect/Authorize").single()
        assertEquals("123456", call.query["code"])
        assertEquals(Ids.USER, call.query["userId"].toString())

        routes["POST /QuickConnect/Authorize"] = 404
        assertFailsWith<SignInError.QuickConnectCodeInvalid> { m.approveQuickConnect(session, "654321") }
        routes["POST /QuickConnect/Authorize"] = "false"
        assertFailsWith<SignInError.QuickConnectCodeInvalid> { m.approveQuickConnect(session, "654321") }
        // The server answers 401 when Quick Connect is off; that is no reason to sign out.
        routes["POST /QuickConnect/Authorize"] = 401
        assertFailsWith<SignInError.QuickConnectDisabled> { m.approveQuickConnect(session, "654321") }
        assertSame(session, m.session.value)
        assertEquals("token-a", store.loadAccounts().find(keyA)?.token)

        // A page of an account that is no longer signed in cannot approve for it.
        m.leave()
        val before = calls("/QuickConnect/Authorize").size
        assertFailsWith<SignInError.AccountChanged> { m.approveQuickConnect(session, "123456") }
        assertEquals(before, calls("/QuickConnect/Authorize").size)
    }

    @Test
    fun `a damaged account file counts as no accounts and is not a crash`() {
        Files.createDirectories(dir)
        Files.writeString(dir.resolve("accounts.json"), "{ not json")
        val store = JsonFileSettingsStore(dir)
        store.loadOrCreateSettings()
        assertEquals(StoredAccounts(), store.loadAccounts())
        assertNull(manager(store).restore())
    }
}
