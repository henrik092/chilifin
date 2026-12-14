package app.chilifin.shared

import app.chilifin.shared.profile.PlaybackSync
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.jellyfin.sdk.api.client.HttpMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** PlaybackSync against a synthetic server that stores what clients POST. */
class ProfileSyncTest {
    private val api = FakeApiClient()
    private val userId = testSession(api).userId
    private val path = "/DisplayPreferences/{displayPreferencesId}"
    private var cache: String? = null

    /** The server's CustomPrefs. Another client's settings must survive every write. */
    private val prefs = linkedMapOf<String, String?>("foreign" to "keep")
    private var storeWrites = true
    private var onGet: () -> Unit = {}
    private var onPost: () -> Unit = {}

    init {
        api.routes["GET $path"] = { dto() }
        api.routes["POST $path"] = 204
        api.beforeResponse = { call ->
            when (call.method) {
                HttpMethod.GET -> onGet()
                HttpMethod.POST -> {
                    onPost()
                    if (storeWrites && api.routes["POST $path"] == 204) {
                        val body = Json.parseToJsonElement(call.body!!).jsonObject
                        prefs.clear()
                        body.getValue("CustomPrefs").jsonObject.forEach { (k, v) -> prefs[k] = (v as? JsonPrimitive)?.contentOrNull }
                    }
                }
                else -> Unit
            }
        }
    }

    private fun dto() = buildJsonObject {
        put("Id", "default")
        put("Client", "ChiliFin.Playback")
        put("RememberIndexing", false)
        put("PrimaryImageHeight", 250)
        put("PrimaryImageWidth", 250)
        put("ScrollDirection", "Horizontal")
        put("ShowBackdrop", true)
        put("ShowSidebar", false)
        put("SortOrder", "Ascending")
        put("RememberSorting", false)
        putJsonObject("CustomPrefs") { prefs.forEach { (k, v) -> put(k, v) } }
    }.toString()

    private fun client() = PlaybackSync(api, userId, cache) { cache = it }
    private fun methods() = api.calls.map { it.method.name }
    private fun once(action: () -> Unit): () -> Unit {
        var done = false
        return { if (!done) { done = true; action() } }
    }

    @Test
    fun `a fresh account only reads and never uploads defaults`() = runTest {
        val sync = client()
        sync.refresh()
        assertEquals(listOf("GET"), methods())
        assertEquals(emptyMap(), sync.values.value)
        assertFalse(sync.failed.value)
        assertFalse(sync.pending.value)
        assertFalse(cache.orEmpty().contains("@"))
        val call = api.calls.single()
        assertEquals("ChiliFin.Playback", call.query["client"])
        assertEquals("default", call.pathParameters["displayPreferencesId"])
    }

    @Test
    fun `an edit uploads only its own field, keeps other preferences and is confirmed by a read`() = runTest {
        prefs["forward"] = "45"
        prefs["forward.changedAt"] = "5"
        val phone = client()
        phone.select(mapOf("back" to "15"))
        assertEquals(mapOf("back" to "15"), phone.values.value)
        assertTrue(phone.pending.value)
        assertTrue(cache!!.contains("back=15@"))
        phone.refresh()
        assertEquals(listOf("GET", "POST", "GET"), methods())
        assertEquals(setOf("foreign", "forward", "forward.changedAt", "back", "back.changedAt"), prefs.keys)
        assertEquals("keep", prefs["foreign"])
        assertEquals("15", prefs["back"])
        assertFalse(phone.pending.value)
        assertFalse(phone.failed.value)
        assertFalse(cache!!.contains("@"))
        assertEquals(mapOf("back" to "15", "forward" to "45"), phone.values.value)

        cache = null
        val tv = client()
        tv.refresh()
        assertEquals(mapOf("back" to "15", "forward" to "45"), tv.values.value)
        assertEquals(listOf("GET", "POST", "GET", "GET"), methods())
    }

