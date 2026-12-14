package com.github.damontecres.wholphin.test

import com.github.damontecres.wholphin.data.SeriesTrackChoiceDao
import com.github.damontecres.wholphin.data.model.ActivationFlag
import com.github.damontecres.wholphin.data.model.ItemPlayback
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.data.model.JellyfinUserPreferences
import com.github.damontecres.wholphin.data.model.SeriesTrackChoice
import com.github.damontecres.wholphin.data.model.SeriesTrackChoiceType
import com.github.damontecres.wholphin.data.model.TrackChoiceParentType
import com.github.damontecres.wholphin.data.model.TrackFlag
import com.github.damontecres.wholphin.data.model.TrackFlag.Companion.calculateFlag
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.services.StreamChoiceReason
import com.github.damontecres.wholphin.services.StreamChoiceService
import com.github.damontecres.wholphin.services.audio
import com.github.damontecres.wholphin.services.mockServerRepo
import com.github.damontecres.wholphin.services.subtitle
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.model.UUID
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.SubtitlePlaybackMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TestSeriesTrackChoice {
    private val mockServerRepository =
        mockServerRepo(
            audioLang = "eng",
            subtitleLang = "eng",
            subtitleMode = SubtitlePlaybackMode.DEFAULT,
        )
    private val mockSeriesTrackChoiceDao = mockk<SeriesTrackChoiceDao>(relaxed = false)

    private val streamChoiceService =
        StreamChoiceService(mockServerRepository, mockSeriesTrackChoiceDao)

    private val user =
        JellyfinUser(
            1,
            UUID.randomUUID(),
            null,
            UUID.randomUUID(),
            null,
        )

    private val prefs = UserPreferences(AppPreferences.getDefaultInstance(), null)
    private val series =
        SeriesTrackChoice(
            userId = user.rowId,
            parentId = UUID.randomUUID(),
            parentType = TrackChoiceParentType.SERIES,
            type = SeriesTrackChoiceType.SUBTITLE,
        )
    private val season = series.copy(parentId = UUID.randomUUID(), parentType = TrackChoiceParentType.SEASON)
    private val disabled = listOf(series, season).map { it.copy(activation = ActivationFlag.DISABLED) }
    private val subtitles = listOf(subtitle(0, "eng", default = true), subtitle(1, "spa"))
    private val audioTracks = listOf(audio(0, "eng", default = true), audio(1, "spa"))

    @Before
    fun before() {
        every { mockServerRepository.currentUser } returns user
    }

    @Test
    fun `Test StreamChoiceService call correct dao function`() =
        runTest {
            val mockSeriesTrackChoiceDao = mockk<SeriesTrackChoiceDao>(relaxed = true)
            val streamChoiceService =
                StreamChoiceService(mockServerRepository, mockSeriesTrackChoiceDao)

            val seriesId = UUID.randomUUID()
            val seasonId = UUID.randomUUID()

            // Has both series & season
            BaseItemDto(
                id = UUID.randomUUID(),
                type = BaseItemKind.EPISODE,
                seriesId = seriesId,
                parentId = seasonId,
            ).let { item ->
                streamChoiceService.getSeriesTrackChoices(item, MediaStreamType.SUBTITLE)
                coVerify(exactly = 1) {
                    mockSeriesTrackChoiceDao.get(any(), seriesId = seriesId, seasonId = seasonId, type = SeriesTrackChoiceType.SUBTITLE)
                }
            }

            // Has only series
            BaseItemDto(
                id = UUID.randomUUID(),
                type = BaseItemKind.EPISODE,
                seriesId = seriesId,
                parentId = null,
            ).let { item ->
                streamChoiceService.getSeriesTrackChoices(item, MediaStreamType.SUBTITLE)
                coVerify(exactly = 1) {
                    mockSeriesTrackChoiceDao.getBySeriesId(any(), seriesId = seriesId, type = SeriesTrackChoiceType.SUBTITLE)
                }
            }

            // Has only season
            BaseItemDto(
                id = UUID.randomUUID(),
                type = BaseItemKind.EPISODE,
                seriesId = null,
                parentId = seasonId,
            ).let { item ->
                streamChoiceService.getSeriesTrackChoices(item, MediaStreamType.SUBTITLE)
                coVerify(exactly = 1) {
                    mockSeriesTrackChoiceDao.getBySeasonId(any(), seasonId = seasonId, type = SeriesTrackChoiceType.SUBTITLE)
                }
            }
        }

    private fun chooseSubtitles(
        choices: List<SeriesTrackChoice>,
        candidates: List<MediaStream> = subtitles,
        playback: ItemPlayback? = null,
    ) = streamChoiceService.chooseSubtitleStream("eng", candidates, playback, choices, prefs)

    @Test
    fun `Test series disabled`() =
        runTest {
            val result = chooseSubtitles(listOf(series.copy(activation = ActivationFlag.DISABLED)))
            assertNull(result.stream)
        }

    @Test
    fun `Test series only forced`() =
        runTest {
            val mockServerRepository =
                mockServerRepo(
                    audioLang = "eng",
                    subtitleLang = "eng",
                    subtitleMode = SubtitlePlaybackMode.NONE,
                )
            val streamChoiceService =
                StreamChoiceService(mockServerRepository, mockSeriesTrackChoiceDao)

            val result =
                streamChoiceService.chooseSubtitleStream(
                    audioStreamLang = "eng",
                    itemPlayback = null,
                    prefs =
                        UserPreferences(
                            AppPreferences.getDefaultInstance(),
                            JellyfinUserPreferences(),
                        ),
                    candidates =
                        listOf(
                            subtitle(0, "eng", forced = true),
                            subtitle(1, "eng", forced = false),
                        ),
                    stc = listOf(series.copy(activation = ActivationFlag.ONLY_FORCED)),
                )
            assertNotNull(result.stream)
            assertEquals(0, result.stream!!.index)
            assertTrue(result.reason is StreamChoiceReason.Series)
        }

    @Test
    fun `Test series disabled with season`() =
        runTest {
            val result = chooseSubtitles(disabled)
            assertNull(result.stream)
            assertTrue(result.reason is StreamChoiceReason.Series)
        }

    @Test
    fun `Test item playback overrides STC for subtitles`() =
        runTest {
            val playback = ItemPlayback(userId = user.rowId, itemId = UUID.randomUUID(), subtitleIndex = 1)
            val result = chooseSubtitles(disabled, playback = playback)
            assertNotNull(result.stream)
            assertEquals(1, result.stream!!.index)
            assertTrue(result.reason is StreamChoiceReason.Item)
        }

    @Test
    fun `Test item playback overrides STC for audio`() =
        runTest {
            val result =
                streamChoiceService.chooseAudioStream(
                    itemPlayback = ItemPlayback(userId = user.rowId, itemId = UUID.randomUUID(), audioIndex = 1),
                    prefs = prefs,
                    candidates = audioTracks,
                    stc =
                        listOf(
                            series.copy(type = SeriesTrackChoiceType.AUDIO, language = "eng"),
                            season.copy(type = SeriesTrackChoiceType.AUDIO, language = "eng"),
                        ),
                )
            assertNotNull(result.stream)
            assertEquals(1, result.stream!!.index)
            assertTrue(result.reason is StreamChoiceReason.Item)
        }

    @Test
    fun `Test season STC doesn't apply but series STC does - subtitle`() =
        runTest {
            val playback = ItemPlayback(userId = user.rowId, itemId = UUID.randomUUID(), audioIndex = 1)
            val choices = listOf(season.copy(activation = ActivationFlag.ONLY_FORCED), series.copy(language = "spa"))
            val result = chooseSubtitles(choices, playback = playback)
            assertNotNull(result.stream)
            assertEquals(1, result.stream!!.index)
            assertTrue(result.reason is StreamChoiceReason.Series)
        }

    private val audioFallback =
        listOf(
            season.copy(type = SeriesTrackChoiceType.AUDIO, activation = ActivationFlag.ONLY_FORCED),
            series.copy(type = SeriesTrackChoiceType.AUDIO, language = "spa"),
        )

    @Test
    fun `Test season STC doesn't apply but series STC does - audio`() =
        runTest {
            val result = streamChoiceService.chooseAudioStream(audioTracks, null, audioFallback, prefs)
            assertNotNull(result.stream)
            assertEquals(1, result.stream!!.index)
            assertTrue(result.reason is StreamChoiceReason.Series)
        }

    @Test
    fun `the subtitle selector also handles the original mixed track fixture`() =
        runTest {
            val result = chooseSubtitles(audioFallback, audioTracks)
            assertNotNull(result.stream)
            assertEquals(1, result.stream!!.index)
            assertTrue(result.reason is StreamChoiceReason.Series)
        }

    private fun assertSeasonTrack(expected: Int, choices: List<SeriesTrackChoice>, vararg candidates: MediaStream) {
        val result = chooseSubtitles(choices, candidates.toList())
        assertNotNull(result.stream)
        assertEquals(expected, result.stream!!.index)
        assertTrue(result.reason is StreamChoiceReason.Season)
    }

    @Test
    fun `Test STC has forced flag`() =
        runTest {
            val stc = listOf(season.copy(trackFlags = listOf(TrackFlag.FORCED).calculateFlag()))
            assertSeasonTrack(0, stc, subtitle(0, "eng", default = true, forced = true), subtitle(1, "spa"))
            val regular = listOf(subtitle(0, "eng", default = false, forced = false), subtitle(1, "spa"))
            assertNull(chooseSubtitles(stc, regular).stream)
        }

    @Test
    fun `Test prefer SDH`() =
        runTest {
            val stc = listOf(season.copy(trackFlags = listOf(TrackFlag.SDH).calculateFlag()))
            val forced = subtitle(0, "eng", default = true, forced = true)
            val regular = subtitle(1, "eng", default = false, forced = false, sdh = false)
            val sdh = subtitle(2, "eng", default = false, forced = false, sdh = true)
            assertSeasonTrack(2, stc, forced, regular, sdh)
            assertSeasonTrack(1, stc, forced, regular)
        }

    @Test
    fun `Test prefer default track with no other flags`() =
        runTest {
            for (index in 0..1) {
                assertSeasonTrack(
                    index,
                    listOf(season),
                    subtitle(0, "eng", default = index == 0, forced = false),
                    subtitle(1, "eng", default = index == 1, forced = false),
                )
            }
        }
}
