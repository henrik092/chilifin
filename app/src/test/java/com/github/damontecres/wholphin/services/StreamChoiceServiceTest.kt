package com.github.damontecres.wholphin.services

import com.github.damontecres.wholphin.data.SeriesTrackChoiceDao
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.ActivationFlag
import com.github.damontecres.wholphin.data.model.ItemPlayback
import com.github.damontecres.wholphin.data.model.JellyfinUserPreferences
import com.github.damontecres.wholphin.data.model.SeriesTrackChoice
import com.github.damontecres.wholphin.data.model.SeriesTrackChoiceType
import com.github.damontecres.wholphin.data.model.ServerUserConfig
import com.github.damontecres.wholphin.data.model.TrackIndex
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.DefaultUserConfiguration
import com.github.damontecres.wholphin.preferences.SubtitleModePreference
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.preferences.UserProfileSettings
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.sdk.model.UUID
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.SubtitlePlaybackMode
import org.jellyfin.sdk.model.api.SubtitlePlaybackMode.ALWAYS
import org.jellyfin.sdk.model.api.SubtitlePlaybackMode.DEFAULT
import org.jellyfin.sdk.model.api.SubtitlePlaybackMode.NONE
import org.jellyfin.sdk.model.api.SubtitlePlaybackMode.ONLY_FORCED
import org.jellyfin.sdk.model.api.SubtitlePlaybackMode.SMART
import org.junit.Assert
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

private val englishDefaultAndSpanish = listOf(subtitle(0, "eng", default = true), subtitle(1, "spa"))
private val englishDefaultForcedAndRegular =
    listOf(subtitle(0, "eng", default = true, forced = true), subtitle(1, "eng"))
private val englishAndSpanish = listOf(subtitle(0, "eng"), subtitle(1, "spa"))
private val englishForcedAndSpanish = listOf(subtitle(0, "eng", forced = true), subtitle(1, "spa"))
private val englishAndSpanishBothForced = listOf(subtitle(0, "eng", forced = true), subtitle(1, "spa", forced = true))

@RunWith(Parameterized::class)
class StreamChoiceServiceTest(
    val input: TestInput,
) {
    @Test
    fun test() {
        runTest(input)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{index}: {0}")
        fun data(): Collection<TestInput> =
            listOf(
                TestInput(null, NONE, subtitles = englishDefaultAndSpanish),
                TestInput(1, NONE, subtitles = englishDefaultAndSpanish, plc = plc(subtitleLang = "spa")),
                TestInput(0, ALWAYS, subtitles = englishDefaultAndSpanish),
                TestInput(1, ALWAYS, subtitles = englishDefaultAndSpanish, userSubtitleLang = "spa"),
                TestInput(null, ALWAYS, subtitles = englishDefaultAndSpanish, plc = plc(subtitlesDisabled = true)),
                TestInput(
                    null,
                    ALWAYS,
                    subtitles = englishDefaultAndSpanish,
                    itemPlayback = itemPlayback(subtitleIndex = TrackIndex.DISABLED),
                ),
                TestInput(
                    0,
                    ALWAYS,
                    subtitles = englishDefaultAndSpanish,
                    itemPlayback = itemPlayback(subtitleIndex = TrackIndex.UNSPECIFIED),
                ),
                TestInput(1, ALWAYS, subtitles = englishDefaultForcedAndRegular, userSubtitleLang = "eng"),
                TestInput(1, ALWAYS, subtitles = englishDefaultForcedAndRegular, userSubtitleLang = null),
                TestInput(0, SMART, subtitles = englishDefaultForcedAndRegular, userSubtitleLang = "eng"),
                TestInput(0, ONLY_FORCED, subtitles = englishDefaultForcedAndRegular, userSubtitleLang = "eng"),
                TestInput(null, NONE, subtitles = englishDefaultForcedAndRegular, userSubtitleLang = "eng"),
            )
    }
}

