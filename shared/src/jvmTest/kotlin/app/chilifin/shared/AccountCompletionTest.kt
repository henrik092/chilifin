package app.chilifin.shared

import app.chilifin.shared.auth.PinCipher
import app.chilifin.shared.auth.ServerInfo
import app.chilifin.shared.auth.Session
import app.chilifin.shared.auth.SessionManager
import app.chilifin.shared.auth.SignInError
import app.chilifin.shared.desktop.DesktopPinCipher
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.ApiClientFactory
import org.jellyfin.sdk.createJellyfin
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The server side of a sign-out, a removal or a replaced sign-in finishes after the local change,
 * even when the page that started it closes because of that change. A PIN unlock that is overtaken
 * by another sign-in or by leaving does not open its account afterwards.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AccountCompletionTest {
    private val routes = mutableMapOf<String, Any>()

    /** Called before every answer; a test can hold back the answer to one path. */
    private var hold: suspend (Call, FakeApiClient) -> Unit = { _, _ -> }
    private val jellyfin = createJellyfin {
        clientInfo = ClientInfo("chilifin", "test")
        deviceInfo = DeviceInfo("install-1", "ChiliFin on test")
        apiClientFactory = ApiClientFactory { baseUrl, token, _, _, _, _ ->
            FakeApiClient(baseUrl, token, routes).also { api -> api.beforeResponse = { call -> hold(call, api) } }
        }
    }
    private val server = ServerInfo("server-1", "Test", "http://jellyfin.test:8096", "12.4.0")
    private val otherServer = ServerInfo("server-2", "Other", "http://other.test:8096", "12.4.0")
    private val storedServer = StoredServer("server-1", "Test", "http://jellyfin.test:8096")
    private val otherUser = "55555555-5555-5555-5555-555555555555"
    private val keyA = accountKey("server-1", Ids.USER)
    private val keyB = accountKey("server-1", otherUser)
    private val fastPins = DesktopPinCipher(iterations = 1_000)
    private var nextDevice = 0

    private fun manager(store: SettingsStore, pins: PinCipher? = fastPins) =
        SessionManager(jellyfin, store, pins) { "device-${++nextDevice}" }

    private fun auth(name: String, id: String, token: String, serverId: String) = """
        {"User":{"Name":"$name","Id":"$id","HasPassword":true,"HasConfiguredPassword":true,"HasConfiguredEasyPassword":false},
         "AccessToken":"$token","ServerId":"$serverId"}
    """.trimIndent()

    private suspend fun signInAs(m: SessionManager, name: String, id: String, token: String, to: ServerInfo = server): Session {
        routes["POST /Users/AuthenticateByName"] = auth(name, id, token, to.id)
        return m.signIn(to, name, "pw")
    }

    /** A server whose sign-out answer waits for [release]; [ended] lists the tokens it ended. */
    private inner class SlowLogout {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val ended = mutableListOf<String?>()

        init {
            routes["POST /Sessions/Logout"] = 204
            hold = { call, api ->
                if (call.path == "/Sessions/Logout") {
                    started.complete(Unit)
                    release.await()
                    ended += api.accessToken
                }
            }
        }
    }

    /** Cancels [page] (the page closed) while the server has not answered yet, then lets it answer. */
    private suspend fun TestScope.closePageAndAnswer(page: Job, logout: SlowLogout) {
        logout.started.await()
        page.cancel()
        runCurrent()
        logout.release.complete(Unit)
        page.join()
        assertTrue(page.isCancelled, "the caller itself stays cancelled")
    }

    // 1. The server side finishes when the page that started it closes

    @Test
    fun `a sign-out ends the server session although the page closes after the local removal`() = runTest {
        val store = MemorySettingsStore(AppSettings("install-1"))
        val m = manager(store)
        signInAs(m, "tester", Ids.USER, "token-a")
        val logout = SlowLogout()

        val page = launch { m.signOut() }
        logout.started.await()
        assertNull(m.session.value, "removed here before the server is asked")
        assertTrue(store.loadAccounts().accounts.isEmpty())
        closePageAndAnswer(page, logout)
        assertEquals(listOf<String?>("token-a"), logout.ended)
    }

    @Test
    fun `removing a saved account ends its server session although the picker closes`() = runTest {
        val store = MemorySettingsStore(AppSettings("install-1"))
        val m = manager(store)
        signInAs(m, "tester", Ids.USER, "token-a")
        m.leave()
        val logout = SlowLogout()

        val page = launch { m.forget(keyA) }
        logout.started.await()
        assertTrue(m.accounts.value.isEmpty())
        closePageAndAnswer(page, logout)
        assertEquals(listOf<String?>("token-a"), logout.ended)
    }

    @Test
    fun `signing in again ends the replaced session although the sign-in page closes`() = runTest {
        val store = MemorySettingsStore(AppSettings("install-1"))
        val m = manager(store)
        signInAs(m, "tester", Ids.USER, "token-a1")
        m.leave()
        val logout = SlowLogout()

        val page = launch { signInAs(m, "tester", Ids.USER, "token-a2") }
        logout.started.await()
        assertEquals("token-a2", m.session.value?.api?.accessToken, "the new sign-in is active before the old one ends")
        closePageAndAnswer(page, logout)
        assertEquals(listOf<String?>("token-a1"), logout.ended)
        assertEquals("token-a2", store.loadAccounts().find(keyA)?.token)
    }

    @Test
    fun `a server that never answers holds a closed page's sign-out for 5 s at most`() = runTest {
        val m = manager(MemorySettingsStore(AppSettings("install-1")))
        signInAs(m, "tester", Ids.USER, "token-a")
        val logout = SlowLogout()

        val page = launch { m.signOut() }
        logout.started.await()
        page.cancel()
        advanceTimeBy(4_900)
        assertFalse(page.isCompleted, "still waiting for the server")
        advanceTimeBy(200)
        runCurrent()
        assertTrue(page.isCompleted)
        assertTrue(logout.ended.isEmpty())
    }

    // 2. An unlock overtaken while the PIN is checked

    /** A PIN check that waits until the test lets it finish. */
    private inner class SlowPins : PinCipher by fastPins {
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)

        override fun unlock(lock: PinLock, pin: String, accountKey: String): String? {
            started.complete(Unit)
            check(release.await(10, TimeUnit.SECONDS))
            return fastPins.unlock(lock, pin, accountKey)
        }
    }

    private fun lockedAccount(server: StoredServer, userId: String, name: String, token: String) =
        StoredAccount(server, StoredUser(userId, name), "device-$name", lock = fastPins.lock(token, "1234", accountKey(server.id, userId)))

    @Test
    fun `the same user signed in on another server while the PIN is checked stays signed in`() = runBlocking {
        val store = MemorySettingsStore(AppSettings("install-1"))
        store.saveAccounts(StoredAccounts(listOf(lockedAccount(storedServer, Ids.USER, "tester", "token-1"))))
        val pins = SlowPins()
        val m = manager(store, pins)
        m.restore()

        val opening = async { runCatchingCancellable { m.unlock(keyA, "1234") } }
        pins.started.await()
        val other = signInAs(m, "tester", Ids.USER, "token-2", to = otherServer)
        pins.release.countDown()
        assertIs<SignInError.AccountChanged>(opening.await().exceptionOrNull())

        assertSame(other, m.session.value)
        val keyOther = accountKey("server-2", Ids.USER)
        assertEquals(keyOther, store.loadAccounts().active)
        assertNotNull(store.loadAccounts().find(keyA)?.lock, "the PIN-protected account stays as it was")
        assertEquals("token-1", m.unlock(keyA, "1234").api.accessToken, "opening it again works")
    }

    @Test
    fun `leaving while the PIN is checked keeps the account picker`() = runBlocking {
        val store = MemorySettingsStore(AppSettings("install-1"))
        store.saveAccounts(StoredAccounts(listOf(lockedAccount(storedServer, otherUser, "other", "token-b"))))
        val pins = SlowPins()
        val m = manager(store, pins)
        m.restore()

        val opening = async { runCatchingCancellable { m.unlock(keyB, "1234") } }
        pins.started.await()
        m.leave()
        pins.release.countDown()
        assertIs<SignInError.AccountChanged>(opening.await().exceptionOrNull())
        assertNull(m.session.value)
        assertNull(store.loadAccounts().active)
    }

    /** [memory] whose account saves can be made to fail. */
    private class SaveFailingStore(val memory: MemorySettingsStore) : SettingsStore by memory {
        var accountSaveFails = false

        override fun saveAccounts(accounts: StoredAccounts) {
            if (accountSaveFails) throw IOException("disk full")
            memory.saveAccounts(accounts)
        }
    }

    @Test
    fun `after a takeover that could not be saved, an overtaken unlock changes nothing and a restart opens normally`() = runBlocking {
        // A PIN-protected account and the plain sign-in of an older version, not taken over yet.
        val memory = MemorySettingsStore(
            AppSettings("install-1", server = storedServer, user = StoredUser(Ids.USER, "tester")),
            token = "legacy-token",
            accounts = StoredAccounts(listOf(lockedAccount(storedServer, otherUser, "other", "token-b"))),
        )
        val store = SaveFailingStore(memory).apply { accountSaveFails = true }
        val pins = SlowPins()
        val first = manager(store, pins)
        assertNull(first.restore())

        val opening = async { runCatchingCancellable { first.unlock(keyB, "1234") } }
        pins.started.await()
        first.leave()
        pins.release.countDown()
        assertIs<SignInError.AccountChanged>(opening.await().exceptionOrNull())
        assertNull(first.session.value)
        assertIs<SignInError.StorageFailed>(runCatchingCancellable { first.unlock(keyB, "1234") }.exceptionOrNull())
        assertNull(first.session.value, "not opened while it cannot be saved")
        assertEquals("legacy-token", memory.loadToken(), "the old token stays until the takeover is saved")

        // Next start, saving works again.
        store.accountSaveFails = false
        val next = manager(store)
        assertNull(next.restore())
        assertTrue(memory.loadAccounts().legacyTakenOver)
        assertNull(memory.loadToken())
        assertEquals("token-b", next.unlock(keyB, "1234").api.accessToken)
        assertEquals(keyB, memory.loadAccounts().active)
    }
}
