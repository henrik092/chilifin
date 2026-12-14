package app.chilifin.shared

import app.chilifin.shared.auth.Session
import app.chilifin.shared.desktop.DesktopThemeSettings
import app.chilifin.shared.store.AppSettings
import app.chilifin.shared.store.MemorySettingsStore
import app.chilifin.shared.store.SettingsStore
import app.chilifin.shared.theme.CachedTheme
import app.chilifin.shared.theme.PlayerTheme
import app.chilifin.shared.theme.ThemeSync
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ThemeSyncTest {
    private val api = FakeApiClient()
    private val userId = testSession(api).userId
    private val path = "/DisplayPreferences/{displayPreferencesId}"
    private var cache: String? = null
    private fun client() = ThemeSync(api, userId, CachedTheme.decode(cache)) { cache = it.encode() }

    /** The cache holds [theme] as a confirmed own choice (at [time], if given), nothing pending. */
    private fun assertConfirmed(theme: PlayerTheme, time: Long? = null, raw: String? = cache) {
        val cached = CachedTheme.decode(raw)!!
        assertEquals(theme, cached.theme)
        assertNull(cached.pendingAt)
        if (time == null) assertTrue(cached.confirmedAt != null) else assertEquals(time, cached.confirmedAt)
        assertEquals("${theme.name}:c${cached.confirmedAt}", raw)
    }

    private fun server(custom: String = "") {
        api.routes["GET $path"] = """{
            "Id":"default","Client":"ChiliFin.Theme","RememberIndexing":false,
            "PrimaryImageHeight":250,"PrimaryImageWidth":250,"ScrollDirection":"Horizontal",
            "ShowBackdrop":true,"ShowSidebar":false,"SortOrder":"Ascending",
            "RememberSorting":false,"CustomPrefs":{$custom}
        }"""
        api.routes["POST $path"] = 204
    }

    @Test
    fun `desktop pending edits stay with their original user and server`() = runTest {
        val a = testSession(api)
        val b = Session(a.server, a.user.copy(id = Ids.MOVIE), FakeApiClient())
        val c = Session(a.server.copy(id = "server-2"), a.user, FakeApiClient())
        val original = AppSettings("test", server = a.server, user = a.user, volume = 37)
        val store = MemorySettingsStore(original)
        DesktopThemeSettings(a, store).apply {
            select(PlayerTheme.RED)
            refresh()
            assertTrue(failed.value)
        }
        for (other in listOf(b, c)) {
            val otherSettings = DesktopThemeSettings(other, store)
            assertNull(otherSettings.theme.value)
            val client = other.api as FakeApiClient
            server()
            client.routes.putAll(api.routes)
            otherSettings.refresh()
            assertNull(otherSettings.theme.value)
            assertNull(client.calls.single().body)
        }
        val restored = DesktopThemeSettings(a, store)
        assertEquals(PlayerTheme.RED, restored.theme.value)
        restored.refresh()
        assertTrue(api.calls.last().body!!.contains(""""theme":"RED""""))
        val saved = store.loadSettings()!!
        assertEquals(setOf("${a.server.id}:${a.user.id}"), saved.themes.keys)
        assertConfirmed(PlayerTheme.RED, raw = saved.themes.values.single())
        assertEquals(original, saved.copy(themes = emptyMap()))
    }

    @Test
    fun `desktop retries failed local writes even if the server is offline`() = runTest {
        val memory = MemorySettingsStore(AppSettings("device"))
        val store = object : SettingsStore by memory {
            var locked = true
            // A delegated update would write directly to memory and bypass the lock below.
            override fun updateSettings(transform: (AppSettings) -> AppSettings) =
                super<SettingsStore>.updateSettings(transform)

            override fun saveSettings(settings: AppSettings) {
                check(!locked)
                memory.saveSettings(settings)
            }
        }
        val session = testSession(api)
        val settings = DesktopThemeSettings(session, store)
        settings.select(PlayerTheme.GREEN)
        assertTrue(settings.cacheFailed.value)
        store.locked = false
        settings.refresh()
        assertFalse(settings.cacheFailed.value)
        assertTrue(settings.failed.value)
        assertEquals(PlayerTheme.GREEN, DesktopThemeSettings(session, store).theme.value)
    }

    @Test
    fun `defaults and unknown themes never trigger writes`() = runTest {
        server()
        val sync = client()
        sync.refresh()
        assertFalse(sync.failed.value)
        assertNull(sync.theme.value)
        server(""""theme":"FUTURE"""")
        sync.refresh()
        assertNull(cache)
        assertEquals(2, api.calls.size)
    }

    @Test
    fun `a newer unknown theme retires an older offline edit without overwriting the server`() = runTest {
        cache = CachedTheme(PlayerTheme.RED, 100L).encode()
        server(""""theme":"FUTURE","changedAt":"200"""")
        val sync = client()
        sync.refresh()
        assertFalse(sync.failed.value)
        assertEquals(PlayerTheme.RED, sync.theme.value)
        // The fallback keeps the remote time, so other copies cannot resend the older edit.
        assertEquals("RED:r200", cache)
        client().refresh()
        assertEquals(2, api.calls.size)
        assertTrue(api.calls.all { it.body == null })
    }

    @Test
    fun `an explicit default is shared and other preferences survive`() = runTest {
        server(""""another":"keep"""")
        val phone = client()
        phone.select(PlayerTheme.TURQUOISE)
        phone.refresh()
        assertFalse(phone.failed.value)
        assertConfirmed(PlayerTheme.TURQUOISE)
        assertEquals(2, api.calls.size)
        for (call in api.calls) {
            assertEquals("ChiliFin.Theme", call.query["client"])
            assertEquals(userId.toString().replace("-", ""), call.query["userId"].toString().replace("-", ""))
            assertEquals("default", call.pathParameters["displayPreferencesId"])
        }
        val post = api.calls.last().body!!
        assertTrue(post.contains(""""another":"keep""""))
        cache = null
        api.routes["GET $path"] = post
        val tv = client()
        tv.refresh()
        assertEquals(PlayerTheme.TURQUOISE, tv.theme.value)
        assertEquals(3, api.calls.size)
    }

    @Test
    fun `offline selection survives restart and cannot replace a newer remote choice`() = runTest {
        server()
        api.routes["POST $path"] = 503
        val first = client()
        first.select(PlayerTheme.RED)
        first.refresh()
        assertTrue(first.failed.value)
        assertEquals(PlayerTheme.RED, client().theme.value)
        val edit = CachedTheme.decode(cache)!!
        server(""""theme":"GREEN","changedAt":"${edit.pendingAt!! + 1}"""")
        val restored = client()
        restored.refresh()
        assertEquals(PlayerTheme.GREEN, restored.theme.value)
        assertEquals("GREEN:r${edit.pendingAt + 1}", cache)
        assertEquals(3, api.calls.size)
    }

    @Test
    fun `an interrupted write retries and a second choice during the POST wins`() = runTest {
        server()
        client().select(PlayerTheme.GREEN)
        val sync = client()
        api.routes["POST $path"] = { sync.select(PlayerTheme.BLUE); "" }
        sync.refresh()
        assertEquals(PlayerTheme.BLUE, sync.theme.value)
        server()
        sync.refresh()
        assertTrue(api.calls.last().body!!.contains(""""theme":"BLUE""""))
        assertConfirmed(PlayerTheme.BLUE)
    }

    @Test
    fun `an explicit edit supersedes an observed server value even on a slower clock`() = runTest {
        server(""""theme":"GREEN","changedAt":"4102444800000"""")
        val sync = client()
        sync.refresh()
        assertEquals(PlayerTheme.GREEN, sync.theme.value)
        sync.select(PlayerTheme.ORANGE)
        sync.refresh()
        assertConfirmed(PlayerTheme.ORANGE, 4102444800001)
        assertTrue(api.calls.last().body!!.contains(""""theme":"ORANGE""""))
    }

    @Test
    fun `a lost acknowledgement only needs a read on reconnect`() = runTest {
        cache = "RED:123"
        server(""""theme":"RED","changedAt":"123"""")
        client().refresh()
        assertConfirmed(PlayerTheme.RED, 123)
        assertNull(api.calls.single().body)
    }

    @Test
    fun `after restart a new choice beats a previous in-flight edit even with clock rollback`() = runTest {
        cache = "RED:4102444800000"
        val restored = client()
        restored.select(PlayerTheme.BLUE)
        server(""""theme":"RED","changedAt":"4102444800000"""")
        restored.refresh()
        assertConfirmed(PlayerTheme.BLUE, 4102444800001)
        assertTrue(api.calls.last().body!!.contains(""""changedAt":"4102444800001""""))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `rapid choices collapse into one write and one follow-up read`() = runTest {
        server()
        val sync = client()
        val gate = CompletableDeferred<Unit>()
        api.beforeResponse = { if (api.calls.size == 1) gate.await() }
        val jobs = mutableListOf(launch { sync.refresh() })
        runCurrent()
        for (choice in listOf(PlayerTheme.RED, PlayerTheme.BLUE, PlayerTheme.GREEN)) {
            sync.select(choice)
            jobs += launch { sync.refresh() }
            runCurrent()
        }
        gate.complete(Unit)
        jobs.joinAll()
        assertEquals(listOf(null, "POST", null), api.calls.map { call -> call.body?.let { "POST" } })
        assertTrue(api.calls[1].body!!.contains(""""theme":"GREEN""""))
        assertEquals(PlayerTheme.GREEN, sync.theme.value)
        assertConfirmed(PlayerTheme.GREEN)
    }

    @Test
    fun `a delayed older write of another device cannot undo a confirmed choice, also after restart`() = runTest {
        // The TV read before the phone's choice; its full-document write lands afterwards.
        server()
        val phone = client()
        phone.select(PlayerTheme.GREEN)
        phone.refresh()
        val chosen = CachedTheme.decode(cache)!!.confirmedAt!!
        assertConfirmed(PlayerTheme.GREEN, chosen)
        server(""""theme":"RED","changedAt":"${chosen - 1}","other":"keep"""")
        val restarted = client()
        assertEquals(PlayerTheme.GREEN, restarted.theme.value)
        restarted.refresh()
        assertEquals(PlayerTheme.GREEN, restarted.theme.value)
        val repair = api.calls.last().body!!
        assertTrue(repair.contains(""""theme":"GREEN""""))
        assertTrue(repair.contains(""""changedAt":"$chosen""""))
        assertTrue(repair.contains(""""other":"keep""""))
        assertConfirmed(PlayerTheme.GREEN, chosen)

        // The same server answer never causes a write from a plain or legacy cache.
        val calls = api.calls.size
        cache = "GREEN"
        val legacy = client()
        legacy.refresh()
        assertEquals(PlayerTheme.RED, legacy.theme.value)
        assertEquals("RED:r${chosen - 1}", cache)
        assertEquals(calls + 1, api.calls.size)
        assertNull(api.calls.last().body)
    }

    @Test
    fun `a remote choice taken over survives a restart and late older answers without writes`() = runTest {
        cache = CachedTheme(PlayerTheme.RED, 100L).encode()
        server(""""theme":"GREEN","changedAt":"200"""")
        client().refresh()
        assertEquals("GREEN:r200", cache)
        // An answer read before the phone's choice arrives late, here after a restart.
        for (stale in listOf("", """"theme":"RED","changedAt":"100"""", """"theme":"RED"""")) {
            server(stale)
            val restarted = client()
            assertEquals(PlayerTheme.GREEN, restarted.theme.value)
            restarted.refresh()
            assertFalse(restarted.failed.value)
            assertEquals(PlayerTheme.GREEN, restarted.theme.value, stale)
            assertEquals("GREEN:r200", cache, stale)
        }
        assertTrue(api.calls.all { it.body == null })
        // A later choice on a slower clock still wins over the stored remote time.
        server(""""theme":"GREEN","changedAt":"4102444800000"""")
        client().refresh()
        val next = client()
        next.select(PlayerTheme.BLUE)
        next.refresh()
        assertConfirmed(PlayerTheme.BLUE, 4102444800001)
    }

    @Test
    fun `old caches stay readable and new confirmed entries read as plain values in old versions`() {
        assertEquals(CachedTheme(PlayerTheme.RED), CachedTheme.decode("RED"))
        assertEquals(CachedTheme(PlayerTheme.RED, 5), CachedTheme.decode("RED:5"))
        assertEquals(CachedTheme(PlayerTheme.RED, confirmedAt = 5), CachedTheme.decode("RED:c5"))
        assertEquals("RED:c5", CachedTheme(PlayerTheme.RED, confirmedAt = 5).encode())
        for (damaged in listOf("RED:c", "RED:c-5", "RED:c+5", "RED:c5x", "RED:c99999999999999999999", "RED:c0")) {
            assertEquals(CachedTheme(PlayerTheme.RED), CachedTheme.decode(damaged), damaged)
        }
        assertEquals(CachedTheme(PlayerTheme.RED, observedAt = 5), CachedTheme.decode("RED:r5"))
        assertEquals("RED:r5", CachedTheme(PlayerTheme.RED, observedAt = 5).encode())
        for (damaged in listOf("RED:r", "RED:r-5", "RED:r5x", "RED:r99999999999999999999", "RED:r0", "RED:x5")) {
            assertEquals(CachedTheme(PlayerTheme.RED), CachedTheme.decode(damaged), damaged)
        }
        // The decoder of earlier versions: theme before ':', pending time after it.
        for (entry in listOf("RED:c5", "RED:r5")) {
            assertNull(entry.substringAfter(':', "").toLongOrNull())
        }
    }

    @Test
    fun `session cancellation propagates`() = runTest {
        api.routes["GET $path"] = { throw CancellationException("session closed") }
        assertFailsWith<CancellationException> { client().refresh() }
    }
}
