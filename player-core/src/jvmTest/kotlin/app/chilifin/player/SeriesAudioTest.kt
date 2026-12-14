package app.chilifin.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeriesAudioTest {
    @Test
    fun onlyARealLanguageChoiceSetsTheQueueDefault() {
        assertNull(TrackPolicy.queueAudioLanguage(listOf("ja", "jpn", "und", null), "ja"))
        assertNull(TrackPolicy.queueAudioLanguage(listOf("ja", "en"), "zxx"))
        assertNull(TrackPolicy.queueAudioLanguage(listOf("ja", "en"), "fr"))
        assertEquals("en", TrackPolicy.queueAudioLanguage(listOf("jpn", "eng"), "en-US"))
    }

    @Test
    fun missingDubFallsBackToAccountThenServerWithoutChangingTheSeriesChoice() {
        val tracks = listOf(TrackFacts(1, "ja"), TrackFacts(2, "ger"))
        val wishes = TrackWishes(audio = "de")
        assertEquals(2, TrackPolicy.audio(tracks, wishes, 1, "en").index)
        assertEquals(1, TrackPolicy.audio(tracks.take(1), wishes, 1, "en").index)
        val dubbed = tracks + TrackFacts(3, "eng", "Commentary") + TrackFacts(4, "en-US")
        assertEquals(4, TrackPolicy.audio(dubbed, wishes, 1, "en").index)
    }
}
