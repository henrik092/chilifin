package app.chilifin.shared

import app.chilifin.player.TrackFacts
import app.chilifin.player.TrackPick
import app.chilifin.player.TrackPolicy
import app.chilifin.player.TrackWishes
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.playback.PlaybackPlan
import app.chilifin.shared.playback.PlayerPrefs
import app.chilifin.shared.playback.StreamTrack
import app.chilifin.shared.playback.TrackDefaults
import app.chilifin.shared.playback.TrackPreference
import org.jellyfin.sdk.model.api.PlayMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The shared track rules of all players. The same scenarios run on the web
 * (browser/src/player/trackPolicy.test.ts) and on Android (TrackPolicyAdapterTest).
 */
class TrackPolicyTest {
    private fun f(
        index: Int,
        lang: String?,
        default: Boolean = false,
        forced: Boolean = false,
        title: String? = null,
        external: Boolean = false,
        original: Boolean? = null,
        channels: Int? = null,
        sdh: Boolean = false,
    ) = TrackFacts(index, lang, title, default, forced, external, original, sdh, channels)

    private fun sub(tracks: List<TrackFacts>, subtitle: String, mode: String, audio: String?, server: Int? = null, audioWish: String = "") =
        TrackPolicy.subtitle(
            tracks,
            TrackWishes(audio = audioWish, subtitle = subtitle, subtitles = mode),
            audio,
            server,
            serverKnown = true,
        )

    // Anime: Japanese original (file default), German dub; German signs, German full, English full.
    private val animeAudio = listOf(f(1, "jpn", default = true), f(2, "ger"))
    private val animeSubs = listOf(f(3, "ger", forced = true), f(4, "ger"), f(5, "eng"))

    @Test
    fun `ISO 639-1, 639-2 B and T and regional tags are one language, unknown tags never match`() {
        assertTrue(TrackPolicy.sameLanguage("ger", "deu"))
        assertTrue(TrackPolicy.sameLanguage("de", "GER"))
        assertTrue(TrackPolicy.sameLanguage("de-AT", "deu"))
        assertTrue(TrackPolicy.sameLanguage("fre", "fr"))
        assertFalse(TrackPolicy.sameLanguage("und", "und"))
        assertFalse(TrackPolicy.sameLanguage(null, "de"))
        assertFalse(TrackPolicy.sameLanguage("de", "en"))
    }

    @Test
    fun `audio follows the account language, else the server, else the file`() {
        assertEquals(TrackPick(2, "language"), TrackPolicy.audio(animeAudio, TrackWishes(audio = "de"), 1))
        assertEquals(TrackPick(2, "language"), TrackPolicy.audio(listOf(f(1, "jpn"), f(2, "deu")), TrackWishes(audio = "ger"), 1))
        assertEquals(TrackPick(1, "server"), TrackPolicy.audio(animeAudio, TrackWishes(audio = ""), 1))
        // Wish not in this file: the server's choice, marked as such.
        assertEquals(TrackPick(2, "missing"), TrackPolicy.audio(animeAudio, TrackWishes(audio = "fr"), 2))
        // "any": the file's default track, not the server profile's language.
        assertEquals(TrackPick(1, "file"), TrackPolicy.audio(animeAudio, TrackWishes(audio = "any"), 2))
        // No server choice (Android): the Jellyfin profile language stands in for "".
        assertEquals(TrackPick(2, "language"), TrackPolicy.audio(animeAudio, TrackWishes(profileAudio = "deu"), null))
        assertEquals(TrackPick(1, "file"), TrackPolicy.audio(animeAudio, TrackWishes(), null))
        assertEquals(TrackPick(null, "none"), TrackPolicy.audio(emptyList(), TrackWishes(audio = "de"), null))
    }

