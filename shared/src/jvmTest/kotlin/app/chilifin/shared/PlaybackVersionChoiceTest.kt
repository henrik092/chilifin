package app.chilifin.shared

import app.chilifin.shared.model.toMediaItem
import app.chilifin.shared.playback.PlaybackException
import app.chilifin.shared.playback.PlaybackService
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.util.ApiSerializer
import org.jellyfin.sdk.model.api.BaseItemDto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The version (media source) picked before playback on the detail page. */
class PlaybackVersionChoiceTest {
    private val movie = ApiSerializer.decodeResponseBody<BaseItemDto>(Fixtures.movie).toMediaItem()

    /** The fixture's answer with a second version "src2" after the first one. */
    private val twoVersions: String = run {
        val info = Fixtures.playbackInfoDirect
        val first = info.substringAfter("\"MediaSources\":[").substringBeforeLast("],\"PlaySessionId\"")
        val second = first.replace("\"Id\":\"src1\"", "\"Id\":\"src2\"").replace("etag1", "etag2")
        info.replace(first, "$first,$second")
    }

    private fun api(info: String) = FakeApiClient().apply {
        routes["POST /Items/{itemId}/PlaybackInfo"] = info
        routes["GET /MediaSegments/{itemId}"] = Fixtures.segments
    }

    @Test
    fun `the chosen version is requested and played`() = runTest {
        val a = api(twoVersions)
        val plan = PlaybackService(testSession(a)).prepare(movie, audioIndex = 1, subtitleIndex = 3, mediaSourceId = "src2")
        val body = a.callsTo("/Items/{itemId}/PlaybackInfo").single().body!!
        assertTrue(body.contains("\"MediaSourceId\":\"src2\""), body)
        assertEquals("src2", plan.mediaSourceId)
        assertTrue(plan.url.contains("mediaSourceId=src2", ignoreCase = true), plan.url)
        assertEquals(1, plan.audioIndex)
        assertEquals(3, plan.subtitleIndex)
    }

    @Test
    fun `even an automatic version pins the account tracks during a transcode`() = runTest {
        val api = api(Fixtures.playbackInfoTranscode)
        val service = PlaybackService(testSession(api))
        val first = service.prepare(movie, startSeconds = 120.0, maxBitrate = 1_000_000)
        val next = service.selectTracks(first, 1, null, maxBitrate = 1_000_000, transcode = false)
        val calls = api.callsTo("/Items/{itemId}/PlaybackInfo")
        assertEquals(2, calls.size)
        val request = calls.last().body!!
        assertTrue("\"MediaSourceId\":\"src1\"" in request, request)
        assertTrue("\"AudioStreamIndex\":1" in request && "\"SubtitleStreamIndex\":-1" in request, request)
        assertEquals(first.mediaSourceId, next.mediaSourceId)
        assertEquals(120.0, next.startSeconds)
        assertEquals(1, next.audioIndex)
        assertEquals(null, next.subtitleIndex)
    }

    @Test
    fun `without a choice the server's first version plays`() = runTest {
        val a = api(twoVersions)
        val plan = PlaybackService(testSession(a)).prepare(movie)
        val body = a.callsTo("/Items/{itemId}/PlaybackInfo").single().body!!
        assertFalse(body.contains("\"MediaSourceId\":\"src"), body)
        assertEquals("src1", plan.mediaSourceId)
    }

    @Test
    fun `a version the server no longer offers is an error, never another version`() = runTest {
        val a = api(Fixtures.playbackInfoDirect)
        assertFailsWith<PlaybackException> {
            PlaybackService(testSession(a)).prepare(movie, mediaSourceId = "gone")
        }
    }
}
