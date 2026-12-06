package app.chillfin.shared

import app.chillfin.shared.model.MediaItem
import app.chillfin.shared.model.ItemKind
import app.chillfin.shared.playback.PlaybackPlan
import app.chillfin.shared.playback.StreamTrack
import app.chillfin.shared.playback.TrackPreference
import org.jellyfin.sdk.model.api.PlayMethod
import kotlin.test.Test
import kotlin.test.assertEquals

class TrackPreferenceTest {
    private fun t(index: Int, lang: String?, title: String? = null, forced: Boolean = false) =
        StreamTrack(index, title, lang, "x", null, isDefault = false, isForced = forced, mpvId = index, externalUrl = null)

    private fun plan(audio: List<StreamTrack>, subs: List<StreamTrack>, audioIndex: Int?, subIndex: Int?) = PlaybackPlan(
        item = MediaItem(id = "e", name = "E", kind = ItemKind.EPISODE),
        url = "u", playMethod = PlayMethod.DIRECT_PLAY, mediaSourceId = "s", playSessionId = null,
        audioTracks = audio, subtitleTracks = subs, audioIndex = audioIndex, subtitleIndex = subIndex,
        startSeconds = 0.0, durationSeconds = null, httpHeaders = emptyMap(),
    )

    private val episode1 = plan(
        audio = listOf(t(1, "jpn"), t(2, "por")),
        subs = listOf(t(3, "por", "Full"), t(4, "eng", "9volt"), t(5, "por", "Signs", forced = true)),
        audioIndex = 1, subIndex = 3,
    )

    @Test
    fun `same language and title win, then the same language`() {
        val pref = TrackPreference.of(episode1, audioIndex = 2, subtitleIndex = 4)
        // Next episode: other indices, the English track has another title.
        val episode2 = plan(
            audio = listOf(t(1, "jpn"), t(2, "por")),
            subs = listOf(t(3, "por", "Full"), t(4, "por", "Signs", forced = true), t(6, "eng", "Other group")),
            audioIndex = 1, subIndex = 3,
        )
        assertEquals(2 to 6, pref.pick(episode2))
    }

    @Test
    fun `subtitles off stay off, unknown languages keep the defaults`() {
        val off = TrackPreference.of(episode1, audioIndex = 1, subtitleIndex = null)
        assertEquals(1 to null, off.pick(episode1))
        val german = TrackPreference("ger", null, false, "ger", null, false)
        assertEquals(1 to 3, german.pick(episode1))
    }

    @Test
    fun `forced subtitles only match forced ones`() {
        val forced = TrackPreference.of(episode1, audioIndex = 1, subtitleIndex = 5)
        val episode2 = plan(
            audio = listOf(t(1, "jpn")),
            subs = listOf(t(7, "por", "Full"), t(8, "por", "Signs", forced = true)),
            audioIndex = 1, subIndex = 7,
        )
        assertEquals(1 to 8, forced.pick(episode2))
    }
}
