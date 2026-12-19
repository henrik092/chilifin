package com.github.damontecres.wholphin.ui.playback

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.github.damontecres.wholphin.data.ItemPlaybackDao
import com.github.damontecres.wholphin.data.ItemPlaybackRepository
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.ItemPlayback
import com.github.damontecres.wholphin.data.model.TrackIndex
import com.github.damontecres.wholphin.data.model.JellyfinServer
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.data.model.Playlist
import com.github.damontecres.wholphin.data.model.PlaylistItem
import com.github.damontecres.wholphin.data.model.SeriesTrackChoiceType
import com.github.damontecres.wholphin.data.model.ServerUserConfig
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.PlaybackPreferences
import com.github.damontecres.wholphin.preferences.ShowNextUpWhen
import com.github.damontecres.wholphin.preferences.SkipSegmentBehavior
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.preferences.updatePlaybackPreferences
import com.github.damontecres.wholphin.services.DatePlayedService
import com.github.damontecres.wholphin.services.DeviceProfileService
import com.github.damontecres.wholphin.services.ImageUrlService
import com.github.damontecres.wholphin.services.MusicService
import com.github.damontecres.wholphin.services.NavigationManager
import com.github.damontecres.wholphin.services.PlayerCreation
import com.github.damontecres.wholphin.services.PlayerFactory
import com.github.damontecres.wholphin.services.PlaylistCreationResult
import com.github.damontecres.wholphin.services.PlaylistCreator
import com.github.damontecres.wholphin.services.RefreshRateService
import com.github.damontecres.wholphin.services.ScreensaverService
import com.github.damontecres.wholphin.services.StreamChoiceReason
import com.github.damontecres.wholphin.services.StreamChoiceResult
import com.github.damontecres.wholphin.services.StreamChoiceService
import com.github.damontecres.wholphin.services.UserPreferencesService
import com.github.damontecres.wholphin.test.TestTracks
import com.github.damontecres.wholphin.test.episode
import com.github.damontecres.wholphin.test.movie
import com.github.damontecres.wholphin.test.playlist
import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.ui.successQueryResult
import com.github.damontecres.wholphin.ui.successResponse
import com.github.damontecres.wholphin.util.LoadingState
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.configure
import com.github.damontecres.wholphin.util.reset
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.mediaInfoApi
import org.jellyfin.sdk.api.client.extensions.mediaSegmentsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.client.extensions.videosApi
import org.jellyfin.sdk.api.operations.MediaInfoApi
import org.jellyfin.sdk.api.operations.MediaSegmentsApi
import org.jellyfin.sdk.api.operations.UserLibraryApi
import org.jellyfin.sdk.api.operations.VideosApi
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.UUID
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.jellyfin.sdk.model.api.MediaSegmentDto
import org.jellyfin.sdk.model.api.MediaSegmentDtoQueryResult
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlaybackInfoDto
import org.jellyfin.sdk.model.api.PlaybackInfoResponse
import org.jellyfin.sdk.model.extensions.inWholeTicks
import org.jellyfin.sdk.model.extensions.ticks
import org.junit.After
import org.junit.Assert
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [30])
class PlaybackViewModelTests {
    private val testDispatcher = StandardTestDispatcher()

    private val mockContext = mockk<Context>(relaxed = true)
    private val mockApi = mockk<ApiClient>(relaxed = true)
    private val mockNavigationManager = mockk<NavigationManager>(relaxed = true)
    private val mockPlaylistCreator = mockk<PlaylistCreator>(relaxed = true)
    private val mockItemPlaybackDao = mockk<ItemPlaybackDao>(relaxed = true)
    private val mockServerRepository = mockk<ServerRepository>(relaxed = true)
    private val mockItemPlaybackRepository = mockk<ItemPlaybackRepository>(relaxed = true)
    private val mockPlayerFactory = mockk<PlayerFactory>()
    private val mockDatePlayedService = mockk<DatePlayedService>(relaxed = true)
    private val mockDeviceInfo = mockk<DeviceInfo>(relaxed = true)
    private val mockDeviceProfileService = mockk<DeviceProfileService>(relaxed = true)
    private val mockRefreshRateService = mockk<RefreshRateService>(relaxed = true)
    private val mockStreamChoiceService = mockk<StreamChoiceService>(relaxed = true)
    private val mockUserPreferencesService = mockk<UserPreferencesService>(relaxed = true)
    private val mockImageUrlService = mockk<ImageUrlService>(relaxed = true)
    private val mockScreensaverService = mockk<ScreensaverService>(relaxed = true)
    private val mockMusicService = mockk<MusicService>(relaxed = true)

    private val mockUserLibraryApi = mockk<UserLibraryApi>()
    private val mockMediaInfoApi = mockk<MediaInfoApi>()
    private val mockVideosApi = mockk<VideosApi>()
    private val mockMediaSegmentsApi = mockk<MediaSegmentsApi>()
    private val mockPlayer = mockk<Player>(relaxed = true)