@RunWith(Parameterized::class)
class TestStreamChoiceServiceDefault(
    val input: TestInput,
) {
    @Test
    fun test() {
        runTest(input)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{index}: {0}")
        fun data(): Collection<TestInput> =
            listOf(
                TestInput(0, DEFAULT, subtitles = englishDefaultAndSpanish),
                TestInput(0, DEFAULT, subtitles = englishDefaultAndSpanish, userSubtitleLang = null),
                TestInput(
                    0,
                    DEFAULT,
                    subtitles = listOf(subtitle(0, "eng", default = true), subtitle(1, "spa", default = true)),
                    userSubtitleLang = null,
                ),
                TestInput(
                    1,
                    DEFAULT,
                    subtitles = listOf(subtitle(0, "eng"), subtitle(1, "spa", default = true)),
                    userSubtitleLang = null,
                ),
                TestInput(null, DEFAULT, subtitles = englishAndSpanish),
                TestInput(0, DEFAULT, subtitles = englishForcedAndSpanish),
                TestInput(
                    1,
                    DEFAULT,
                    subtitles = englishDefaultAndSpanish,
                    itemPlayback = itemPlayback(subtitleIndex = 1),
                ),
                TestInput(1, DEFAULT, subtitles = englishForcedAndSpanish, plc = plc(subtitleLang = "spa")),
                TestInput(1, DEFAULT, subtitles = englishDefaultAndSpanish, plc = plc(subtitleLang = "spa")),
                TestInput(null, DEFAULT, subtitles = englishDefaultAndSpanish, plc = plc(subtitlesDisabled = true)),
            )
    }
}

@RunWith(Parameterized::class)
class TestStreamChoiceServiceSmart(
    val input: TestInput,
) {
    @Test
    fun test() {
        runTest(input)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{index}: {0}")
        fun data(): Collection<TestInput> =
            listOf(
                TestInput(0, SMART, subtitles = englishDefaultAndSpanish, streamAudioLang = null),
                TestInput(null, SMART, subtitles = englishDefaultAndSpanish, streamAudioLang = "eng"),
                TestInput(null, SMART, subtitles = englishAndSpanish),
                TestInput(null, SMART, subtitles = englishAndSpanish, streamAudioLang = "eng"),
                TestInput(0, SMART, subtitles = englishAndSpanish, userSubtitleLang = "eng", streamAudioLang = "spa"),
                TestInput(0, SMART, subtitles = englishForcedAndSpanish, streamAudioLang = "eng"),
                TestInput(
                    1,
                    SMART,
                    subtitles = englishAndSpanish,
                    streamAudioLang = "spa",
                    plc = plc(subtitleLang = "spa"),
                ),
                TestInput(
                    null,
                    SMART,
                    subtitles = englishAndSpanish,
                    streamAudioLang = "spa",
                    plc = plc(subtitlesDisabled = true),
                ),
                TestInput(
                    1,
                    SMART,
                    subtitles = englishDefaultAndSpanish,
                    streamAudioLang = "eng",
                    userSubtitleLang = "spa",
                    userAudioLang = "spa",
                ),
                TestInput(
                    null,
                    SMART,
                    subtitles = englishDefaultAndSpanish,
                    streamAudioLang = "eng",
                    userSubtitleLang = "spa",
                    userAudioLang = "eng",
                ),
                TestInput(
                    1,
                    SMART,
                    subtitles = englishAndSpanish,
                    streamAudioLang = "eng",
                    userSubtitleLang = "spa",
                    userAudioLang = null,
                ),
                TestInput(
                    null,
                    SMART,
                    subtitles = listOf(subtitle(0, "eng"), subtitle(1, "eng", default = true), subtitle(2, "spa")),
                    streamAudioLang = "eng",
                    userSubtitleLang = "eng",
                    userAudioLang = null,
                ),
                TestInput(
                    null,
                    SMART,
                    subtitles = englishAndSpanish,
                    streamAudioLang = "spa",
                    userSubtitleLang = "spa",
                    userAudioLang = null,
                ),
            )
    }
}

@RunWith(Parameterized::class)
class TestStreamChoiceServiceOnlyForced(
    val input: TestInput,
) {
    @Test
    fun test() {
        runTest(input)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{index}: {0}")
        fun data(): Collection<TestInput> {
            val englishAndSpanishForced = listOf(subtitle(0, "eng"), subtitle(1, "spa", forced = true))

            return listOf(
                TestInput(null, ONLY_FORCED, subtitles = englishAndSpanish),
                TestInput(
                    1,
                    ONLY_FORCED,
                    subtitles = englishAndSpanish,
                    itemPlayback = itemPlayback(subtitleIndex = 1),
                ),
                TestInput(0, ONLY_FORCED, subtitles = englishAndSpanish, plc = plc(subtitleLang = "eng")),
                TestInput(null, ONLY_FORCED, subtitles = englishAndSpanish, plc = plc(subtitlesDisabled = true)),
                TestInput(0, ONLY_FORCED, subtitles = englishForcedAndSpanish),
                TestInput(null, ONLY_FORCED, subtitles = englishAndSpanishForced),
                TestInput(1, ONLY_FORCED, subtitles = englishAndSpanishForced, userSubtitleLang = null),
                TestInput(
                    0,
                    NONE,
                    subtitles = englishForcedAndSpanish,
                    userSubtitleLang = null,
                    plc = plc(subtitlesOnlyForced = true),
                ),
                TestInput(
                    0,
                    DEFAULT,
                    subtitles = englishAndSpanishBothForced,
                    userSubtitleLang = null,
                    plc = plc(subtitlesOnlyForced = true),
                ),
                TestInput(
                    0,
                    DEFAULT,
                    subtitles = englishForcedAndSpanish,
                    userSubtitleLang = "eng",
                    plc = plc(subtitlesOnlyForced = true),
                ),
                TestInput(
                    null,
                    NONE,
                    subtitles = englishAndSpanish,
                    userSubtitleLang = null,
                    plc = plc(subtitlesOnlyForced = true),
                ),
            )
        }
    }
}

