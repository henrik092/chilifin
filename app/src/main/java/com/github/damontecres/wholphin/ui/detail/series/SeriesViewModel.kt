package com.github.damontecres.wholphin.ui.detail.series

import android.content.Context
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ChosenStreams
import com.github.damontecres.wholphin.data.ExtrasItem
import com.github.damontecres.wholphin.data.ItemPlaybackRepository
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.DiscoverItem
import com.github.damontecres.wholphin.data.model.ItemPlayback
import com.github.damontecres.wholphin.data.model.Person
import com.github.damontecres.wholphin.data.model.Trailer
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.services.BackdropService
import com.github.damontecres.wholphin.services.ExtrasService
import com.github.damontecres.wholphin.services.FavoriteWatchManager
import com.github.damontecres.wholphin.services.MediaManagementService
import com.github.damontecres.wholphin.services.NavigationManager
import com.github.damontecres.wholphin.services.PeopleFavorites
import com.github.damontecres.wholphin.services.SeerrService
import com.github.damontecres.wholphin.services.ServerReportService
import com.github.damontecres.wholphin.services.StreamChoiceService
import com.github.damontecres.wholphin.services.ThemeSongPlayer
import com.github.damontecres.wholphin.services.TrailerService
import com.github.damontecres.wholphin.services.UserPreferencesService
import com.github.damontecres.wholphin.services.deleteItem
import com.github.damontecres.wholphin.ui.ItemRowFields
import com.github.damontecres.wholphin.ui.chili.uiString
import com.github.damontecres.wholphin.ui.equalsNotNull
import com.github.damontecres.wholphin.ui.gt
import com.github.damontecres.wholphin.ui.launchDefault
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.letNotEmpty
import com.github.damontecres.wholphin.ui.lt
import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.ui.showToast
import com.github.damontecres.wholphin.util.ApiRequestPager
import com.github.damontecres.wholphin.util.BlockingList
import com.github.damontecres.wholphin.util.DataLoadingState
import com.github.damontecres.wholphin.util.ExceptionHandler
import com.github.damontecres.wholphin.util.GetEpisodesRequestHandler
import com.github.damontecres.wholphin.util.GetItemsRequestHandler
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.successValue
import com.google.common.cache.CacheBuilder
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetEpisodesRequest
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.sdk.model.api.request.GetSimilarItemsRequest
import timber.log.Timber
import java.util.UUID

