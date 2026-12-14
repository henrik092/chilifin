package app.chilifin.desktop.player

import app.chilifin.desktop.ui.EnglishStrings
import app.chilifin.desktop.ui.GermanStrings
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.playback.PlaybackPlan
import app.chilifin.shared.playback.PlayerPrefs
import app.chilifin.shared.playback.Segment
import app.chilifin.shared.playback.StreamTrack
import app.chilifin.shared.playback.TrackPreference
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.api.PlayMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SegmentRulesTest {
    private val intro = Segment(MediaSegmentType.INTRO, 10.0, 70.0)
    private val recap = Segment(MediaSegmentType.RECAP, 0.0, 9.0)
    private val outro = Segment(MediaSegmentType.OUTRO, 1300.0, 1400.0)
    private val commercial = Segment(MediaSegmentType.COMMERCIAL, 600.0, 630.0)
    private val segments = listOf(recap, intro, commercial, outro)

    private fun prefs(vararg values: Pair<String, String>) = PlayerPrefs.effective(values.toMap())

    @Test
    fun `auto skips each segment once per title, also when the viewer goes back`() {
        val rules = SegmentRules()
        val p = prefs("skip" to "auto")
        assertEquals(intro, rules.evaluate(segments, 12.0, p).autoSkip)
        // The seek has not landed yet: the next tick must not seek again.
        assertNull(rules.evaluate(segments, 12.5, p).autoSkip)
        // Back into the intro on purpose: no second skip and no button.
        val back = rules.evaluate(segments, 20.0, p)
        assertNull(back.autoSkip)
        assertNull(back.skippable)
        rules.reset() // a new title
        assertEquals(intro, rules.evaluate(segments, 12.0, p).autoSkip)
    }

    @Test
    fun `ask shows the button, off ignores the segment and its outro`() {
        val rules = SegmentRules()
        assertEquals(recap, rules.evaluate(segments, 3.0, prefs()).skippable)
        assertEquals(commercial, rules.evaluate(segments, 610.0, prefs()).skippable)
        // Preview defaults to off; recap off removes the button.
        assertNull(rules.evaluate(segments, 3.0, prefs("recap" to "off")).skippable)
        val outroAsk = rules.evaluate(segments, 1310.0, prefs())
        assertEquals(outro, outroAsk.skippable)
        assertTrue(outroAsk.inOutro)
        val outroOff = rules.evaluate(segments, 1310.0, prefs("outro" to "off"))
        assertNull(outroOff.skippable)
        assertFalse(outroOff.inOutro)
        // Shortly before the end of a segment nothing is offered any more.
        assertNull(rules.evaluate(segments, 69.6, prefs()).skippable)
    }

    @Test
    fun `every segment type has its own button text`() {
        assertEquals("Skip credits", skipLabel(outro, EnglishStrings))
        assertEquals("Werbung überspringen", skipLabel(commercial, GermanStrings))
        assertEquals("Skip recap", skipLabel(recap, EnglishStrings))
        assertEquals("Intro überspringen", skipLabel(intro, GermanStrings))
    }

    private fun t(index: Int, lang: String?, isDefault: Boolean = false, forced: Boolean = false) =
        StreamTrack(index, null, lang, "x", null, isDefault = isDefault, isForced = forced, mpvId = index, externalUrl = null)

    private fun plan(audioIndex: Int?, subIndex: Int?) = PlaybackPlan(
        item = MediaItem(id = "e", name = "E", kind = ItemKind.EPISODE),
        url = "u", playMethod = PlayMethod.DIRECT_PLAY, mediaSourceId = "s", playSessionId = null,
        audioTracks = listOf(t(1, "jpn", isDefault = true), t(2, "ger")),
        subtitleTracks = listOf(t(3, "ger"), t(4, "eng"), t(5, "ger", forced = true)),
        audioIndex = audioIndex, subtitleIndex = subIndex,
        startSeconds = 0.0, durationSeconds = null, httpHeaders = emptyMap(),
    )

    @Test
    fun `explicit choices of the chain win, the account defaults fill the rest`() {
        val german = prefs("audio" to "de", "subtitles" to "off")
        // Nothing chosen: both parts follow the account.
        assertEquals(2 to null, pickTracks(plan(1, 4), TrackPreference.NONE, german))
        // Subtitles chosen in the previous episode stay; audio still follows the account.
        val withSubs = TrackPreference.NONE.withSubtitle(t(9, "eng"))
        assertEquals(2 to 4, pickTracks(plan(1, 3), withSubs, german))
        // Audio chosen explicitly beats the account language.
        val japanese = TrackPreference.NONE.withAudio(t(8, "jpn"))
        assertEquals(1 to null, pickTracks(plan(2, 3), japanese, german))
        // Server profile everywhere: the plan stays as the server made it.
        assertEquals(1 to 4, pickTracks(plan(1, 4), TrackPreference.NONE, prefs()))
    }
}