    @Test
    fun `original only where the server flags it, otherwise the file default without claiming more`() {
        val unknown = TrackPolicy.audio(animeAudio, TrackWishes(audio = "original"), 2)
        assertEquals(TrackPick(1, "file"), unknown)
        assertFalse(TrackPolicy.originalKnown(animeAudio))
        val flagged = listOf(f(1, "ger", default = true, original = false), f(2, "eng", original = true))
        assertEquals(TrackPick(2, "original"), TrackPolicy.audio(flagged, TrackWishes(audio = "original"), 1))
        val noneOriginal = listOf(f(1, "ger", default = true, original = false), f(2, "eng", original = false))
        assertEquals(TrackPick(1, "missing"), TrackPolicy.audio(noneOriginal, TrackWishes(audio = "original"), 2))
    }

    @Test
    fun `within one language the main track beats commentary, then the default flag, then more channels`() {
        val tracks = listOf(
            f(1, "ger", default = true, title = "Kommentar", channels = 2),
            f(2, "ger", channels = 2),
            f(3, "ger", channels = 6),
        )
        assertEquals(3, TrackPolicy.audio(tracks, TrackWishes(audio = "de"), null).index)
        val flagged = listOf(f(1, "ger", channels = 6), f(2, "ger", default = true, channels = 2))
        assertEquals(2, TrackPolicy.audio(flagged, TrackWishes(audio = "de"), null).index)
    }

    @Test
    fun `smart shows full subtitles unless the audio is in the subtitle language`() {
        // Japanese wished as a track, German subtitles wished: Japanese audio is not understood.
        assertEquals(4, sub(animeSubs, "de", "smart", "jpn", audioWish = "ja"))
        val signs = f(3, "ger", title = "Signs & Songs", default = true, external = true)
        val forced = f(6, "deu", forced = true, external = true)
        assertEquals(4, sub(listOf(signs, forced, f(4, "de")), "de", "smart", "jpn"))
        assertEquals(3, sub(listOf(signs, forced, f(4, "de")), "de", "smart", "ger"))
        // German audio: only the German signs.
        assertEquals(3, sub(animeSubs, "de", "smart", "ger"))
        assertEquals(3, sub(animeSubs, "deu", "smart", "de"))
        // No subtitle language: what the file marks as default.
        assertNull(sub(animeSubs, "any", "smart", "jpn"))
    }

    @Test
    fun `smart counts the profile audio language only while the account audio follows the profile`() {
        val tracks = listOf(f(1, "eng", default = true), f(2, "spa"))
        val profile = TrackWishes(audio = "", subtitle = "", subtitles = "smart", profileAudio = "eng", profileSubtitle = "spa")
        // Wholphin's Android rule: English profile audio is understood, no Spanish subtitles.
        assertNull(TrackPolicy.subtitle(tracks, profile, "eng", null, serverKnown = false))
        // An explicit account audio language is a track wish: Spanish subtitles for English audio.
        assertEquals(2, TrackPolicy.subtitle(tracks, profile.copy(audio = "en"), "eng", null, serverKnown = false))
    }

    @Test
    fun `forced takes the subtitle language, then the audio language, then unknown`() {
        val tracks = listOf(f(1, "eng", forced = true), f(2, "und", forced = true), f(3, "spa"))
        assertEquals(1, sub(tracks, "de", "forced", "eng"))
        assertEquals(2, sub(tracks, "de", "forced", "jpn"))
        // A wished language never falls back to an unrelated one.
        assertNull(sub(listOf(f(1, "chi", forced = true), f(2, "spa", forced = true)), "en", "forced", "eng"))
        // Without a subtitle language the mode takes any forced track; Wholphin's manual
        // "only forced" choice keeps returning nothing there.
        val spanishOnly = listOf(f(1, "eng"), f(2, "spa", forced = true))
        assertEquals(2, sub(spanishOnly, "any", "forced", "eng"))
        assertNull(TrackPolicy.forced(spanishOnly, null, "eng", anyWithoutLanguage = false))
    }