@HiltViewModel(assistedFactory = SeriesViewModel.Factory::class)
class SeriesViewModel
    @AssistedInject
    constructor(
        private val api: ApiClient,
        @param:ApplicationContext val context: Context,
        val serverRepository: ServerRepository,
        private val navigationManager: NavigationManager,
        private val itemPlaybackRepository: ItemPlaybackRepository,
        private val themeSongPlayer: ThemeSongPlayer,
        private val favoriteWatchManager: FavoriteWatchManager,
        private val peopleFavorites: PeopleFavorites,
        private val trailerService: TrailerService,
        private val extrasService: ExtrasService,
        val streamChoiceService: StreamChoiceService,
        val serverReportService: ServerReportService,
        private val userPreferencesService: UserPreferencesService,
        private val backdropService: BackdropService,
        private val seerrService: SeerrService,
        private val mediaManagementService: MediaManagementService,
        @Assisted val seriesId: UUID,
        @Assisted val seasonEpisodeIds: SeasonEpisodeIds?,
        @Assisted val seriesPageType: SeriesPageType,
    ) : ViewModel() {
        @AssistedFactory
        interface Factory {
            fun create(
                seriesId: UUID,
                seasonEpisodeIds: SeasonEpisodeIds?,
                seriesPageType: SeriesPageType,
            ): SeriesViewModel
        }

        private val _state = MutableStateFlow(SeriesState())
        val state: StateFlow<SeriesState> = _state

        val position = MutableStateFlow(SeriesOverviewPosition(0, 0))

        // ChiliFin: the series as soon as it is fetched, before seasons and episodes. The phone page
        // reuses it for its detail rows instead of fetching the same item a second time.
        private val _fetchedSeries = MutableStateFlow<BaseItem?>(null)
        val fetchedSeries: StateFlow<BaseItem?> = _fetchedSeries

        init {
            viewModelScope.launchIO {
                Timber.v("Start")
                addCloseable { themeSongPlayer.stop() }
                val series =
                    try {
                        api.userLibraryApi
                            .getItem(seriesId)
                            .content
                            .let { BaseItem(it) }
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.e(ex, "Error fetching series %s", seriesId)
                        _state.update { it.copy(series = DataLoadingState.Error(ex)) }
                        return@launchIO
                    }
                _fetchedSeries.value = series
                viewModelScope.launchDefault {
                    mediaManagementService.collectCanDelete(flowOf(series)) { canDelete ->
                        _state.update { it.copy(canDeleteSeries = canDelete) }
                    }
                }
                backdropService.submit(series)

                // ChiliFin: the initial episode list counts as request 0. A season chosen before it
                // arrives wins (see loadEpisodes).
                val initialRequest = 0
                val seasonsDeferred = getSeasons(series, seasonEpisodeIds?.seasonNumber)

                val episodeListDeferred =
                    if (seriesPageType == SeriesPageType.OVERVIEW) {
                        viewModelScope.async(WholphinDispatchers.IO) {
                            if (seasonEpisodeIds != null) {
                                loadEpisodesInternal(
                                    seasonEpisodeIds.seasonId,
                                    seasonEpisodeIds.seasonNumber,
                                    seasonEpisodeIds.episodeId,
                                    seasonEpisodeIds.episodeNumber,
                                )
                            } else {
                                seasonsDeferred.await().firstOrNull()?.let {
                                    loadEpisodesInternal(
                                        it.id,
                                        it.indexNumber,
                                        null,
                                        null,
                                    )
                                } ?: EpisodeList.Error(message = "Could not determine season")
                            }
                        }
                    } else {
                        CompletableDeferred(value = EpisodeList.Loading)
                    }
                val (seasons, episodes) =
                    try {
                        val seasons = seasonsDeferred.await()
                        val episodes = episodeListDeferred.await()
                        // Wholphin shows an initial failure for the whole page, unless a newer
                        // selection already owns the episode row.
                        if (episodes is EpisodeList.Error && episodes.exception != null &&
                            state.value.episodesRequest == initialRequest
                        ) {
                            throw episodes.exception
                        }
                        seasons to episodes
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.e(ex, "Exception fetching seasons/episodes for series %s", seriesId)
                        _state.update { it.copy(series = DataLoadingState.Error(ex)) }
                        return@launchIO
                    }
                Timber.v("Done")

                if (seriesPageType == SeriesPageType.OVERVIEW && seasonEpisodeIds != null) {
                    viewModelScope.launchIO {
                        val index =
                            (seasons as? ApiRequestPager<*>)?.let {
                                findIndexByNumberOrIdFast(
                                    targetNum = seasonEpisodeIds.seasonNumber,
                                    targetId = seasonEpisodeIds.seasonId,
                                    list = it,
                                    parentId = null,
                                    parentIndex = null,
                                )
                            } ?: 0
                        Timber.v("Got initial season index: $index")
                        // ChiliFin: keep a tab chosen meanwhile, unless it is the initial season again.
                        position.update {
                            val requested = state.value.requestedSeasonId
                            if (requested == null || requested == seasonEpisodeIds.seasonId) {
                                it.copy(seasonTabIndex = index.coerceAtLeast(0))
                            } else {
                                it
                            }
                        }
                    }
                    viewModelScope.launchIO {
                        val extras = extrasService.getExtras(seasonEpisodeIds.seasonId)
                        updateForEpisodesRequest(initialRequest) { it.copy(extras = extras) }
                    }
                }
                val remoteTrailers = trailerService.getRemoteTrailers(series)
                position.update {
                    if (state.value.episodesRequest != initialRequest) it
                    else it.copy(episodeRowIndex = (episodes as? EpisodeList.Success)?.initialEpisodeIndex ?: 0)
                }
                _state.update {
                    it.copy(
                        series = DataLoadingState.Success(series),
                        seasons = seasons,
                        // ChiliFin: a newer request already published (or will publish) its own list.
                        episodes = if (it.episodesRequest == initialRequest) episodes else it.episodes,
                        trailers = remoteTrailers,
                    )
                }

                if (seriesPageType == SeriesPageType.DETAILS) {
                    viewModelScope.launchIO {
                        trailerService.getLocalTrailers(series).letNotEmpty { localTrailers ->
                            _state.update { it.copy(trailers = localTrailers + remoteTrailers) }
                        }
                    }
                    viewModelScope.launchIO {
                        val people = peopleFavorites.getPeopleFor(series)
                        _state.update { it.copy(people = people) }
                    }
                    viewModelScope.launchIO {
                        val extras = extrasService.getExtras(series.id)
                        _state.update { it.copy(extras = extras) }
                    }
                    if (state.value.similar.isEmpty()) {
                        viewModelScope.launchIO {
                            val similar =
                                api.libraryApi
                                    .getSimilarItems(
                                        GetSimilarItemsRequest(
                                            userId = serverRepository.currentUser?.id,
                                            itemId = seriesId,
                                            fields = ItemRowFields,
                                            limit = 25,
                                        ),
                                    ).content.items
                                    .map { BaseItem(it, true) }
                            _state.update { it.copy(similar = similar) }
                        }
                    }
                    viewModelScope.launchIO {
                        val results = seerrService.similar(series).orEmpty()
                        _state.update { it.copy(discovered = results) }
                    }
                    viewModelScope.launchIO {
                        seerrService.active.collectLatest { active ->
                            val tv =
                                if (active) {
                                    try {
                                        seerrService
                                            .getTvSeries(series)
                                            ?.let { seerrService.createDiscoverItem(it) }
                                    } catch (ex: Exception) {
                                        Timber.e(ex)
                                        null
                                    }
                                } else {
                                    null
                                }
                            _state.update { it.copy(discoverSeries = tv) }
                        }
                    }
                }
                mediaManagementService.deletedItemFlow
                    .onEach { deletedItem ->
                        if (deletedItem.item.data.seriesId == seriesId) {
                            Timber.d(
                                "Item %s deleted from series %s",
                                deletedItem.item.id,
                                seriesId,
                            )
                            val seasons = getSeasons(series, seasonEpisodeIds?.seasonNumber).await()
                            _state.update { it.copy(seasons = seasons) }
                        }
                    }.catch { ex ->
                        Timber.e(ex, "Error refreshing after deleted item")
                    }.launchIn(viewModelScope)
            }
        }

        fun onResumePage() {
            state.value.series.successValue?.let { item ->
                viewModelScope.launchDefault { backdropService.submit(item) }
                viewModelScope.launchDefault {
                    themeSongPlayer.playThemeFor(seriesId)
                }
            }
        }

        fun refresh() {
            state.value.series.successValue?.let { item ->
                viewModelScope.launchIO {
                    (state.value.seasons as? ApiRequestPager<*>)?.refresh()
                }
            }
        }

        fun release() {
            themeSongPlayer.stop()
        }

        private fun getSeasons(
            series: BaseItem,
            seasonNum: Int?,
        ): Deferred<List<BaseItem?>> =
            viewModelScope.async(WholphinDispatchers.IO) {
                Timber.v("getSeasons for %s", series.id)
                val request =
                    GetItemsRequest(
                        parentId = series.id,
                        recursive = false,
                        includeItemTypes = listOf(BaseItemKind.SEASON),
                        sortBy = listOf(ItemSortBy.INDEX_NUMBER),
                        sortOrder = listOf(SortOrder.ASCENDING),
                        enableUserData = seriesPageType == SeriesPageType.DETAILS,
                        fields =
                            if (seriesPageType == SeriesPageType.DETAILS) {
                                listOf(
                                    ItemFields.PRIMARY_IMAGE_ASPECT_RATIO,
                                    ItemFields.CAN_DELETE,
                                )
                            } else {
                                listOf(
                                    ItemFields.CAN_DELETE,
                                )
                            },
                    )
                val pager =
                    ApiRequestPager(
                        api,
                        request,
                        GetItemsRequestHandler,
                        viewModelScope,
                        pageSize = 20,
                    ).init(seasonNum ?: 0)
                pager
            }

        private suspend fun loadEpisodesInternal(
            seasonId: UUID,
            seasonNum: Int?,
            episodeId: UUID?,
            episodeNumber: Int?,
        ): EpisodeList =
            try {
                val request =
                    GetEpisodesRequest(
                        seriesId = seriesId,
                        seasonId = seasonId,
                        sortBy = ItemSortBy.INDEX_NUMBER,
                        fields =
                            listOf(
                                ItemFields.MEDIA_SOURCES,
                                ItemFields.MEDIA_SOURCE_COUNT,
                                ItemFields.OVERVIEW,
                                ItemFields.CUSTOM_RATING,
                                ItemFields.PRIMARY_IMAGE_ASPECT_RATIO,
                                ItemFields.CAN_DELETE,
                                ItemFields.PARENT_ID,
                            ),
                    )
                Timber.v(
                    "loadEpisodesInternal: episodeId=%s, episodeNumber=%s",
                    episodeId,
                    episodeNumber,
                )
                val pager = ApiRequestPager(api, request, GetEpisodesRequestHandler, viewModelScope)
                pager.init(episodeNumber ?: 0)
                val initialIndex =
                    if (episodeId != null || episodeNumber != null) {
                        findIndexByNumberOrIdFast(
                            targetNum = episodeNumber,
                            targetId = episodeId,
                            list = pager,
                            parentId = seasonId,
                            parentIndex = seasonNum,
                        ).coerceAtLeast(0)
                    } else {
                        // Force the first page to be fetched
                        if (pager.isNotEmpty()) {
                            pager.getBlocking(0)
                        }
                        0
                    }
                Timber.v("Loaded ${pager.size} episodes for season $seasonId, initialIndex=$initialIndex")
                EpisodeList.Success(seasonId, pager, initialIndex)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Error loading episodes for $seriesId for season $seasonId")
                EpisodeList.Error(e)
            }

        // ChiliFin: the running answers of the newest loadEpisodes call; older ones are cancelled.
        private var episodesJob: Job? = null
        private var extrasJob: Job? = null

        /**
         * ChiliFin: applies [change] only while [request] is still the newest episode request, so
         * a slower answer (success, error or extras) for an earlier choice cannot replace it.
         */
        private inline fun updateForEpisodesRequest(
            request: Int,
            crossinline change: (SeriesState) -> SeriesState,
        ) {
            _state.update { if (it.episodesRequest == request) change(it) else it }
        }

        fun loadEpisodes(
            seasonId: UUID,
            seasonNum: Int?,
        ) {
            // ChiliFin: number every request (also a reload of the same season) in the same atomic
            // update that shows the loading state; only the newest request may publish.
            val request =
                _state
                    .updateAndGet {
                        val currentEpisodes = it.episodes as? EpisodeList.Success
                        val next =
                            it.copy(episodesRequest = it.episodesRequest + 1, requestedSeasonId = seasonId)
                        if (currentEpisodes == null || currentEpisodes.seasonId != seasonId) {
                            next.copy(
                                peopleInEpisode = PeopleInItem(),
                                episodes = EpisodeList.Loading,
                                extras = emptyList(),
                            )
                        } else {
                            next
                        }
                    }.episodesRequest
            episodesJob?.cancel()
            extrasJob?.cancel()
            episodesJob =
                viewModelScope.launchIO(ExceptionHandler(true)) {
                    val episodes = loadEpisodesInternal(seasonId, seasonNum, null, null)
                    updateForEpisodesRequest(request) { it.copy(episodes = episodes) }
                }
            extrasJob =
                viewModelScope.launchIO {
                    val extras = extrasService.getExtras(seasonId)
                    updateForEpisodesRequest(request) { it.copy(extras = extras) }
                }
        }

        fun setWatched(
            itemId: UUID,
            played: Boolean,
            listIndex: Int?,
        ): Job {
            // ChiliFin: listIndex belongs to the list on screen now, not to one loaded meanwhile.
            val episodes = state.value.episodes
            return viewModelScope.launch(WholphinDispatchers.IO + ExceptionHandler()) {
                favoriteWatchManager.setWatched(itemId, played)
                listIndex?.let {
                    refreshEpisode(itemId, listIndex, episodes)
                }
            }
        }

        private fun updateSeries() {
            viewModelScope.launchIO {
                try {
                    val series =
                        api.userLibraryApi
                            .getItem(seriesId)
                            .content
                            .let(::BaseItem)
                    _state.update { it.copy(series = DataLoadingState.Success(series)) }
                    viewModelScope.launchIO {
                        val people = peopleFavorites.getPeopleFor(series)
                        _state.update { it.copy(people = people) }
                    }
                    viewModelScope.launchIO {
                        val seasons = getSeasons(series, null).await()
                        _state.update { it.copy(seasons = seasons) }
                    }
                } catch (ex: Exception) {
                    Timber.e(ex, "Error updating series")
                    showToast(context, context.uiString(R.string.chili_series_update_failed))
                }
            }
        }

        fun setFavorite(
            itemId: UUID,
            favorite: Boolean,
            listIndex: Int?,
        ): Job {
            // ChiliFin: listIndex belongs to the list on screen now, not to one loaded meanwhile.
            val episodes = state.value.episodes
            return viewModelScope.launch(ExceptionHandler() + WholphinDispatchers.IO) {
                favoriteWatchManager.setFavorite(itemId, favorite)
                if (listIndex != null) {
                    refreshEpisode(itemId, listIndex, episodes)
                } else {
                    updateSeries()
                }
            }
        }

        fun setSeasonWatched(
            seasonId: UUID,
            played: Boolean,
        ) = viewModelScope.launch(WholphinDispatchers.IO + ExceptionHandler()) {
            setWatched(seasonId, played, null)
            updateSeries()
        }

        fun setWatchedSeries(played: Boolean) =
            viewModelScope.launch(ExceptionHandler() + WholphinDispatchers.IO) {
                favoriteWatchManager.setWatched(seriesId, played)
                updateSeries()
            }

        fun refreshEpisode(
            itemId: UUID,
            listIndex: Int,
        ): Job = refreshEpisode(itemId, listIndex, state.value.episodes)

        private fun refreshEpisode(
            itemId: UUID,
            listIndex: Int,
            eps: EpisodeList,
        ): Job =
            viewModelScope.launch(ExceptionHandler() + WholphinDispatchers.IO) {
                // ChiliFin: [listIndex] belongs to [eps]; refresh only while its season is still on
                // screen (possibly reloaded). The pager publishes the refreshed page itself; writing
                // the list back could replace the list of a season chosen meanwhile.
                val current = state.value.episodes
                if (eps is EpisodeList.Success && current is EpisodeList.Success &&
                    current.seasonId == eps.seasonId && current.episodes.getOrNull(listIndex)?.id == itemId
                ) {
                    current.episodes.refreshItem(listIndex, itemId)
                }
                // Kind of hack to ensure the backdrop is reloaded if needed
                state.value.series.successValue
                    ?.let { backdropService.submit(it) }
            }

        /**
         * Play whichever episode is next up for series or else the first episode
         */
        fun playNextUp() {
            viewModelScope.launch(ExceptionHandler() + WholphinDispatchers.IO) {
                val result by api.tvShowsApi.getNextUp(seriesId = seriesId)
                val nextUp =
                    result.items.firstOrNull() ?: api.tvShowsApi
                        .getEpisodes(
                            seriesId,
                            limit = 1,
                        ).content.items
                        .firstOrNull()
                if (nextUp != null) {
                    withContext(WholphinDispatchers.Main) {
                        navigateTo(Destination.Playback(BaseItem(nextUp)))
                    }
                } else {
                    showToast(
                        context,
                        context.uiString(R.string.chili_missing_episode),
                        Toast.LENGTH_SHORT,
                    )
                }
            }
        }

        fun navigateTo(destination: Destination) {
            release()
            navigationManager.navigateTo(destination)
        }

        private var chosenStreamsJob: Job? = null

        fun lookUpChosenTracks(
            itemId: UUID,
            item: BaseItem,
        ) {
            chosenStreamsJob?.cancel()
            chosenStreamsJob =
                viewModelScope.launchIO {
                    val result =
                        itemPlaybackRepository.getSelectedTracks(
                            itemId,
                            item,
                            userPreferencesService.getCurrent(),
                        )
                    _state.update { it.copy(chosenStreams = result) }
                }
        }

        fun savePlayVersion(
            item: BaseItem,
            sourceId: UUID,
        ) {
            viewModelScope.launchIO {
                val prefs = userPreferencesService.getCurrent()
                val result = itemPlaybackRepository.savePlayVersion(item.id, sourceId)
                val chosen =
                    result?.let {
                        itemPlaybackRepository.getChosenItemFromPlayback(item, result, prefs)
                    }
                _state.update { it.copy(chosenStreams = chosen) }
            }
        }

        fun saveTrackSelection(
            item: BaseItem,
            itemPlayback: ItemPlayback?,
            trackIndex: Int,
            type: MediaStreamType,
        ) {
            viewModelScope.launchIO {
                val prefs = userPreferencesService.getCurrent()
                val result =
                    itemPlaybackRepository.saveTrackSelection(
                        item = item,
                        itemPlayback = itemPlayback,
                        trackIndex = trackIndex,
                        type = type,
                    )
                val chosen = itemPlaybackRepository.getChosenItemFromPlayback(item, result, prefs)
                _state.update { it.copy(chosenStreams = chosen) }
            }
        }

        private var peopleInEpisodeJob: Job? = null
        private val peopleInEpisodeCache =
            CacheBuilder
                .newBuilder()
                .maximumSize(25)
                .build<UUID, Deferred<PeopleInItem>>()

        suspend fun lookupPeopleInEpisode(item: BaseItem) {
            peopleInEpisodeJob?.cancel()
            if (state.value.peopleInEpisode.itemId != item.id) {
                _state.update { it.copy(peopleInEpisode = PeopleInItem()) }
                val result =
                    peopleInEpisodeCache
                        .get(item.id) {
                            viewModelScope.async(WholphinDispatchers.IO) {
                                val list =
                                    api.userLibraryApi
                                        .getItem(item.id)
                                        .content.people
                                        ?.map { Person.fromDto(context, it, api) }
                                        .orEmpty()

                                PeopleInItem(item.id, list)
                            }
                        }
                peopleInEpisodeJob =
                    viewModelScope.launch(ExceptionHandler()) {
                        delay(250)
                        val peopleInEpisode = result.await()
                        _state.update { it.copy(peopleInEpisode = peopleInEpisode) }
                    }
            }
        }

        fun clearChosenStreams(
            item: BaseItem,
            chosenStreams: ChosenStreams?,
        ) {
            viewModelScope.launchIO {
                itemPlaybackRepository.deleteChosenStreams(chosenStreams)
                lookUpChosenTracks(item.id, item)
            }
        }

        fun deleteItem(item: BaseItem) {
            deleteItem(context, mediaManagementService, item) {
                viewModelScope.launchDefault {
                    if (item.type == BaseItemKind.SERIES) {
                        navigationManager.goBack()
                    } else if (seriesPageType == SeriesPageType.DETAILS) {
                        state.value.series.successValue?.let { series ->
                            val seasons = getSeasons(series, null).await()
                            if (seasons.isEmpty()) {
                                navigationManager.goBack()
                            } else {
                                _state.update { it.copy(seasons = seasons) }
                            }
                        }
                    } else {
                        // ChiliFin: the index belongs to the season that was on screen at deletion.
                        val snapshot = state.value
                        val list = snapshot.episodes as? EpisodeList.Success ?: return@launchDefault
                        val index = position.value.episodeRowIndex
                        val pager = list.episodes
                        if (item.data.seasonId != null && item.data.seasonId != list.seasonId) return@launchDefault
                        pager.refreshPagesAfter(index)
                        if (state.value.episodesRequest != snapshot.episodesRequest) return@launchDefault
                        if (pager.isEmpty()) {
                            navigationManager.goBack()
                        } else {
                            val next = index.coerceAtMost(pager.lastIndex)
                            updateForEpisodesRequest(snapshot.episodesRequest) {
                                it.copy(episodes = list.copy(initialEpisodeIndex = next))
                            }
                            if (next != index) {
                                position.update {
                                    if (state.value.episodesRequest == snapshot.episodesRequest) it.copy(episodeRowIndex = next) else it
                                }
                            }
                        }
                    }
                }
            }
        }

        suspend fun canDelete(item: BaseItem): Boolean = mediaManagementService.canDelete(item)

        fun canDelete(
            item: BaseItem,
            appPreferences: AppPreferences,
        ): Boolean = mediaManagementService.canDelete(item, appPreferences)
    }

