package app.chilifin.shared

import app.chilifin.shared.auth.ProfileLanguages
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.playback.PlaybackPlan
import app.chilifin.shared.playback.PlayerPrefs
import app.chilifin.shared.playback.StreamTrack
import app.chilifin.shared.playback.TrackDefaults
import app.chilifin.shared.playback.TrackPreference
import app.chilifin.shared.playback.pickPreviousEpisode
import app.chilifin.shared.playback.syncFallback
import app.chilifin.shared.store.PlaybackSettings
import org.jellyfin.sdk.model.api.PlayMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayerPrefsTest {
    @Test
    fun `synced values win over this device's earlier choices, which win over the defaults`() {
        val device = PlaybackSettings(stillWatchingEpisodes = 5, skipButtonSeconds = 8, skipBackSeconds = 15).syncFallback()
        val p = PlayerPrefs.effective(mapOf("back" to "20"), device)
        assertEquals(20, p.back)
        assertEquals(30, p.forward)
        assertEquals(5, p.still)
        assertEquals(8, p.intro)
        assertEquals(10, p.delay)
        assertEquals("kjlmfsnp", p.shortcuts)
        assertEquals("ask", p.modeFor("INTRO"))
        assertEquals("off", p.modeFor("Preview"))
        assertEquals("off", p.modeFor("Unknown"))
    }

    @Test
    fun `an invalid value falls back per field without hiding the others`() {
        val p = PlayerPrefs.effective(
            mapOf("back" to "7", "shortcuts" to "kkkkkkkk", "outro" to "auto", "delay" to "61"),
            mapOf("back" to "25"),
        )
        assertEquals(25, p.back)
        assertEquals("kjlmfsnp", p.shortcuts)
        assertEquals("auto", p.modeFor("Outro"))
        assertEquals(10, p.delay)
        assertEquals('p', p.letterFor("previous"))
    }

    private fun t(index: Int, lang: String?, isDefault: Boolean = false, forced: Boolean = false) =
        StreamTrack(index, null, lang, "x", null, isDefault = isDefault, isForced = forced, mpvId = index, externalUrl = null)

    private fun plan(audio: List<StreamTrack>, subs: List<StreamTrack>, audioIndex: Int?, subIndex: Int?) = PlaybackPlan(
        item = MediaItem(id = "e", name = "E", kind = ItemKind.EPISODE),
        url = "u", playMethod = PlayMethod.DIRECT_PLAY, mediaSourceId = "s", playSessionId = null,
        audioTracks = audio, subtitleTracks = subs, audioIndex = audioIndex, subtitleIndex = subIndex,
        startSeconds = 0.0, durationSeconds = null, httpHeaders = emptyMap(),
    )

    private val anime = plan(
        audio = listOf(t(1, "jpn", isDefault = true), t(2, "ger")),
        subs = listOf(t(3, "ger", forced = true), t(4, "ger"), t(5, "eng")),
        audioIndex = 2, subIndex = null,
    )

    @Test
    fun `equivalent tracks prefer regular dialogue over the hearing impaired version`() {
        val plan = anime.copy(
            audioIndex = 1,
            subtitleTracks = listOf(t(3, "ger").copy(isHearingImpaired = true), t(4, "deu")),
        )
        val prefs = PlayerPrefs.effective(mapOf("audio" to "ja", "subtitle" to "de", "subtitles" to "smart"))
        assertEquals(1 to 4, TrackDefaults.resolve(plan, TrackPreference.NONE, prefs))
    }

    @Test
    fun `auto rechecks Smart against a carried dub but preserves a matching server choice`() {
        val prefs = PlayerPrefs.effective(emptyMap()).copy(profileLanguages = ProfileLanguages("de", "deu", smartSubtitles = true))
        val automatic = anime.copy(subtitleIndex = 3)
        val japanese = TrackPreference.NONE.withAudio(anime.audioTracks.first())
        assertEquals(1 to 4, TrackDefaults.resolve(automatic, japanese, prefs))
        assertEquals(2 to 3, TrackDefaults.resolve(automatic, TrackPreference.NONE, prefs))
        assertEquals(2 to null, TrackDefaults.resolve(anime, TrackPreference.NONE, prefs))
        assertEquals(1 to null, TrackDefaults.resolve(automatic, japanese.withSubtitle(null), prefs))
    }

    @Test
    fun `smart mode uses the server profile until the viewer picks an explicit language`() {
        val profile = ProfileLanguages("jpn", "deu")
        val p = PlayerPrefs.effective(mapOf("subtitles" to "smart")).copy(profileLanguages = profile)
        val japanese = anime.copy(audioIndex = 1)
        assertEquals(1 to 3, TrackDefaults.resolve(japanese, TrackPreference.NONE, p))
        assertEquals(1 to 4, TrackDefaults.resolve(japanese, TrackPreference.NONE, p.copy(audio = "ja")))
        assertEquals(1 to 5, TrackDefaults.resolve(japanese, TrackPreference.NONE, p.copy(audio = "ja", subtitle = "en")))
    }

    @Test
    fun `account languages and subtitle modes pick tracks, the server profile keeps the plan`() {
        assertEquals(2 to null, TrackDefaults.pick(anime, "", "", "auto"))
        assertEquals(1 to null, TrackDefaults.pick(anime, "original", "", "auto"))
        assertEquals(1 to null, TrackDefaults.pick(anime, "jpn", "", "auto"))
        assertEquals(2 to null, TrackDefaults.pick(anime, "fr", "", "auto"))
        // Smart: Japanese audio and German wished, so full German subtitles; German audio only signs.
        assertEquals(1 to 4, TrackDefaults.pick(anime, "ja", "de", "smart"))
        assertEquals(2 to 3, TrackDefaults.pick(anime, "de", "de", "smart"))
        assertEquals(2 to 5, TrackDefaults.pick(anime, "", "eng", "always"))
        assertEquals(2 to 3, TrackDefaults.pick(anime, "", "", "forced"))
        assertEquals(2 to null, TrackDefaults.pick(anime, "", "de", "off"))
    }

    @Test
    fun `an unchosen part of the chain keeps the plan's choice`() {
        val onlyAudio = TrackPreference.NONE.withAudio(t(9, "jpn"))
        assertEquals(1 to 4, onlyAudio.pick(anime.copy(subtitleIndex = 4)))
        val subsOff = TrackPreference.NONE.withSubtitle(null)
        assertEquals(2 to null, subsOff.pick(anime.copy(subtitleIndex = 4)))
    }

    @Test
    fun `the previous episode is the one before in Jellyfin's neighbor list`() {
        val e1 = MediaItem(id = "1", name = "1", kind = ItemKind.EPISODE)
        val e2 = MediaItem(id = "2", name = "2", kind = ItemKind.EPISODE)
        val e3 = MediaItem(id = "3", name = "3", kind = ItemKind.EPISODE)
        assertEquals(e1, pickPreviousEpisode(e2, listOf(e1, e2, e3)))
        assertNull(pickPreviousEpisode(e1, listOf(e1, e2)))
        assertNull(pickPreviousEpisode(e3, listOf(e1, e2)))
    }
}
