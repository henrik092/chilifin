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

    @Test
    fun aMissingWishedLanguageTriesTheSecondLanguageBeforeTheFileDefault() {
        val wishes = TrackWishes(audio = "de", audioFallback = "en")
        val japanese = TrackFacts(1, "jpn", isDefault = true)
        val all = listOf(japanese, TrackFacts(2, "eng"), TrackFacts(3, "ger"))
        assertEquals(TrackPick(3, "language"), TrackPolicy.audio(all, wishes, 1))
        assertEquals(TrackPick(2, "language"), TrackPolicy.audio(all.take(2), wishes, 1))
        // Neither language: the server's choice, else the file's default track.
        val others = listOf(TrackFacts(4, "fra"), japanese)
        assertEquals(TrackPick(1, "missing"), TrackPolicy.audio(others, wishes, 1))
        assertEquals(TrackPick(1, "missing"), TrackPolicy.audio(others, wishes, null))
        // The second language only stands in for a wished language, never for a keyword.
        for (first in listOf("", "any", "original")) {
            assertEquals(first, 1, TrackPolicy.audio(all, TrackWishes(audio = first, audioFallback = "en"), 1).index)
        }
        // A series dub still wins, and a missing dub keeps the order first, second, rest.
        assertEquals(2, TrackPolicy.audio(all, wishes, 1, "en").index)
        assertEquals(2, TrackPolicy.audio(all.take(2), wishes, 1, "fr").index)
    }
}
