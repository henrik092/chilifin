package com.github.damontecres.wholphin.ui.playback

import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.unit.Density
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.session.MediaSession
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.size.Size
import app.chilifin.player.NextUpTiming
import app.chilifin.player.QualityLimits
import app.chilifin.player.SegmentTimeline
import app.chilifin.player.SegmentWindow
import app.chilifin.shared.quality.withMpvResolution
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ItemPlaybackDao
import com.github.damontecres.wholphin.data.ItemPlaybackRepository
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.Chapter
import com.github.damontecres.wholphin.data.model.Playlist
import com.github.damontecres.wholphin.data.model.PlaylistItem
import com.github.damontecres.wholphin.data.model.SeriesTrackChoiceType
import com.github.damontecres.wholphin.data.model.TrackIndex
import com.github.damontecres.wholphin.mpv.MpvPlayer
import com.github.damontecres.wholphin.preferences.AppPreference
import com.github.damontecres.wholphin.preferences.updatePlaybackOverrides
import com.github.damontecres.wholphin.preferences.PlayerBackend
import com.github.damontecres.wholphin.preferences.ShowNextUpWhen
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.preferences.enabled
import com.github.damontecres.wholphin.preferences.manualSkip
import com.github.damontecres.wholphin.services.DatePlayedService
import com.github.damontecres.wholphin.services.DeviceProfileService
import com.github.damontecres.wholphin.services.ImageUrlService
import com.github.damontecres.wholphin.services.MusicService
import com.github.damontecres.wholphin.services.NavigationManager
import com.github.damontecres.wholphin.services.PlayerFactory
import com.github.damontecres.wholphin.services.PlaylistCreationResult
import com.github.damontecres.wholphin.services.PlaylistCreator
import com.github.damontecres.wholphin.services.RefreshRateService
import com.github.damontecres.wholphin.services.ScreensaverService
import com.github.damontecres.wholphin.services.StreamChoiceService
import com.github.damontecres.wholphin.services.UserPreferencesService
import com.github.damontecres.wholphin.ui.chili.ChiliStartJumpGuard
import com.github.damontecres.wholphin.ui.chili.ChiliVideoWatch
import com.github.damontecres.wholphin.ui.chili.PlaybackProfileMapping
import com.github.damontecres.wholphin.ui.chili.forPlayback
import com.github.damontecres.wholphin.ui.chili.uiString
import com.github.damontecres.wholphin.ui.formatBitrate
import com.github.damontecres.wholphin.ui.gt
import com.github.damontecres.wholphin.ui.DetailItemFields
import com.github.damontecres.wholphin.ui.handy.istHandy
import com.github.damontecres.wholphin.ui.isNotNullOrBlank
import com.github.damontecres.wholphin.ui.launchDefault
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.ui.onMain
import com.github.damontecres.wholphin.ui.preferences.subtitle.SubtitleSettings.applyToMpv
import com.github.damontecres.wholphin.ui.seekBack
import com.github.damontecres.wholphin.ui.seekForward
import com.github.damontecres.wholphin.ui.showToast
import com.github.damontecres.wholphin.util.ExceptionHandler
import com.github.damontecres.wholphin.util.LoadingState
import com.github.damontecres.wholphin.util.PlaybackItemState
import com.github.damontecres.wholphin.util.TrackActivityPlaybackListener
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.checkForSupport
import com.github.damontecres.wholphin.util.mpv.mpvDeviceProfile
import com.github.damontecres.wholphin.util.profile.Codec
import com.github.damontecres.wholphin.util.subtitleMimeTypes
import com.github.damontecres.wholphin.util.supportItemKinds
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.mediaInfoApi
import org.jellyfin.sdk.api.client.extensions.mediaSegmentsApi
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.api.client.extensions.trickplayApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.client.extensions.videosApi
import org.jellyfin.sdk.api.sockets.subscribe
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaybackInfoDto
import org.jellyfin.sdk.model.api.PlaystateCommand
import org.jellyfin.sdk.model.api.PlaystateMessage
import org.jellyfin.sdk.model.api.PlaystateRequest
import org.jellyfin.sdk.model.api.TrickplayInfo
import org.jellyfin.sdk.model.api.VideoRange
import org.jellyfin.sdk.model.api.VideoRangeType
import org.jellyfin.sdk.model.extensions.inWholeTicks
import org.jellyfin.sdk.model.extensions.ticks
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import timber.log.Timber
import java.util.Date
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

// A phone return creates a new ViewModel. Its start report must wait for the previous stop.
private val phoneReportOrder = Mutex()

/**
 * This [ViewModel] is responsible for playing media including moving through playlists (including next up episodes)
 */
