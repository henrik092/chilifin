package app.chillfin.shared

import app.chillfin.shared.model.toMediaItem
import app.chillfin.shared.playback.PlaybackException
import app.chillfin.shared.playback.PlaybackService
import app.chillfin.shared.playback.Segment
import app.chillfin.shared.playback.activeAt
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.util.ApiSerializer
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.api.PlayMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackServiceTest {
    private val movie = ApiSerializer.decodeResponseBody<BaseItemDto>(Fixtures.movie).toMediaItem()

    private fun api(info: String) = FakeApiClient().apply {
        routes["POST /Items/{itemId}/PlaybackInfo"] = info
        routes["GET /MediaSegments/{itemId}"] = Fixtures.segments
    }

    @Test
    fun `direct play uses the static stream with the token only in the header`() = runTest {
        val a = api(Fixtures.playbackInfoDirect)
        val plan = PlaybackService(testSession(a)).prepare(movie)
        assertEquals(PlayMethod.DIRECT_PLAY, plan.playMethod)
        assertTrue(plan.url.startsWith("http://jellyfin.test:8096/Videos/${movie.id}/stream"), plan.url)
        assertTrue(plan.url.contains("static=true"), plan.url)
        assertFalse(plan.url.contains("test-token"), "token must not be in the URL")
        assertTrue(plan.httpHeaders.getValue("Authorization").contains("Token=\"test-token\""))
        assertEquals("session-1", plan.playSessionId)
        assertEquals("src1", plan.mediaSourceId)
        assertFalse(plan.trackChangeNeedsReload)
        // Resume position of the movie (1200 s) and its duration.
        assertEquals(1200.0, plan.startSeconds)
        assertEquals(5640.0, plan.durationSeconds)
        assertEquals(listOf(Segment(MediaSegmentType.INTRO, 30.0, 120.0)), plan.segments)
    }

    @Test
    fun `request carries user, start position and the mpv profile`() = runTest {
        val a = api(Fixtures.playbackInfoDirect)
        PlaybackService(testSession(a)).prepare(movie, startSeconds = 0.0, audioIndex = 1)
        val body = a.callsTo("/Items/{itemId}/PlaybackInfo").single().body!!
        assertTrue(body.contains("\"UserId\":\"${Ids.USER}\""), body)
        assertTrue(body.contains("\"StartTimeTicks\":0"), body)
        assertTrue(body.contains("\"AudioStreamIndex\":1"), body)
        assertTrue(body.contains("ChiliFin (mpv)"), body)
    }

    @Test
    fun `tracks map to mpv ids in file order, external subtitles to URLs`() = runTest {
        val plan = PlaybackService(testSession(api(Fixtures.playbackInfoDirect))).prepare(movie)
        assertEquals(listOf(1, 2), plan.audioTracks.map { it.index })
        assertEquals(listOf(1, 2), plan.audioTracks.map { it.mpvId })
        // The server's localized DisplayTitle is ignored; the UI builds the label.
        assertEquals("ger", plan.audioTracks[1].language)
        assertNull(plan.audioTracks[1].title)
        assertEquals("Director's commentary", plan.audioTracks[0].title)
        assertEquals(listOf(3, 4, 5), plan.subtitleTracks.map { it.index })
        assertEquals(listOf(1, 2, null), plan.subtitleTracks.map { it.mpvId })
        assertEquals(
            "http://jellyfin.test:8096/Videos/${movie.id}/src1/Subtitles/5/0/Stream.srt",
            plan.subtitleTracks[2].externalUrl,
        )
        // Server defaults: audio 2, subtitles off (-1).
        assertEquals(2, plan.audioIndex)
        assertNull(plan.subtitleIndex)
    }

    @Test
    fun `explicit track choices win over the defaults`() = runTest {
        val s = PlaybackService(testSession(api(Fixtures.playbackInfoDirect)))
        val plan = s.prepare(movie, audioIndex = 1, subtitleIndex = 3)
        assertEquals(1, plan.audioIndex)
        assertEquals(3, plan.subtitleIndex)
        assertNull(s.prepare(movie, subtitleIndex = PlaybackService.SUBTITLES_OFF).subtitleIndex)
    }

    @Test
    fun `transcoding uses the server URL and reloads on track changes`() = runTest {
        val plan = PlaybackService(testSession(api(Fixtures.playbackInfoTranscode))).prepare(movie)
        assertEquals(PlayMethod.TRANSCODE, plan.playMethod)
        assertEquals("http://jellyfin.test:8096/videos/${movie.id}/master.m3u8?MediaSourceId=src1&VideoCodec=h264", plan.url)
        assertTrue(plan.trackChangeNeedsReload)
        assertTrue(plan.audioTracks.all { it.mpvId == null })
    }

    @Test
    fun `server refusal is an error`() = runTest {
        assertFailsWith<PlaybackException> { PlaybackService(testSession(api(Fixtures.playbackInfoError))).prepare(movie) }
    }

    @Test
    fun `missing segments do not stop playback`() = runTest {
        val a = api(Fixtures.playbackInfoDirect).apply { routes["GET /MediaSegments/{itemId}"] = 404 }
        assertTrue(PlaybackService(testSession(a)).prepare(movie).segments.isEmpty())
    }

    @Test
    fun `active segment`() {
        val segs = listOf(Segment(MediaSegmentType.INTRO, 30.0, 120.0), Segment(MediaSegmentType.OUTRO, 1300.0, 1400.0))
        assertNull(segs.activeAt(29.9, MediaSegmentType.INTRO))
        assertEquals(30.0, segs.activeAt(30.0, MediaSegmentType.INTRO)?.start)
        assertEquals(30.0, segs.activeAt(100.0, MediaSegmentType.INTRO)?.start)
        assertNull(segs.activeAt(119.8, MediaSegmentType.INTRO), "not offered in the last half second")
        assertNull(segs.activeAt(1350.0, MediaSegmentType.INTRO))
        assertEquals(1300.0, segs.activeAt(1350.0, MediaSegmentType.OUTRO)?.start)
    }
}
