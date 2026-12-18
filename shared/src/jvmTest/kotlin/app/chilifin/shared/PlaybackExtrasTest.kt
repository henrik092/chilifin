package app.chilifin.shared

import app.chilifin.shared.model.toMediaItem
import app.chilifin.shared.playback.Chapter
import app.chilifin.shared.playback.PlaybackService
import app.chilifin.shared.playback.SUBTITLE_DELAY_LIMIT
import app.chilifin.shared.playback.TrickplayTiles
import app.chilifin.shared.playback.canShiftSubtitle
import app.chilifin.shared.playback.chaptersOf
import app.chilifin.shared.playback.indexAt
import app.chilifin.shared.playback.jumpable
import app.chilifin.shared.playback.nextStart
import app.chilifin.shared.playback.normalizeSubtitleDelay
import app.chilifin.shared.playback.previousStart
import app.chilifin.shared.playback.streamDetailsOf
import app.chilifin.shared.playback.trickplayFor
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.util.ApiSerializer
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ChapterInfo
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.TrickplayInfo
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackExtrasTest {
    private fun chapter(seconds: Double, name: String? = null, imageTag: String? = null) =
        ChapterInfo(
            startPositionTicks = (seconds * 10_000_000).toLong(),
            name = name,
            imageDateModified = LocalDateTime.of(2026, 1, 1, 0, 0),
            imageTag = imageTag,
        )

    @Test
    fun `chapters are sorted and drop negative, repeated and trailing starts`() {
        val chapters = chaptersOf(
            listOf(
                chapter(600.0, "Act 2"),
                chapter(0.0, "Opening"),
                chapter(600.2, "Act 2 again"),
                chapter(-5.0, "Broken"),
                chapter(1200.0, "  "),
                chapter(5640.0, "After the end"),
            ),
            durationSeconds = 5640.0,
        )
        assertEquals(listOf(Chapter("Opening", 0.0), Chapter("Act 2", 600.0), Chapter(null, 1200.0)), chapters)
        assertTrue(chapters.jumpable)
        assertFalse(chaptersOf(listOf(chapter(0.0)), 100.0).jumpable, "one chapter is nothing to jump between")
        assertEquals(emptyList(), chaptersOf(null, null))
        // Without a known duration nothing is cut at the end.
        assertEquals(2, chaptersOf(listOf(chapter(0.0), chapter(9_000.0)), null).size)

        // Original Jellyfin chapter indices stay attached to chapter image tags after filtering and sorting.
        val withImages = chaptersOf(
            listOf(
                chapter(-1.0, "Invalid", imageTag = "bad"),
                chapter(300.0, "Second", imageTag = "tag-1"),
                chapter(0.0, "First", imageTag = "  "),
                chapter(600.0, "Third", imageTag = "tag-3"),
            ),
            durationSeconds = 1200.0,
        )
        assertEquals(
            listOf(
                Chapter("First", 0.0),
                Chapter("Second", 300.0, imageIndex = 1, imageTag = "tag-1"),
                Chapter("Third", 600.0, imageIndex = 3, imageTag = "tag-3"),
            ),
            withImages,
        )
    }

    @Test
    fun `chapter jumps go forward, restart the current chapter or go back within three seconds`() {
        val chapters = listOf(Chapter("A", 0.0), Chapter("B", 60.0), Chapter("C", 120.0))
        assertEquals(-1, listOf(Chapter("late", 10.0), Chapter("x", 20.0)).indexAt(5.0))
        assertEquals(1, chapters.indexAt(59.9), "a seek that lands just before the start counts as that chapter")
        assertEquals(2, chapters.indexAt(500.0))

        assertEquals(60.0, chapters.nextStart(10.0))
        assertEquals(120.0, chapters.nextStart(60.0), "standing at a chapter start goes to the following one")
        assertNull(chapters.nextStart(130.0), "no next chapter in the last one")

        assertEquals(60.0, chapters.previousStart(90.0), "back to the start of the current chapter")
        assertEquals(0.0, chapters.previousStart(61.0), "right after a start: the chapter before")
        assertEquals(0.0, chapters.previousStart(2.0), "first chapter: back to its start")
        assertNull(chapters.previousStart(0.0))
        assertNull(listOf(Chapter("late", 10.0), Chapter("x", 20.0)).previousStart(5.0))
    }

    @Test
    fun `trickplay tiles follow jellyfin-web's arithmetic and clamp to the last thumbnail`() {
        val tiles = TrickplayTiles(width = 320, height = 180, tileWidth = 10, tileHeight = 10, thumbnailCount = 250, intervalMs = 10_000)
        assertEquals(TrickplayTiles.Tile(0, 0, 0), tiles.tileAt(0.0))
        assertEquals(TrickplayTiles.Tile(0, 0, 0), tiles.tileAt(-3.0))
        assertEquals(TrickplayTiles.Tile(0, 320, 0), tiles.tileAt(15.0))
        assertEquals(TrickplayTiles.Tile(1, 0, 0), tiles.tileAt(1_000.0))
        assertEquals(TrickplayTiles.Tile(1, 3 * 320, 2 * 180), tiles.tileAt(1_235.0))
        assertEquals(TrickplayTiles.Tile(2, 9 * 320, 4 * 180), tiles.tileAt(99_999.0), "past the end: the last thumbnail")
        assertNull(tiles.tileAt(Double.NaN))
        assertNull(tiles.copy(intervalMs = 0).tileAt(10.0))
        assertNull(tiles.copy(thumbnailCount = 0).tileAt(10.0))
    }

    @Test
    fun `trickplay is picked for the played source with the width closest to 320`() {
        fun info(width: Int) = TrickplayInfo(width = width, height = width * 9 / 16, tileWidth = 10, tileHeight = 10, thumbnailCount = 50, interval = 10_000, bandwidth = 1)
        val map = mapOf(
            "aaaaaaaa111111112222222233333333" to mapOf("480" to info(480), "320" to info(320)),
            "bbbbbbbb111111112222222233333333" to mapOf("640" to info(640)),
        )
        assertEquals(320, trickplayFor(map, "AAAAAAAA-1111-1111-2222-222233333333")?.width)
        assertEquals(640, trickplayFor(map, "bbbbbbbb111111112222222233333333")?.width)
        assertNull(trickplayFor(map, "cccccccc111111112222222233333333"))
        assertNull(trickplayFor(null, "aaaaaaaa111111112222222233333333"))
        assertNull(trickplayFor(mapOf("aaaaaaaa111111112222222233333333" to mapOf("0" to info(0))), "aaaaaaaa111111112222222233333333"))
    }

    @Test
    fun `stream details describe the source's video for the media info`() {
        val source = ApiSerializer.decodeResponseBody<MediaSourceInfo>(
            """
            {"Protocol":"File","Id":"src1","Type":"Default","Container":"mkv,webm","Bitrate":12345678,
             "IsRemote":false,"ReadAtNativeFramerate":false,"IgnoreDts":false,"IgnoreIndex":false,"GenPtsInput":false,
             "SupportsTranscoding":true,"SupportsDirectStream":true,"SupportsDirectPlay":true,"IsInfiniteStream":false,
             "RequiresOpening":false,"RequiresClosing":false,"RequiresLooping":false,"SupportsProbing":true,
             "TranscodingSubProtocol":"http","HasSegments":false,
             "MediaStreams":[{"Type":"Video","Index":0,"Codec":"hevc","Profile":"Main 10","Width":3840,"Height":2160,
               "BitDepth":10,"RealFrameRate":23.976,"VideoRangeType":"HDR10","IsInterlaced":false,"IsDefault":true,
               "IsForced":false,"IsHearingImpaired":false,"IsExternal":false,"IsTextSubtitleStream":false,
               "SupportsExternalStream":false}]}
            """.trimIndent(),
        )
        val d = streamDetailsOf(source)
        assertEquals("mkv", d.container)
        assertEquals(12345678, d.bitrate)
        val v = d.video!!
        assertEquals("hevc", v.codec)
        assertEquals("Main 10", v.profile)
        assertEquals(3840, v.width)
        assertEquals(2160, v.height)
        assertEquals(10, v.bitDepth)
        assertEquals(23.976f, v.frameRate)
        assertEquals("HDR10", v.range)
    }

    @Test
    fun `subtitle offset is offered only for subtitles mpv draws itself`() = runTest {
        val movie = ApiSerializer.decodeResponseBody<BaseItemDto>(Fixtures.movie).toMediaItem()
        fun service(info: String) = PlaybackService(
            testSession(
                FakeApiClient().apply {
                    routes["POST /Items/{itemId}/PlaybackInfo"] = info
                    routes["GET /MediaSegments/{itemId}"] = Fixtures.segments
                },
            ),
        )
        val direct = service(Fixtures.playbackInfoDirect).prepare(movie)
        assertTrue(canShiftSubtitle(direct, 3), "embedded text subtitle")
        assertTrue(canShiftSubtitle(direct, 4), "embedded image subtitle")
        assertTrue(canShiftSubtitle(direct, 5), "external subtitle file")
        assertFalse(canShiftSubtitle(direct, null), "subtitles off")
        assertFalse(canShiftSubtitle(direct, 42), "unknown track")
        assertFalse(canShiftSubtitle(null, 3))

        val transcoded = service(Fixtures.playbackInfoTranscode).prepare(movie)
        assertFalse(canShiftSubtitle(transcoded, 3), "burnt into the transcoded picture")
        assertTrue(canShiftSubtitle(transcoded, 5), "a separate file still loads into mpv")

        // The plan also carries the details for the media info now.
        assertEquals("mkv", direct.details?.container)
        assertEquals("h264", direct.details?.video?.codec)
    }

    @Test
    fun `subtitle offset is clamped and rounded to milliseconds`() {
        assertEquals(0.3, normalizeSubtitleDelay(0.1 + 0.1 + 0.1))
        assertEquals(-1.25, normalizeSubtitleDelay(-1.2500001))
        assertEquals(SUBTITLE_DELAY_LIMIT, normalizeSubtitleDelay(500.0))
        assertEquals(-SUBTITLE_DELAY_LIMIT, normalizeSubtitleDelay(-500.0))
        assertEquals(0.0, normalizeSubtitleDelay(Double.NaN))
        assertEquals(0.0, normalizeSubtitleDelay(Double.POSITIVE_INFINITY))
        // No negative zero that would print as "-0".
        assertEquals("0.0", normalizeSubtitleDelay(-0.0001).toString())
    }

    @Test
    fun `extras ask for chapters and trickplay of one item only`() = runTest {
        val sourceId = "aaaaaaaa111111112222222233333333"
        val a = FakeApiClient().apply {
            routes["GET /Items"] = Fixtures.result(
                """
                {"Name":"Apollo 11","Id":"${Ids.MOVIE}","Type":"Movie","RunTimeTicks":56400000000,
                 "Chapters":[{"StartPositionTicks":0,"Name":"Launch","ImageDateModified":"2026-12-06T10:00:00Z"},
                   {"StartPositionTicks":6000000000,"Name":"Orbit","ImageDateModified":"2026-12-06T10:00:00Z"}],
                 "Trickplay":{"$sourceId":{"320":{"Width":320,"Height":180,"TileWidth":10,"TileHeight":10,
                   "ThumbnailCount":564,"Interval":10000,"Bandwidth":1}}}}
                """.trimIndent(),
            )
        }
        val extras = PlaybackService(testSession(a)).extras(Ids.MOVIE, durationSeconds = null)
        assertEquals(listOf(Chapter("Launch", 0.0), Chapter("Orbit", 600.0)), extras.chapters)
        assertEquals(564, extras.trickplayFor(sourceId)?.thumbnailCount)
        val call = a.callsTo("/Items").single()
        assertTrue(call.query["ids"].toString().contains(Ids.MOVIE), call.query.toString())
        val fields = call.query["fields"].toString().lowercase()
        assertTrue("chapters" in fields && "trickplay" in fields, fields)
    }

    @Test
    fun `a missing item gives no extras`() = runTest {
        val a = FakeApiClient().apply { routes["GET /Items"] = Fixtures.result() }
        val extras = PlaybackService(testSession(a)).extras(Ids.MOVIE, 100.0)
        assertTrue(extras.chapters.isEmpty())
        assertNull(extras.trickplayFor("aaaaaaaa111111112222222233333333"))
    }

    @Test
    fun `trickplay sheets come through the SDK with the source id`() = runTest {
        val a = FakeApiClient().apply { routes["GET /Videos/{itemId}/Trickplay/{width}/{index}.jpg"] = "jpeg-bytes" }
        val bytes = PlaybackService(testSession(a)).trickplaySheet(Ids.MOVIE, "aaaaaaaa111111112222222233333333", 320, 2)
        assertContentEquals("jpeg-bytes".encodeToByteArray(), bytes)
        val call = a.callsTo("/Videos/{itemId}/Trickplay/{width}/{index}.jpg").single()
        assertEquals("320", call.pathParameters["width"].toString())
        assertEquals("2", call.pathParameters["index"].toString())
        assertTrue(call.query["mediaSourceId"].toString().replace("-", "").contains("aaaaaaaa1111"), call.query.toString())
    }
}
