package app.chilifin.desktop.player

import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.playback.PlaybackPlan
import app.chilifin.shared.playback.StreamDetails
import org.jellyfin.sdk.model.api.PlayMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaybackRecoveryTest {
    private val item = MediaItem(id = "33333333-3333-3333-3333-333333333301", name = "Apollo 11", kind = ItemKind.MOVIE)

    private fun plan(method: PlayMethod = PlayMethod.DIRECT_PLAY, transcodable: Boolean = true, bitrate: Int? = 12_000_000) = PlaybackPlan(
        item = item, url = "http://jellyfin.test/stream", playMethod = method, mediaSourceId = "src1", playSessionId = "s",
        audioTracks = emptyList(), subtitleTracks = emptyList(), audioIndex = null, subtitleIndex = null,
        startSeconds = 0.0, durationSeconds = 5640.0, httpHeaders = emptyMap(),
        details = StreamDetails(container = "mkv", bitrate = bitrate, video = null),
        transcodingAllowed = transcodable,
    )

    @Test
    fun `a pending reload owns the version and both tracks until mpv takes over`() {
        val screen = PlayerUi(item = item, plan = plan(), audioIndex = 1, subtitleIndex = 4)
        assertEquals(null, screen.selectionForTrackChange(null))
        val quality = screen.reloadSelection(null)
        assertEquals(StartChoice("src1", 1, 4), quality)
        val audio = screen.selectionForTrackChange(quality)!!.copy(audioIndex = 2)
        val off = screen.selectionForTrackChange(audio)!!.copy(subtitleIndex = -1)
        assertEquals(StartChoice("src1", 2, -1), screen.reloadSelection(off))
        val transcoding = screen.copy(plan = plan(PlayMethod.TRANSCODE), audioIndex = 2, subtitleIndex = null)
        assertEquals(off, transcoding.selectionForTrackChange(null))
    }

    @Test
    fun `only errors of the file itself count as media errors`() {
        assertTrue(isMediaError(MpvErrors.UNKNOWN_FORMAT))
        assertTrue(isMediaError(MpvErrors.NOTHING_TO_PLAY))
        // HTTP 401/403/404, network and output device problems would fail a transcode the same way.
        assertFalse(isMediaError(MpvErrors.LOADING_FAILED))
        assertFalse(isMediaError(MpvErrors.AO_INIT_FAILED))
        assertFalse(isMediaError(MpvErrors.VO_INIT_FAILED))
        assertFalse(isMediaError(null))
    }

    @Test
    fun `direct play falls back to transcoding once and only when it can help`() {
        assertTrue(canFallBackToTranscoding(plan(), MpvErrors.UNKNOWN_FORMAT, alreadyTried = false))
        assertTrue(canFallBackToTranscoding(plan(PlayMethod.DIRECT_STREAM), MpvErrors.NOTHING_TO_PLAY, alreadyTried = false))
        assertFalse(canFallBackToTranscoding(plan(), MpvErrors.UNKNOWN_FORMAT, alreadyTried = true), "only once per title")
        assertFalse(canFallBackToTranscoding(plan(PlayMethod.TRANSCODE), MpvErrors.UNKNOWN_FORMAT, alreadyTried = false), "transcoding itself failed")
        assertFalse(canFallBackToTranscoding(plan(transcodable = false), MpvErrors.UNKNOWN_FORMAT, alreadyTried = false), "server cannot transcode")
        assertFalse(canFallBackToTranscoding(plan(), MpvErrors.LOADING_FAILED, alreadyTried = false), "network or permission error")
        assertFalse(canFallBackToTranscoding(null, MpvErrors.UNKNOWN_FORMAT, alreadyTried = false), "local file without a server plan")
        val offline = plan().copy(url = "file:///home/me/ChiliFin/Apollo 11.mkv")
        assertFalse(canFallBackToTranscoding(offline, MpvErrors.UNKNOWN_FORMAT, alreadyTried = false), "downloaded file")
    }

    @Test
    fun `a new limit reloads only when the stream changes`() {
        // Direct play of a 12 Mbit/s source.
        assertFalse(qualityChangeNeedsReload(plan(), null), "lifting the limit keeps direct play")
        assertFalse(qualityChangeNeedsReload(plan(), 20_000_000), "the source fits under the limit")
        assertFalse(qualityChangeNeedsReload(plan(), 12_000_000), "exactly at the limit")
        assertTrue(qualityChangeNeedsReload(plan(), 8_000_000), "the source is above the limit")
        assertTrue(qualityChangeNeedsReload(plan(bitrate = null), 20_000_000), "unknown bitrate: the server decides")
        assertFalse(qualityChangeNeedsReload(plan(bitrate = null), null))
        // A transcode always follows the new limit, also back to the original.
        assertTrue(qualityChangeNeedsReload(plan(PlayMethod.TRANSCODE), null))
        assertTrue(qualityChangeNeedsReload(plan(PlayMethod.TRANSCODE), 4_000_000))
    }

    @Test
    fun `the player offers the same limits as the settings`() {
        assertEquals(listOf(null, 1, 2, 4, 8, 12, 20, 40, 80).map { it?.times(1_000_000) }, qualityChoices)
        assertEquals("Original", qualityLabel(null, EnglishPlayerOptionStrings))
        assertEquals("8 Mbit/s", qualityLabel(8_000_000, GermanPlayerOptionStrings))
        assertEquals("Qualität", GermanPlayerOptionStrings.quality)
        assertEquals("Erneut versuchen", GermanPlayerOptionStrings.retry)
        assertEquals("Try again", EnglishPlayerOptionStrings.retry)
    }
}