sealed interface EpisodeList {
    data object Loading : EpisodeList

    data class Error(
        val message: String? = null,
        val exception: Throwable? = null,
    ) : EpisodeList {
        constructor(exception: Throwable) : this(null, exception)
    }

    data class Success(
        val seasonId: UUID,
        val episodes: ApiRequestPager<GetEpisodesRequest>,
        val initialEpisodeIndex: Int,
    ) : EpisodeList
}

data class PeopleInItem(
    val itemId: UUID? = null,
    val people: List<Person> = listOf(),
)

enum class SeriesPageType {
    DETAILS,
    OVERVIEW,
}

private fun checkNumberOrId(
    targetNum: Int?,
    targetId: UUID?,
    indexNumber: Int?,
    id: UUID?,
): Boolean = equalsNotNull(targetId, id) || equalsNotNull(indexNumber, targetNum)

private fun checkParent(
    parentId: UUID?,
    parentIndex: Int?,
    item: BaseItem?,
) = if (parentId != null || parentIndex != null) {
    equalsNotNull(parentId, item?.data?.parentId) ||
        equalsNotNull(parentIndex, item?.data?.parentIndexNumber)
} else {
    true
}

/**
 * Find the index in the [list] where the item's `indexNumber`==[targetNum] or `id`==[targetId]
 *
 * If the list is smaller than its page size, then the entire dataset is cached and
 * [BlockingList.indexOfBlocking] is used, otherwise this function calls [findIndexByNumberOrId]
 */