    fun create(destination: Destination): PlaybackViewModel =
        PlaybackViewModel(
            context = mockContext,
            api = mockApi,
            navigationManager = mockNavigationManager,
            playlistCreator = mockPlaylistCreator,
            itemPlaybackDao = mockItemPlaybackDao,
            serverRepository = mockServerRepository,
            itemPlaybackRepository = mockItemPlaybackRepository,
            playerFactory = mockPlayerFactory,
            datePlayedService = mockDatePlayedService,
            deviceInfo = mockDeviceInfo,
            deviceProfileService = mockDeviceProfileService,
            refreshRateService = mockRefreshRateService,
            streamChoiceService = mockStreamChoiceService,
            userPreferencesService = mockUserPreferencesService,
            imageUrlService = mockImageUrlService,
            screensaverService = mockScreensaverService,
            musicService = mockMusicService,
            destination = destination,
        )

    private fun setupPreferences(block: PlaybackPreferences.Builder.() -> Unit) {
        val appPrefs = AppPreferences.getDefaultInstance().updatePlaybackPreferences(block)
        val prefs = UserPreferences(appPrefs, null)
        coEvery { mockUserPreferencesService.getCurrent() } returns prefs
        every { mockUserPreferencesService.forCurrentSession() } returns kotlinx.coroutines.flow.flowOf(prefs)
    }

    private val serverId = UUID.randomUUID()
    private val userId = UUID.randomUUID()
    private val server =
        JellyfinServer(serverId, "test server", "http://localhost:8096", "10.11.11")
    private val user =
        JellyfinUser(
            rowId = 1,
            id = userId,
            serverId = serverId,
            name = "test-user",
            accessToken = "token",
            pin = "1234",
        )
    private val userDto =
        ServerUserConfig(
            id = userId,
            name = "test-user",
        )

    private val mediaSource =
        TestTracks
            .Builder()
            .addVideo()
            .addAudio()
            .addSubtitle()
            .buildMediaSourceInfo()

    private val playSessionId = "playsessionid12345"
    private val videoStreamUrl = "http://localhost:8096/video/stream"