    @Test
    fun `signs and songs titles count as forced, full tracks do not`() {
        assertTrue(TrackPolicy.isSignsTitle("Signs & Songs"))
        assertTrue(TrackPolicy.isSignsTitle("English (Forced)"))
        assertFalse(TrackPolicy.isSignsTitle("Full Subtitles + Songs"))
        assertFalse(TrackPolicy.isSignsTitle(null))
        val tracks = listOf(f(1, "eng", default = true, title = "Signs & Songs"), f(2, "eng", title = "Full"))
        assertEquals(2, sub(tracks, "en", "always", "jpn"))
        assertEquals(1, sub(tracks, "en", "forced", "jpn"))
    }

    @Test
    fun `always shows full subtitles in the wished or an unknown language, never a foreign one`() {
        assertEquals(5, sub(animeSubs, "en", "always", "ger"))
        assertNull(sub(listOf(f(1, "eng")), "de", "always", "jpn"))
        assertEquals(2, sub(listOf(f(1, "eng"), f(2, null)), "de", "always", "jpn"))
        // External files first, as Wholphin sorts them.
        assertEquals(6, sub(animeSubs + f(6, "ger", external = true), "de", "always", "jpn"))
        // Hearing-impaired tracks only when nothing else fits.
        assertEquals(2, sub(listOf(f(1, "ger", sdh = true), f(2, "ger")), "de", "always", "jpn"))
        // No language: the first full track.
        assertEquals(4, sub(animeSubs, "any", "always", "jpn"))
    }

    @Test
    fun `default takes flagged tracks, default before forced, wished language first`() {
        val tracks = listOf(f(1, "eng", forced = true), f(2, "eng"), f(3, "eng", default = true))
        assertEquals(3, sub(tracks, "any", "default", "eng"))
        assertEquals(2, sub(listOf(f(1, "eng", default = true), f(2, "spa", default = true)), "es", "default", "eng"))
        assertNull(sub(listOf(f(1, "eng"), f(2, "spa")), "en", "default", "eng"))
    }

    @Test
    fun `auto keeps the server profile, an explicit account language replaces another language`() {
        assertEquals(5, sub(animeSubs, "", "auto", "jpn", server = 5))
        assertEquals(4, sub(animeSubs, "de", "auto", "jpn", server = 5))
        assertNull(sub(animeSubs, "de", "auto", "jpn", server = null))
        // Without a server choice (Android) the profile mode decides.
        val wishes = TrackWishes(subtitles = "auto", profileMode = "always", profileSubtitle = "eng")
        assertEquals(5, TrackPolicy.subtitle(animeSubs, wishes, "jpn", null, serverKnown = false))
        assertEquals(3, TrackPolicy.subtitle(animeSubs, wishes.copy(profileMode = null), "jpn", null, serverKnown = false))
    }

    @Test
    fun `off and original never show subtitles or a language`() {
        assertNull(sub(animeSubs, "de", "off", "jpn", server = 4))
        // "original" is no subtitle language: always then takes any full track.
        assertEquals(4, sub(animeSubs, "original", "always", "jpn"))
    }

    @Test
    fun `a carried-over choice matches the next episode by language and title`() {
        val next = listOf(f(1, "deu", title = "Signs", forced = true), f(2, "deu", title = "Full"), f(3, "eng"))
        assertEquals(2, TrackPolicy.follow(next, "ger", "Full", forced = false))
        assertEquals(1, TrackPolicy.follow(next, "ger", "Other", forced = true))
        assertEquals(3, TrackPolicy.follow(next, "en", null, forced = false))
        assertNull(TrackPolicy.follow(next, "fr", "Full", forced = false))
        assertEquals(4, TrackPolicy.follow(next + f(4, null, title = "Director"), null, "director", forced = null))
        assertNull(TrackPolicy.follow(next, null, null, forced = null))
    }

    // ------------------------------------------------------------------ desktop adapter

    private fun t(index: Int, lang: String?, isDefault: Boolean = false, forced: Boolean = false, layout: String? = null) =
        StreamTrack(index, null, lang, "x", layout, isDefault = isDefault, isForced = forced, mpvId = index, externalUrl = null)

