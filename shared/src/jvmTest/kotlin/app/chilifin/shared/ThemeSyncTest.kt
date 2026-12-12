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
        assertEquals(original.copy(themes = mapOf("${a.server.id}:${a.user.id}" to "RED")), store.loadSettings())
    }

    @Test
    fun `desktop retries failed local writes even if the server is offline`() = runTest {
        val memory = MemorySettingsStore(AppSettings("device"))
        val store = object : SettingsStore by memory {
            var locked = true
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
        assertEquals("RED", cache)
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
        assertEquals("TURQUOISE", cache)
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
        assertEquals("GREEN", cache)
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
        assertEquals("BLUE", cache)
    }

    @Test
    fun `an explicit edit supersedes an observed server value even on a slower clock`() = runTest {
        server(""""theme":"GREEN","changedAt":"4102444800000"""")
        val sync = client()
        sync.refresh()
        assertEquals(PlayerTheme.GREEN, sync.theme.value)
        sync.select(PlayerTheme.ORANGE)
        sync.refresh()
        assertEquals("ORANGE", cache)
        assertTrue(api.calls.last().body!!.contains(""""theme":"ORANGE""""))
    }

    @Test
    fun `a lost acknowledgement only needs a read on reconnect`() = runTest {
        cache = "RED:123"
        server(""""theme":"RED","changedAt":"123"""")
        client().refresh()
        assertEquals("RED", cache)
        assertNull(api.calls.single().body)
    }

    @Test
    fun `after restart a new choice beats a previous in-flight edit even with clock rollback`() = runTest {
        cache = "RED:4102444800000"
        val restored = client()
        restored.select(PlayerTheme.BLUE)
        server(""""theme":"RED","changedAt":"4102444800000"""")
        restored.refresh()
        assertEquals("BLUE", cache)
        assertTrue(api.calls.last().body!!.contains(""""changedAt":"4102444800001""""))
    }

    @Test
    fun `session cancellation propagates`() = runTest {
        api.routes["GET $path"] = { throw CancellationException("session closed") }
        assertFailsWith<CancellationException> { client().refresh() }
    }
}
