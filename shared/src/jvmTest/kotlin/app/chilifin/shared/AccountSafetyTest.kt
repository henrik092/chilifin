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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.ApiClientFactory
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.createJellyfin
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Saved accounts under failures and races: a takeover that cannot finish, a PIN-protected account
 * signed in again, a sign-out that cannot be saved, damaged account files, another server behind
 * the same address, outdated sign-in results and outdated sign-outs.
 */
class AccountSafetyTest {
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
    private val otherServer = ServerInfo("server-2", "Other", "http://other.test:8096", "12.4.0")
    private val storedServer = StoredServer("server-1", "Test", "http://jellyfin.test:8096")
    private val otherUser = "55555555-5555-5555-5555-555555555555"
    private val keyA = accountKey("server-1", Ids.USER)
    private val keyB = accountKey("server-1", otherUser)
    private val root: Path = Files.createTempDirectory("chilifin-account-safety-test")
    private val dir = root.resolve("chilifin")
    private val fastPins = DesktopPinCipher(iterations = 1_000)
    private var nextDevice = 0

    @AfterTest
    fun cleanUp() {
        check(root.toFile().deleteRecursively()) { "Could not delete test directory: $root" }
    }

    private fun manager(store: SettingsStore, pins: PinCipher? = fastPins) =
        SessionManager(jellyfin, store, pins) { "device-${++nextDevice}" }

    private fun auth(name: String, id: String, token: String, serverId: String = "server-1") = """
        {"User":{"Name":"$name","Id":"$id","HasPassword":true,"HasConfiguredPassword":true,"HasConfiguredEasyPassword":false},
         "AccessToken":"$token","ServerId":"$serverId"}
    """.trimIndent()

    private suspend fun signInAs(m: SessionManager, name: String, id: String, token: String, to: ServerInfo = server): Session {
        routes["POST /Users/AuthenticateByName"] = auth(name, id, token, to.id)
        return m.signIn(to, name, "pw")
    }

    /** Tokens the server was asked to end, in order. */
    private fun endedTokens() = created.filter { it.second.callsTo("/Sessions/Logout").isNotEmpty() }.map { it.second.accessToken }

    private fun legacyStore() = MemorySettingsStore(
        AppSettings("install-1", server = storedServer, user = StoredUser(Ids.USER, "tester")),
        token = "legacy-token",
    )

    /** [memory] whose token file cannot be deleted and whose account saves can be made to fail. */
    private class FlakyStore(val memory: MemorySettingsStore) : SettingsStore by memory {
        var tokenDeleteFails = false
        var accountSaveFails = false

        override fun saveToken(token: String?) {
            if (token == null && tokenDeleteFails) throw IOException("cannot delete session.json")
            memory.saveToken(token)
        }

        override fun saveAccounts(accounts: StoredAccounts) {
            if (accountSaveFails) throw IOException("disk full")
            memory.saveAccounts(accounts)
        }
    }

    // 1. Takeover of the single sign-in of an older version

    @Test
    fun `a takeover whose old token file stays is never taken over again, also not for another server`() = runTest {
        val store = FlakyStore(legacyStore()).apply { tokenDeleteFails = true }
        val first = manager(store)
        assertEquals("legacy-token", assertNotNull(first.restore()).api.accessToken)
        assertTrue(store.loadAccounts().legacyTakenOver, "the takeover is recorded with the accounts")
        assertEquals("legacy-token", store.loadToken(), "the old file could not be deleted")

        first.leave()
        signInAs(first, "other", otherUser, "token-b", to = otherServer)
        assertNull(store.loadSettings()?.user, "the old user goes together with the server change")

        val next = manager(store)
        next.restore()
        val keys = store.loadAccounts().accounts.map { it.key }
        assertEquals(listOf(keyA, accountKey("server-2", otherUser)), keys)
        assertNull(store.loadAccounts().find(accountKey("server-2", Ids.USER)), "the old token is not bound to the new server")
        assertTrue(
            created.none { (_, api) -> api.accessToken == "legacy-token" && api.baseUrl == otherServer.address },
            "the old token is never sent to the other server",
        )

        // As soon as the file can be deleted, the next start removes it.
        store.tokenDeleteFails = false
        manager(store).restore()
        assertNull(store.loadToken())
    }