@RunWith(Parameterized::class)
class TestStreamChoiceServiceMultipleChoices(
    val input: TestInput,
) {
    @Test
    fun test() {
        runTest(input)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{index}: {0}")
        fun data(): Collection<TestInput> {
            val englishForcedAndDefault =
                listOf(subtitle(0, "eng", forced = true), subtitle(1, "eng"), subtitle(2, "eng", default = true))
            val englishWithForcedAlsoDefault =
                listOf(
                    subtitle(0, "eng", default = true, forced = true),
                    subtitle(1, "eng"),
                    subtitle(2, "eng", default = true),
                )
            val spanishWithForcedAndDefault =
                listOf(subtitle(0, "spa", forced = true), subtitle(1, "spa"), subtitle(2, "spa", default = true))

            return listOf(
                TestInput(
                    1,
                    ALWAYS,
                    subtitles =
                        listOf(
                            subtitle(0, "eng", default = true, forced = true),
                            subtitle(1, "eng"),
                            subtitle(2, "eng"),
                        ),
                ),
                TestInput(2, ALWAYS, subtitles = englishForcedAndDefault),
                TestInput(0, SMART, subtitles = englishForcedAndDefault, userAudioLang = null),
                TestInput(2, SMART, subtitles = englishForcedAndDefault, userSubtitleLang = null, userAudioLang = null),
                TestInput(
                    null,
                    SMART,
                    subtitles = englishForcedAndDefault,
                    userSubtitleLang = "spa",
                    userAudioLang = null,
                ),
                TestInput(
                    2,
                    SMART,
                    subtitles = englishWithForcedAlsoDefault,
                    userSubtitleLang = "eng",
                    userAudioLang = null,
                    streamAudioLang = "spa",
                ),
                TestInput(
                    0,
                    SMART,
                    subtitles = englishWithForcedAlsoDefault,
                    userSubtitleLang = "eng",
                    userAudioLang = "eng",
                    streamAudioLang = "eng",
                ),
                TestInput(
                    null,
                    SMART,
                    subtitles = englishForcedAndDefault,
                    userSubtitleLang = "spa",
                    userAudioLang = "eng",
                    streamAudioLang = "spa",
                ),
                TestInput(
                    0,
                    SMART,
                    subtitles = spanishWithForcedAndDefault,
                    userSubtitleLang = "spa",
                    userAudioLang = "eng",
                    streamAudioLang = "eng",
                ),
                TestInput(
                    2,
                    SMART,
                    subtitles = spanishWithForcedAndDefault,
                    userSubtitleLang = "spa",
                    userAudioLang = "",
                    streamAudioLang = "eng",
                ),
                TestInput(2, DEFAULT, subtitles = englishForcedAndDefault, userSubtitleLang = null, userAudioLang = null),
            )
        }
    }
}

/**
 * Tests for client-side "Only Forced" override (TrackIndex.ONLY_FORCED).
 * This tests the findForcedTrack function with user subtitle language preference.
 */