@HiltViewModel(assistedFactory = PlaybackViewModel.Factory::class)
@OptIn(markerClass = [UnstableApi::class])
class PlaybackViewModel
    @AssistedInject
    constructor(
        @param:ApplicationContext internal val context: Context,
        internal val api: ApiClient,
        val navigationManager: NavigationManager,
        private val playlistCreator: PlaylistCreator,
        private val itemPlaybackDao: ItemPlaybackDao,
        internal val serverRepository: ServerRepository,
        internal val itemPlaybackRepository: ItemPlaybackRepository,
        private val playerFactory: PlayerFactory,
        private val datePlayedService: DatePlayedService,
        private val deviceInfo: DeviceInfo,
        private val deviceProfileService: DeviceProfileService,
        private val refreshRateService: RefreshRateService,
        val streamChoiceService: StreamChoiceService,
        private val userPreferencesService: UserPreferencesService,
        private val imageUrlService: ImageUrlService,
        private val screensaverService: ScreensaverService,
        private val musicService: MusicService,
        @Assisted private val destination: Destination,
    ) : ViewModel(),
        Player.Listener,
        AnalyticsListener {
        @AssistedFactory
        interface Factory {
            fun create(destination: Destination): PlaybackViewModel
        }

        val currentPlayer = MutableStateFlow<PlayerInstance?>(null)

        internal lateinit var player: Player

        private var mediaSession: MediaSession? = null

        // Mutex & Job for changing playlist index
        private val playlistMutex = Mutex()
        private var playlistJob: Job? = null

        val controllerViewState =
            ControllerViewState(
                AppPreference.ControllerTimeout.defaultValue,
                true,
            )

        private val _state = MutableStateFlow(PlaybackState())
        internal val streamChanges = PlayerStreamChanges(viewModelScope, _state)
        val state: StateFlow<PlaybackState> = _state

        private val playbackPreferences = MutableStateFlow<UserPreferences?>(null)
        internal val livePreferences: StateFlow<UserPreferences?> = playbackPreferences
        internal val preferences: UserPreferences get() = checkNotNull(playbackPreferences.value)
        internal lateinit var itemId: UUID
        internal lateinit var currentItem: PlaylistItem
        internal var forceTranscoding: Boolean = false
        private var activityListener: TrackActivityPlaybackListener? = null
        // ChiliFin: keep the previous stop ahead of the next start even when the player changes.
        private val reportOrder by lazy { if (istHandy(context)) phoneReportOrder else Mutex() }
        private var trackChangeListener: TracksChangedListener? = null
        private val jobs = mutableListOf<Job>()
        private var subscribeJob: Job? = null

        val subtitleSearchState = MutableStateFlow(SubtitleSearchState())
        internal val subtitleSearchSession = SubtitleSearchSession()

        val currentUserDto = serverRepository.currentUserDtoFlow

        @VisibleForTesting
        val initJob: Job

        init {
            initJob =
                viewModelScope.launchIO {
                    addCloseable {
                        screensaverService.keepScreenOn(false)
                        disconnectPlayer()
                    }
                    init()
                }
        }

        private fun videoPosition() = controllerViewState.position(player)

        private fun closeVideoWatch() {
            controllerViewState.videoWatch?.close()
            controllerViewState.videoWatch = null
        }

        private fun disconnectPlayer() {
            if (this@PlaybackViewModel::player.isInitialized) {
                ResumeSkipBack.detach(player)
                player.removeListener(this@PlaybackViewModel)
                (player as? ExoPlayer)?.removeAnalyticsListener(this@PlaybackViewModel)

                this@PlaybackViewModel.activityListener?.let {
                    it.release()
                    player.removeListener(it)
                }
                activityListener = null
                closeVideoWatch()
                this@PlaybackViewModel.trackChangeListener?.let {
                    player.removeListener(it)
                }
                mediaSession?.release()
                mediaSession = null
                player.release()
            }
            jobs.forEach { it.cancel() }
        }

        private suspend fun createPlayer(
            isHdr: Boolean,
            is4k: Boolean,
        ) {
            val softwareDecoding =
                !preferences.appPreferences.playbackPreferences.mpvOptions.enableHardwareDecoding
            val requestBackend =
                (destination as? Destination.Playback)?.backend
                    ?: preferences.appPreferences.playbackPreferences.playerBackend
            val playerBackend =
                when (requestBackend) {
                    PlayerBackend.UNRECOGNIZED,
                    PlayerBackend.EXO_PLAYER,
                    -> PlayerBackend.EXO_PLAYER

                    PlayerBackend.MPV -> PlayerBackend.MPV

                    PlayerBackend.PREFER_MPV -> if (isHdr || (is4k && softwareDecoding)) PlayerBackend.EXO_PLAYER else PlayerBackend.MPV

                    PlayerBackend.EXTERNAL_PLAYER -> throw IllegalStateException("Cannot use this for external playback")
                }

            Timber.d("Selected backend: %s", playerBackend)
            if (currentPlayer.value?.backend != playerBackend) {
                Timber.i("Switching player backend to %s", playerBackend)
                withContext(WholphinDispatchers.Main) {
                    disconnectPlayer()
                }

                val playerCreation =
                    playerFactory.createVideoPlayer(
                        playerBackend,
                        preferences.appPreferences,
                    )
                this.player = playerCreation.player
                withContext(WholphinDispatchers.Main) { configurePlayer() }
                currentPlayer.update {
                    PlayerInstance(playerCreation.player, playerBackend, playerCreation.assHandler, mediaSession)
                }
            }
        }

        private fun configurePlayer() {
            player.addListener(this)
            (player as? ExoPlayer)?.addAnalyticsListener(this)
            // ChiliFin: undo the jump to 0 when a slow subtitle load restarts a resumed stream
            player.addListener(ChiliStartJumpGuard(player) { controllerViewState.videoWatch?.positionMs })
            subscribeToWebSocket()
            jobs.add(listenForTranscodeReason())
            // ChiliFin: skip back on resume only after a long enough pause
            ResumeSkipBack.attach(
                player,
                preferences.appPreferences.playbackPreferences.skipBackOnResumeMinPauseMs.milliseconds,
            )
            val sessionPlayer =
                MediaSessionPlayer(
                    player,
                    { preferences.appPreferences.playbackPreferences },
                    controllerViewState,
                )
            mediaSession = playerFactory.createMediaSession(sessionPlayer)
        }

        /**
         * Initialize from the UI to start playback
         */
        private suspend fun init() {
            musicService.stop()
            // ChiliFin: the account's explicit playback choices over the device settings
            val updates = userPreferencesService.forCurrentSession()
            playbackPreferences.value = userPreferencesService.getCurrent().forPlayback()
            viewModelScope.launchIO {
                updates.collect {
                    val effective = it.forPlayback()
                    playbackPreferences.value = effective
                    currentPlayer.value?.player?.let { active ->
                        ResumeSkipBack.updateMinimum(active, effective.appPreferences.playbackPreferences.skipBackOnResumeMinPauseMs.milliseconds)
                    }
                }
            }
            val maxBitrate =
                // chillfin: limit chosen by the phone UI for the current network (step 2.5, also for queues), TV unchanged
                (destination as? Destination.Playback)?.maxBitrate?.takeIf { it > 0 }
                    ?: (destination as? Destination.PlaybackList)?.maxBitrate?.takeIf { it > 0 }
                    ?: preferences.appPreferences.playbackPreferences.maxBitrate
                        .takeIf { it > 0 } ?: AppPreference.DEFAULT_BITRATE
            _state.update {
                it.copy(
                    nextUp = null,
                    pausedDuringCredits = false,
                    endCard = false,
                    maxBitrate = maxBitrate,
                    maxHeight = QualityLimits.resolution(preferences.appPreferences.playbackPreferences.overrides.maxResolution),
                )
            }
            if (preferences.appPreferences.playbackPreferences.refreshRateSwitching) {
                addCloseable { refreshRateService.resetRefreshRate() }
            }
            controllerViewState.hideMilliseconds =
                preferences.appPreferences.playbackPreferences.controllerTimeoutMs
            this.forceTranscoding =
                (destination as? Destination.Playback)?.forceTranscoding ?: false
            val positionMs: Long
            val forceTranscoding: Boolean

            val itemId =
                when (val d = destination) {
                    is Destination.Playback -> {
                        positionMs = d.positionMs
                        forceTranscoding = d.forceTranscoding
                        d.itemId
                    }

                    is Destination.PlaybackList -> {
                        positionMs = 0
                        forceTranscoding = false
                        d.itemId
                    }

                    else -> {
                        throw IllegalArgumentException("Destination not supported: $destination")
                    }
                }
            this.itemId = itemId
            val queriedItem = api.userLibraryApi.getItem(itemId).content
            val playlistItem =
                if (queriedItem.type.playable) {
                    PlaylistItem.Media(BaseItem(queriedItem, false))
                } else {
                    val playlistResult =
                        if (destination is Destination.PlaybackList) {
                            playlistCreator.createFrom(
                                item = queriedItem,
                                startIndex = destination.startIndex ?: 0,
                                sortAndDirection = destination.sortAndDirection,
                                shuffled = destination.shuffle,
                                recursive = destination.recursive,
                                filter = destination.filter,
                            )
                        } else {
                            val shuffled =
                                if (destination is Destination.Playback) {
                                    destination.shuffle
                                } else {
                                    false
                                }
                            // Try to create a playlist
                            playlistCreator.createFrom(
                                item = queriedItem,
                                recursive = true,
                                shuffled = shuffled,
                            )
                        }
                    when (val r = playlistResult) {
                        is PlaylistCreationResult.Error -> {
                            _state.update { it.copy(loading = LoadingState.Error(r.message, r.ex)) }
                            return
                        }

                        is PlaylistCreationResult.Success -> {
                            if (r.playlist.items.isEmpty()) {
                                showToast(context, context.uiString(R.string.chili_playlist_empty), Toast.LENGTH_SHORT)
                                navigationManager.goBack()
                                return
                            }
                            _state.update {
                                it.copy(playlist = r.playlist)
                            }
                            r.playlist.items.first()
                        }
                    }
                }

            viewModelScope.launch(ExceptionHandler()) { controllerViewState.observe() }

            val intros =
                // If not resuming playback & cinema mode is enabled, get potential intros
                // chillfin: below 1 s, not 0: a remote start adds a running number of 1 to 999 ms to
                // the position so every remote start gets its own player page (FernsteuerungEmpfaenger).
                if ((destination as? Destination.Playback)?.exact != true && positionMs < 1_000L && preferences.appPreferences.playbackPreferences.cinemaMode) {
                    api.userLibraryApi
                        .getIntros(
                            itemId = playlistItem.id,
                            userId = serverRepository.currentUser?.id,
                        ).content.items
                        .map {
                            PlaylistItem.Intro(BaseItem(it))
                        }
                } else {
                    emptyList()
                }
            val firstItem =
                if (intros.isNotEmpty()) {
                    Timber.v("Got %s intros", intros.size)
                    _state.update {
                        it.copy(playlist = Playlist(intros + it.playlist.items))
                    }
                    intros.first()
                } else {
                    playlistItem
                }

            val played =
                play(
                    firstItem,
                    positionMs,
                    forceTranscoding,
                )
            if (!played) {
                playNextUp()
            }

            // Restore the resolved order, including duplicates. Start the selected title first
            // so that even a slow or unavailable queue lookup cannot delay Play.
            val resume = destination as? Destination.Playback
            if (resume != null && resume.queueIds.getOrNull(resume.queueIndex) == itemId) {
                val items = try {
                    resume.queueIds.distinct().filterNot { it == itemId }.chunked(50).flatMap { ids ->
                        api.itemsApi.getItems(ids = ids, userId = serverRepository.currentUser?.id, fields = DetailItemFields)
                            .content.items
                    }.associateBy { it.id }
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    // Leave the queue unresolved so another Home/Play retries the original IDs.
                    Timber.w(ex, "Could not reload the phone queue")
                    return
                }
                val order = resume.queueIds.mapNotNull { id ->
                    if (id == itemId) playlistItem else items[id]?.let { PlaylistItem.Media(BaseItem(it, false)) }
                }
                val index = resume.queueIds.take(resume.queueIndex).count { it == itemId || it in items }
                _state.update { it.copy(playlist = Playlist(order), playlistIndex = index) }
            } else if (resume != null && queriedItem.type.playable) {
                // Only individual titles need a queue here. Containers were resolved before play().
                val result = playlistCreator.createFrom(queriedItem)
                if (result is PlaylistCreationResult.Success && result.playlist.items.isNotEmpty()) {
                    _state.update {
                        it.copy(
                            playlist = Playlist(it.playlist.items + result.playlist.items),
                        )
                    }
                }
            }
        }

        internal fun updateCurrentPlayback(block: (CurrentPlayback?) -> CurrentPlayback?) {
            _state.update {
                it.copy(currentPlayback = block.invoke(it.currentPlayback))
            }
        }

        /**
         * Play an item
         *
         * @param currentItem the item to play
         * @param positionMs the starting playback position in milliseconds
         * @param itemPlayback the parameters for playback such chosen subtitle or audio streams
         * @param forceTranscoding whether the user has requested to force playback via transcoding
         */
        private suspend fun play(
            playlistItem: PlaylistItem,
            positionMs: Long,
            forceTranscoding: Boolean = this.forceTranscoding,
        ): Boolean =
            withContext(WholphinDispatchers.IO) {
                val item =
                    when (playlistItem) {
                        is PlaylistItem.Intro -> playlistItem.item
                        is PlaylistItem.Media -> playlistItem.item
                    }

                Timber.i("Playing ${item.id}")

                // New item, so we can clear the media segment tracker & subtitle cues
                onSubtitleSearchMediaChanged()
                _state.update { it.copy(subtitleCues = emptyList(), currentPlayback = null) }
                streamChanges.clear()
                resetSegmentState()

                viewModelScope.launchIO {
                    // Starting playback, so want to invalidate the last played timestamp for this item
                    datePlayedService.invalidate(item)
                }

                if (item.type !in supportItemKinds) {
                    showToast(
                        context,
                        "${context.uiString(R.string.chili_skip_type)}: ${item.type}",
                        Toast.LENGTH_SHORT,
                    )
                    return@withContext false
                }
                this@PlaybackViewModel.currentItem = playlistItem
                this@PlaybackViewModel.itemId = item.id

                val isLiveTv = item.type == BaseItemKind.TV_CHANNEL
                val base = item.data

                // Use the provided playback parameters or else check if the database has some
                val itemPlayback =
                    serverRepository.currentUser?.let { user ->
                        itemPlaybackDao.getItem(user, base.id)?.let {
                            Timber.v("Fetched itemPlayback from DB: %s", it)
                            if (it.sourceId != null) {
                                it
                            } else {
                                null
                            }
                        }
                    }
                val mediaSource =
                    if (!isLiveTv) {
                        streamChoiceService.chooseSource(base, itemPlayback)
                    } else {
                        null
                    }

                val audioStc =
                    streamChoiceService.getSeriesTrackChoices(
                        base,
                        SeriesTrackChoiceType.AUDIO,
                    )
                val subtitleStc =
                    streamChoiceService.getSeriesTrackChoices(
                        base,
                        SeriesTrackChoiceType.SUBTITLE,
                    )

                if (mediaSource == null && !isLiveTv) {
                    showToast(
                        context,
                        context.uiString(R.string.chili_skip_sources),
                        Toast.LENGTH_SHORT,
                    )
                    return@withContext false
                }

                val videoStream =
                    mediaSource
                        ?.mediaStreams
                        ?.firstOrNull { it.type == MediaStreamType.VIDEO }
                        ?.let {
                            val isHdr =
                                it.videoRange == VideoRange.HDR ||
                                    (it.videoRangeType != VideoRangeType.SDR && it.videoRangeType != VideoRangeType.UNKNOWN)
                            // Often times 4k movies have a wider aspect ratio so the height is lower even though the width is still 3840
                            val is4k = (it.width ?: 0) > 2560 || (it.height ?: 0) > 1440
                            SimpleVideoStream(it.index, isHdr, is4k)
                        }

                // Create the correct player for the media
                createPlayer(videoStream?.hdr == true, videoStream?.is4k == true)

                val subtitleStreams = mediaSource?.let { getSubtitleStreams(mediaSource) }.orEmpty()
                val audioStreams = mediaSource?.let { getAudioStreams(mediaSource) }.orEmpty()
                val audioResult =
                    mediaSource?.let {
                        streamChoiceService
                            .chooseAudioStream(
                                source = mediaSource,
                                item = base,
                                itemPlayback = itemPlayback,
                                stc = audioStc,
                                prefs = preferences,
                            )
                    }
                val audioIndex = audioResult?.stream?.index

                val subtitleIndex =
                    mediaSource?.let {
                        streamChoiceService
                            .chooseSubtitleStream(
                                item = base,
                                source = mediaSource,
                                audioStream = audioResult?.stream,
                                itemPlayback = itemPlayback,
                                stc = subtitleStc,
                                prefs = preferences,
                            )?.stream
                            ?.index
                    }
                Timber.d(
                    "Selected mediaSource=%s, audioIndex=%s, subtitleIndex=%s",
                    mediaSource?.id,
                    audioIndex,
                    subtitleIndex,
                )

                val trickPlayInfo =
                    mediaSource?.id?.let { sourceId ->
                        item.data.trickplay
                            ?.get(sourceId)
                            ?.values
                            ?.firstOrNull()
                    }

                trickPlayInfo?.let { trickplayInfo ->
                    mediaSource.runTimeTicks?.ticks?.let { duration ->
                        viewModelScope.launchIO {
                            prefetchTrickplay(
                                duration,
                                trickplayInfo,
                                mediaSource.id?.toUUIDOrNull(),
                            )
                        }
                    }
                }

                val chapters = Chapter.fromDto(base)
                _state.update {
                    it.copy(
                        currentItemPlayback = itemPlayback,
                        currentPlayback = null,
                    )
                }
                updateCurrentMedia {
                    CurrentMediaInfo(
                        sourceId = mediaSource?.id,
                        videoStream = videoStream,
                        audioStreams = audioStreams,
                        subtitleStreams = subtitleStreams,
                        chapters = chapters,
                        trickPlayInfo = trickPlayInfo,
                    )
                }
                withContext(WholphinDispatchers.Main) {
                    changeStreams(
                        item = item,
                        audioIndex = audioIndex,
                        subtitleIndex = subtitleIndex,
                        positionMs = if (positionMs > 0) positionMs else C.TIME_UNSET,
                        sourceId = mediaSource?.id,
                        enableDirectPlay = !forceTranscoding,
                        enableDirectStream = !forceTranscoding,
                    )
                    player.prepare()
                    player.play()
                }
                listenForSegments(item.id)
                return@withContext true
            }

        /**
         * Change which streams (ie audio or subtitle) are active
         */
        @OptIn(UnstableApi::class)
        internal suspend fun changeStreams(
            item: BaseItem,
            sourceId: String?,
            audioIndex: Int?,
            subtitleIndex: Int?,
            positionMs: Long = 0,
            enableDirectPlay: Boolean = !this.forceTranscoding,
            enableDirectStream: Boolean = !this.forceTranscoding,
            maxBitrate: Long = this.state.value.maxBitrate,
            maxHeight: Int = this.state.value.maxHeight,
        ): Unit =
            withContext(WholphinDispatchers.IO) {
                val itemId = item.id

                trackChangeListener?.let { onMain { player.removeListener(it) } }
                trackChangeListener = null

                state.value.currentPlayback?.let { currentPlayback ->
                    if (currentPlayback.item.id == item.id &&
                        currentPlayback.playMethod == PlayMethod.DIRECT_PLAY &&
                        enableDirectPlay &&
                        state.value.maxBitrate == maxBitrate &&
                        state.value.maxHeight == maxHeight
                    ) {
                        val wasSuccessful =
                            changeStreamsDirectPlay(
                                currentPlayback = currentPlayback,
                                audioIndex = audioIndex,
                                subtitleIndex = subtitleIndex,
                            )
                        if (wasSuccessful) return@withContext
                    }
                }

                Timber.i(
                    "changeStreams (%s): audioIndex=%s, subtitleIndex=%s, enableDirectPlay=%s, enableDirectStream=%s, positionMs=%s, maxBitrate=%s",
                    itemId,
                    audioIndex,
                    subtitleIndex,
                    enableDirectPlay,
                    enableDirectStream,
                    positionMs,
                    maxBitrate,
                )
                val response by
                    api.mediaInfoApi
                        .getPostedPlaybackInfo(
                            itemId,
                            PlaybackInfoDto(
                                startTimeTicks = null,
                                deviceProfile =
                                    if (currentPlayer.value!!.backend == PlayerBackend.EXO_PLAYER) {
                                        deviceProfileService.getOrCreateDeviceProfile(
                                            preferences.appPreferences.updatePlaybackOverrides { maxResolution = maxHeight },
                                            serverRepository.currentServer?.serverVersion,
                                        )
                                    } else {
                                        mpvDeviceProfile.withMpvResolution(maxHeight)
                                    },
                                maxAudioChannels = null,
                                audioStreamIndex = audioIndex,
                                subtitleStreamIndex = subtitleIndex,
                                mediaSourceId = sourceId,
                                alwaysBurnInSubtitleWhenTranscoding = false,
                                maxStreamingBitrate = maxBitrate.toInt(),
                                enableDirectPlay = enableDirectPlay,
                                enableDirectStream = enableDirectStream,
                                allowVideoStreamCopy = enableDirectStream,
                                allowAudioStreamCopy = enableDirectStream,
                                enableTranscoding = true,
                                autoOpenLiveStream = true,
                            ),
                        )
                if (response.errorCode != null) {
                    coroutineContext.ensureActive()
                    Timber.e("Error in PostedPlaybackInfo: %s", response.errorCode)
                    _state.update { it.copy(loading = LoadingState.Error(response.errorCode?.serialName)) }
                    return@withContext
                }
                val source =
                    if (sourceId == null || item.type == BaseItemKind.TV_CHANNEL) response.mediaSources.firstOrNull()
                    else response.mediaSources.firstOrNull { it.isSameSource(sourceId) }
                if (source == null) {
                    coroutineContext.ensureActive()
                    _state.update { it.copy(loading = LoadingState.Error(context.uiString(R.string.handy_player_error))) }
                    return@withContext
                }
                source.let { source ->
                    // PlaybackInfo can open a live stream before the main thread installs the
                    // listener. Reuse its pre-start cleanup on cancellation or setup failure.
                    val pending = if (istHandy(context) && !source.liveStreamId.isNullOrBlank()) {
                        val unopened = PlaybackItemState(
                            itemId = item.id,
                            playMethod = if (source.supportsDirectPlay) PlayMethod.DIRECT_PLAY else PlayMethod.TRANSCODE,
                            playSessionId = response.playSessionId,
                            liveStreamId = source.liveStreamId,
                        )
                        val cleanup = TrackActivityPlaybackListener(api, player, reportOrder) { unopened }
                        coroutineContext.job.invokeOnCompletion { cleanup.release() }
                    } else {
                        null
                    }
                    // Even a late live response needs the pre-start cleanup installed above.
                    coroutineContext.ensureActive()
                    val mediaUrl =
                        if (source.supportsDirectPlay) {
                            if (source.isRemote && source.path.isNotNullOrBlank()) {
                                Timber.i("Playback is remote for source: %s", source.id)
                                source.path
                            } else {
                                api.videosApi.getVideoStreamUrl(
                                    itemId = itemId,
                                    mediaSourceId = source.id,
                                    liveStreamId = source.liveStreamId,
                                    static = true,
                                    tag = source.eTag,
                                    playSessionId = response.playSessionId,
                                )
                            }
                        } else if (source.supportsDirectStream) {
                            source.transcodingUrl?.let(api::createUrl)
                        } else {
                            source.transcodingUrl?.let(api::createUrl)
                        }
                    if (mediaUrl.isNullOrBlank()) {
                        _state.update {
                            it.copy(
                                loading =
                                    LoadingState.Error(
                                        context.uiString(R.string.chili_media_url),
                                    ),
                            )
                        }
                        return@withContext
                    }
                    val transcodeType =
                        when {
//                        playerBackend == PlayerBackend.MPV -> PlayMethod.DIRECT_PLAY
                            source.supportsDirectPlay -> PlayMethod.DIRECT_PLAY

                            source.supportsDirectStream -> PlayMethod.DIRECT_STREAM

                            source.supportsTranscoding -> PlayMethod.TRANSCODE

                            else -> throw Exception("No supported playback method")
                        }
                    Timber.i("Playback decision for $itemId: $transcodeType")

                    val externalSubtitleCount = source.externalSubtitlesCount

                    val externalSubtitle =
                        source.findExternalSubtitle(subtitleIndex)?.let {
                            Timber.v("Using externally delivered subtitle tracks %s", subtitleIndex)
                            it.deliveryUrl?.let { deliveryUrl ->
                                var flags = 0
                                if (it.isForced) flags = flags.or(C.SELECTION_FLAG_FORCED)
                                if (it.isDefault) flags = flags.or(C.SELECTION_FLAG_DEFAULT)
                                MediaItem.SubtitleConfiguration
                                    .Builder(
                                        api.createUrl(deliveryUrl).toUri(),
                                    ).setId("e:${it.index}")
                                    .setMimeType(subtitleMimeTypes[it.codec])
                                    .setLanguage(it.language)
                                    .setLabel(it.title)
                                    .setSelectionFlags(flags)
                                    .build()
                            }
                        }

                    Timber.v(
                        "subtitleIndex=$subtitleIndex, externalSubtitleCount=$externalSubtitleCount, externalSubtitle=$externalSubtitle",
                    )

                    val mediaItem =
                        MediaItem
                            .Builder()
                            .setMediaId(itemId.toString())
                            .setMediaMetadata(
                                item.toMediaMetadata(
                                    imageUrlService.getItemImageUrl(
                                        item,
                                        ImageType.PRIMARY,
                                        useSeriesForPrimary = true,
                                    ),
                                ),
                            ).setUri(mediaUrl.toUri())
                            .setSubtitleConfigurations(listOfNotNull(externalSubtitle))
                            .apply {
                                when (source.container) {
                                    Codec.Container.HLS -> setMimeType(MimeTypes.APPLICATION_M3U8)
                                    Codec.Container.DASH -> setMimeType(MimeTypes.APPLICATION_MPD)
                                }
                            }.build()

                    val playback =
                        CurrentPlayback(
                            item = item,
                            tracks = listOf(),
                            backend = currentPlayer.value!!.backend,
                            playMethod = transcodeType,
                            playSessionId = response.playSessionId,
                            liveStreamId = source.liveStreamId,
                            mediaSourceInfo = source,
                            audioIndex = audioIndex ?: TrackIndex.DISABLED,
                            subtitleIndex = subtitleIndex ?: TrackIndex.DISABLED,
                        )

                    preferences.appPreferences.playbackPreferences.let { prefs ->
                        source.mediaStreams
                            ?.firstOrNull { it.type == MediaStreamType.VIDEO }
                            ?.let { stream ->
                                refreshRateService.changeRefreshRate(
                                    stream = stream,
                                    switchRefreshRate = prefs.refreshRateSwitching,
                                    switchResolution = prefs.resolutionSwitching,
                                )
                            }
                    }
                    withContext(WholphinDispatchers.Main) {
                        // A track/bitrate lookup can take seconds while the old stream keeps playing.
                        // A new item has no currentPlayback yet and must use its own start position.
                        val startPosition =
                            if (state.value.currentPlayback?.itemId == itemId &&
                                (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
                            ) {
                                videoPosition().takeIf { it >= 0 } ?: positionMs
                            } else {
                                positionMs
                            }
                        // TODO, don't need to release & recreate when switching streams
                        this@PlaybackViewModel.activityListener?.let {
                            it.release()
                            player.removeListener(it)
                        }

                        closeVideoWatch()
                        player.setMediaItem(mediaItem, startPosition)
                        val exo = player as? ExoPlayer
                        if (exo != null && item.type != BaseItemKind.TV_CHANNEL && source.isInfiniteStream != true &&
                            source.mediaStreams?.any { it.type == MediaStreamType.VIDEO } == true && !istHandy(context)
                        ) {
                            controllerViewState.videoWatch = ChiliVideoWatch(exo, viewModelScope, startPosition, mediaItem)
                        }
                        val playbackItemState = PlaybackItemState(playback)
                        val activityListener =
                            TrackActivityPlaybackListener(
                                api = api,
                                player = player,
                                reportOrder = reportOrder,
                                getState = { playbackItemState },
                            )
                        activityListener.videoWatch = controllerViewState.videoWatch
                        activityListener.pausedReload = state.value.currentPlayback?.itemId == itemId && !player.playWhenReady
                        player.addListener(activityListener)
                        this@PlaybackViewModel.activityListener = activityListener
                        pending?.dispose()

                        _state.update {
                            it.copy(
                                loading = LoadingState.Success,
                                currentPlayback = playback,
                                maxBitrate = maxBitrate,
                                maxHeight = maxHeight,
                                requestedPositionMs = startPosition.coerceAtLeast(0),
                            )
                        }
                        val onFailure: () -> Unit = retry@{
                            if (this@PlaybackViewModel.activityListener !== activityListener) return@retry
                            if (player is MpvPlayer && externalSubtitle != null) {
                                // MpvPlayer may change tracks more than once to add external subtitles
                                trackChangeListener?.let { player.addListener(it) }
                            } else {
                                selectStream(retry = StreamRetry.ALLOW_REMUX)
                            }
                        }
                        val onTracksChangedListener =
                            if (transcodeType == PlayMethod.DIRECT_PLAY && (audioIndex != null || subtitleIndex != null)) {
                                TracksChangedListener(
                                    player = player,
                                    audioIndex = audioIndex,
                                    subtitleIndex = subtitleIndex,
                                    source = source,
                                    onFailure = onFailure,
                                )
                            } else if (externalSubtitle != null) {
                                TracksChangedListener(
                                    player = player,
                                    audioIndex = null, // Do not manually activate audio
                                    subtitleIndex = subtitleIndex,
                                    source = source,
                                    onFailure = onFailure,
                                )
                            } else {
                                null
                            }
                        onTracksChangedListener?.let {
                            player.addListener(it)
                            this@PlaybackViewModel.trackChangeListener = it
                        }

                        if (subtitleIndex != null) {
                            viewModelScope.launchIO { loadSubtitleDelay() }
                        }
                    }
                }
            }

        /**
         * If direct playing, can try to switch tracks without playback restarting
         * Except for external subtitles
         */
        @OptIn(UnstableApi::class)
        private suspend fun changeStreamsDirectPlay(
            currentPlayback: CurrentPlayback,
            audioIndex: Int?,
            subtitleIndex: Int?,
        ): Boolean =
            withContext(WholphinDispatchers.IO) {
                Timber.v("changeStreams direct play")

                // TODO Better way to handle unsupported types in general is needed
                // This is a workaround for switching to a non AC3 track when the user wants audio transcoded to AC3
                if (preferences.appPreferences.experimentalPreferences.enabled { preferAc3Surround } && audioIndex != null) {
                    currentPlayback.mediaSourceInfo.mediaStreams
                        .orEmpty()
                        .firstOrNull { it.index == audioIndex }
                        ?.let {
                            if (it.channels.gt(2) && it.codec != Codec.Audio.AC3) {
                                // User wants to transcode audio into AC3
                                return@withContext false
                            }
                        }
                }

                val source = currentPlayback.mediaSourceInfo
                val externalSubtitle = source.findExternalSubtitle(subtitleIndex)

                if (externalSubtitle == null) {
                    val result =
                        withContext(WholphinDispatchers.Main) {
                            TrackSelectionUtils.createTrackSelections(
                                onMain { player.trackSelectionParameters },
                                onMain { player.currentTracks },
                                audioIndex,
                                subtitleIndex,
                                source,
                            )
                        }
                    if (result.bothSelected) {
                        onMain {
                            player.trackSelectionParameters = result.trackSelectionParameters
                            activityListener?.streamsChanged(audioIndex, subtitleIndex)
                            val tracks = checkForSupport(player.currentTracks)
                            updateCurrentPlayback {
                                it?.copy(
                                    audioIndex = audioIndex ?: TrackIndex.DISABLED,
                                    subtitleIndex = subtitleIndex ?: TrackIndex.DISABLED,
                                    tracks = tracks,
                                )
                            }
                        }
                        loadSubtitleDelay()
                        return@withContext true
                    }
                } else {
                    Timber.v("changeStreams direct play, external subtitle was requested")
                }
                return@withContext false
            }

        fun changeAudioStream(index: Int) {
            selectStream(audio = index)
        }

        fun changeSubtitleStream(index: Int): Job = selectStream(subtitle = index)

        fun changeMaxBitrate(newMaxBitrate: Long) {
            selectStream(bitrate = newMaxBitrate)
        }

        fun changeMaxHeight(newMaxHeight: Int) {
            selectStream(height = QualityLimits.resolution(newMaxHeight))
        }

        /** Each action edits the last requested combination, even while the server is replying. */
        internal fun selectStream(
            audio: Int? = null,
            subtitle: Int? = null,
            bitrate: Long? = null,
            height: Int? = null,
            retry: StreamRetry? = null,
        ): Job =
            streamChanges.select(
                audio = audio,
                subtitle = subtitle,
                bitrate = bitrate,
                height = height,
                retry = retry,
                save = { item, index, type -> saveTrackSelection(index, type, item) },
            ) { playback, choice ->
                val resolved =
                    streamChoiceService.resolveSubtitleIndex(
                        source = playback.mediaSourceInfo,
                        audioStreamIndex = choice.audio,
                        item = playback.item.data,
                        subtitleIndex = choice.subtitle,
                        prefs = preferences,
                    )
                changeStreams(
                    item = playback.item,
                    sourceId = playback.mediaSourceInfo.id,
                    audioIndex = choice.audio,
                    subtitleIndex = resolved,
                    positionMs = onMain { videoPosition() },
                    maxBitrate = choice.bitrate,
                    maxHeight = choice.height,
                    enableDirectPlay = !forceTranscoding && choice.retry == null,
                    enableDirectStream = !forceTranscoding && choice.retry != StreamRetry.TRANSCODE,
                )
                if (choice.retry == StreamRetry.TRANSCODE) {
                    onMain {
                        // setMediaItem keeps playWhenReady, including a viewer pause.
                        if (state.value.loading is LoadingState.Success && state.value.currentPlayback?.item === playback.item) {
                            player.prepare()
                        }
                    }
                }
            }

        internal suspend fun saveTrackSelection(
            trackIndex: Int,
            type: MediaStreamType,
            item: BaseItem = currentItem.item,
        ) {
            if (state.value.currentPlayback?.item !== item) return
            val itemPlayback =
                itemPlaybackRepository.saveTrackSelection(
                    item = item,
                    itemPlayback = state.value.currentItemPlayback,
                    trackIndex = trackIndex,
                    type = type,
                )
            _state.update {
                if (it.currentPlayback?.item === item) it.copy(currentItemPlayback = itemPlayback) else it
            }
        }

        private suspend fun prefetchTrickplay(
            duration: Duration,
            trickplayInfo: TrickplayInfo,
            mediaSourceId: UUID?,
        ) {
            val tilesPerImage = trickplayInfo.tileWidth * trickplayInfo.tileHeight
            val totalCount =
                (duration.inWholeMilliseconds / trickplayInfo.interval).toInt() / tilesPerImage + 1
            (0..<totalCount).forEach {
                val url = getTrickplayUrl(it, trickplayInfo, mediaSourceId)
                context.imageLoader.enqueue(
                    ImageRequest
                        .Builder(context)
                        .data(url)
                        .size(Size.ORIGINAL)
                        .build(),
                )
            }
        }

        fun getTrickplayUrl(
            index: Int,
            trickPlayInfo: TrickplayInfo? = state.value.currentMediaInfo.trickPlayInfo,
            mediaSourceId: UUID? =
                state.value.currentPlayback
                    ?.mediaSourceInfo
                    ?.id
                    ?.toUUIDOrNull(),
        ): String? =
            trickPlayInfo?.let {
                val itemId = currentItem.id
                return api.trickplayApi.getTrickplayTileImageUrl(
                    itemId,
                    trickPlayInfo.width,
                    index,
                    mediaSourceId,
                )
            }

        override fun onPlayWhenReadyChanged(
            playWhenReady: Boolean,
            reason: Int,
        ) {
            if (!playWhenReady &&
                reason != Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                state.value.nextUp != null &&
                player.playbackState != Player.STATE_ENDED
            ) {
                _state.update { if (it.nextUp == null) it else it.copy(pausedDuringCredits = true) }
            }
        }

        private var playbackEvent = 0L

        override fun onPlaybackStateChanged(playbackState: Int) {
            val event = ++playbackEvent
            // Seeking back after the end must also hide the end card for a title without segments.
            if (playbackState != Player.STATE_ENDED && state.value.endCard) {
                _state.update { it.copy(nextUp = null, endCard = false) }
            }
            if (playbackState == Player.STATE_ENDED) {
                if (controllerViewState.videoWatch?.confirmedEnd() == false) {
                    Timber.w("Video ended without corresponding frame progress")
                    _state.update { it.copy(loading = LoadingState.Error(context.uiString(R.string.chili_early_end))) }
                    return
                }
                Timber.v("Playback state is STATE_ENDED")
                viewModelScope.launchDefault {
                    // A short remaining clip can end before the restored queue has arrived.
                    if (destination is Destination.Playback && destination.queueIds.isNotEmpty() &&
                        state.value.playlist.items.isEmpty()
                    ) {
                        initJob.join()
                        if (onMain { player.playbackState != Player.STATE_ENDED }) return@launchDefault
                    }
                    when (val nextItem = state.value.nextItem()) {
                        is PlaylistItem.Intro -> {
                            Timber.v("Next item is intro, so playing immediately")
                            playNextUp()
                        }

                        is PlaylistItem.Media -> {
                            val prefs = preferences.appPreferences.playbackPreferences
                            // ChiliFin: the same end rule as the PC and the browser (NextUpTiming)
                            val atEnd = NextUpTiming.atEnd(nextWhen(prefs.showNextUpWhen), prefs.autoPlayNext, hasNext = true)
                            when {
                                currentItem is PlaylistItem.Intro -> {
                                    Timber.v("Current item is intro, so playing next up immediately")
                                    playNextUp()
                                }

                                atEnd == NextUpTiming.LEAVE -> {
                                    Timber.v("Never show or auto play next up, returning")
                                    navigationManager.goBack()
                                }

                                atEnd == NextUpTiming.CARD -> {
                                    Timber.v("Setting next up to ${nextItem.id}")
                                    onMain {
                                        if (event == playbackEvent) {
                                            _state.update { it.copy(nextUp = nextItem.item, endCard = true) }
                                        }
                                    }
                                }

                                else -> {
                                    controllerViewState.showControls()
                                }
                            }
                        }

                        null -> {
                            Timber.v("No next up")
                            navigationManager.goBack()
                        }
                    }
                }
            }
        }

        // Variables for tracking segment state
        @VisibleForTesting
        internal var segmentJob: Job? = null
        private var dismissedSegments = mutableSetOf<UUID>()

        // ChiliFin: next up during the credits, see updateCreditsCard
        private var creditsCardShown = false
        private var creditsCardDismissed = false

        /**
         * Cancels listening for segments and clears current segment state
         */
        private fun resetSegmentState() {
            segmentJob?.cancel()
            dismissedSegments = mutableSetOf()
            creditsCardShown = false
            creditsCardDismissed = false
            _state.update { it.copy(currentSegment = null) }
        }

        private fun nextWhen(value: ShowNextUpWhen): String = PlaybackProfileMapping.nextWhen(value) ?: NextUpTiming.END

        /**
         * ChiliFin: shows the next up card from the start of the credits when "Show next up" is
         * "During end credits", with the rule the PC and the browser share ([NextUpTiming]). Seeking
         * back before the credits hides it again; a card dismissed with Back stays hidden until
         * playback ends.
         */
        private fun updateCreditsCard(
            segmentsItemId: UUID,
            creditsStart: Double?,
            positionTicks: Long,
            showNextUpWhen: ShowNextUpWhen,
        ) {
            if (segmentsItemId != itemId) return
            val current = state.value
            if (current.endCard) {
                creditsCardShown = false
                return
            }
            if (creditsCardShown && current.nextUp == null) {
                // Back closed the card; this tick did not hide it.
                creditsCardShown = false
                creditsCardDismissed = true
            }
            val position = positionTicks.ticks.inWholeMilliseconds / 1000.0
            val visible =
                !creditsCardDismissed &&
                    NextUpTiming.visible(nextWhen(showNextUpWhen), current.hasNext, ended = false, position = position, creditsStart = creditsStart)
            if (visible && current.nextUp == null) {
                val nextItem = current.nextItem() as? PlaylistItem.Media ?: return
                Timber.v("Setting next up during credits to ${nextItem.id}")
                val paused = !player.playWhenReady && player.playbackState != Player.STATE_ENDED
                _state.update { it.copy(nextUp = nextItem.item, pausedDuringCredits = paused || it.pausedDuringCredits) }
                creditsCardShown = true
            }
            if (!visible && creditsCardShown) {
                Timber.v("Hiding next up before the credits")
                _state.update { it.copy(nextUp = null) }
                creditsCardShown = false
            }
        }

        /** The common timeline decides overlaps, prompts and once-only automatic seeks. */
        private fun listenForSegments(itemId: UUID) {
            segmentJob?.cancel()
            segmentJob =
                viewModelScope.launchIO {
                    val response by api.mediaSegmentsApi.getItemSegments(itemId)
                    val segments = response.items.filter { it.itemId == itemId }
                    if (segments.isEmpty()) return@launchIO
                    val windows =
                        segments.map {
                            SegmentWindow(
                                it.type.serialName,
                                it.startTicks.ticks.inWholeMilliseconds / 1000.0,
                                it.endTicks.ticks.inWholeMilliseconds / 1000.0,
                            )
                        }
                    val timeline = SegmentTimeline(windows)
                    val creditsStart = NextUpTiming.creditsStart(windows.map { it.type }, windows.map { it.start })
                    while (isActive) {
                        delay(500L)
                        withContext(WholphinDispatchers.Main) {
                            if (itemId != this@PlaybackViewModel.itemId) return@withContext
                            val prefs = preferences.appPreferences
                            val position = videoPosition().milliseconds
                            updateCreditsCard(itemId, creditsStart, position.inWholeTicks, prefs.playbackPreferences.showNextUpWhen)
                            val decision = timeline.at(position.inWholeMilliseconds / 1000.0) { PlaybackProfileMapping.read(prefs, it) }
                            val auto = segments.getOrNull(decision.auto)
                            if (auto != null && timeline.claim(decision.auto)) {
                                player.seekTo(auto.endTicks.ticks.inWholeMilliseconds + 1)
                            }
                            val current =
                                when {
                                    auto != null -> MediaSegmentState(auto, interacted = true, automatic = true)
                                    decision.offer >= 0 -> {
                                        val segment = segments[decision.offer]
                                        MediaSegmentState(segment, segment.id in dismissedSegments)
                                    }

                                    decision.handled >= 0 -> MediaSegmentState(segments[decision.handled], interacted = true, automatic = true)
                                    else -> null
                                }
                            _state.update { it.copy(currentSegment = current) }
                        }
                    }
                }
        }

        fun updateSegment(
            segmentId: UUID?,
            dismissed: Boolean,
        ) {
            viewModelScope.launch(WholphinDispatchers.Main) {
                val segment = state.value.offeredSegment?.segment
                if (segment != null && segment.id == segmentId && segment.itemId == itemId) {
                    dismissedSegments.add(segment.id)
                    if (dismissed) {
                        _state.update { it.copy(currentSegment = it.currentSegment?.copy(interacted = true)) }
                    } else {
                        _state.update { it.copy(currentSegment = null) }
                        player.seekTo(segment.endTicks.ticks.inWholeMilliseconds + 1)
                    }
                }
            }
        }

        private fun listenForTranscodeReason(): Job =
            viewModelScope.launchIO {
                state.map { it.currentPlayback }.collectLatest {
                    if (it != null && it.playMethod == PlayMethod.TRANSCODE && it.transcodeInfo == null) {
                        try {
                            var transcodeInfo = it.transcodeInfo
                            while (isActive && transcodeInfo == null) {
                                delay(2.seconds)
                                transcodeInfo =
                                    api.sessionApi
                                        .getSessions(deviceId = deviceInfo.id)
                                        .content
                                        .firstOrNull()
                                        ?.transcodingInfo
                                if (transcodeInfo == null) delay(3.seconds)
                            }
                            Timber.v("transcodeInfo=$transcodeInfo")
                            updateCurrentPlayback { current ->
                                current?.copy(transcodeInfo = transcodeInfo)
                            }
                        } catch (ex: Exception) {
                            if (ex !is CancellationException) {
                                Timber.w(ex, "Exception trying to get session info")
                                updateCurrentPlayback { current ->
                                    current?.copy(transcodeInfo = null)
                                }
                            }
                        }
                    }
                }
            }

        private var lastInteractionDate: Date = Date()

        /**
         * Tracks interactions with the UI for passout protection
         */
        fun reportInteraction() {
//            Timber.v("reportInteraction")
            lastInteractionDate = Date()
            autoStartedSinceInteraction = 0
        }

        // ChiliFin: episodes started on their own since the last key press ("Still watching?")
        @Volatile
        private var autoStartedSinceInteraction = 0

        /** ChiliFin: pass out protection and "Still watching?" together, see [StillWatching] */
        fun nextUpStart(): StillWatching.NextUpStart =
            preferences.appPreferences.playbackPreferences.let {
                StillWatching.nextUpStart(
                    autoPlayNext = it.autoPlayNext,
                    passOutProtectionMs = it.passOutProtectionMs,
                    sinceInteractionMs = Date().time - lastInteractionDate.time,
                    episodeLimit = StillWatching.episodes(it),
                    autoStartedSinceInteraction = autoStartedSinceInteraction,
                )
            }

        fun shouldAutoPlayNextUp(): Boolean = nextUpStart() == StillWatching.NextUpStart.AUTO_PLAY

        /** ChiliFin: the next up countdown ran out, so the next episode starts on its own */
        fun playNextUpAutomatically() {
            if (!shouldAutoPlayNextUp()) return
            autoStartedSinceInteraction++
            playNextUp()
        }

        fun playNextUp() {
            viewModelScope.launchDefault {
                playlistMutex.withLock {
                    val state = state.value
                    if (state.hasNext) {
                        cancelUpNextEpisode()
                        val nextIndex = state.playlistIndex + 1
                        val item = state.playlist.items[nextIndex]
                        val position = if (item is PlaylistItem.Media && item.item.type == BaseItemKind.EPISODE) item.item.resumeMs else 0L
                        _state.update { it.forPlaylistEntry(nextIndex, position) }
                        playlistJob?.cancel()
                        playlistJob =
                            viewModelScope.launchDefault {
                                val played = play(item, position)
                                if (!played) {
                                    playNextUp()
                                }
                            }
                    } else {
                        Timber.w("Attempting to play next, but there are no more items")
                        return@launchDefault
                    }
                }
            }
        }

        fun playPrevious() {
            viewModelScope.launchDefault {
                playlistMutex.withLock {
                    val state = state.value
                    if (state.hasPrevious) {
                        cancelUpNextEpisode()
                        val previousIndex = state.playlistIndex - 1
                        val item = state.playlist.items[previousIndex]
                        _state.update { it.forPlaylistEntry(previousIndex, 0L) }
                        playlistJob?.cancel()
                        playlistJob =
                            viewModelScope.launchDefault {
                                val played = play(item, 0)
                                if (!played) {
                                    playPrevious()
                                }
                            }
                    } else {
                        Timber.w("Attempting to play previous, but there is none")
                        return@launchDefault
                    }
                }
            }
        }

        suspend fun cancelUpNextEpisode() {
            _state.update { it.copy(nextUp = null) }
        }

        // ChiliFin: the same title can appear more than once. Keep the selected occurrence.
        fun playItemInPlaylist(index: Int) {
            viewModelScope.launchDefault {
                playlistMutex.withLock {
                    val state = state.value
                    if (index in state.playlist.items.indices) {
                        val toPlay = state.playlist.items[index]
                        _state.update { it.forPlaylistEntry(index, 0L) }
                        playlistJob?.cancel()
                        playlistJob =
                            viewModelScope.launchDefault {
                                val played = play(toPlay, 0)
                                if (!played) {
                                    playNextUp()
                                }
                            }
                    } else {
                        Timber.w("Position not found in playlist %d", index)
                        return@launchDefault
                    }
                }
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            updateCurrentPlayback {
                it?.copy(
                    tracks = checkForSupport(tracks),
                )
            }
        }

        override fun onCues(cueGroup: CueGroup) {
            _state.update { it.copy(subtitleCues = cueGroup.cues) }
        }

        override fun onPlayerError(error: PlaybackException) {
            Timber.e(error, "Playback error")
            val failed = state.value.currentPlayback ?: return
            if (failed.playMethod == PlayMethod.TRANSCODE) {
                _state.update {
                    it.copy(loading = LoadingState.Error(context.uiString(R.string.handy_player_error), error))
                }
            } else {
                Timber.w("Playback error during ${failed.playMethod}, falling back to transcoding")
                selectStream(retry = StreamRetry.TRANSCODE)
            }
        }

        fun release() {
            Timber.v("release")
            disconnectPlayer()
            activityListener = null
        }

        fun subscribeToWebSocket() {
            subscribeJob?.cancel()
            try {
                subscribeJob =
                    viewModelScope.launch {
                        coroutineScope {
                            api.webSocket
                                .subscribe<PlaystateMessage>()
                                .onEach { message ->
                                    message.data?.let { request ->
                                        Timber.v("Received playstate request: %s", request)
                                        withContext(WholphinDispatchers.Main) {
                                            handlePlaystateRequest(request)
                                        }
                                    }
                                }.catch { ex ->
                                    Timber.e(ex, "Error in websocket subscription")
                                }.launchIn(this)
                        }
                    }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.e(ex, "Error in playback websocket subscription")
                if (viewModelScope.isActive) {
                    subscribeToWebSocket()
                }
            }
        }

        private suspend fun handlePlaystateRequest(request: PlaystateRequest) =
            withContext(WholphinDispatchers.Main) {
                when (request.command) {
                    PlaystateCommand.STOP -> {
                        release()
                        navigationManager.goBack()
                    }

                    PlaystateCommand.PAUSE -> {
                        player.pause()
                    }

                    PlaystateCommand.UNPAUSE -> {
                        player.play()
                    }

                    PlaystateCommand.NEXT_TRACK -> {
                        playNextUp()
                    }

                    PlaystateCommand.PREVIOUS_TRACK -> {
                        playPrevious()
                    }

                    PlaystateCommand.SEEK -> {
                        request.seekPositionTicks?.ticks?.let {
                            player.seekTo(it.inWholeMilliseconds)
                        }
                    }

                    PlaystateCommand.REWIND -> {
                        player.seekBack(
                            preferences.appPreferences.playbackPreferences.skipBackMs.milliseconds.manualSkip(),
                            videoPosition(),
                        )
                    }

                    PlaystateCommand.FAST_FORWARD -> {
                        player.seekForward(
                            preferences.appPreferences.playbackPreferences.skipForwardMs.milliseconds.manualSkip(),
                            videoPosition(),
                        )
                    }

                    PlaystateCommand.PLAY_PAUSE -> {
                        Util.handlePlayPauseButtonAction(player)
                    }
                }
            }

        /**
         * Atomically update [currentMediaInfo]
         */
        internal suspend fun updateCurrentMedia(block: (CurrentMediaInfo) -> CurrentMediaInfo) =
            withContext(WholphinDispatchers.Default) {
                _state.update {
                    it.copy(currentMediaInfo = block.invoke(it.currentMediaInfo))
                }
            }

        private fun updateDecoder(
            decoderName: String,
            type: MediaType,
        ) {
            viewModelScope.launchDefault {
                val codecInfo =
                    MediaCodecList(MediaCodecList.ALL_CODECS)
                        .codecInfos
                        .firstOrNull { !it.isEncoder && it.name == decoderName }
                val decoderString =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        if (codecInfo?.isHardwareAccelerated == true) {
                            "$decoderName (HW)"
                        } else {
                            decoderName
                        }
                    } else {
                        decoderName
                    }
                updateCurrentPlayback {
                    when (type) {
                        MediaType.VIDEO -> it?.copy(videoDecoder = decoderString)
                        MediaType.AUDIO -> it?.copy(audioDecoder = decoderString)
                        else -> throw IllegalArgumentException("Unsupported type: $type")
                    }
                }
            }
        }

        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            Timber.v("onVideoDecoderInitialized: decoder=$decoderName")
            updateDecoder(decoderName, MediaType.VIDEO)
        }

        override fun onVideoDisabled(
            eventTime: AnalyticsListener.EventTime,
            decoderCounters: DecoderCounters,
        ) {
            Timber.d("onVideoDisabled")
            updateCurrentPlayback { it?.copy(videoDecoder = null) }
        }

        override fun onVideoInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            decoderReuseEvaluation?.let { decoder ->
                if (decoder.result != DecoderReuseEvaluation.REUSE_RESULT_NO) {
                    Timber.d("onVideoInputFormatChanged: decoder=${decoder.decoderName}")
                    updateDecoder(decoder.decoderName, MediaType.VIDEO)
                }
            }
        }

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            Timber.d("decoder: onAudioDecoderInitialized: decoder=$decoderName")
            updateDecoder(decoderName, MediaType.AUDIO)
        }

        override fun onAudioInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            decoderReuseEvaluation?.let { decoder ->
                if (decoder.result != DecoderReuseEvaluation.REUSE_RESULT_NO) {
                    Timber.d("decoder: onAudioInputFormatChanged: decoder=${decoder.decoderName}")
                    updateDecoder(decoder.decoderName, MediaType.AUDIO)
                }
            }
        }

        override fun onAudioDisabled(
            eventTime: AnalyticsListener.EventTime,
            decoderCounters: DecoderCounters,
        ) {
            Timber.d("decoder: onAudioDisabled")
            updateCurrentPlayback { it?.copy(audioDecoder = null) }
        }

        private var subtitleDelaySaveJob: Job? = null

        fun updateSubtitleDelay(delta: Duration) {
            subtitleDelaySaveJob?.cancel()
            updateCurrentPlayback {
                it?.let {
                    val newDelay = it.subtitleDelay + delta
                    val result = it.copy(subtitleDelay = it.subtitleDelay + delta)
                    subtitleDelaySaveJob =
                        viewModelScope.launchIO {
                            // Debounce & save
                            state.value.currentItemPlayback?.let { item ->
                                delay(1500)
                                itemPlaybackRepository.saveTrackModifications(
                                    item.itemId,
                                    item.subtitleIndex,
                                    newDelay,
                                )
                            }
                        }
                    result
                }
            }
        }

        suspend fun loadSubtitleDelay() {
            state.value.currentPlayback?.let {
                if (it.subtitleIndexEnabled) {
                    val result =
                        itemPlaybackRepository.getTrackModifications(it.item.id, it.subtitleIndex)
                    if (result != null) {
                        Timber.v(
                            "Loading subtitle delay %s for track=%s, itemId=%s",
                            result.delayMs,
                            it.subtitleIndex,
                            it.item.id,
                        )
                        updateCurrentPlayback { it?.copy(subtitleDelay = result.delayMs.milliseconds) }
                    }
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            screensaverService.keepScreenOn(isPlaying)
        }

        override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
            val player = this@PlaybackViewModel.player
            if (availableCommands.contains(Player.COMMAND_PREPARE) && player is MpvPlayer) {
                // MpvPlayer is initialized, so configure subtitles
                Timber.i("Applying subtitle config to MPV")
                viewModelScope.launchDefault {
                    val configuration = context.resources.configuration
                    val density = Density(context.resources.displayMetrics.density)
                    preferences.appPreferences.interfacePreferences.subtitlesPreferences.applyToMpv(
                        configuration,
                        density,
                    )
                }
            }
        }

        fun updateDensity(density: Density) {
            Timber.d("Density changed")
            viewModelScope.launchDefault {
                val availableCommands = onMain { player.availableCommands }
                if (availableCommands.contains(Player.COMMAND_PREPARE) && player is MpvPlayer) {
                    Timber.i("Applying density change for subtitle config to MPV")
                    val configuration = context.resources.configuration
                    preferences.appPreferences.interfacePreferences.subtitlesPreferences.applyToMpv(
                        configuration,
                        density,
                    )
                }
            }
        }

        override fun onBandwidthEstimate(
            eventTime: AnalyticsListener.EventTime,
            totalLoadTimeMs: Int,
            totalBytesLoaded: Long,
            bitrateEstimate: Long,
        ) {
            Timber.v(
                "onBandwidthEstimate: totalLoadTimeMs=%s, totalBytesLoaded=%s, bitrateEstimate=%s",
                totalLoadTimeMs,
                totalBytesLoaded,
                bitrateEstimate,
            )
            if (totalLoadTimeMs > 0 && totalBytesLoaded > 0) {
                _state.update {
                    it.copy(
                        analyticsState =
                            it.analyticsState.copy(
                                bitrate = formatBitrate((totalBytesLoaded.toDouble() / (totalLoadTimeMs / 1000.0) * 8).roundToInt()),
                                bitrateEstimate = formatBitrate(bitrateEstimate.toInt()),
                            ),
                    )
                }
            }
        }

        override fun onDroppedVideoFrames(
            eventTime: AnalyticsListener.EventTime,
            droppedFrames: Int,
            elapsedMs: Long,
        ) {
            _state.update {
                it.copy(
                    analyticsState =
                        it.analyticsState.copy(
                            droppedFrames = it.analyticsState.droppedFrames + droppedFrames,
                        ),
                )
            }
        }
    }