    @Test
    fun `a recorded takeover is never repeated, even when the settings name another server`() {
        // As a build before this fix could leave it: takeover saved, old token and user still
        // there, and the last server changed to another one.
        val settings = AppSettings("install-1", server = StoredServer("server-2", "Other", otherServer.address), user = StoredUser(Ids.USER, "tester"))
        val saved = StoredAccount(storedServer, StoredUser(Ids.USER, "tester"), "install-1", token = "legacy-token")
        val marked = MemorySettingsStore(settings, "legacy-token", StoredAccounts(listOf(saved), legacyTakenOver = true, legacyAccount = keyA))
        manager(marked).restore()
        assertEquals(listOf(keyA), marked.loadAccounts().accounts.map { it.key })
        assertNull(marked.loadToken(), "only cleaned up")

        // Saved accounts without the mark come from a build that already took the sign-in over.
        val unmarked = MemorySettingsStore(settings, "legacy-token", StoredAccounts(listOf(saved.copy(token = "token-new"))))
        manager(unmarked).restore()
        assertEquals(listOf(keyA), unmarked.loadAccounts().accounts.map { it.key })
        assertEquals("token-new", unmarked.loadAccounts().find(keyA)?.token, "a newer token is not replaced by the old one")
        assertTrue(created.none { (_, api) -> api.accessToken == "legacy-token" && api.baseUrl == otherServer.address })
    }

    @Test
    fun `while the old plain token is left, PIN and sign-out of its account are refused`() = runTest {
        val store = FlakyStore(legacyStore()).apply { tokenDeleteFails = true }
        val m = manager(store)
        val session = assertNotNull(m.restore())
        routes["POST /Sessions/Logout"] = 204

        assertFailsWith<SignInError.StorageFailed> { m.setPin("1234") }
        assertNull(store.loadAccounts().find(keyA)?.lock)
        assertFalse(m.accounts.value.single().locked)

        assertFailsWith<SignInError.StorageFailed> { m.signOut() }
        assertSame(session, m.session.value, "still signed in")
        assertEquals(listOf(keyA), store.loadAccounts().accounts.map { it.key })
        assertTrue(endedTokens().isEmpty(), "the server was not asked")

        // Once the old file can be deleted, both work.
        store.tokenDeleteFails = false
        m.setPin("1234")
        assertNull(store.loadToken())
        assertNull(store.loadAccounts().find(keyA)?.token)
        assertNotNull(store.loadAccounts().find(keyA)?.lock)
    }

    @Test
    fun `while the takeover cannot be saved, removing and protecting the account fail instead of only looking done`() = runTest {
        val store = FlakyStore(legacyStore()).apply { accountSaveFails = true }
        val m = manager(store)
        val session = assertNotNull(m.restore(), "the account still works from memory")
        routes["POST /Sessions/Logout"] = 204

        assertFailsWith<SignInError.StorageFailed> { m.signOut() }
        assertSame(session, m.session.value)
        assertEquals(listOf(keyA), m.accounts.value.map { it.key })
        assertFailsWith<SignInError.StorageFailed> { m.setPin("1234") }
        assertFailsWith<SignInError.StorageFailed> { m.forget(keyA) }
        assertEquals(listOf(keyA), m.accounts.value.map { it.key })
        assertEquals("legacy-token", store.loadToken(), "the old sign-in stays for the next start")
        assertNotNull(store.loadSettings()?.user)
        assertTrue(endedTokens().isEmpty())

        // Saving works again: the takeover is saved with the next change and the old file goes.
        store.accountSaveFails = false
        m.signOut()
        assertNull(m.session.value)
        assertTrue(store.loadAccounts().accounts.isEmpty())
        assertTrue(store.loadAccounts().legacyTakenOver)
        assertNull(store.loadToken())
        assertNull(manager(store).restore(), "the next start does not take the old sign-in over again")
    }

    // 2. Signing in again to a PIN-protected account

    @Test
    fun `signing in again to a PIN-protected account keeps the PIN and saves nothing`() = runTest {
        val store = MemorySettingsStore(AppSettings("install-1"))
        val m = manager(store)
        signInAs(m, "tester", Ids.USER, "token-a")
        m.setPin("4711")
        m.leave()
        val locked = assertNotNull(store.loadAccounts().find(keyA))
        routes["POST /Sessions/Logout"] = 204

        // The user was renamed meanwhile: the account is recognized by its id, not by its name.
        assertFailsWith<SignInError.AccountLocked> { signInAs(m, "renamed", Ids.USER, "token-new") }
        assertEquals(locked, store.loadAccounts().find(keyA), "lock, device id and no plain token kept")
        assertNull(m.session.value)
        assertTrue(m.accounts.value.single().locked)
        assertNotEquals(locked.deviceId, created.last { it.second.callsTo("/Users/AuthenticateByName").isNotEmpty() }.first)
        assertEquals(listOf("token-new"), endedTokens(), "the server session of the refused sign-in is ended")

        routes["GET /QuickConnect/Enabled"] = "true"
        routes["POST /QuickConnect/Initiate"] = Fixtures.quickConnect(false)
        routes["GET /QuickConnect/Connect"] = Fixtures.quickConnect(true)
        routes["POST /Users/AuthenticateWithQuickConnect"] = auth("tester", Ids.USER, "token-qc")
        val code = m.startQuickConnect(server)
        assertFailsWith<SignInError.AccountLocked> { m.pollQuickConnect(server, code) }
        assertEquals(locked, store.loadAccounts().find(keyA))
        assertEquals("token-a", m.unlock(keyA, "4711").api.accessToken, "the PIN still opens it")
    }

