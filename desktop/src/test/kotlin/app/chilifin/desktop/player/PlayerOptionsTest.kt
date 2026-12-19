package app.chilifin.desktop.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import app.chilifin.desktop.mpv.PlaybackState
import app.chilifin.desktop.ui.ChillTheme
import app.chilifin.desktop.ui.EnglishStrings
import app.chilifin.desktop.ui.GermanStrings
import app.chilifin.shared.browse.PlayQueue
import app.chilifin.shared.browse.PlayQueueKind
import app.chilifin.shared.browse.QueueEntry
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.playback.Chapter
import app.chilifin.shared.playback.PlaybackExtras
import app.chilifin.shared.playback.PlaybackPlan
import app.chilifin.shared.playback.StreamDetails
import app.chilifin.shared.playback.StreamTrack
import app.chilifin.shared.playback.VideoDetails
import app.chilifin.shared.playback.PlayerPrefs
import app.chilifin.shared.theme.PlayerTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.jellyfin.sdk.model.api.PlayMethod
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerOptionsTest {
    private val item = MediaItem(id = "33333333-3333-3333-3333-333333333301", name = "Apollo 11", kind = ItemKind.MOVIE)

    private fun track(index: Int, codec: String, language: String? = null, layout: String? = null, mpvId: Int? = index, external: String? = null) =
        StreamTrack(index, null, language, codec, layout, isDefault = false, isForced = false, mpvId = mpvId, externalUrl = external)

    private val details = StreamDetails(
        container = "mkv",
        bitrate = 12_345_678,
        video = VideoDetails("hevc", "Main 10", 3840, 2160, 10, 23.976f, "HDR10", null),
    )

    private fun plan(method: PlayMethod = PlayMethod.DIRECT_PLAY, details: StreamDetails? = this.details): PlaybackPlan {
        val direct = method != PlayMethod.TRANSCODE
        return PlaybackPlan(
            item = item, url = "http://jellyfin.test/stream", playMethod = method, mediaSourceId = "src1", playSessionId = "s",
            audioTracks = listOf(track(1, "eac3", "ger", "5.1", mpvId = if (direct) 1 else null)),
            subtitleTracks = listOf(
                track(3, "subrip", "eng", mpvId = if (direct) 1 else null),
                track(5, "srt", "fre", mpvId = null, external = "http://jellyfin.test/sub.srt"),
            ),
            audioIndex = 1, subtitleIndex = 3, startSeconds = 0.0, durationSeconds = 5640.0, httpHeaders = emptyMap(),
            details = details,
        )
    }

    private val chapters = listOf(Chapter("Launch", 0.0), Chapter("Orbit", 600.0), Chapter(null, 1200.0))

    private fun ui(plan: PlaybackPlan? = this.plan(), subtitle: Int? = 3, chapters: List<Chapter> = this.chapters, error: String? = null) =
        PlayerUi(item = item, plan = plan, loading = false, error = error, audioIndex = 1, subtitleIndex = subtitle, extras = PlaybackExtras(chapters))

    private val video = PlaybackState(videoWidth = 1920, videoHeight = 1080, hwdec = "vaapi-copy", duration = 5640.0, loaded = true)

    @Test
    fun `the menu offers only what works for this playback`() {
        assertEquals(OptionsAvailability(chapters = true, subtitleOffset = true, picture = true, mediaInfo = true, quality = true), optionsAvailability(ui(), video))
        assertFalse(optionsAvailability(ui(chapters = chapters.take(1)), video).chapters, "one chapter is nothing to jump between")
        assertFalse(optionsAvailability(ui().copy(offline = true), video).quality, "quality selection would require a network stream")
        assertFalse(optionsAvailability(ui(subtitle = null), video).subtitleOffset, "subtitles off")
        assertFalse(optionsAvailability(ui(plan(PlayMethod.TRANSCODE)), video).subtitleOffset, "burnt into the transcoded picture")
        assertTrue(optionsAvailability(ui(plan(PlayMethod.TRANSCODE), subtitle = 5), video).subtitleOffset, "external file in mpv")
        assertFalse(optionsAvailability(ui(plan(details = null)), PlaybackState()).picture, "no video known yet")
        assertTrue(optionsAvailability(ui(plan(details = null)), video).picture, "mpv reports a picture")

        val failed = optionsAvailability(ui(error = "boom"), video)
        assertEquals(OptionsAvailability(chapters = false, subtitleOffset = false, picture = false, mediaInfo = true, quality = false), failed)
        assertFalse(optionsAvailability(ui(plan = null), video).any, "nothing before the server answered")
    }

    @Test
    fun `subtitles permanently burned into a download remain visible in media info even without an overlay`() {
        val p = plan().let { it.copy(burnedSubtitle = it.subtitleTracks.first()) }
        val lines = mediaInfoLines(p, video, 1, null, EnglishStrings, EnglishPlayerOptionStrings)
        assertEquals(trackLabel(p.burnedSubtitle!!, EnglishStrings), lines.first { it.label == "Burned in" }.value)
        assertEquals("No additional subtitles", lines.last().value)
        assertFalse(optionsAvailability(ui(p, subtitle = null), video).subtitleOffset)
    }

    @Test
    fun `compact media info in english and german`() {
        val en = mediaInfoLines(plan(), video, 1, null, EnglishStrings, EnglishPlayerOptionStrings)
        assertEquals(listOf("Playback", "Video", "Decoded", "Audio", "Subtitles"), en.map { it.label })
        assertEquals("Direct play · MKV · 12.3 Mbit/s", en[0].value)
        assertEquals("HEVC Main 10 · 3840 × 2160 · 10 bit · HDR10 · 23.976 fps", en[1].value)
        assertEquals("1920 × 1080 · hwdec vaapi-copy", en[2].value)
        assertTrue(en[3].value.contains("Dolby Digital+ 5.1"), en[3].value)
        assertEquals("Off", en[4].value)

        val de = mediaInfoLines(plan(PlayMethod.TRANSCODE), video.copy(hwdec = "no"), 1, 3, GermanStrings, GermanPlayerOptionStrings)
        assertEquals(listOf("Wiedergabe", "Video", "Dekodiert", "Audio", "Untertitel"), de.map { it.label })
        assertEquals("Transcodierung · MKV · 12,3 Mbit/s", de[0].value)
        assertTrue(de[1].value.endsWith("23,976 fps"), de[1].value)
        assertEquals("1920 × 1080", de[2].value, "no hardware decoder, no hwdec part")
        assertTrue(de[4].value.contains("SRT"), de[4].value)

        val bare = mediaInfoLines(plan(details = null).copy(subtitleTracks = emptyList()), PlaybackState(), 1, null, EnglishStrings, EnglishPlayerOptionStrings)
        assertEquals(listOf("Playback", "Audio"), bare.map { it.label }, "lines without data are left out")
        assertEquals("Direct play", bare[0].value)
    }

    @Test
    fun `numbers use the language's decimal separator`() {
        assertEquals("0 s", offsetLabel(0.0, '.'))
        assertEquals("0 s", offsetLabel(-0.0001, ','))
        assertEquals("+0.3 s", offsetLabel(0.3, '.'))
        assertEquals("−1,25 s", offsetLabel(-1.25, ','))
        assertEquals("+60 s", offsetLabel(60.0, '.'))
        assertEquals("0,1 s", stepLabel(0.1, ','))
        assertEquals("1 s", stepLabel(1.0, '.'))
        assertEquals("850 kbit/s", bitrateLabel(850_000, '.'))
        assertEquals("1 Mbit/s", bitrateLabel(1_000_000, ','))
        assertEquals("25 fps", frameRateLabel(25f, '.'))
        assertEquals("29,97 fps", frameRateLabel(29.97f, ','))
        assertEquals("H.264", videoCodecName("h264"))
        assertEquals("XVID", videoCodecName("xvid"))
        assertNull(videoCodecName(" "))
        assertEquals("Dolby Vision", rangeName("DOVIWithHDR10"))
        assertEquals("HDR10+", rangeName("HDR10Plus"))
        assertEquals("SDR", rangeName("SDR"))
        assertNull(rangeName(null))
    }

    @Test
    fun `chapter marks, names and the slider position match the time bar`() {
        assertEquals(listOf((600.0 / 5640).toFloat(), (1200.0 / 5640).toFloat()), chapterMarks(chapters, 5640.0), "no mark at the very start")
        assertEquals(emptyList(), chapterMarks(chapters.take(1), 5640.0))
        assertEquals(emptyList(), chapterMarks(chapters, 0.0))
        assertEquals(listOf(0.6f), chapterMarks(chapters, 1000.0), "a chapter after the end has no mark")

        assertEquals("Orbit", chapterAt(chapters, 700.0, EnglishPlayerOptionStrings))
        assertEquals("Chapter 3", chapterAt(chapters, 1300.0, EnglishPlayerOptionStrings))
        assertEquals("Kapitel 3", chapterTitle(chapters, 2, GermanPlayerOptionStrings))
        assertNull(chapterAt(listOf(Chapter("a", 10.0), Chapter("b", 20.0)), 5.0, EnglishPlayerOptionStrings))
        assertNull(chapterAt(chapters.take(1), 5.0, EnglishPlayerOptionStrings))

        assertEquals(0f, sliderFraction(7f, 214, 7f))
        assertEquals(0.5f, sliderFraction(107f, 214, 7f))
        assertEquals(1f, sliderFraction(500f, 214, 7f))
        assertEquals(0f, sliderFraction(-20f, 214, 7f))
        assertNull(sliderFraction(5f, 10, 7f), "too narrow to have a track")
    }

    @Test
    fun `frames are drawn with their own aspect ratio and never stretched`() {
        assertEquals(FrameRect(0f, 0f, 1920f, 1080f), fitFrame(1920, 1080, 1920f, 1080f))
        assertEquals(FrameRect(0f, 0f, 1920.5f, 1080f), fitFrame(1920, 1080, 1920.5f, 1080f), "rounding noise draws edge to edge")
        for ((frame, canvas) in listOf(
            (1280 to 720) to (1920f to 1200f),
            (1920 to 1080) to (800f to 600f),
            (1000 to 1000) to (1600f to 900f),
            (640 to 480) to (2560f to 1080f),
        )) {
            val r = fitFrame(frame.first, frame.second, canvas.first, canvas.second)
            val wanted = frame.first.toFloat() / frame.second
            assertTrue(abs(r.width / r.height - wanted) < 0.01f, "distorted: $frame in $canvas → $r")
            assertTrue(r.left >= 0f && r.top >= 0f && r.left + r.width <= canvas.first + 0.01f && r.top + r.height <= canvas.second + 0.01f, "outside: $r")
            assertTrue(abs(r.left * 2 + r.width - canvas.first) < 0.01f && abs(r.top * 2 + r.height - canvas.second) < 0.01f, "not centered: $r")
        }
        assertEquals(FrameRect(0f, 0f, 800f, 600f), fitFrame(0, 0, 800f, 600f))
    }

    @Test
    fun `page up and down jump chapters only as plain presses outside menus`() {
        val events = mutableListOf<String>()
        val router = PlayerKeyRouter()
        val actions = PlayerKeyActions({}, { events += it }, {})
        fun press(key: Key, type: KeyEventType = KeyEventType.KeyDown, modified: Boolean = false, menuOpen: Boolean = false) =
            router.handle(type, key, actions, "kjlmfsnp", ctrl = modified, menuOpen = menuOpen)

        assertTrue(press(Key.PageDown))
        assertTrue(press(Key.PageDown), "a held key must not skip several chapters")
        assertTrue(press(Key.PageUp))
        assertFalse(press(Key.PageDown, type = KeyEventType.KeyUp))
        assertFalse(press(Key.PageDown, modified = true))
        assertFalse(press(Key.PageDown, menuOpen = true))
        assertTrue(press(Key.N), "the same router still handles the next episode key")
        assertEquals(listOf("nextChapter", "previousChapter", "next"), events)
    }

    @Test
    fun `option labels exist in english and german`() {
        assertEquals(GermanPlayerOptionStrings, playerOptionStrings("de"))
        assertEquals(EnglishPlayerOptionStrings, playerOptionStrings("en"))
        assertEquals(EnglishPlayerOptionStrings, playerOptionStrings("xx"))
        assertEquals("Chapitres", playerOptionStrings("fr").chapters)
        for (o in listOf(EnglishPlayerOptionStrings, GermanPlayerOptionStrings)) {
            val texts = listOf(
                o.options, o.episodes, o.downloadedEpisodes, o.chapters, o.chapterNumber(2), o.previousChapter, o.nextChapter, o.picture, o.fit, o.fill,
                o.subtitleOffset, o.offsetEarlier("0.1 s"), o.offsetLater("1 s"), o.resetOffset, o.mediaInfo, o.playback,
                o.video, o.decoded, o.audio, o.subtitles, o.off,
            ) + PlayMethod.entries.map { o.method(it) }
            assertTrue(texts.all { it.isNotBlank() }, texts.toString())
        }
        assertEquals("Untertitelversatz", GermanPlayerOptionStrings.subtitleOffset)
        assertEquals("Ausfüllen", GermanPlayerOptionStrings.fill)
        assertEquals("Fill", EnglishPlayerOptionStrings.fill)
        assertEquals("Untertitel 0,1 s früher", GermanPlayerOptionStrings.offsetEarlier(stepLabel(0.1, GermanPlayerOptionStrings.decimal)))
        assertTrue(EnglishPlayerOptionStrings.nextChapter.contains("PgDn"))
        assertTrue(GermanPlayerOptionStrings.previousChapter.contains("Bild↑"))
    }

    @Test
    fun `trickplay sheets are cached, evicted, and failures are not retried while cancellations are`() = runBlocking {
        val fetched = mutableListOf<Int>()
        val sheets = TrickplaySheets(
            fetch = { i -> fetched += i; if (i == 9) null else byteArrayOf(i.toByte()) },
            decode = { bytes -> "sheet-${bytes.single()}" },
            capacity = 2,
        )
        assertEquals("sheet-0", sheets.sheet(0))
        assertEquals("sheet-0", sheets.sheet(0))
        assertEquals("sheet-1", sheets.sheet(1))
        assertEquals("sheet-2", sheets.sheet(2))
        assertEquals("sheet-0", sheets.sheet(0), "evicted: loaded again")
        assertNull(sheets.sheet(9))
        assertNull(sheets.sheet(9))
        assertNull(sheets.sheet(-1))
        assertEquals(listOf(0, 1, 2, 0, 9), fetched)

        val gate = CompletableDeferred<ByteArray>()
        var calls = 0
        val slow = TrickplaySheets(fetch = { calls++; gate.await() }, decode = { "ok" })
        val first = async(start = CoroutineStart.UNDISPATCHED) { slow.sheet(4) }
        first.cancelAndJoin()
        gate.complete(byteArrayOf(1))
        assertEquals("ok", slow.sheet(4), "a cancelled load is not a failure")
        assertEquals(2, calls)
    }

    @Test
    fun `queue keeps the current duplicate visible without composing the entire playlist`() {
        val movie = MediaItem("m", "The movie", ItemKind.MOVIE, productionYear = 2021)
        val episode = MediaItem("e", "Pilot", ItemKind.EPISODE, seriesId = "s", seriesName = "The series")
        val queue = PlayQueue("user", List(1000) { QueueEntry(it.toString(), if (it % 2 == 0) movie else episode) }, 800)
        val available = OptionsAvailability(true, true, true, true, true)
        val main = measurePanel(OptionsPage.MAIN, available, 260, queue = queue)
        assertTrue(OptionEntryKeys.QUEUE in main.keys)
        val panel = measurePanel(OptionsPage.QUEUE, available, 260, queue = queue)
        assertTrue("queue-800" in panel.keys)
        assertTrue("queue-0" !in panel.keys)
        assertTrue(panel.size < 12)
        assertEquals("The movie", GermanStrings.queuedTitle(movie))
        assertEquals("The series · Pilot", EnglishStrings.queuedTitle(episode))
        assertEquals("Nächstes Video in 5 s", GermanStrings.upcomingVideo(5))
        assertTrue(linkedEpisodes(episode, episode.copy(id = "e2"), true))
        assertFalse(linkedEpisodes(episode, episode.copy(seriesId = "other"), true))
        assertFalse(linkedEpisodes(episode, movie, true))
        assertFalse(linkedEpisodes(movie, movie, true))
        assertFalse(linkedEpisodes(episode, episode.copy(seriesId = null), true))
        assertTrue(linkedEpisodes(episode, episode.copy(seriesId = null), false))
    }

    @Test
    fun `series and offline episode lists appear in options from two episodes with compact episode labels`() {
        val ep1 = MediaItem("e1", "Pilot", ItemKind.EPISODE, seriesId = "s", seriesName = "The series", parentIndexNumber = 1, indexNumber = 1)
        val ep2 = MediaItem("e2", "Second", ItemKind.EPISODE, seriesId = "s", seriesName = "The series", parentIndexNumber = 1, indexNumber = 2)
        val ep3 = MediaItem("e3", "Finale", ItemKind.EPISODE, seriesId = "s", seriesName = "The series", parentIndexNumber = 2, indexNumber = 1)
        val unnumbered = MediaItem("e4", "Bonus", ItemKind.EPISODE, seriesId = "s", seriesName = "The series")

        val singleSeries = assertNotNull(PlayQueue.series("user", listOf(ep1), ep1.id, offline = false))
        val singleOffline = assertNotNull(PlayQueue.series("user", listOf(ep1), ep1.id, offline = true))
        val onlineSeries = assertNotNull(PlayQueue.series("user", listOf(ep1, ep2, ep3, unnumbered), ep2.id, offline = false))
        val offlineSeries = assertNotNull(PlayQueue.series("user", listOf(ep1, ep3), ep1.id, offline = true))
        val singlePlaylist = PlayQueue("user", listOf(QueueEntry("k1", ep1)), 0, PlayQueueKind.PLAYLIST)

        assertFalse(singleSeries.isSelectable(), "one episode has nothing else to pick")
        assertFalse(singleOffline.isSelectable())
        assertTrue(onlineSeries.isSelectable())
        assertTrue(offlineSeries.isSelectable())
        assertTrue(singlePlaylist.isSelectable(), "playlists keep their queue entry")

        assertEquals("Episodes", queueTitle(onlineSeries, EnglishStrings, EnglishPlayerOptionStrings))
        assertEquals("Folgen", queueTitle(onlineSeries, GermanStrings, GermanPlayerOptionStrings))
        assertEquals("Downloaded episodes", queueTitle(offlineSeries, EnglishStrings, EnglishPlayerOptionStrings))
        assertEquals("Geladene Folgen", queueTitle(offlineSeries, GermanStrings, GermanPlayerOptionStrings))
        assertEquals("Warteschlange", queueTitle(singlePlaylist, GermanStrings, GermanPlayerOptionStrings))

        assertEquals("S1 · E1 · Pilot", queueEntryLabel(onlineSeries, 0, EnglishStrings))
        assertEquals("S2 · F1 · Finale", queueEntryLabel(onlineSeries, 2, GermanStrings))
        assertEquals("4. Bonus", queueEntryLabel(onlineSeries, 3, GermanStrings))
        assertEquals("1. The series · S1 · E1 · Pilot", queueEntryLabel(singlePlaylist, 0, EnglishStrings))

        val available = OptionsAvailability(chapters = false, subtitleOffset = false, picture = true, mediaInfo = true, quality = false)
        assertFalse(OptionEntryKeys.QUEUE in measurePanel(OptionsPage.MAIN, available, 260, queue = singleSeries).keys)
        assertTrue(OptionEntryKeys.QUEUE in measurePanel(OptionsPage.MAIN, available, 260, queue = onlineSeries).keys)
        assertTrue(OptionEntryKeys.QUEUE in measurePanel(OptionsPage.MAIN, available, 260, queue = offlineSeries).keys)

        val listBounds = measurePanel(OptionsPage.QUEUE, available, 260, queue = offlineSeries)
        assertTrue(OptionEntryKeys.BACK in listBounds.keys)
        assertTrue("queue-0" in listBounds.keys && "queue-1" in listBounds.keys)
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun measurePanel(
        page: OptionsPage,
        available: OptionsAvailability,
        width: Int,
        delay: Double = 0.0,
        lines: List<InfoLine> = emptyList(),
        maxBitrate: Int? = null,
        queue: PlayQueue? = null,
    ): Map<String, Rect> {
        val bounds = linkedMapOf<String, Rect>()
        val scene = ImageComposeScene(width = width, height = 1000) {
            ChillTheme(PlayerTheme.TURQUOISE) {
                Column(Modifier.width(width.dp)) {
                    OptionsPanel(
                        page = page, available = available, chapters = chapters, currentChapter = 1, fill = false,
                        subtitleDelay = delay, infoLines = { lines }, s = GermanStrings, o = GermanPlayerOptionStrings,
                        firstFocus = remember { FocusRequester() }, onPage = {}, onChapter = {}, onPreviousChapter = {},
                        onNextChapter = {}, onFill = {}, onShift = {}, onResetOffset = {},
                        maxBitrate = maxBitrate, onQuality = {},
                        queue = queue, onEntryBounds = { key, rect -> bounds[key] = rect },
                    )
                }
            }
        }
        try {
            scene.render().use { }
        } finally {
            scene.close()
        }
        return bounds
    }

    @Test
    fun `the main page groups its entries and the offset buttons fit a narrow menu`() {
        val all = OptionsAvailability(chapters = true, subtitleOffset = true, picture = true, mediaInfo = true)
        for (width in listOf(260, 380)) {
            val b = measurePanel(OptionsPage.MAIN, all, width, delay = 0.3)
            val order = listOf(
                OptionEntryKeys.CHAPTERS, OptionEntryKeys.FIT, OptionEntryKeys.FILL, OptionEntryKeys.OFFSET,
                OptionEntryKeys.EARLIER, OptionEntryKeys.RESET, OptionEntryKeys.INFO,
            ).map { b.getValue(it) }
            order.zipWithNext().forEach { (a, c) -> assertTrue(a.bottom <= c.top + 0.5f, "order broken at width=$width: $a / $c") }
            val buttons = listOf(OptionEntryKeys.EARLIER_SECOND, OptionEntryKeys.EARLIER, OptionEntryKeys.LATER, OptionEntryKeys.LATER_SECOND).map { b.getValue(it) }
            buttons.zipWithNext().forEach { (a, c) ->
                assertTrue(a.right <= c.left + 0.5f, "offset buttons overlap at width=$width")
                assertTrue(abs(a.top - c.top) < 0.5f, "offset buttons not in one row at width=$width")
            }
            assertTrue(buttons.all { it.width >= 40f && it.left >= 0f && it.right <= width.toFloat() }, "offset buttons squeezed: $buttons")
        }
        val infoOnly = measurePanel(OptionsPage.MAIN, OptionsAvailability(false, false, false, true), 300)
        assertEquals(setOf(OptionEntryKeys.INFO), infoOnly.keys, "unsupported parts are not offered")
    }

    @Test
    fun `quality sits with the other sub pages and lists every limit`() {
        val all = OptionsAvailability(chapters = true, subtitleOffset = true, picture = true, mediaInfo = true, quality = true)
        val b = measurePanel(OptionsPage.MAIN, all, 260, maxBitrate = 8_000_000)
        val order = listOf(OptionEntryKeys.CHAPTERS, OptionEntryKeys.QUALITY, OptionEntryKeys.FIT, OptionEntryKeys.INFO).map { b.getValue(it) }
        order.zipWithNext().forEach { (a, c) -> assertTrue(a.bottom <= c.top + 0.5f, "order broken: $a / $c") }

        val q = measurePanel(OptionsPage.QUALITY, all, 260, maxBitrate = 8_000_000)
        val keys = listOf(OptionEntryKeys.BACK) + qualityChoices.indices.map { OptionEntryKeys.quality(it) }
        assertEquals(keys.toSet(), q.keys)
        keys.map { q.getValue(it) }.zipWithNext().forEach { (a, c) -> assertTrue(a.bottom <= c.top + 0.5f) }
        assertFalse(OptionEntryKeys.QUALITY in measurePanel(OptionsPage.MAIN, all.copy(quality = false), 260).keys, "not offered without a running server stream")
    }

    @Test
    fun `chapter and info pages start with the way back`() {
        val all = OptionsAvailability(chapters = true, subtitleOffset = true, picture = true, mediaInfo = true)
        val c = measurePanel(OptionsPage.CHAPTERS, all, 300)
        val keys = listOf(OptionEntryKeys.BACK, OptionEntryKeys.PREVIOUS_CHAPTER, OptionEntryKeys.NEXT_CHAPTER) +
            chapters.indices.map { OptionEntryKeys.chapter(it) }
        assertEquals(keys.toSet(), c.keys)
        keys.map { c.getValue(it) }.zipWithNext().forEach { (a, b) -> assertTrue(a.bottom <= b.top + 0.5f) }

        val lines = listOf(InfoLine("Wiedergabe", "Direktwiedergabe · MKV"), InfoLine("Video", "HEVC · 3840 × 2160"))
        val i = measurePanel(OptionsPage.INFO, all, 300, lines = lines)
        val infoKeys = listOf(OptionEntryKeys.BACK, OptionEntryKeys.info(0), OptionEntryKeys.info(1))
        assertEquals(infoKeys.toSet(), i.keys)
        infoKeys.map { i.getValue(it) }.zipWithNext().forEach { (a, b) -> assertTrue(a.bottom <= b.top + 0.5f) }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun `chapter marks and the seek preview never move the bar's controls`() {
        fun measure(marks: List<Float>, hoverAt: Float?): Triple<Map<String, Rect>, Rect?, Double?> {
            val bounds = linkedMapOf<String, Rect>()
            var preview: Rect? = null
            var previewSeconds: Double? = null
            val scene = ImageComposeScene(width = 800, height = 400) {
                ChillTheme(PlayerTheme.TURQUOISE) {
                    Box(Modifier.fillMaxSize()) {
                        PlayerBottomBar(
                            state = PlaybackState(timePos = 100.0, duration = 1000.0, volume = 80.0),
                            isFullscreen = false, prefs = PlayerPrefs.effective(emptyMap()), hasNext = true, s = EnglishStrings,
                            onSeekTo = {}, onSeekBack = {}, onPlayPause = {}, onSeekForward = {}, onNext = {}, onSpeedSelected = {},
                            onToggleMute = {}, onVolumeChange = {}, onToggleFullscreen = {}, onDrag = {}, onMenuOpen = {},
                            modifier = Modifier.align(Alignment.BottomCenter),
                            onControlBounds = { key, rect -> bounds[key] = rect },
                            chapterMarks = marks,
                            seekPreview = { seconds ->
                                previewSeconds = seconds
                                Box(
                                    Modifier.size(200.dp, 120.dp).onGloballyPositioned {
                                        val p = it.positionInRoot()
                                        preview = Rect(p.x, p.y, p.x + it.size.width, p.y + it.size.height)
                                    },
                                )
                            },
                        )
                    }
                }
            }
            try {
                scene.render().use { }
                if (hoverAt != null) {
                    val playTop = bounds.getValue(PlayerControlKeys.PLAY_PAUSE).top
                    // The time bar is the 20 dp line right above the row of buttons.
                    scene.sendPointerEvent(PointerEventType.Move, Offset(hoverAt - 1f, playTop - 10f))
                    scene.sendPointerEvent(PointerEventType.Move, Offset(hoverAt, playTop - 10f))
                    scene.render().use { }
                    scene.render().use { }
                }
            } finally {
                scene.close()
            }
            return Triple(bounds, preview, previewSeconds)
        }

        val (plain, noPreview, _) = measure(emptyList(), null)
        assertNull(noPreview, "no preview without the pointer on the bar")
        val (marked, _, _) = measure(listOf(0.25f, 0.5f), null)
        assertEquals(plain, marked, "chapter marks moved a control")

        val (hovered, bubble, seconds) = measure(listOf(0.25f, 0.5f), hoverAt = 770f)
        assertEquals(plain, hovered, "the preview moved a control")
        assertNotNull(bubble, "no preview while hovering the bar")
        assertNotNull(seconds)
        assertTrue(seconds > 900.0, "preview time does not follow the pointer: $seconds")
        assertTrue(bubble.left >= 0f && bubble.right <= 800f, "preview leaves the window: $bubble")
        assertTrue(bubble.bottom <= plain.getValue(PlayerControlKeys.PLAY_PAUSE).top - 20f, "preview covers the time bar: $bubble")
    }
}