@RunWith(Parameterized::class)
class TestStreamChoiceServiceOnlyForcedClientOverride(
    val input: TestInput,
) {
    @Test
    fun test() {
        runTest(input)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{index}: {0}")
        fun data(): Collection<TestInput> {
            val englishSignsAndSpanishForced =
                listOf(subtitle(0, "eng", title = "Signs & Songs"), subtitle(1, "spa", forced = true))

            fun forcedOverride(
                expectedIndex: Int?,
                userSubtitleLang: String?,
                subtitles: List<MediaStream>,
                streamAudioLang: String = "eng",
            ): TestInput =
                TestInput(
                    expectedIndex,
                    userSubtitleMode = null,
                    userSubtitleLang = userSubtitleLang,
                    subtitles = subtitles,
                    streamAudioLang = streamAudioLang,
                    itemPlayback = itemPlayback(subtitleIndex = TrackIndex.ONLY_FORCED),
                )

            return listOf(
                // Test 1: Prefer user's subtitle language preference for forced tracks
                forcedOverride(1, userSubtitleLang = "spa", subtitles = englishAndSpanishBothForced),
                // Test 2: User subtitle preference matches Signs track via title (not forced flag)
                forcedOverride(
                    0,
                    userSubtitleLang = "eng",
                    subtitles = englishSignsAndSpanishForced,
                    streamAudioLang = "jpn",
                ),
                // Test 3: Falls back to audio-matching forced when no preference match
                forcedOverride(
                    0,
                    userSubtitleLang = "spa",
                    subtitles = listOf(subtitle(0, "eng", forced = true), subtitle(1, "und", forced = true)),
                ),
                // Test 4: Falls back to audio-matching signs when user pref has no match
                forcedOverride(0, userSubtitleLang = "fre", subtitles = englishSignsAndSpanishForced),
                // Test 5: Use audio language for signs/songs when NO subtitle preference
                forcedOverride(0, userSubtitleLang = null, subtitles = englishSignsAndSpanishForced),
                // Test 6: Unknown language forced track with no preference
                forcedOverride(
                    0,
                    userSubtitleLang = null,
                    subtitles = listOf(subtitle(0, null, forced = true), subtitle(1, "spa")),
                ),
                // Test 7: Unknown language forced track when no audio match
                forcedOverride(
                    0,
                    userSubtitleLang = null,
                    subtitles = listOf(subtitle(0, "und", forced = true), subtitle(1, "spa")),
                ),
                // Test 8: No matching forced track returns null (not irrelevant language)
                forcedOverride(
                    null,
                    userSubtitleLang = "eng",
                    subtitles = listOf(subtitle(0, "chi", forced = true), subtitle(1, "spa", forced = true)),
                ),
            )
        }
    }
}

/**
 * Tests for client-side "Only Forced" override (TrackIndex.ONLY_FORCED).
 * This tests the findForcedTrack function with user subtitle language preference.
 */
@RunWith(Parameterized::class)
class TestStreamChoiceServiceAppPreferences(
    val input: TestInput,
) {
    @Test
    fun test() {
        runTest(input)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{index}: {0}")
        fun data(): Collection<TestInput> {
            fun appPreference(
                expectedIndex: Int?,
                appSubtitleLang: String,
                itemPlayback: ItemPlayback? = null,
            ): TestInput =
                TestInput(
                    expectedIndex,
                    ALWAYS,
                    userSubtitleLang = "spa",
                    subtitles = englishDefaultAndSpanish,
                    streamAudioLang = "eng",
                    itemPlayback = itemPlayback,
                    appSubtitleLang = appSubtitleLang,
                )

            return listOf(
                appPreference(1, appSubtitleLang = UserProfileSettings.USE_USER_PROFILE),
                appPreference(0, appSubtitleLang = "eng"),
                appPreference(1, appSubtitleLang = "spa"),
                appPreference(1, appSubtitleLang = "spa", itemPlayback = itemPlayback(subtitleIndex = 1)),
            )
        }
    }
}

data class TestInput(
    val expectedIndex: Int?,
    val userSubtitleMode: SubtitlePlaybackMode?,
    val userAudioLang: String? = "eng",
    val userSubtitleLang: String? = "eng",
    val streamAudioLang: String? = "eng",
    val subtitles: List<MediaStream>,
    val itemPlayback: ItemPlayback? = null,
    val plc: List<SeriesTrackChoice> = emptyList(),
    val appAudioLang: String = UserProfileSettings.USE_USER_PROFILE,
    val appSubtitleLang: String = UserProfileSettings.USE_USER_PROFILE,
    val appSubtitleMode: SubtitleModePreference = SubtitleModePreference.USE_USER_PROFILE,
) {
    override fun toString(): String = "test(mode=$userSubtitleMode, subtitles=${subtitles.map { it.toShortString() }})"
}

private fun MediaStream.toShortString(): String = "$type(index=$index, lang=$language, default=$isDefault, forced=$isForced)"

fun mockServerRepo(
    audioLang: String?,
    subtitleMode: SubtitlePlaybackMode?,
    subtitleLang: String?,
): ServerRepository {
    val mocked = mockk<ServerRepository>()
    every { mocked.currentUserDto } returns
        ServerUserConfig(
            id = UUID.randomUUID(),
            configuration =
                DefaultUserConfiguration.copy(
                    audioLanguagePreference = audioLang,
                    subtitleMode = subtitleMode ?: SubtitlePlaybackMode.DEFAULT,
                    subtitleLanguagePreference = subtitleLang,
                ),
        )

    return mocked
}