suspend fun findIndexByNumberOrIdFast(
    targetNum: Int?,
    targetId: UUID?,
    list: ApiRequestPager<*>,
    parentId: UUID?,
    parentIndex: Int?,
): Int =
    if (list.size <= list.pageSize) {
        Timber.v("Using findIndexByNumberOrIdFast indexOfBlocking method")
        list.indexOfBlocking {
            checkNumberOrId(targetNum, targetId, it?.indexNumber, it?.id) &&
                checkParent(parentId, parentIndex, it)
        }
    } else {
        findIndexByNumberOrId(
            targetNum,
            targetId,
            list as BlockingList<BaseItem?>,
            parentId,
            parentIndex,
        )
    }

/**
 * Find the index in the [list] where the item's `indexNumber`==[targetNum] or `id`==[targetId]
 *
 * This is necessary in cases where items are missing. E.g. if looking for episode 4 but
 * episodes 2 & 3 is missing, then the index in the list for episode 4 will be `1`.
 *
 * @param targetNum the 1-index season or episode number
 * @param targetId the season or episode ID
 *
 * @return the index within [list] that matches, or zero if no match is found
 */
suspend fun findIndexByNumberOrId(
    targetNum: Int?,
    targetId: UUID?,
    list: BlockingList<BaseItem?>,
    parentId: UUID? = null,
    parentIndex: Int? = null,
): Int {
    Timber.v("Using findIndexByNumberOrId")
    // Adjust for 1-based numbers
    val listIndex = targetNum?.minus(1)?.coerceAtLeast(0)
    val index =
        if (targetId != null && (targetNum == null || listIndex !in list.indices)) {
            // No hint info, so have to check everything
            list
                .indexOfBlocking {
                    checkNumberOrId(targetNum, targetId, it?.indexNumber, it?.id)
                }.coerceAtLeast(0)
        } else if (listIndex != null && listIndex in list.indices) {
            searchList(listIndex, targetNum, targetId, list, parentId, parentIndex)
        } else {
            0
        }
    return index
}