    @Test
    fun `offline edits survive a restart and upload once the server is back`() = runTest {
        api.routes["GET $path"] = 503
        val first = client()
        first.select(mapOf("skip" to "auto", "delay" to "20"))
        first.refresh()
        assertTrue(first.failed.value)
        api.routes["GET $path"] = { dto() }
        api.routes["POST $path"] = 503
        first.refresh()
        assertTrue(first.failed.value)
        assertTrue(first.pending.value)
        assertEquals(null, prefs["skip"])

        val restarted = client()
        assertEquals(mapOf("skip" to "auto", "delay" to "20"), restarted.values.value)
        assertTrue(restarted.pending.value)
        api.routes["POST $path"] = 204
        restarted.refresh()
        assertFalse(restarted.failed.value)
        assertFalse(restarted.pending.value)
        assertEquals("auto", prefs["skip"])
        assertEquals("20", prefs["delay"])
    }

    @Test
    fun `an edit during a write is sent in a fresh round, never as a stale request`() = runTest {
        val sync = client()
        onPost = once { sync.select(mapOf("back" to "20")) }
        sync.select(mapOf("back" to "15"))
        sync.refresh()
        assertEquals(listOf("GET", "POST", "GET", "POST", "GET"), methods())
        val posted = api.callsTo(path).filter { it.method == HttpMethod.POST }.map { it.body!! }
        assertTrue(posted[0].contains(""""back":"15""""))
        assertTrue(posted[1].contains(""""back":"20""""))
        assertEquals("20", prefs["back"])
        assertEquals(mapOf("back" to "20"), sync.values.value)
        assertFalse(sync.pending.value)
    }

    @Test
    fun `an edit during a slow read beats the older server value`() = runTest {
        prefs["back"] = "10"
        prefs["back.changedAt"] = "5"
        val sync = client()
        onGet = once { sync.select(mapOf("back" to "25")) }
        sync.refresh()
        assertEquals("25", prefs["back"])
        assertEquals(mapOf("back" to "25"), sync.values.value)
        assertFalse(sync.pending.value)
    }

    @Test
    fun `a newer edit from another device replaces an older offline edit without a write`() = runTest {
        val sync = client()
        sync.select(mapOf("still" to "5"))
        prefs["still"] = "2"
        prefs["still.changedAt"] = "4102444800000"
        sync.refresh()
        assertEquals(listOf("GET"), methods())
        assertEquals(mapOf("still" to "2"), sync.values.value)
        assertFalse(sync.pending.value)
        assertFalse(cache!!.contains("@"))
    }

    @Test
    fun `a write lost to another client is repeated a bounded number of times`() = runTest {
        storeWrites = false
        val sync = client()
        sync.select(mapOf("intro" to "8"))
        sync.refresh()
        assertEquals(listOf("GET", "POST", "GET", "POST", "GET", "POST", "GET"), methods())
        assertTrue(sync.pending.value)
        assertFalse(sync.failed.value)
        storeWrites = true
        sync.refresh()
        assertEquals("8", prefs["intro"])
        assertFalse(sync.pending.value)
    }

    @Test
    fun `a response arriving after the session ended is not applied`() = runTest {
        prefs["back"] = "20"
        prefs["back.changedAt"] = "9"
        val sync = client()
        lateinit var job: Job
        onGet = { job.cancel() }
        job = launch { sync.refresh() }
        job.join()
        assertTrue(job.isCancelled)
        assertEquals(emptyMap(), sync.values.value)
        assertNull(cache)
        assertFalse(sync.failed.value)
    }

    @Test
    fun `damaged caches and hostile server values never cause writes`() = runTest {
        cache = "p1;back=15@x;skip=auto;volume=9@5;shortcuts=aaaaaaaa@7"
        prefs["forward"] = "31"
        prefs["shortcuts"] = "kjlmfsn"
        prefs["skip.changedAt"] = "not a time"
        prefs["autoplay"] = null
        val sync = client()
        assertEquals(mapOf("skip" to "auto"), sync.values.value)
        assertFalse(sync.pending.value)
        sync.refresh()
        assertEquals(listOf("GET"), methods())
        assertFalse(sync.failed.value)
        // "skip" is no longer on the server, so the device setting applies again.
        assertEquals(emptyMap(), sync.values.value)
    }

    @Test
    fun `session cancellation propagates`() = runTest {
        api.routes["GET $path"] = { throw CancellationException("session closed") }
        assertFailsWith<CancellationException> { client().refresh() }
    }
}