    @OptIn(ExperimentalCoroutinesApi::class)
    @Before
    fun setUp() {
        WholphinDispatchers.configure(testDispatcher)
        // The player builds a profile from this protobuf, including temporary resolution limits.
        setupPreferences { cinemaMode = false }

        every { mockApi.userLibraryApi } returns mockUserLibraryApi
        every { mockApi.mediaInfoApi } returns mockMediaInfoApi
        every { mockApi.videosApi } returns mockVideosApi
        every { mockApi.mediaSegmentsApi } returns mockMediaSegmentsApi

        coEvery { mockMediaInfoApi.getPostedPlaybackInfo(any(), any()) } returns
            successResponse(
                PlaybackInfoResponse(
                    mediaSources = listOf(mediaSource),
                    playSessionId = playSessionId,
                ),
            )

        every {
            mockVideosApi.getVideoStreamUrl(
                itemId = any(),
                mediaSourceId = mediaSource.id,
                static = true,
                tag = mediaSource.eTag,
                playSessionId = playSessionId,
            )
        } returns videoStreamUrl

        coEvery { mockServerRepository.currentUser } returns user
        coEvery { mockServerRepository.currentUserDto } returns userDto

        coEvery { mockItemPlaybackDao.getItem(user, any()) } returns null
        coEvery { mockStreamChoiceService.chooseSource(any(), any()) } returns mediaSource
        coEvery {
            mockStreamChoiceService.getSeriesTrackChoices(
                any<BaseItemDto>(),
                any<SeriesTrackChoiceType>(),
            )
        } returns emptyList()
        coEvery { mockPlayerFactory.createVideoPlayer(any(), any()) } returns
            PlayerCreation(mockPlayer)
        every { mockPlayerFactory.createMediaSession(any()) } returns mockk(relaxed = true)

        coEvery {
            mockStreamChoiceService.chooseAudioStream(
                source = mediaSource,
                any(),
                any(),
                any(),
                any(),
            )
        } returns
            StreamChoiceResult(
                mediaSource.mediaStreams!!.first { it.type == MediaStreamType.AUDIO },
                StreamChoiceReason.Unknown,
            )

        coEvery {
            mockStreamChoiceService.chooseSubtitleStream(
                item = any(),
                source = mediaSource,
                audioStream = any(),
                itemPlayback = any(),
                stc = any(),
                prefs = any(),
            )
        } returns
            StreamChoiceResult(
                mediaSource.mediaStreams!!.first { it.type == MediaStreamType.SUBTITLE },
                StreamChoiceReason.Unknown,
            )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @After
    fun tearDown() {
        WholphinDispatchers.reset()
    }

    // Test data
    val playlist = playlist()
    val movie = movie(name = "Test Movie 1")
    val movie2 = movie(name = "Test Movie 2")
    val movie3 = movie(name = "Test Movie 3")
    val intro = movie(name = "Test Intro")
    val playlistItems =
        Playlist.fromMedia(listOf(BaseItem(movie), BaseItem(movie2), BaseItem(movie3)))
    val introSegmentMovie2 =
        MediaSegmentDto(
            id = UUID.randomUUID(),
            itemId = movie2.id,
            type = MediaSegmentType.INTRO,
            startTicks = 5.seconds.inWholeTicks,
            endTicks = 10.seconds.inWholeTicks,
        )
    val segments =
        MediaSegmentDtoQueryResult(
            items = listOf(introSegmentMovie2),
            totalRecordCount = 1,
            startIndex = 0,
        )
    // END test data

    /**
     * Create the [PlaybackViewModel] and wait for its init job to complete
     *
     * Throws an exception if the job throws one
     */
    @OptIn(InternalCoroutinesApi::class)
    private suspend fun TestScope.createViewModel(destination: Destination): PlaybackViewModel {
        val viewModel = create(destination)
        testScheduler.advanceUntilIdle()
        viewModel.initJob.join()
        viewModel.initJob
            .getCancellationException()
            .cause
            ?.let { throw it }
        return viewModel
    }

    @Test
    fun `Direct play includes the opened live stream ID`() =
        runTest(testDispatcher) {
            setupPreferences { cinemaMode = false }
            val liveStreamId = "opened-live-stream"
            val liveSource = mediaSource.copy(liveStreamId = liveStreamId)
            coEvery { mockUserLibraryApi.getItem(movie.id) } returns successResponse(movie)
            coEvery { mockMediaInfoApi.getPostedPlaybackInfo(any(), any()) } returns
                successResponse(
                    PlaybackInfoResponse(
                        mediaSources = listOf(liveSource),
                        playSessionId = playSessionId,
                    ),
                )
            every {
                mockVideosApi.getVideoStreamUrl(
                    itemId = movie.id,
                    mediaSourceId = liveSource.id,
                    liveStreamId = liveSource.liveStreamId,
                    static = true,
                    tag = liveSource.eTag,
                    playSessionId = playSessionId,
                )
            } returns videoStreamUrl

            createViewModel(Destination.Playback(movie.id, 0L))

            val mediaItem = slot<MediaItem>()
            verify(exactly = 1) { mockPlayer.setMediaItem(capture(mediaItem), any<Long>()) }
            val playbackUri = mediaItem.captured.localConfiguration?.uri
            Assert.assertEquals(videoStreamUrl, playbackUri.toString())
            verify(exactly = 1) {
                mockVideosApi.getVideoStreamUrl(
                    itemId = movie.id,
                    mediaSourceId = liveSource.id,
                    liveStreamId = liveStreamId,
                    static = true,
                    tag = liveSource.eTag,
                    playSessionId = playSessionId,
                )
            }
        }

    private suspend fun TestScope.startMovie(movie: BaseItemDto, vararg intros: BaseItemDto): PlaybackViewModel {
        setupPreferences { cinemaMode = intros.isNotEmpty() }
        coEvery { mockUserLibraryApi.getItem(movie.id) } returns successResponse(movie)
        if (intros.isNotEmpty()) {
            coEvery { mockUserLibraryApi.getIntros(movie.id, any()) } returns successQueryResult(intros.toList())
        }
        val model = createViewModel(Destination.Playback(movie.id, 0L))
        val mediaItem = slot<MediaItem>()
        verify(exactly = 1) { mockPlayer.setMediaItem(capture(mediaItem), any<Long>()) }
        Assert.assertEquals((intros.firstOrNull() ?: movie).id.toString(), mediaItem.captured.mediaId)
        Assert.assertEquals(LoadingState.Success, model.state.value.loading)
        Assert.assertEquals(mediaSource.id, model.state.value.currentMediaInfo.sourceId)
        return model
    }

    @Test
    fun `Play intro first`() =
        runTest(testDispatcher) {
            startMovie(movie, intro)
        }

    @Test
    fun `Play two intros first`() =
        runTest(testDispatcher) {
            val first = movie()
            val second = movie()
            val model = startMovie(movie(), first, second)
            Assert.assertEquals(listOf(first.id, second.id), model.state.value.playlist.items.map { it.id })
        }

    @Test
    fun `Don't play intro`() =
        runTest(testDispatcher) {
            startMovie(movie())
            coVerify(exactly = 0) { mockUserLibraryApi.getIntros(any(), any()) }
        }

    private fun setupForPlaylist(
        items: Playlist = playlistItems,
        startIndex: Int = 0,
    ) {
        coEvery { mockUserLibraryApi.getItem(playlist.id, any()) } returns
            successResponse(playlist)
        coEvery {
            mockPlaylistCreator.createFrom(
                item = playlist,
                startIndex = startIndex,
                sortAndDirection = any(),
                shuffled = any(),
                recursive = any(),
                filter = any(),
            )
        } returns PlaylistCreationResult.Success(items)
    }

    @Test
    fun `next episode keeps a saved resume position even when the previous item is still playing`() =
        runTest(testDispatcher) {
            val next = episode(seriesId = UUID.randomUUID())
            val data =
                UserItemDataDto(
                    played = false,
                    playbackPositionTicks = 1_200_000_000L,
                    playCount = 0,
                    isFavorite = false,
                    key = next.id.toString(),
                    itemId = next.id,
                )
            setupForPlaylist(Playlist.fromMedia(listOf(BaseItem(movie), BaseItem(next.copy(userData = data)))))
            val viewModel = createViewModel(Destination.PlaybackList(playlist.id))
            every { mockPlayer.playbackState } returns Player.STATE_READY
            every { mockPlayer.currentPosition } returns 275_000L
            viewModel.playNextUp()
            testScheduler.advanceUntilIdle()
            verify { mockPlayer.setMediaItem(match { it.mediaId == next.id.toString() }, 120_000L) }
        }

    @Test
    fun `changing bitrate resumes from the position at handoff`() =
        runTest(testDispatcher) {
            setupForPlaylist()
            val viewModel = createViewModel(Destination.PlaybackList(playlist.id))
            every { mockPlayer.playbackState } returns Player.STATE_READY
            every { mockPlayer.currentPosition } returns 183_000L
            val playback = requireNotNull(viewModel.state.value.currentPlayback)
            viewModel.changeStreams(
                item = playback.item,
                sourceId = playback.mediaSourceInfo.id,
                audioIndex = playback.audioIndex,
                subtitleIndex = playback.subtitleIndex,
                positionMs = 180_000L,
                maxBitrate = 3_000_000L,
            )
            testScheduler.advanceUntilIdle()
            verify { mockPlayer.setMediaItem(match { it.mediaId == movie.id.toString() }, 183_000L) }
        }

    @Test
    fun `a newer resolution and bitrate win over a delayed reply without resuming paused video`() =
        runTest(testDispatcher) {
            setupForPlaylist()
            val viewModel = createViewModel(Destination.PlaybackList(playlist.id))
            every { mockPlayer.playbackState } returns Player.STATE_READY
            every { mockPlayer.currentPosition } returns 17_000L
            every { mockPlayer.playWhenReady } returns false
            coEvery { mockStreamChoiceService.resolveSubtitleIndex(any(), any(), any(), any(), any()) } answers { arg<Int>(3) }
            val blocked = CompletableDeferred<Unit>()
            val requests = mutableListOf<PlaybackInfoDto>()
            coEvery { mockMediaInfoApi.getPostedPlaybackInfo(any(), capture(requests)) } coAnswers {
                val id = "selection-${requests.size}"
                if (requests.size == 1) withContext(NonCancellable) { blocked.await() }
                successResponse(PlaybackInfoResponse(mediaSources = listOf(mediaSource), playSessionId = id))
            }
            every {
                mockVideosApi.getVideoStreamUrl(
                    itemId = any(), mediaSourceId = mediaSource.id, static = true, tag = mediaSource.eTag, playSessionId = any(),
                )
            } returns videoStreamUrl
            val start = requireNotNull(viewModel.state.value.currentPlayback)
            viewModel.changeMaxHeight(720)
            testScheduler.runCurrent()
            Assert.assertEquals(1, requests.size)
            viewModel.changeMaxBitrate(4_000_000L)
            testScheduler.runCurrent()
            val selected = viewModel.state.value
            Assert.assertEquals(720, selected.maxHeight)
            coVerify {
                mockDeviceProfileService.getOrCreateDeviceProfile(
                    match { it.playbackPreferences.overrides.maxResolution == 720 },
                    any(),
                )
            }
            Assert.assertEquals(4_000_000L, selected.maxBitrate)
            Assert.assertEquals(start.audioIndex, requests.last().audioStreamIndex)
            Assert.assertEquals(start.subtitleIndex, requests.last().subtitleStreamIndex)
            Assert.assertEquals(start.mediaSourceInfo.id, requests.last().mediaSourceId)
            Assert.assertEquals(4_000_000, requests.last().maxStreamingBitrate)
            Assert.assertNull(selected.pendingSelection)
            blocked.complete(Unit)
            testScheduler.advanceUntilIdle()
            Assert.assertEquals("selection-2", viewModel.state.value.currentPlayback?.playSessionId)
            Assert.assertEquals(4_000_000L, viewModel.state.value.maxBitrate)
            verify(exactly = 1) { mockPlayer.setMediaItem(any(), 17_000L) }
            verify(exactly = 1) { mockPlayer.play() }
        }

    @Test
    fun `a player error keeps the latest tracks and quality and only forced follows the new audio`() =
        runTest(testDispatcher) {
            setupForPlaylist()
            val source = TestTracks.Builder().addVideo().addAudio(2).addSubtitle(2).buildMediaSourceInfo()
            coEvery { mockStreamChoiceService.chooseSource(any(), any()) } returns source
            coEvery { mockMediaInfoApi.getPostedPlaybackInfo(any(), any()) } returns
                successResponse(PlaybackInfoResponse(mediaSources = listOf(source), playSessionId = playSessionId))
            every {
                mockVideosApi.getVideoStreamUrl(
                    itemId = any(), mediaSourceId = source.id, static = true, tag = source.eTag, playSessionId = any(),
                )
            } returns videoStreamUrl
            val viewModel = createViewModel(Destination.PlaybackList(playlist.id))
            every { mockPlayer.playbackState } returns Player.STATE_READY
            every { mockPlayer.currentPosition } returns 17_000L
            every { mockPlayer.playWhenReady } returns false
            val choices = mutableListOf<Pair<MediaStreamType, Int>>()
            coEvery { mockItemPlaybackRepository.saveTrackSelection(any(), any(), any(), any()) } coAnswers {
                val type = arg<MediaStreamType>(3)
                val index = arg<Int>(2)
                val old = arg<ItemPlayback?>(1) ?: ItemPlayback(userId = user.rowId, itemId = movie.id)
                choices += type to index
                if (type == MediaStreamType.AUDIO) old.copy(audioIndex = index) else old.copy(subtitleIndex = index)
            }
            coEvery { mockStreamChoiceService.resolveSubtitleIndex(any(), any(), any(), any(), any()) } answers {
                if (arg<Int>(3) == TrackIndex.ONLY_FORCED) {
                    if (arg<Int>(1) == 1) 3 else 4
                } else {
                    arg<Int>(3)
                }
            }
            val requests = mutableListOf<PlaybackInfoDto>()
            coEvery { mockMediaInfoApi.getPostedPlaybackInfo(any(), capture(requests)) } returns
                successResponse(PlaybackInfoResponse(mediaSources = listOf(source), playSessionId = playSessionId))
            viewModel.changeMaxHeight(720)
            viewModel.changeAudioStream(2)
            viewModel.changeSubtitleStream(TrackIndex.ONLY_FORCED)
            viewModel.onPlayerError(PlaybackException("Synthetic failure", null, PlaybackException.ERROR_CODE_DECODING_FAILED))
            viewModel.changeMaxBitrate(4_000_000L)
            testScheduler.advanceUntilIdle()
            Assert.assertEquals(listOf(MediaStreamType.AUDIO to 2, MediaStreamType.SUBTITLE to TrackIndex.ONLY_FORCED), choices)
            val retry = requests.single()
            Assert.assertEquals(2, retry.audioStreamIndex)
            Assert.assertEquals(4, retry.subtitleStreamIndex)
            Assert.assertEquals(4_000_000, retry.maxStreamingBitrate)
            Assert.assertEquals(false, retry.enableDirectPlay)
            Assert.assertEquals(false, retry.enableDirectStream)
            Assert.assertEquals(720, viewModel.state.value.maxHeight)
            Assert.assertEquals(TrackIndex.ONLY_FORCED, viewModel.state.value.selectedSubtitle)
            Assert.assertEquals(4, viewModel.state.value.currentPlayback?.subtitleIndex)
            viewModel.changeAudioStream(1)
            viewModel.changeMaxHeight(360)
            testScheduler.advanceUntilIdle()
            Assert.assertEquals(3, requests.last().subtitleStreamIndex)
            Assert.assertEquals(TrackIndex.ONLY_FORCED, viewModel.state.value.selectedSubtitle)
            Assert.assertEquals(1, viewModel.state.value.currentPlayback?.audioIndex)
            verify(exactly = 1) { mockPlayer.play() }
        }

    private suspend fun TestScope.startPlaylist(
        preferences: (PlaybackPreferences.Builder.() -> Unit)? = null,
    ): PlaybackViewModel {
        setupForPlaylist()
        if (preferences != null) setupPreferences(preferences)
        val model = createViewModel(Destination.PlaybackList(playlist.id))
        val state = model.state.value
        Assert.assertEquals(playlistItems.items, state.playlist.items)
        Assert.assertEquals(0, state.playlistIndex)
        Assert.assertNull(state.nextUp)
        return model
    }

    private fun assertPlayed(vararg expected: BaseItemDto) {
        val played = mutableListOf<MediaItem>()
        verify(exactly = expected.size) { mockPlayer.setMediaItem(capture(played), any<Long>()) }
        Assert.assertEquals(expected.map { it.id.toString() }, played.map { it.mediaId })
    }

    @Test
    fun `Play next up`() =
        runTest(testDispatcher) {
            val viewModel = startPlaylist()

            viewModel.playNextUp()
            testScheduler.advanceUntilIdle()

            viewModel.state.value.also { state ->
                Assert.assertEquals(1, state.playlistIndex)
            }

            assertPlayed(movie, movie2)
        }

    @Test
    fun `Play previous`() =
        runTest(testDispatcher) {
            val viewModel = startPlaylist()

            viewModel.playNextUp()
            testScheduler.advanceUntilIdle()
            viewModel.playNextUp()
            testScheduler.advanceUntilIdle()

            viewModel.state.value.also { state ->
                Assert.assertEquals(2, state.playlistIndex)
            }

            viewModel.playPrevious()
            testScheduler.advanceUntilIdle()

            viewModel.state.value.also { state ->
                Assert.assertEquals(1, state.playlistIndex)
            }

            assertPlayed(movie, movie2, movie3, movie2)
        }

    @OptIn(InternalCoroutinesApi::class)
    @Test
    fun `Show next up at end of playback`() =
        runTest(testDispatcher) {
            val viewModel = startPlaylist { showNextUpWhen = ShowNextUpWhen.END_OF_PLAYBACK }

            viewModel.onPlaybackStateChanged(Player.STATE_ENDED)
            testScheduler.advanceUntilIdle()

            viewModel.state.value.also { state ->
                Assert.assertEquals(movie2, state.nextUp?.data)
                Assert.assertTrue(state.endCard)
            }
            viewModel.onPlaybackStateChanged(Player.STATE_READY)
            testScheduler.advanceUntilIdle()
            Assert.assertNull(viewModel.state.value.nextUp)
            Assert.assertFalse(viewModel.state.value.endCard)

            // Seeking can race the coroutine that was about to present the end card.
            viewModel.onPlaybackStateChanged(Player.STATE_ENDED)
            viewModel.onPlaybackStateChanged(Player.STATE_BUFFERING)
            testScheduler.advanceUntilIdle()
            Assert.assertNull(viewModel.state.value.nextUp)
        }

    private fun nextUpDisabled(autoplay: Boolean, expectedBackCalls: Int) =
        runTest(testDispatcher) {
            val viewModel = startPlaylist {
                showNextUpWhen = ShowNextUpWhen.NEXT_UP_NEVER
                autoPlayNext = autoplay
            }
            viewModel.onPlaybackStateChanged(Player.STATE_ENDED)
            testScheduler.advanceUntilIdle()
            Assert.assertNull(viewModel.state.value.nextUp)
            Assert.assertTrue(viewModel.state.value.hasNext)
            verify(exactly = expectedBackCalls) { mockNavigationManager.goBack() }
        }

    @Test
    fun `Show next up never with automatic play`() = nextUpDisabled(autoplay = true, expectedBackCalls = 0)

    @Test
    fun `Show next up never without automatic play`() = nextUpDisabled(autoplay = false, expectedBackCalls = 1)

    @Test
    fun `Playback ends with no next up`() =
        runTest(testDispatcher) {
            val viewModel = startPlaylist {
                showNextUpWhen = ShowNextUpWhen.END_OF_PLAYBACK
                autoPlayNext = false
            }
            viewModel.playNextUp()
            viewModel.playNextUp()
            testScheduler.advanceUntilIdle()

            viewModel.onPlaybackStateChanged(Player.STATE_ENDED)
            testScheduler.advanceUntilIdle()

            viewModel.state.value.also { state ->
                Assert.assertNull(state.nextUp)
                Assert.assertFalse(state.hasNext)
            }
            verify(exactly = 1) { mockNavigationManager.goBack() }
        }

    @Test
    fun `Intro playback ends always play next`() =
        runTest(testDispatcher) {
            setupPreferences {
                cinemaMode = true
                showNextUpWhen = ShowNextUpWhen.NEXT_UP_NEVER
                autoPlayNext = false
            }
            setupForPlaylist()
            coEvery { mockUserLibraryApi.getItem(movie.id) } returns successResponse(movie)
            coEvery { mockUserLibraryApi.getIntros(movie.id, any()) } returns
                successQueryResult(listOf(intro))

            val viewModel = createViewModel(Destination.PlaybackList(playlist.id))

            viewModel.state.value.also { state ->
                Assert.assertEquals(
                    listOf(PlaylistItem.Intro(BaseItem(intro))) + playlistItems.items,
                    state.playlist.items,
                )
                Assert.assertEquals(0, state.playlistIndex)
                Assert.assertNull(state.nextUp)
            }

            viewModel.onPlaybackStateChanged(Player.STATE_ENDED)
            testScheduler.advanceUntilIdle()

            viewModel.state.value.also { state ->
                Assert.assertEquals(1, state.playlistIndex)
                Assert.assertNull(state.nextUp)
            }
            verify(exactly = 0) { mockNavigationManager.goBack() }

            assertPlayed(intro, movie)
        }

    @Test
    fun `Next up during credits hides after seeking back and stays hidden after Back`() =
        runTest(testDispatcher, timeout = 8.seconds) {
            // ChiliFin: "During end credits" uses the rule shared with the PC and the browser (NextUpTiming)
            setupForPlaylist()
            setupPreferences {
                showNextUpWhen = ShowNextUpWhen.DURING_CREDITS
                skipOutros = SkipSegmentBehavior.IGNORE
            }
            val outro =
                MediaSegmentDto(
                    id = UUID.randomUUID(),
                    itemId = movie2.id,
                    type = MediaSegmentType.OUTRO,
                    startTicks = 20.seconds.inWholeTicks,
                    endTicks = 30.seconds.inWholeTicks,
                )
            coEvery { mockMediaSegmentsApi.getItemSegments(movie.id) } returns
                successResponse(MediaSegmentDtoQueryResult(emptyList(), 0, 0))
            coEvery { mockMediaSegmentsApi.getItemSegments(movie2.id) } returns
                successResponse(MediaSegmentDtoQueryResult(listOf(outro), 1, 0))

            val viewModel = createViewModel(Destination.PlaybackList(playlist.id))
            var position = 5.seconds.inWholeMilliseconds
            every { mockPlayer.currentPosition } answers { position }

            try {
                viewModel.playNextUp()
                testScheduler.advanceTimeBy(1000.milliseconds)
                Assert.assertNull(viewModel.state.value.nextUp)

                // The credits start: the card appears, also with "Ignore" for the outro button
                position = 21.seconds.inWholeMilliseconds
                testScheduler.advanceTimeBy(1000.milliseconds)
                Assert.assertEquals(movie3, viewModel.state.value.nextUp?.data)

                // After the outro segment (post-credits scene) the card stays
                position = 31.seconds.inWholeMilliseconds
                testScheduler.advanceTimeBy(1000.milliseconds)
                Assert.assertEquals(movie3, viewModel.state.value.nextUp?.data)

                // Seeking back before the credits hides it, reaching them again shows it again
                position = 10.seconds.inWholeMilliseconds
                testScheduler.advanceTimeBy(1000.milliseconds)
                Assert.assertNull(viewModel.state.value.nextUp)
                position = 22.seconds.inWholeMilliseconds
                testScheduler.advanceTimeBy(1000.milliseconds)
                Assert.assertEquals(movie3, viewModel.state.value.nextUp?.data)

                // Back closes it for the rest of the credits; the end of playback shows it again
                viewModel.cancelUpNextEpisode()
                testScheduler.advanceTimeBy(1000.milliseconds)
                Assert.assertNull(viewModel.state.value.nextUp)
                position = 10.seconds.inWholeMilliseconds
                testScheduler.advanceTimeBy(1000.milliseconds)
                position = 25.seconds.inWholeMilliseconds
                testScheduler.advanceTimeBy(1000.milliseconds)
                Assert.assertNull(viewModel.state.value.nextUp)
                verify(exactly = 0) { mockPlayer.seekTo(any()) }
            } finally {
                viewModel.segmentJob?.cancel()
            }
        }

    @Test
    fun `a credits pause while buffering cancels only this title when going next and back`() =
        runTest(testDispatcher, timeout = 8.seconds) {
            setupForPlaylist()
            setupPreferences { showNextUpWhen = ShowNextUpWhen.DURING_CREDITS }
            val credits = introSegmentMovie2.copy(type = MediaSegmentType.OUTRO)
            coEvery { mockMediaSegmentsApi.getItemSegments(movie2.id) } returns
                successResponse(MediaSegmentDtoQueryResult(listOf(credits), 1, 0))
            for (other in listOf(movie, movie3)) {
                coEvery { mockMediaSegmentsApi.getItemSegments(other.id) } returns
                    successResponse(MediaSegmentDtoQueryResult(emptyList(), 0, 0))
            }
            val viewModel = createViewModel(Destination.PlaybackList(playlist.id))
            every { mockPlayer.currentPosition } returns 6.seconds.inWholeMilliseconds
            every { mockPlayer.playbackState } returns Player.STATE_BUFFERING
            every { mockPlayer.playWhenReady } returns false
            try {
                for (target in listOf(2, 0)) {
                    if (target == 2) viewModel.playNextUp() else viewModel.playPrevious()
                    testScheduler.advanceTimeBy(1000.milliseconds)
                    Assert.assertEquals(movie3, viewModel.state.value.nextUp?.data)
                    Assert.assertTrue(viewModel.state.value.pausedDuringCredits)
                    if (target == 2) viewModel.playNextUp() else viewModel.playPrevious()
                    testScheduler.advanceTimeBy(1000.milliseconds)
                    Assert.assertEquals(target, viewModel.state.value.playlistIndex)
                    Assert.assertNull(viewModel.state.value.nextUp)
                    Assert.assertFalse(viewModel.state.value.pausedDuringCredits)
                    Assert.assertFalse(viewModel.state.value.endCard)
                }
            } finally {
                viewModel.segmentJob?.cancel()
            }
        }

    @Test
    fun playItemInPlaylist() =
        runTest(testDispatcher) {
            val viewModel = startPlaylist {}

            viewModel.playItemInPlaylist(2)
            testScheduler.advanceUntilIdle()

            viewModel.state.value.also { state ->
                Assert.assertEquals(2, state.playlistIndex)
                Assert.assertNull(state.nextUp)
            }
            assertPlayed(movie, movie3)
        }

    @Test
    fun `direct playlist playback visits each occurrence exactly once`() =
        runTest(testDispatcher) {
            val entries = listOf(movie, movie2, movie, movie3)
            setupForPlaylist(Playlist.fromMedia(entries.map { BaseItem(it) }))
            val viewModel = createViewModel(Destination.Playback(playlist.id, 0L))

            repeat(3) {
                viewModel.playNextUp()
                testScheduler.advanceUntilIdle()
            }

            assertPlayed(movie, movie2, movie, movie3)
            Assert.assertFalse(viewModel.state.value.hasNext)
        }

    @Test
    fun `starting at the second occurrence requests its index and plays the remaining entries`() =
        runTest(testDispatcher) {
            setupForPlaylist(Playlist.fromMedia(listOf(BaseItem(movie), BaseItem(movie3))), startIndex = 2)
            val viewModel = createViewModel(Destination.PlaybackList(playlist.id, startIndex = 2))
            viewModel.playNextUp()
            testScheduler.advanceUntilIdle()

            assertPlayed(movie, movie3)
            Assert.assertFalse(viewModel.state.value.hasNext)
        }

    @Test
    fun `queue selection keeps the second occurrence of a title and its successor`() =
        runTest(testDispatcher) {
            setupForPlaylist(Playlist.fromMedia(listOf(movie, movie2, movie, movie3).map { BaseItem(it) }))
            setupPreferences {}
            val viewModel = createViewModel(Destination.PlaybackList(playlist.id))
            viewModel.playItemInPlaylist(2)
            testScheduler.advanceUntilIdle()
            val state = viewModel.state.value
            Assert.assertEquals(2, state.playlistIndex)
            Assert.assertEquals(movie.id, state.currentPlayback?.item?.id)
            Assert.assertEquals(movie3.id, state.nextItem()?.id)
            Assert.assertEquals(listOf(movie3.id), state.upcomingItems.map { it.id })
        }

    private fun withIntroSegment(
        behavior: SkipSegmentBehavior,
        position: Duration,
        check: TestScope.(PlaybackViewModel) -> Unit,
    ) = runTest(testDispatcher, timeout = 8.seconds) {
        setupForPlaylist()
        setupPreferences { skipIntros = behavior }
        coEvery { mockMediaSegmentsApi.getItemSegments(movie.id) } returns
            successResponse(MediaSegmentDtoQueryResult(emptyList(), 0, 0))
        coEvery { mockMediaSegmentsApi.getItemSegments(movie2.id) } returns successResponse(segments)
        val model = createViewModel(Destination.PlaybackList(playlist.id))
        Assert.assertNull(model.state.value.currentSegment)
        every { mockPlayer.currentPosition } returns position.inWholeMilliseconds
        try {
            model.playNextUp()
            check(model)
        } finally {
            model.segmentJob?.cancel()
        }
    }

    @Test
    fun `Media segments auto skip`() =
        withIntroSegment(SkipSegmentBehavior.AUTO_SKIP, 5.5.seconds) { model ->
            testScheduler.advanceTimeBy(1500.milliseconds)
            val state = model.state.value
            Assert.assertEquals(introSegmentMovie2, state.currentSegment?.segment)
            Assert.assertTrue(state.currentSegment?.interacted == true)
            Assert.assertNull(state.offeredSegment)
            model.updateSegment(introSegmentMovie2.id, false)
            testScheduler.advanceTimeBy(600.milliseconds)
            verify(exactly = 1) { mockPlayer.seekTo(introSegmentMovie2.endTicks.ticks.inWholeMilliseconds + 1) }
        }

    @Test
    fun `a disabled preview cannot cover an overlapping intro`() =
        runTest(testDispatcher, timeout = 8.seconds) {
            setupForPlaylist()
            setupPreferences {
                skipPreviews = SkipSegmentBehavior.IGNORE
                skipIntros = SkipSegmentBehavior.ASK_TO_SKIP
            }
            val preview = introSegmentMovie2.copy(id = UUID.randomUUID(), type = MediaSegmentType.PREVIEW, startTicks = 0)
            val overlap = MediaSegmentDtoQueryResult(listOf(preview, introSegmentMovie2), 2, 0)
            coEvery { mockMediaSegmentsApi.getItemSegments(movie.id) } returns
                successResponse(MediaSegmentDtoQueryResult(emptyList(), 0, 0))
            coEvery { mockMediaSegmentsApi.getItemSegments(movie2.id) } returns successResponse(overlap)
            val viewModel = createViewModel(Destination.PlaybackList(playlist.id))
            every { mockPlayer.currentPosition } returns 5.5.seconds.inWholeMilliseconds
            try {
                viewModel.playNextUp()
                testScheduler.advanceTimeBy(1100.milliseconds)
                Assert.assertEquals(introSegmentMovie2, viewModel.state.value.offeredSegment?.segment)
                every { mockPlayer.currentPosition } returns 9.6.seconds.inWholeMilliseconds
                testScheduler.advanceTimeBy(600.milliseconds)
                Assert.assertNull(viewModel.state.value.offeredSegment)
            } finally {
                viewModel.segmentJob?.cancel()
            }
        }

    private fun withSkipPrompt(action: TestScope.(PlaybackViewModel) -> Unit = {}) =
        withIntroSegment(SkipSegmentBehavior.ASK_TO_SKIP, 5.5.seconds) { model ->
            testScheduler.advanceTimeBy(1000.milliseconds)
            val prompt = model.state.value.currentSegment
            Assert.assertEquals(introSegmentMovie2, prompt?.segment)
            Assert.assertTrue(prompt?.interacted == false)
            verify(exactly = 0) { mockPlayer.seekTo(any()) }
            action(model)
        }

    @Test
    fun `Media segment ask to skip`() = withSkipPrompt()

    @Test
    fun `Media segment ask to skip and clicked`() =
        withSkipPrompt { viewModel ->
            val end = introSegmentMovie2.endTicks.ticks.inWholeMilliseconds + 1
            viewModel.updateSegment(introSegmentMovie2.id, false)
            every { mockPlayer.currentPosition } returns end
            testScheduler.advanceTimeBy(10.milliseconds)
            Assert.assertNull(viewModel.state.value.currentSegment)
            verify(exactly = 1) { mockPlayer.seekTo(end) }
        }

    @Test
    fun `Media segment ask to skip and dismissed`() =
        withSkipPrompt { viewModel ->
            viewModel.updateSegment(introSegmentMovie2.id, true)
            testScheduler.advanceTimeBy(10.milliseconds)
            val prompt = viewModel.state.value.currentSegment
            Assert.assertEquals(introSegmentMovie2, prompt?.segment)
            Assert.assertTrue(prompt?.interacted == true)
            verify(exactly = 0) { mockPlayer.seekTo(any()) }
        }

    private fun noSkip(behavior: SkipSegmentBehavior, position: Duration) =
        withIntroSegment(behavior, position) { model ->
            testScheduler.advanceTimeBy(1000.milliseconds)
            Assert.assertNull(model.state.value.currentSegment)
            verify(exactly = 0) { mockPlayer.seekTo(any()) }
        }

    @Test
    fun `Media segment ignore`() = noSkip(SkipSegmentBehavior.IGNORE, 5.5.seconds)

    @Test
    fun `Media segment not at current position`() = noSkip(SkipSegmentBehavior.AUTO_SKIP, 2.5.seconds)
}
