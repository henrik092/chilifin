package app.chilifin.desktop.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import app.chilifin.desktop.ui.ChillTheme
import app.chilifin.desktop.ui.GermanStrings
import app.chilifin.player.QualityLimits
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.playback.PlaybackPlan
import app.chilifin.shared.playback.StreamDetails
import app.chilifin.shared.playback.VideoDetails
import app.chilifin.shared.theme.PlayerTheme
import org.jellyfin.sdk.model.api.PlayMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ResolutionLimitTest {
    private val item = MediaItem(id = "33333333-3333-3333-3333-333333333301", name = "Apollo 11", kind = ItemKind.MOVIE)

    private fun plan(
        method: PlayMethod = PlayMethod.DIRECT_PLAY,
        height: Int? = 2160,
        transcodable: Boolean = true,
        limit: Int = 0,
        bitrate: Int? = 12_000_000,
    ) = PlaybackPlan(
        item = item, url = "http://jellyfin.test/stream", playMethod = method, mediaSourceId = "src1", playSessionId = "s",
        audioTracks = emptyList(), subtitleTracks = emptyList(), audioIndex = null, subtitleIndex = null,
        startSeconds = 0.0, durationSeconds = 5640.0, httpHeaders = emptyMap(),
        details = StreamDetails(
            container = "mkv", bitrate = bitrate,
            video = VideoDetails(codec = "hevc", profile = null, width = 3840, height = height, bitDepth = null, frameRate = null, range = null, bitrate = null),
        ),
        transcodingAllowed = transcodable, maxHeight = limit,
    )

    @Test
    fun `an original reloads only when it no longer fits and the server can scale it`() {
        assertTrue(resolutionChangeNeedsReload(plan(), 1080), "4K above 1080p")
        assertFalse(resolutionChangeNeedsReload(plan(), 2160), "fits exactly")
        assertFalse(resolutionChangeNeedsReload(plan(), 4320))
        assertFalse(resolutionChangeNeedsReload(plan(), QualityLimits.NO_LIMIT))
        assertFalse(resolutionChangeNeedsReload(plan(height = null), 720), "unknown height fits")
        assertFalse(resolutionChangeNeedsReload(plan(transcodable = false), 720), "no transcoding: the original stays anyway")
        assertTrue(resolutionChangeNeedsReload(plan(PlayMethod.DIRECT_STREAM), 720))
    }

    @Test
    fun `a transcode reloads only when the height it is scaled to changes`() {
        val scaled = plan(PlayMethod.TRANSCODE, limit = 1080)
        assertTrue(resolutionChangeNeedsReload(scaled, 720))
        assertTrue(resolutionChangeNeedsReload(scaled, QualityLimits.NO_LIMIT), "back to the full picture")
        assertFalse(resolutionChangeNeedsReload(scaled, 1080))
        // A 1080p source transcoded for another reason (bitrate, fallback) keeps its size above 1080.
        val hd = plan(PlayMethod.TRANSCODE, height = 1080, limit = 2160)
        assertFalse(resolutionChangeNeedsReload(hd, QualityLimits.NO_LIMIT))
        assertFalse(resolutionChangeNeedsReload(hd, 4320))
        assertTrue(resolutionChangeNeedsReload(hd, 720))
        assertTrue(resolutionChangeNeedsReload(plan(PlayMethod.TRANSCODE, height = null, limit = 1080), 2160), "unknown size: the server decides")
        assertFalse(resolutionChangeNeedsReload(plan(PlayMethod.TRANSCODE, height = null), QualityLimits.NO_LIMIT))
    }

    @Test
    fun `labels are short in both languages`() {
        assertEquals("No limit", resolutionLabel(0, EnglishPlayerOptionStrings))
        assertEquals("Keine Grenze", resolutionLabel(0, GermanPlayerOptionStrings))
        assertEquals("1080p", resolutionLabel(1080, GermanPlayerOptionStrings))
        assertEquals("4K", resolutionLabel(2160, EnglishPlayerOptionStrings))
        assertEquals("No limit", resolutionLabel(1000, EnglishPlayerOptionStrings), "not a choice")
    }

    @Test
    fun `the media info names the limits and says honestly when they could not apply`() {
        val en = EnglishPlayerOptionStrings
        assertNull(limitsLine(plan(), null, 0, en), "no limits, no line")
        assertEquals("≤ 1080p", limitsLine(plan(PlayMethod.TRANSCODE, limit = 1080), null, 1080, en))
        assertEquals("≤ 8 Mbit/s · ≤ 4K", limitsLine(plan(bitrate = 6_000_000), 8_000_000, 2160, en))
        assertEquals("≤ 1080p · not applied, original playing", limitsLine(plan(transcodable = false), null, 1080, en))
        assertEquals("≤ 8 Mbit/s · not applied, original playing", limitsLine(plan(transcodable = false), 8_000_000, 0, en))
        assertEquals("≤ 720p · Quellgröße unbekannt", limitsLine(plan(height = null), null, 720, GermanPlayerOptionStrings))

        val lines = mediaInfoLines(plan(transcodable = false), app.chilifin.desktop.mpv.PlaybackState(), null, null,
            app.chilifin.desktop.ui.GermanStrings, GermanPlayerOptionStrings, maxHeight = 1080)
        assertEquals(listOf("Wiedergabe", "Grenzen", "Video"), lines.map { it.label })
        assertEquals("≤ 1080p · nicht angewendet, Original läuft", lines[1].value)
    }

    private fun panel(page: OptionsPage, maxHeight: Int): Map<String, Rect> {
        val bounds = linkedMapOf<String, Rect>()
        val all = OptionsAvailability(chapters = false, subtitleOffset = false, picture = true, mediaInfo = true, quality = true)
        val scene = ImageComposeScene(width = 260, height = 1000) {
            ChillTheme(PlayerTheme.TURQUOISE) {
                Column(Modifier.width(260.dp)) {
                    OptionsPanel(
                        page = page, available = all, chapters = emptyList(), currentChapter = -1, fill = false,
                        subtitleDelay = 0.0, infoLines = { emptyList() }, s = GermanStrings, o = GermanPlayerOptionStrings,
                        firstFocus = remember { FocusRequester() }, onPage = {}, onChapter = {}, onPreviousChapter = {},
                        onNextChapter = {}, onFill = {}, onShift = {}, onResetOffset = {},
                        maxHeight = maxHeight, onResolution = {},
                        onEntryBounds = { key, rect -> bounds[key] = rect },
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
    fun `resolution is its own short sub page right after the bitrate`() {
        val main = panel(OptionsPage.MAIN, 1080)
        val order = listOf(OptionEntryKeys.QUALITY, OptionEntryKeys.RESOLUTION, OptionEntryKeys.FIT, OptionEntryKeys.INFO).map { main.getValue(it) }
        order.zipWithNext().forEach { (a, c) -> assertTrue(a.bottom <= c.top + 0.5f, "order broken: $a / $c") }

        val page = panel(OptionsPage.RESOLUTION, 1080)
        val keys = listOf(OptionEntryKeys.BACK) + QualityLimits.resolutions.indices.map { OptionEntryKeys.resolution(it) }
        assertEquals(keys.toSet(), page.keys)
        keys.map { page.getValue(it) }.zipWithNext().forEach { (a, c) -> assertTrue(a.bottom <= c.top + 0.5f) }
        assertTrue(page.values.all { it.height >= 40f }, "entries stay easy to hit")
    }
}