private suspend fun searchList(
    listIndex: Int,
    targetNum: Int,
    targetId: UUID?,
    list: BlockingList<BaseItem?>,
    parentId: UUID?,
    parentIndex: Int?,
): Int {
    var index = listIndex
    var item = list.getBlocking(index)
    if ((parentId != null || parentIndex != null) && !checkParent(parentId, parentIndex, item)) {
        var leftIndex = listIndex - 1
        var rightIndex = listIndex + 1
        // Search before & after to find an episode with the right parent
        while (leftIndex in list.indices || rightIndex in list.indices) {
            if (leftIndex in list.indices) {
                val left = list.getBlocking(leftIndex)
                if (checkParent(parentId, parentIndex, left)) {
                    index = leftIndex
                    break
                }
            }
            if (rightIndex in list.indices) {
                val right = list.getBlocking(rightIndex)
                if (checkParent(parentId, parentIndex, right)) {
                    index = rightIndex
                    break
                }
            }
            leftIndex--
            rightIndex++
        }
        // Search for the right episode starting from this new one
        item = list.getBlocking(index)
    }
    val num = item?.indexNumber
    if (num.lt(targetNum)) {
        for (i in listIndex + 1 until list.size) {
            val item = list.getBlocking(i)
            if (checkNumberOrId(targetNum, targetId, item?.indexNumber, item?.id) &&
                checkParent(parentId, parentIndex, item)
            ) {
                return i
            }
        }
        return 0
    } else if (num.gt(targetNum)) {
        for (i in listIndex - 1 downTo 0) {
            val item = list.getBlocking(i)
            if (checkNumberOrId(targetNum, targetId, item?.indexNumber, item?.id) &&
                checkParent(parentId, parentIndex, item)
            ) {
                return i
            }
        }
        return 0
    } else if (checkNumberOrId(targetNum, targetId, item?.indexNumber, item?.id) &&
        checkParent(parentId, parentIndex, item)
    ) {
        return index
    } else {
        return list
            .indexOfBlocking {
                checkNumberOrId(targetNum, targetId, it?.indexNumber, it?.id) &&
                    checkParent(parentId, parentIndex, item)
            }.coerceAtLeast(0)
    }
}

data class SeriesState(
    val series: DataLoadingState<BaseItem> = DataLoadingState.Pending,
    val seasons: List<BaseItem?> = emptyList(),
    val episodes: EpisodeList = EpisodeList.Loading,
    val trailers: List<Trailer> = emptyList(),
    val extras: List<ExtrasItem> = emptyList(),
    val people: List<Person> = emptyList(),
    val similar: List<BaseItem> = emptyList(),
    val canDeleteSeries: Boolean = false,
    val peopleInEpisode: PeopleInItem = PeopleInItem(),
    val discovered: List<DiscoverItem> = emptyList(),
    val discoverSeries: DiscoverItem? = null,
    val chosenStreams: ChosenStreams? = null,
    // ChiliFin: number of the newest episode request (0 = the initial list) and its season;
    // answers for older requests are dropped.
    val episodesRequest: Int = 0,
    val requestedSeasonId: UUID? = null,
)