    // 3. Sign-out while the server is offline and the storage is broken

    @Test
    fun `a sign-out that cannot be saved keeps the account signed in and listed`() = runTest {
        val store = FlakyStore(MemorySettingsStore(AppSettings("install-1")))
        val m = manager(store)
        m.restore()
        val session = signInAs(m, "tester", Ids.USER, "token-a")
        routes["POST /Sessions/Logout"] = 503
        store.accountSaveFails = true

        val error = assertFailsWith<SignInError.StorageFailed> { m.signOut() }
        assertIs<IOException>(error.cause)
        assertSame(session, m.session.value)
        assertEquals(listOf(keyA), m.accounts.value.map { it.key })
        assertTrue(created.none { it.second.callsTo("/Sessions/Logout").isNotEmpty() }, "the session on the server stays")
        assertEquals("token-a", assertNotNull(manager(store).restore()).api.accessToken, "the next start shows the same")
    }

    // 4. Damaged or unusable account files

    @Test
    fun `an active entry with an invalid user id is neither used nor a crash, and it is kept`() {
        Files.createDirectories(dir)
        val content = """
            {"accounts":[
              {"server":{"id":"server-1","name":"Test","address":"http://jellyfin.test:8096"},"user":{"id":"not-a-uuid","name":"x"},
               "deviceId":"device-x","token":"token-x"},
              {"server":{"id":"server-1","name":"Test","address":"http://jellyfin.test:8096"},"user":{"id":"$otherUser","name":"other"},
               "deviceId":"device-b","token":"token-b"}
            ],"active":"server-1:not-a-uuid","legacyTakenOver":true}
        """.trimIndent()
        Files.writeString(dir.resolve("accounts.json"), content)
        val store = JsonFileSettingsStore(dir).also { it.loadOrCreateSettings() }
        val m = manager(store)
        assertNull(m.restore())
        assertEquals(listOf(keyB), m.accounts.value.map { it.key })
        val copy = Path.of(assertNotNull(m.accountsProblem))
        assertEquals(content, Files.readString(copy))
        assertTrue(created.none { it.second.accessToken == "token-x" })
        assertEquals("token-b", m.switchTo(keyB).api.accessToken)
    }

    @Test
    fun `an entry with both a plain token and a PIN lock never opens`() = runTest {
        Files.createDirectories(dir)
        val lock = fastPins.lock("token-a", "1234", keyA)
        Files.writeString(
            dir.resolve("accounts.json"),
            """{"accounts":[{"server":{"id":"server-1","name":"Test","address":"http://jellyfin.test:8096"},
                "user":{"id":"${Ids.USER}","name":"tester"},"deviceId":"device-a","token":"token-a",
                "lock":{"salt":"${lock.salt}","iv":"${lock.iv}","cipher":"${lock.cipher}","iterations":${lock.iterations}}}],
                "active":"$keyA","legacyTakenOver":true}""",
        )
        val m = manager(JsonFileSettingsStore(dir).also { it.loadOrCreateSettings() })
        assertNull(m.restore(), "not opened with the plain token")
        assertTrue(m.accounts.value.isEmpty())
        assertFailsWith<SignInError.AccountChanged> { m.switchTo(keyA) }
        assertFailsWith<SignInError.AccountChanged> { m.unlock(keyA, "1234") }
        assertTrue(created.none { it.second.accessToken == "token-a" })
        assertNotNull(m.accountsProblem)
    }

