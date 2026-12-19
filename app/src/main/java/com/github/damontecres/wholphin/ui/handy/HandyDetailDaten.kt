package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Data behind the detail pages (movie, episode, series extras): the item plus trailers, cast,
// chapters, extras, similar items and the chosen version/tracks. Uses
// the same Wholphin services as MovieViewModel/SeriesViewModel/EpisodeViewModel, but without their
// TV navigation (NavigationManager), theme song and backdrop side effects.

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
import com.github.damontecres.wholphin.data.model.Chapter
import com.github.damontecres.wholphin.data.model.Person
import com.github.damontecres.wholphin.data.model.Trailer
import com.github.damontecres.wholphin.services.ExtrasService
import com.github.damontecres.wholphin.services.FavoriteWatchManager
import com.github.damontecres.wholphin.services.MediaManagementService
import com.github.damontecres.wholphin.services.TrailerService
import com.github.damontecres.wholphin.services.UserPreferencesService
import com.github.damontecres.wholphin.ui.chili.uiString
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.util.DataLoadingState
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.request.GetSimilarItemsRequest
import timber.log.Timber
import java.util.UUID

/** How much a detail page needs besides the item itself. */
enum class HandyDetailUmfang {
    /** Movie: everything. */
    VOLL,

    /** Series header: trailers, cast, extras, similar; no tracks (a series has no streams). */
    SERIE,

    /** Episode sheet: tracks, chapters and guest cast, no similar items. */
    FOLGE,
}

/** An extra (featurette, deleted scene ...) as one tile; [art] is the kind of extra, if it is not the title. */
data class HandyExtra(
    val item: BaseItem,
    val titel: String,
    val art: String?,
)

data class HandyDetailZustand(
    val laden: DataLoadingState<BaseItem> = DataLoadingState.Loading,
    val trailer: List<Trailer> = emptyList(),
    val personen: List<Person> = emptyList(),
    val kapitel: List<Chapter> = emptyList(),
    val extras: List<HandyExtra> = emptyList(),
    val aehnliche: List<BaseItem> = emptyList(),
    val gewaehlt: ChosenStreams? = null,
) {
    val item: BaseItem? get() = (laden as? DataLoadingState.Success)?.data
}

/** Wholphin's grouped extras as a flat list of tiles (a group of 5 deleted scenes becomes 5 tiles). */
fun extrasFlach(extras: List<ExtrasItem>): List<HandyExtra> =
    extras.flatMap { extra ->
        when (extra) {
            is ExtrasItem.Single -> listOf(HandyExtra(extra.item, extra.title, extra.subtitle))
            is ExtrasItem.Group -> extra.items.map { HandyExtra(it, it.name ?: extra.title, extra.title) }
        }
    }

