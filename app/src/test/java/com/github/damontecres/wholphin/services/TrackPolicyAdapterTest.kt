package com.github.damontecres.wholphin.services

// ChiliFin's own file, not from Wholphin.
// Android side of the shared track rules (app.chilifin.player.TrackPolicy). The same scenarios run
// in shared/src/jvmTest (TrackPolicyTest) and on the web (browser/src/player/trackPolicy.test.ts).

import com.github.damontecres.wholphin.data.SeriesTrackChoiceDao
import com.github.damontecres.wholphin.data.model.ItemPlayback
import com.github.damontecres.wholphin.data.model.JellyfinUserPreferences
import com.github.damontecres.wholphin.data.model.SeriesTrackChoice
import com.github.damontecres.wholphin.data.model.SeriesTrackChoiceType
import com.github.damontecres.wholphin.data.model.TrackChoiceParentType
import com.github.damontecres.wholphin.data.model.TrackIndex
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.SubtitleModePreference
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.preferences.UserProfileSettings
import com.github.damontecres.wholphin.ui.chili.AudioFallbackLanguage
import com.github.damontecres.wholphin.ui.preferences.user.PreferredLanguage
import com.github.damontecres.wholphin.ui.preferences.user.PreferredLanguageType
import io.mockk.mockk
import org.jellyfin.sdk.model.UUID
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.SubtitlePlaybackMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackPolicyAdapterTest {
    private fun service(
        profileAudio: String? = null,
        profileMode: SubtitlePlaybackMode? = SubtitlePlaybackMode.DEFAULT,
        profileSubtitle: String? = null,
    ) = StreamChoiceService(mockServerRepo(profileAudio, profileMode, profileSubtitle), mockk<SeriesTrackChoiceDao>())

    private fun prefs(
        audio: String = UserProfileSettings.USE_USER_PROFILE,
        subtitle: String = UserProfileSettings.USE_USER_PROFILE,
        mode: SubtitleModePreference = SubtitleModePreference.USE_USER_PROFILE,
    ) = UserPreferences(AppPreferences.getDefaultInstance(), JellyfinUserPreferences(audio, subtitle, mode))

    private fun audioChoice(
        service: StreamChoiceService,
        prefs: UserPreferences,
        vararg tracks: MediaStream,
    ): Int? = service.chooseAudioStream(tracks.toList(), null, emptyList(), prefs).stream?.index

    private fun subtitleChoice(
        service: StreamChoiceService,
        prefs: UserPreferences,
        audioLanguage: String?,
        vararg tracks: MediaStream,
        itemPlayback: ItemPlayback? = null,
    ): Int? = service.chooseSubtitleStream(audioLanguage, tracks.toList(), itemPlayback, emptyList(), prefs).stream?.index

    @Test
    fun `auto honours the server selection even for index zero or disabled subtitles`() {
        val choices = service(profileAudio = "eng")
        val audio = listOf(audio(3, "eng", default = true), audio(4, "deu"))
        val subs = listOf(subtitle(0, "deu"), subtitle(1, "eng", default = true))
        assertEquals(4, choices.chooseAudioStream(audio, null, emptyList(), prefs(), serverIndex = 4).stream?.index)
        assertEquals(3, choices.chooseAudioStream(audio, null, emptyList(), prefs(audio = "eng"), serverIndex = 4).stream?.index)
        assertEquals(0, choices.chooseSubtitleStream("eng", subs, null, emptyList(), prefs(), serverIndex = 0).stream?.index)
        assertNull(choices.chooseSubtitleStream("eng", subs, null, emptyList(), prefs(), serverIndex = -1).stream)
        // Sources without an index still use the server profile.
        assertEquals(1, choices.chooseSubtitleStream("eng", subs, null, emptyList(), prefs()).stream?.index)
    }

    @Test
    fun `auto rechecks a Smart profile when the actual audio language has changed`() {
        val choices = service(profileAudio = "ger", profileMode = SubtitlePlaybackMode.SMART, profileSubtitle = "de")
        val subs = listOf(subtitle(0, "deu"), subtitle(1, "eng", default = true))
        fun choice(audio: String) =
            choices.chooseSubtitleStream(audio, subs, null, emptyList(), prefs(), serverIndex = -1, serverAudioLanguage = "ger")
        assertNull(choice("deu").stream)
        assertEquals(0, choice("jpn").stream?.index)
    }

    @Test
    fun `a file without the account audio language plays the account's second language`() {
        val japanese = audio(0, "jpn", default = true)
        val account = prefs(audio = "ger").copy(playbackProfile = mapOf("audioFallback" to "en"))
        assertEquals(1, audioChoice(service(), account, japanese, audio(1, "eng")))
        assertEquals(2, audioChoice(service(), account, japanese, audio(1, "eng"), audio(2, "deu")))
        assertEquals(0, audioChoice(service(), account, japanese, audio(1, "fra")))
        // The picker stores the short code for the server's three-letter one and "" for none.
        val english = PreferredLanguageType.Language("eng", "English")
        assertEquals(mapOf("audioFallback" to "en"), AudioFallbackLanguage.change(english))
        assertEquals(mapOf("audioFallback" to ""), AudioFallbackLanguage.change(PreferredLanguageType.Language("", "None")))
        assertNull(AudioFallbackLanguage.change(PreferredLanguageType.AnyLanguage))
        val picker = PreferredLanguage(english, listOf(PreferredLanguageType.AnyLanguage, PreferredLanguageType.Divider, english))
        val choice = AudioFallbackLanguage.choice(picker, account.playbackProfile, "None")
        assertEquals(english, choice.selected)
        assertEquals(listOf("", "eng"), choice.options.filterIsInstance<PreferredLanguageType.Language>().map { it.iso })
        // An invalid synced value counts as none.
        assertEquals("None", (AudioFallbackLanguage.choice(picker, mapOf("audioFallback" to "any"), "None").selected as PreferredLanguageType.Language).name)
    }

    @Test
    fun `account and profile languages match streams across ISO 639 variants`() {
        // Wholphin stores the bibliographic code (ger); the file may say deu.
        assertEquals(1, audioChoice(service(), prefs(audio = "ger"), audio(0, "jpn", default = true), audio(1, "deu")))
        assertEquals(1, audioChoice(service(profileAudio = "ger"), prefs(), audio(0, "jpn", default = true), audio(1, "deu")))
        assertEquals(
            1,
            subtitleChoice(
                service(profileMode = SubtitlePlaybackMode.ALWAYS, profileSubtitle = "ger"),
                prefs(),
                "jpn",
                subtitle(0, "eng"),
                subtitle(1, "deu"),
            ),
        )
    }

    @Test
    fun `original keeps the file default because SDK 1_7 reports no original flag`() {
        assertEquals(
            0,
            audioChoice(
                service(profileAudio = "ger"),
                prefs(audio = UserProfileSettings.PREFER_ORIGINAL_LANGUAGE),
                audio(0, "jpn", default = true),
                audio(1, "ger"),
            ),
        )
    }

    @Test
    fun `the main track beats a commentary in the same language`() {
        assertEquals(
            1,
            audioChoice(
                service(),
                prefs(audio = "ger"),
                audio(0, "ger", default = true, title = "Commentary"),
                audio(1, "ger"),
            ),
        )
    }

    @Test
    fun `smart counts the profile audio language only while the account audio follows the profile`() {
        val subs = arrayOf(subtitle(0, "ger", forced = true), subtitle(1, "ger"))
        val profileJapanese = service(profileAudio = "jpn", profileSubtitle = "ger")
        // Account audio follows the profile: Wholphin's rule, Japanese counts as understood.
        assertEquals(0, subtitleChoice(profileJapanese, prefs(mode = SubtitleModePreference.SMART), "jpn", *subs))
        // An explicit account audio language is a track wish: German subtitles for Japanese audio.
        assertEquals(1, subtitleChoice(profileJapanese, prefs(audio = "jpn", mode = SubtitleModePreference.SMART), "jpn", *subs))
        // German audio is understood either way.
        assertEquals(0, subtitleChoice(profileJapanese, prefs(audio = "jpn", mode = SubtitleModePreference.SMART), "deu", *subs))
    }

    @Test
    fun `only forced from the mode takes any forced track, the manual choice keeps its exception`() {
        val tracks = arrayOf(subtitle(0, "eng"), subtitle(1, "spa", forced = true))
        val noLanguage = service(profileMode = SubtitlePlaybackMode.ONLY_FORCED)
        assertEquals(1, subtitleChoice(noLanguage, prefs(), "eng", *tracks))
        val manual =
            ItemPlayback(
                rowId = 1,
                userId = 1,
                itemId = UUID.randomUUID(),
                sourceId = UUID.randomUUID(),
                audioIndex = TrackIndex.UNSPECIFIED,
                subtitleIndex = TrackIndex.ONLY_FORCED,
            )
        assertNull(subtitleChoice(noLanguage, prefs(), "eng", *tracks, itemPlayback = manual))
    }

    @Test
    fun `a series choice in ger matches a deu stream in the next episode`() {
        val choice =
            SeriesTrackChoice(
                userId = 1,
                parentId = UUID.randomUUID(),
                parentType = TrackChoiceParentType.SERIES,
                type = SeriesTrackChoiceType.SUBTITLE,
                language = "ger",
            )
        val scored = scoreStreams(listOf(subtitle(0, "eng"), subtitle(1, "deu")), choice)
        assertEquals(listOf(1), scored?.map { it.stream.index })
    }

    @Test
    fun `signs titles count as forced, full tracks with songs do not`() {
        assertTrue(isSigns(subtitle(0, "eng", title = "Signs & Songs")))
        assertFalse(isSigns(subtitle(0, "eng", title = "Full Subs + Songs")))
        assertFalse(isForcedOrSigns(subtitle(0, "eng", title = "Full")))
    }
}
