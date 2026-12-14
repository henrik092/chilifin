package app.chilifin.desktop.player

import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.playback.PlaybackPlan
import app.chilifin.shared.playback.PlaybackService
import app.chilifin.shared.playback.PlayerPrefs
import app.chilifin.shared.playback.StreamTrack
import app.chilifin.shared.playback.TrackPreference
import org.jellyfin.sdk.model.api.PlayMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A version and tracks picked on the detail page, applied to the server's plan at the start. */
class StartChoiceTest {
    private fun t(index: Int, lang: String?, title: String? = null, forced: Boolean = false, default: Boolean = false) =
        StreamTrack(index, title, lang, "x", null, isDefault = default, isForced = forced, mpvId = index, externalUrl = null)

    // Anime: Japanese (default) and a German dub; German signs, German full, English full.
    private val plan = PlaybackPlan(
        item = MediaItem(id = "m", name = "M", kind = ItemKind.MOVIE),
        url = "u", playMethod = PlayMethod.DIRECT_PLAY, mediaSourceId = "src1", playSessionId = null,
        audioTracks = listOf(t(1, "jpn", default = true), t(2, "ger")),
        subtitleTracks = listOf(t(3, "ger", "Signs", forced = true), t(4, "ger", "Full"), t(5, "eng")),
        audioIndex = 1, subtitleIndex = null,
        startSeconds = 0.0, durationSeconds = null, httpHeaders = emptyMap(),
    )

    private fun prefs(vararg values: Pair<String, String>) = PlayerPrefs.effective(values.toMap())

    @Test
    fun `nothing picked is automatic`() {
        assertTrue(StartChoice().isAutomatic)
        assertFalse(StartChoice(subtitleIndex = PlaybackService.SUBTITLES_OFF).isAutomatic)
    }

    @Test
    fun `picked tracks win over the account`() {
        val account = prefs("audio" to "ja", "subtitle" to "de", "subtitles" to "always")
        assertEquals(2 to 5, StartChoice(audioIndex = 2, subtitleIndex = 5).resolve(plan, TrackPreference.NONE, account))
    }

    @Test
    fun `off stays off and a picked track shows although the account mode is off`() {
        val always = prefs("subtitle" to "de", "subtitles" to "always")
        assertEquals(1 to null, StartChoice(subtitleIndex = PlaybackService.SUBTITLES_OFF).resolve(plan, TrackPreference.NONE, always))
        val off = prefs("subtitles" to "off")
        assertEquals(1 to 4, StartChoice(subtitleIndex = 4).resolve(plan, TrackPreference.NONE, off))
    }

    @Test
    fun `automatic subtitles follow the picked audio`() {
        val smart = prefs("subtitle" to "de", "subtitles" to "smart")
        // Japanese audio: full German subtitles. The picked German dub: only the signs.
        assertEquals(1 to 4, StartChoice().resolve(plan, TrackPreference.NONE, smart))
        assertEquals(2 to 3, StartChoice(audioIndex = 2).resolve(plan, TrackPreference.NONE, smart))
    }

    @Test
    fun `tracks the file no longer has fall back to the automatic choice`() {
        val account = prefs("audio" to "de", "subtitles" to "off")
        assertEquals(2 to null, StartChoice(audioIndex = 9, subtitleIndex = 8).resolve(plan, TrackPreference.NONE, account))
    }
}