    private fun plan(audio: List<StreamTrack>, subs: List<StreamTrack>, audioIndex: Int?, subIndex: Int?) = PlaybackPlan(
        item = MediaItem(id = "e", name = "E", kind = ItemKind.EPISODE),
        url = "u", playMethod = PlayMethod.DIRECT_PLAY, mediaSourceId = "s", playSessionId = null,
        audioTracks = audio, subtitleTracks = subs, audioIndex = audioIndex, subtitleIndex = subIndex,
        startSeconds = 0.0, durationSeconds = null, httpHeaders = emptyMap(),
    )

    private fun prefs(vararg values: Pair<String, String>) = PlayerPrefs.effective(values.toMap())

    @Test
    fun `chain choices beat the account, the account beats the server, misses fall back to the account`() {
        val episode = plan(
            audio = listOf(t(1, "jpn", isDefault = true), t(2, "deu")),
            subs = listOf(t(3, "deu", forced = true), t(4, "deu"), t(5, "eng")),
            audioIndex = 2, subIndex = 5,
        )
        val account = prefs("audio" to "ja", "subtitle" to "de", "subtitles" to "smart")
        // Nothing chosen: account wins over the server's German audio and English subtitles.
        assertEquals(1 to 4, TrackDefaults.resolve(episode, TrackPreference.NONE, account))
        // German audio chosen in the chain (tagged ger there, deu here): the subtitles follow the
        // audio that plays, so only German signs.
        val dub = TrackPreference.NONE.withAudio(t(9, "ger"))
        assertEquals(2 to 3, TrackDefaults.resolve(episode, dub, account))
        // An episode without the German dub: the account wish, not the server's choice.
        val noDub = episode.copy(audioTracks = listOf(t(1, "jpn"), t(6, "eng", isDefault = true)), audioIndex = 6)
        assertEquals(1 to 4, TrackDefaults.resolve(noDub, dub, account))
        // Subtitles switched off in the chain stay off.
        assertEquals(1 to null, TrackDefaults.resolve(episode, TrackPreference.NONE.withSubtitle(null), account))
        // Server profile everywhere: the plan stays as the server made it.
        assertEquals(2 to 5, TrackDefaults.resolve(episode, TrackPreference.NONE, prefs()))
    }

    @Test
    fun `a file without the wished audio language plays the account's second language`() {
        val account = prefs("audio" to "de", "audioFallback" to "en")
        val subbed = plan(audio = listOf(t(1, "jpn", isDefault = true), t(2, "eng")), subs = emptyList(), audioIndex = 1, subIndex = null)
        assertEquals(2, TrackDefaults.resolve(subbed, TrackPreference.NONE, account).first)
        val dubbed = subbed.copy(audioTracks = subbed.audioTracks + t(3, "ger"))
        assertEquals(3, TrackDefaults.resolve(dubbed, TrackPreference.NONE, account).first)
        // Neither language: the server's choice stays.
        val original = subbed.copy(audioTracks = listOf(t(1, "jpn", isDefault = true), t(4, "fra")))
        assertEquals(1, TrackDefaults.resolve(original, TrackPreference.NONE, account).first)
    }

    @Test
    fun `channel layouts become channel counts`() {
        assertEquals(6, TrackDefaults.channels("5.1"))
        assertEquals(8, TrackDefaults.channels("7.1(side)"))
        assertEquals(2, TrackDefaults.channels("stereo"))
        assertEquals(1, TrackDefaults.channels("mono"))
        assertNull(TrackDefaults.channels(null))
        assertNull(TrackDefaults.channels("quad"))
        val tracks = listOf(t(1, "ger", layout = "stereo"), t(2, "ger", layout = "5.1"))
        assertEquals(2, TrackDefaults.pick(plan(tracks, emptyList(), 1, null), "de", "", "auto").first)
    }
}
