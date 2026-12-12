package app.chilifin.shared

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
    fun `session cancellation propagates`() = runTest {
        api.routes["GET $path"] = { throw CancellationException("session closed") }
        assertFailsWith<CancellationException> { client().refresh() }
    }
}