@HiltViewModel(assistedFactory = HandyDetailViewModel.Factory::class)
class HandyDetailViewModel
    @AssistedInject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val api: ApiClient,
        private val serverRepository: ServerRepository,
        private val itemPlaybackRepository: ItemPlaybackRepository,
        private val userPreferencesService: UserPreferencesService,
        private val favoriteWatchManager: FavoriteWatchManager,
        private val trailerService: TrailerService,
        private val extrasService: ExtrasService,
        private val mediaManagementService: MediaManagementService,
        @Assisted private val id: UUID,
        @Assisted private val umfang: HandyDetailUmfang,
    ) : ViewModel() {
        @AssistedFactory
        interface Factory {
            fun create(
                id: UUID,
                umfang: HandyDetailUmfang,
            ): HandyDetailViewModel
        }

        /** Items deleted anywhere in the app (replays the last one): the page closes if it is its item. */
        val geloescht = mediaManagementService.deletedItemFlow

        private val _zustand = MutableStateFlow(HandyDetailZustand())
        val zustand: StateFlow<HandyDetailZustand> = _zustand
        private var laufend: Job? = null

        /** true once a load fetched the side rows (trailers, extras, similar) to the end. */
        @Volatile
        private var seitenFertig = false

        init {
            // The series page hands over the series its SeriesViewModel already fetched
            // (serieUebernehmen) instead of a second request for the same item.
            if (umfang != HandyDetailUmfang.SERIE) laden()
        }

        /**
         * First load of the series page from the [serie] that SeriesViewModel already fetched. Does
         * nothing once a load succeeded or while one runs; later refreshes fetch the item as usual.
         */
        fun serieUebernehmen(serie: BaseItem) {
            if (serie.id != id || _zustand.value.item != null || laufend?.isActive == true) return
            laden(still = false, vorhanden = serie)
        }

        /**
         * Loads the item and everything around it. With [still] the page keeps the old data until the
         * answer is there, and only what can change (user data, tracks) is fetched again;
         * side rows that no load has fetched yet (e.g. a first load cancelled by this one) come along.
         */
        fun laden(still: Boolean = false): Job = laden(still, vorhanden = null)

        /** [vorhanden]: the item, already fetched elsewhere; then only the rows around it are loaded. */
        private fun laden(
            still: Boolean,
            vorhanden: BaseItem?,
        ): Job {
            laufend?.cancel()
            if (!still) _zustand.value = HandyDetailZustand()
            val mitSeiten = !still || !seitenFertig
            var itemGeladen = false
            return viewModelScope
                .launchIO {
                    val item =
                        vorhanden ?: try {
                            BaseItem(api.userLibraryApi.getItem(id).content)
                        } catch (ex: CancellationException) {
                            throw ex
                        } catch (ex: Exception) {
                            Timber.e(ex, "chillfin: loading details of %s failed", id)
                            // A failed quiet refresh keeps the page on screen.
                            if (!still || _zustand.value.item == null) {
                                _zustand.update { it.copy(laden = DataLoadingState.Error(ex)) }
                            }
                            return@launchIO
                        }
                    ensureActive()
                    itemGeladen = true
                    // The item menu checks delete permission itself when opened.
                    _zustand.update {
                        it.copy(
                            laden = DataLoadingState.Success(item),
                            kapitel = Chapter.fromDto(item.data),
                        )
                    }
                    val standaloneVideo = item.type == BaseItemKind.VIDEO
                    if (umfang != HandyDetailUmfang.SERIE) {
                        launch { gewaehltLaden(item) }
                    }
                    if (!standaloneVideo) {
                        launch {
                            // Only the person page shows favorite status. Keep every credit in server
                            // order, including multiple roles, without looking up users' favorites.
                            val personen =
                                sicher(emptyList()) {
                                    item.data.people.orEmpty().map { Person.fromDto(context, it, api) }
                                }
                            ensureActive()
                            _zustand.update { it.copy(personen = personen) }
                        }
                    }
                    if (!mitSeiten || standaloneVideo) return@launchIO
                    if (umfang != HandyDetailUmfang.FOLGE) {
                        launch {
                            val entfernt = sicher(emptyList()) { trailerService.getRemoteTrailers(item) }
                            _zustand.update { it.copy(trailer = entfernt) }
                            val lokal = sicher(emptyList()) { trailerService.getLocalTrailers(item) }
                            if (lokal.isNotEmpty()) _zustand.update { it.copy(trailer = lokal + entfernt) }
                        }
                        launch {
                            val aehnliche =
                                sicher(emptyList()) {
                                    api.libraryApi
                                        .getSimilarItems(
                                            GetSimilarItemsRequest(
                                                userId = serverRepository.currentUser?.id,
                                                itemId = id,
                                                // Tiles need the aspect ratio and the menu can fall
                                                // back to this item if loading full details fails.
                                                fields = listOf(ItemFields.PRIMARY_IMAGE_ASPECT_RATIO, ItemFields.CAN_DELETE),
                                                limit = 25,
                                            ),
                                        ).content.items
                                        .map { BaseItem(it) }
                                }
                            _zustand.update { it.copy(aehnliche = aehnliche) }
                        }
                    }
                    if (umfang != HandyDetailUmfang.FOLGE) {
                        launch {
                            val extras = sicher(emptyList()) { extrasFlach(extrasService.getExtras(id)) }
                            _zustand.update { it.copy(extras = extras) }
                        }
                    }
                }.also { job ->
                    laufend = job
                    // Completed without cancellation: the side rows (if fetched) are all there.
                    job.invokeOnCompletion { grund -> if (grund == null && itemGeladen && mitSeiten) seitenFertig = true }
                }
        }

        private suspend fun gewaehltLaden(item: BaseItem) {
            val gewaehlt =
                sicher(null) {
                    itemPlaybackRepository.getSelectedTracks(item.id, item, userPreferencesService.getCurrent())
                }
            _zustand.update { it.copy(gewaehlt = gewaehlt) }
        }

        /** Saves the chosen version (media source) for playback, as MovieViewModel.savePlayVersion. */
        fun versionWaehlen(sourceId: UUID) {
            val item = _zustand.value.item ?: return
            viewModelScope.launchIO {
                try {
                    itemPlaybackRepository.savePlayVersion(item.id, sourceId)
                    gewaehltLaden(item)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    fehler(ex)
                }
            }
        }

        /** Saves an audio or subtitle choice ([index] is the stream index or a TrackIndex constant). */
        fun spurWaehlen(
            typ: MediaStreamType,
            index: Int,
        ) {
            val item = _zustand.value.item ?: return
            viewModelScope.launchIO {
                try {
                    itemPlaybackRepository.saveTrackSelection(item, _zustand.value.gewaehlt?.itemPlayback, index, typ)
                    gewaehltLaden(item)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    fehler(ex)
                }
            }
        }

        /** Forgets the saved version/track choices of this item (and its series' language choice). */
        fun wahlLoeschen() {
            val item = _zustand.value.item ?: return
            viewModelScope.launchIO {
                try {
                    itemPlaybackRepository.deleteChosenStreams(_zustand.value.gewaehlt)
                    gewaehltLaden(item)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    fehler(ex)
                }
            }
        }

        /** Favorite on/off for this item or a person ([ziel]); [onFertig] runs on the main thread after success. */
        fun favorit(
            ziel: UUID,
            wert: Boolean,
            onFertig: () -> Unit,
        ) = aendern(onFertig) { favoriteWatchManager.setFavorite(ziel, wert) }

        /** Watched on/off for this item or a season; marks all children for a series or season. */
        fun gesehen(
            ziel: UUID,
            wert: Boolean,
            onFertig: () -> Unit,
        ) = aendern(onFertig) { favoriteWatchManager.setWatched(ziel, wert) }

        private fun aendern(
            onFertig: () -> Unit,
            aktion: suspend () -> Unit,
        ) {
            viewModelScope.launchIO {
                try {
                    aktion()
                    // onFertig calls handyAktionen().geaendert(); the page reloads through that.
                    withContext(Dispatchers.Main) { onFertig() }
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    fehler(ex)
                }
            }
        }

        private suspend fun fehler(ex: Exception) {
            Timber.e(ex, "chillfin: action on %s failed", id)
            withContext(Dispatchers.Main) {
                Toast
                    .makeText(context, context.uiString(R.string.handy_details_action_failed, ex.localizedMessage ?: ""), Toast.LENGTH_SHORT)
                    .show()
            }
        }
    }

/** Runs [block]; on an error logs it and returns [ersatz] (side rows must not break the page). */
internal suspend fun <T> sicher(
    ersatz: T,
    block: suspend () -> T,
): T =
    try {
        block()
    } catch (ex: CancellationException) {
        throw ex
    } catch (ex: Exception) {
        Timber.w(ex, "chillfin: side data not loaded")
        ersatz
    }
