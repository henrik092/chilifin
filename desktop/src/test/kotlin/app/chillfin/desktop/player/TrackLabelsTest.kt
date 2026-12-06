package app.chillfin.desktop.player

import app.chillfin.desktop.ui.EnglishStrings
import app.chillfin.desktop.ui.GermanStrings
import app.chillfin.shared.playback.StreamTrack
import kotlin.test.Test
import kotlin.test.assertEquals

class TrackLabelsTest {
    private fun track(title: String?, lang: String?, codec: String?, forced: Boolean = false, layout: String? = null, url: String? = null) =
        StreamTrack(1, title, lang, codec, layout, isDefault = false, isForced = forced, mpvId = 1, externalUrl = url)

    @Test
    fun `language names follow the UI language, including bibliographic codes`() {
        assertEquals("German", languageName("ger", "en"))
        assertEquals("Deutsch", languageName("deu", "de"))
        assertEquals("Portugiesisch", languageName("por", "de"))
        assertEquals("Japanese", languageName("jpn", "en"))
        assertEquals(null, languageName("und", "en"))
        assertEquals("xyz", languageName("xyz", "en"))
    }

    @Test
    fun `labels combine title, language, codec and flags`() {
        assertEquals("FULL [Fansub] · Portuguese · ASS", trackLabel(track("FULL [Fansub]", "por", "ass"), EnglishStrings))
        assertEquals("Englisch · SRT · erzwungen", trackLabel(track(null, "eng", "subrip", forced = true), GermanStrings))
        assertEquals("Japanese · OPUS 2.0", trackLabel(track(null, "jpn", "opus", layout = "2.0"), EnglishStrings))
        assertEquals("French · SRT · external", trackLabel(track(null, "fre", "srt", url = "http://x"), EnglishStrings))
        assertEquals("#1", trackLabel(track(null, null, null), EnglishStrings))
    }
}