    @Test
    fun `damaged account data is kept before a later change writes over it`() = runTest {
        Files.createDirectories(dir)
        val good = """{"server":{"id":"server-1","name":"Test","address":"http://jellyfin.test:8096"},""" +
            """"user":{"id":"$otherUser","name":"other"},"deviceId":"device-b","token":"token-b"}"""
        val content = """{"accounts":[{"server":5},$good],"active":null,"legacyTakenOver":true}"""
        Files.writeString(dir.resolve("accounts.json"), content)
        val store = JsonFileSettingsStore(dir).also { it.loadOrCreateSettings() }
        assertEquals(listOf(keyB), store.loadAccounts().accounts.map { it.key }, "one damaged entry does not take the others with it")

        val m = manager(store)
        m.restore()
        signInAs(m, "tester", Ids.USER, "token-a")
        assertEquals(listOf(keyB, keyA), JsonFileSettingsStore(dir).loadAccounts().accounts.map { it.key })
        val copies = Files.list(dir).use { s -> s.filter { it.fileName.toString().startsWith("accounts.damaged-") }.toList() }
        assertEquals(content, Files.readString(copies.single()))
        if ("posix" in dir.fileSystem.supportedFileAttributeViews()) {
            assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(copies.single())))
        }

        // Data damaged after it was loaded (e.g. by another program) is kept the same way.
        Files.writeString(dir.resolve("accounts.json"), "{ not json")
        val again = JsonFileSettingsStore(dir)
        again.saveAccounts(StoredAccounts())
        assertNotNull(again.accountsProblem())
        assertTrue(
            Files.list(dir).use { s -> s.anyMatch { it.fileName.toString().startsWith("accounts.damaged-") && Files.readString(it) == "{ not json" } },
        )
    }

    @Test
    fun `an account file that cannot be read is never written over`() = runTest {
        Files.createDirectories(dir.resolve("accounts.json"))
        val store = JsonFileSettingsStore(dir).also { it.loadOrCreateSettings() }
        assertTrue(store.loadAccounts().accounts.isEmpty())
        val m = manager(store)
        m.restore()
        assertNotNull(m.accountsProblem)
        routes["POST /Sessions/Logout"] = 204
        assertFailsWith<SignInError.StorageFailed> { signInAs(m, "tester", Ids.USER, "token-a") }
        assertNull(m.session.value)
        assertTrue(Files.isDirectory(dir.resolve("accounts.json")))
        assertEquals(listOf("token-a"), endedTokens(), "the unsaved sign-in does not stay on the server")
    }

    // 5. Another server behind the same address

    @Test
    fun `a sign-in answered by another server than the selected one is not saved`() = runTest {
        val store = MemorySettingsStore(AppSettings("install-1"))
        val m = manager(store)
        routes["POST /Sessions/Logout"] = 204
        routes["POST /Users/AuthenticateByName"] = auth("tester", Ids.USER, "token-x", serverId = "server-replaced")
        assertFailsWith<SignInError.ServerChanged> { m.signIn(server, "tester", "pw") }
        assertNull(m.session.value)
        assertTrue(store.loadAccounts().accounts.isEmpty())
        assertEquals(listOf("token-x"), endedTokens())

        // Same id with dashes and in other case is the same server.
        val dashed = ServerInfo("0123456789abcdef0123456789abcdef", "Test", server.address, null)
        routes["POST /Users/AuthenticateByName"] = auth("tester", Ids.USER, "token-y", serverId = "01234567-89AB-CDEF-0123-456789ABCDEF")
        assertEquals("token-y", m.signIn(dashed, "tester", "pw").api.accessToken)
    }

    // 6. Outdated sign-in results and outdated sign-outs

    @Test
    fun `an old Quick Connect result does not replace a newer sign-in`() = runTest {
        val store = MemorySettingsStore(AppSettings("install-1"))
        val m = manager(store)
        routes["POST /Sessions/Logout"] = 204
        routes["GET /QuickConnect/Enabled"] = "true"
        routes["POST /QuickConnect/Initiate"] = Fixtures.quickConnect(false)
        val code = m.startQuickConnect(server)

        val b = signInAs(m, "other", otherUser, "token-b")
        routes["GET /QuickConnect/Connect"] = Fixtures.quickConnect(true)
        routes["POST /Users/AuthenticateWithQuickConnect"] = auth("tester", Ids.USER, "token-qc")
        assertFailsWith<SignInError.AccountChanged> { m.pollQuickConnect(server, code) }
        assertSame(b, m.session.value)
        assertEquals(listOf(keyB), store.loadAccounts().accounts.map { it.key })
        assertEquals(keyB, store.loadAccounts().active)
        assertEquals(listOf("token-qc"), endedTokens())
    }

    @Test
    fun `a Quick Connect attempt is outdated once another account was opened`() = runTest {
        val store = MemorySettingsStore(AppSettings("install-1"))
        val m = manager(store)
        signInAs(m, "other", otherUser, "token-b")
        m.leave()
        routes["GET /QuickConnect/Enabled"] = "true"
        routes["POST /QuickConnect/Initiate"] = Fixtures.quickConnect(false)
        val code = m.startQuickConnect(server)
        val b = m.switchTo(keyB)
        routes["GET /QuickConnect/Connect"] = Fixtures.quickConnect(true)
        routes["POST /Users/AuthenticateWithQuickConnect"] = auth("tester", Ids.USER, "token-qc")
        assertFailsWith<SignInError.AccountChanged> { m.pollQuickConnect(server, code) }
        assertSame(b, m.session.value)
        assertNull(store.loadAccounts().find(keyA))
    }

    @Test
    fun `an expired Quick Connect code is a final error, an unreachable server is not`() = runTest {
        val m = manager(MemorySettingsStore(AppSettings("install-1")))
        routes["GET /QuickConnect/Enabled"] = "true"
        routes["POST /QuickConnect/Initiate"] = Fixtures.quickConnect(false)
        val code = m.startQuickConnect(server)
        routes["GET /QuickConnect/Connect"] = 503
        assertFailsWith<SignInError.Unreachable> { m.pollQuickConnect(server, code) }
        routes["GET /QuickConnect/Connect"] = Fixtures.quickConnect(false)
        assertNull(m.pollQuickConnect(server, code), "polling again after a network error works")
        routes["GET /QuickConnect/Connect"] = 404
        assertFailsWith<SignInError.QuickConnectCodeInvalid> { m.pollQuickConnect(server, code) }
        // The finished attempt does not come back.
        routes["GET /QuickConnect/Connect"] = Fixtures.quickConnect(true)
        routes["POST /Users/AuthenticateWithQuickConnect"] = Fixtures.authResult
        assertFailsWith<SignInError.AccountChanged> { m.pollQuickConnect(server, code) }
        assertNull(m.session.value)
    }

    @Test
    fun `an old 401 or sign-out does not delete a newer sign-in of the same account from another manager`() = runTest {
        val store = MemorySettingsStore(AppSettings("install-1"))
        val first = manager(store)
        val old = signInAs(first, "tester", Ids.USER, "token-a1")
        routes["POST /Sessions/Logout"] = 204

        val second = manager(store)
        second.restore()
        second.leave()
        val current = signInAs(second, "tester", Ids.USER, "token-a2")
        assertEquals("token-a2", store.loadAccounts().find(keyA)?.token)

        // The first manager learns late that its token is no longer valid.
        routes["GET /UserViews"] = 401
        assertFailsWith<InvalidStatusException> { BrowseService(old).libraries() }
        assertNull(first.session.value)
        assertEquals("token-a2", store.loadAccounts().find(keyA)?.token, "the newer sign-in stays saved")
        assertEquals(keyA, store.loadAccounts().active)
        assertSame(current, second.session.value)
        assertEquals("token-a2", manager(store).restore()?.api?.accessToken, "the next start opens the newer sign-in")
    }

    @Test
    fun `a sign-out of an outdated sign-in leaves the newer saved one alone`() = runTest {
        val store = MemorySettingsStore(AppSettings("install-1"))
        val first = manager(store)
        signInAs(first, "tester", Ids.USER, "token-a1")
        routes["POST /Sessions/Logout"] = 204

        val second = manager(store)
        signInAs(second, "tester", Ids.USER, "token-a2")

        first.signOut()
        assertNull(first.session.value)
        assertEquals("token-a2", store.loadAccounts().find(keyA)?.token)
        assertEquals(keyA, store.loadAccounts().active)
        assertTrue("token-a2" !in endedTokens())
    }

    // 7. A PIN lock and a PIN removal at the same time

    @Test
    fun `a slower PIN lock does not win over a PIN removal started after it`() = runBlocking {
        val store = MemorySettingsStore(AppSettings("install-1"))
        val lockStarted = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val slow = object : PinCipher by fastPins {
            override fun lock(token: String, pin: String, accountKey: String): PinLock {
                lockStarted.complete(Unit)
                check(release.await(10, TimeUnit.SECONDS))
                return fastPins.lock(token, pin, accountKey)
            }
        }
        val m = manager(store, slow)
        signInAs(m, "tester", Ids.USER, "token-a")

        val locking = async(Dispatchers.Default) { runCatchingCancellable { m.setPin("1234") } }
        lockStarted.await()
        m.setPin(null)
        release.countDown()
        assertIs<SignInError.AccountChanged>(locking.await().exceptionOrNull())
        val saved = assertNotNull(store.loadAccounts().find(keyA))
        assertNull(saved.lock)
        assertEquals("token-a", saved.token)
        assertFalse(m.accounts.value.single().locked)
    }
}