private fun runTest(input: TestInput) {
    val service =
        StreamChoiceService(
            mockServerRepo(input.userAudioLang, input.userSubtitleMode, input.userSubtitleLang),
            mockk<SeriesTrackChoiceDao>(),
        )
    val result =
        service.chooseSubtitleStream(
            audioStreamLang = input.streamAudioLang,
            candidates = input.subtitles,
            itemPlayback = input.itemPlayback,
            stc = input.plc,
            prefs =
                UserPreferences(
                    AppPreferences.getDefaultInstance(),
                    JellyfinUserPreferences(
                        preferredAudioLanguage = input.appAudioLang,
                        preferredSubtitleLanguage = input.appSubtitleLang,
                        subtitleMode = input.appSubtitleMode,
                    ),
                ),
        )
    Assert.assertEquals(input.expectedIndex, result.stream?.index)
}

fun subtitle(
    index: Int,
    lang: String?,
    default: Boolean = false,
    forced: Boolean = false,
    sdh: Boolean = false,
    external: Boolean = false,
    title: String? = null,
): MediaStream =
    MediaStream(
        type = MediaStreamType.SUBTITLE,
        language = lang,
        isDefault = default,
        isForced = forced,
        isHearingImpaired = sdh,
        isInterlaced = false,
        index = index,
        isExternal = external,
        isTextSubtitleStream = true,
        supportsExternalStream = true,
        title = title,
    )

fun audio(
    index: Int,
    lang: String?,
    default: Boolean = false,
    title: String? = null,
): MediaStream =
    MediaStream(
        type = MediaStreamType.AUDIO,
        language = lang,
        isDefault = default,
        isForced = false,
        isHearingImpaired = false,
        isInterlaced = false,
        index = index,
        isExternal = false,
        isTextSubtitleStream = true,
        supportsExternalStream = true,
        title = title,
    )

private fun itemPlayback(
    audioIndex: Int = TrackIndex.UNSPECIFIED,
    subtitleIndex: Int = TrackIndex.UNSPECIFIED,
): ItemPlayback =
    ItemPlayback(
        rowId = 1,
        userId = 1,
        itemId = UUID.randomUUID(),
        sourceId = UUID.randomUUID(),
        audioIndex = audioIndex,
        subtitleIndex = subtitleIndex,
    )

private fun plc(
    audioLang: String? = null,
    subtitleLang: String? = null,
    subtitlesDisabled: Boolean? = if (subtitleLang != null) false else null,
    subtitlesOnlyForced: Boolean? = if (subtitleLang != null) false else null,
): List<SeriesTrackChoice> =
    buildList {
        audioLang
            ?.let {
                SeriesTrackChoice(
                    userId = 1,
                    language = audioLang,
                    parentId = UUID.randomUUID(),
                    type = SeriesTrackChoiceType.AUDIO,
                    activation = ActivationFlag.ACTIVATED,
                    trackFlags = 0,
                    codec = null,
                    relativeTrackIndex = null,
                    title = null,
                    audioChannels = null,
                )
            }?.let(::add)

        if (subtitleLang != null) {
            SeriesTrackChoice(
                userId = 1,
                language = subtitleLang,
                parentId = UUID.randomUUID(),
                type = SeriesTrackChoiceType.SUBTITLE,
                activation = ActivationFlag.ACTIVATED,
                trackFlags = 0,
                codec = null,
                relativeTrackIndex = null,
                title = null,
                audioChannels = null,
            ).let(::add)
        } else if (subtitlesDisabled == true) {
            SeriesTrackChoice(
                userId = 1,
                language = null,
                parentId = UUID.randomUUID(),
                type = SeriesTrackChoiceType.SUBTITLE,
                activation = ActivationFlag.DISABLED,
                trackFlags = 0,
                codec = null,
                relativeTrackIndex = null,
                title = null,
                audioChannels = null,
            ).let(::add)
        } else if (subtitlesOnlyForced == true) {
            SeriesTrackChoice(
                userId = 1,
                language = null,
                parentId = UUID.randomUUID(),
                type = SeriesTrackChoiceType.SUBTITLE,
                activation = ActivationFlag.ONLY_FORCED,
                trackFlags = 0,
                codec = null,
                relativeTrackIndex = null,
                title = null,
                audioChannels = null,
            ).let(::add)
        }
    }
