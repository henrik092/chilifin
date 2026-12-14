package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Seerr detail page of a movie or series, with request (seasons, 4K, quality profile, root
// folder), cancel and "Open in library". Behaviour follows Wholphin's DiscoverMovieViewModel,
// DiscoverSeriesViewModel, RequestMovie and RequestSeasons (GPL-2.0); own ViewModel because
// Wholphin's navigate through the TV-only NavigationManager.

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.api.seerr.model.CreditCast
import com.github.damontecres.wholphin.api.seerr.model.CreditCrew
import com.github.damontecres.wholphin.api.seerr.model.MediaRequest
import com.github.damontecres.wholphin.api.seerr.model.RelatedVideo
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.DiscoverItem
import com.github.damontecres.wholphin.data.model.RemoteTrailer
import com.github.damontecres.wholphin.data.model.SeerrAvailability
import com.github.damontecres.wholphin.data.model.SeerrItemType
import com.github.damontecres.wholphin.services.SeerrConnectionStatus
import com.github.damontecres.wholphin.services.SeerrServerRepository
import com.github.damontecres.wholphin.services.SeerrService
import com.github.damontecres.wholphin.services.jellyfinId
import com.github.damontecres.wholphin.ui.detail.discover.RequestSeason
import com.github.damontecres.wholphin.ui.detail.discover.SeerrProfile
import com.github.damontecres.wholphin.ui.detail.discover.SeerrRequestData
import com.github.damontecres.wholphin.ui.detail.discover.RequestOptions
import com.github.damontecres.wholphin.ui.detail.discover.SeerrRequestPage
import com.github.damontecres.wholphin.ui.detail.discover.SeerrRootFolder
import com.github.damontecres.wholphin.ui.detail.discover.StaleRequest
import com.github.damontecres.wholphin.ui.detail.discover.cancelRequest
import com.github.damontecres.wholphin.ui.detail.discover.cancellableRequests
import com.github.damontecres.wholphin.ui.detail.discover.editing
import com.github.damontecres.wholphin.ui.detail.discover.existingSeasons
import com.github.damontecres.wholphin.ui.detail.discover.initialSeasons
import com.github.damontecres.wholphin.ui.detail.discover.movie
import com.github.damontecres.wholphin.ui.detail.discover.overrides
import com.github.damontecres.wholphin.ui.detail.discover.requestLabel
import com.github.damontecres.wholphin.ui.detail.discover.requestSeasonLabel
import com.github.damontecres.wholphin.ui.detail.discover.requestSeasons
import com.github.damontecres.wholphin.ui.detail.discover.selectableSeasons
import com.github.damontecres.wholphin.ui.detail.discover.series
import com.github.damontecres.wholphin.ui.detail.discover.seriesAvailability
import com.github.damontecres.wholphin.ui.detail.discover.submitRequest
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.toLocalDate
import com.github.damontecres.wholphin.util.DataLoadingState
import com.github.damontecres.wholphin.util.WholphinDispatchers
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import timber.log.Timber

/** Seerr detail page of a movie or series. */
@Serializable
data class HandySeerrDetailZiel(
    val item: DiscoverItem,
    val nr: Long,
) : HandyZiel.EigeneSeite {
    override fun ohneNr(): HandyZiel = copy(nr = 0)

    @Composable
    override fun Inhalt() {
        HandySeerrDetailSeite(this)
    }
}

/** What the page shows of a movie or series. */
data class SeerrDetail(
    val requestPage: SeerrRequestPage,
    val titel: String?,
    val jahr: Int?,
    val tagline: String?,
    val ueberblick: String?,
    val genres: List<String>,
    /** Runtime in minutes (movie) or number of seasons (series). */
    val laufzeitMin: Int?,
    val staffelZahl: Int?,
    val bewertung: Double?,
    val posterUrl: String?,
    val backdropUrl: String?,
    val verfuegbarkeit: SeerrAvailability,
    val staffeln: List<RequestSeason>,
    val staffeln4k: List<RequestSeason>,
    val abbrechbar: List<MediaRequest>,
    val jellyfinId: UUID?,
    val personen: List<DiscoverItem>,
    val trailer: RemoteTrailer?,
) {
    val istSerie get() = requestPage.isSeries
}

/** Which requests the user may make for this type. */
data class SeerrRechte(
    val normal: Boolean = false,
    val vierK: Boolean = false,
) {
    val irgendwas: Boolean get() = normal || vierK
}

/** State of the request sheet: profiles and folders are loaded when it opens (as in Wholphin). */
sealed interface AnfrageBlatt {
    data object Laedt : AnfrageBlatt

    data class Bereit(
        val daten: SeerrRequestData,
        /** Profiles/folders could not be loaded; the request goes out with Seerr's defaults. */
        val ohneOptionen: Boolean,
    ) : AnfrageBlatt
}

@HiltViewModel(assistedFactory = HandySeerrDetailViewModel.Factory::class)
class HandySeerrDetailViewModel
    @AssistedInject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val api: ApiClient,
        private val seerrService: SeerrService,
        private val seerrServerRepository: SeerrServerRepository,
        private val aenderungen: HandySeerrAenderungen,
        @Assisted private val item: DiscoverItem,
    ) : ViewModel() {
        @AssistedFactory
        interface Factory {
            fun create(item: DiscoverItem): HandySeerrDetailViewModel
        }

        private val istSerie = item.type == SeerrItemType.TV

        private val _detail = MutableStateFlow<DataLoadingState<SeerrDetail>>(DataLoadingState.Loading)
        val detail: StateFlow<DataLoadingState<SeerrDetail>> = _detail
        private val _aehnlich = MutableStateFlow<List<DiscoverItem>>(emptyList())
        val aehnlich: StateFlow<List<DiscoverItem>> = _aehnlich
        private val _empfohlen = MutableStateFlow<List<DiscoverItem>>(emptyList())
        val empfohlen: StateFlow<List<DiscoverItem>> = _empfohlen
        private val _blatt = MutableStateFlow<AnfrageBlatt?>(null)
        val blatt: StateFlow<AnfrageBlatt?> = _blatt
        private val _sendet = MutableStateFlow(false)
        val sendet: StateFlow<Boolean> = _sendet

        val rechte: StateFlow<SeerrRechte> =
            seerrServerRepository.current
                .map {
                    if (it == null) {
                        SeerrRechte()
                    } else if (istSerie) {
                        SeerrRechte(it.requestTvEnabled, it.request4kTvEnabled)
                    } else {
                        SeerrRechte(it.requestMovieEnabled, it.request4kMovieEnabled)
                    }
                }.stateIn(viewModelScope, SharingStarted.Eagerly, SeerrRechte())

        init {
            viewModelScope.launchIO {
                // Navigation can restore this page before the activity has restored Seerr.
                withTimeoutOrNull(10_000) {
                    seerrServerRepository.connection.first { it.connection !is SeerrConnectionStatus.NotConfigured }
                }
                laden()
                if (seerrServerRepository.requestSession() != null) {
                    launch { _aehnlich.value = nebenListe(empfohlen = false) }
                    launch { _empfohlen.value = nebenListe(empfohlen = true) }
                }
            }
        }

        private suspend fun nebenListe(empfohlen: Boolean): List<DiscoverItem> =
            try {
                val roh =
                    if (istSerie) {
                        if (empfohlen) {
                            seerrService.api.tvApi.tvTvIdRecommendationsGet(tvId = item.id, page = 1).results
                        } else {
                            seerrService.api.tvApi.tvTvIdSimilarGet(tvId = item.id, page = 1).results
                        }
                    } else {
                        if (empfohlen) {
                            seerrService.api.moviesApi.movieMovieIdRecommendationsGet(movieId = item.id, page = 1).results
                        } else {
                            seerrService.api.moviesApi.movieMovieIdSimilarGet(movieId = item.id, page = 1).results
                        }
                    }
                roh.orEmpty().map { seerrService.createDiscoverItem(it) }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.w(ex, "chillfin: Seerr similar/recommended of %s failed", item.id)
                emptyList()
            }

        /** Loads the details; with [still] the page keeps the old data while loading. */
        fun laden(still: Boolean = false) {
            if (!still) _detail.value = DataLoadingState.Loading
            viewModelScope.launchIO {
                try {
                    val detail = holen()
                    if (_detail.value.successValueOrNull()?.requestPage != detail.requestPage) anfrageSchliessen()
                    _detail.value = DataLoadingState.Success(detail)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.e(ex, "chillfin: Seerr details of %s failed", item.id)
                    if (!still || _detail.value !is DataLoadingState.Success) _detail.value = DataLoadingState.Error(ex)
                }
            }
        }

        private suspend fun holen(): SeerrDetail {
            val session = seerrServerRepository.requestSession() ?: error(context.getString(R.string.handy_discover_session_changed))
            val nutzer = session.user
            val nutzerId = nutzer.id
            return if (istSerie) {
                val tv = session.series(item.id)
                val d = seerrService.createDiscoverItem(tv)
                SeerrDetail(
                    requestPage = SeerrRequestPage(session.owner, item.id, true, tv.mediaInfo?.requests.orEmpty()),
                    titel = tv.name ?: item.title,
                    jahr = toLocalDate(tv.firstAirDate)?.year,
                    tagline = tv.tagline,
                    ueberblick = tv.overview,
                    genres = tv.genres?.mapNotNull { it.name }.orEmpty(),
                    laufzeitMin = null,
                    staffelZahl = tv.seasons?.count { (it.seasonNumber ?: 0) > 0 },
                    bewertung = tv.voteAverage?.toDouble()?.takeIf { it > 0 },
                    posterUrl = d.posterUrl,
                    backdropUrl = d.backDropUrl,
                    verfuegbarkeit = seriesAvailability(tv, nutzerId),
                    staffeln = requestSeasons(tv, false, nutzerId),
                    staffeln4k = requestSeasons(tv, true, nutzerId),
                    abbrechbar = cancellableRequests(nutzer, tv.mediaInfo?.requests),
                    jellyfinId = tv.mediaInfo?.jellyfinId,
                    personen = personen(tv.credits?.cast, tv.credits?.crew),
                    trailer = trailer(tv.relatedVideos),
                )
            } else {
                val film = session.movie(item.id)
                val d = seerrService.createDiscoverItem(film)
                SeerrDetail(
                    requestPage = SeerrRequestPage(session.owner, item.id, false, film.mediaInfo?.requests.orEmpty()),
                    titel = film.title ?: item.title,
                    jahr = toLocalDate(film.releaseDate)?.year,
                    tagline = film.tagline,
                    ueberblick = film.overview,
                    genres = film.genres?.mapNotNull { it.name }.orEmpty(),
                    laufzeitMin = film.runtime?.toInt()?.takeIf { it > 0 },
                    staffelZahl = null,
                    bewertung = film.voteAverage?.toDouble()?.takeIf { it > 0 },
                    posterUrl = d.posterUrl,
                    backdropUrl = d.backDropUrl,
                    verfuegbarkeit = SeerrAvailability.from(film.mediaInfo?.status) ?: SeerrAvailability.UNKNOWN,
                    staffeln = emptyList(),
                    staffeln4k = emptyList(),
                    abbrechbar = cancellableRequests(nutzer, film.mediaInfo?.requests),
                    jellyfinId = film.mediaInfo?.jellyfinId,
                    personen = personen(film.credits?.cast, film.credits?.crew),
                    trailer = trailer(film.relatedVideos),
                )
            }
        }

        /** Cast first, then crew; entries without an id are skipped (Wholphin's mapping needs one). */
        private suspend fun personen(
            cast: List<CreditCast>?,
            crew: List<CreditCrew>?,
        ): List<DiscoverItem> =
            buildList {
                // Mapping builds image URLs and reads the Seerr connection for each portrait.
                val seen = mutableSetOf<Int>()
                for (credit in cast.orEmpty()) {
                    if (seen.add(credit.id ?: continue)) add(seerrService.createDiscoverItem(credit))
                    if (size == 40) return@buildList
                }
                for (credit in crew.orEmpty()) {
                    if (seen.add(credit.id ?: continue)) add(seerrService.createDiscoverItem(credit))
                    if (size == 40) return@buildList
                }
            }

        private fun trailer(videos: List<RelatedVideo>?): RemoteTrailer? =
            videos
                ?.firstOrNull { it.type == RelatedVideo.Type.TRAILER && !it.name.isNullOrBlank() && !it.url.isNullOrBlank() }
                ?.let { RemoteTrailer(it.name!!, it.url!!, it.site) }

        /** Opens the request sheet and loads quality profiles and root folders (admins only). */
        fun anfrageOeffnen(page: SeerrRequestPage) {
            ladeJob?.cancel()
            _blatt.value = AnfrageBlatt.Laedt
            ladeJob =
                viewModelScope.launchIO {
                    val geladen =
                        try {
                            val session = seerrServerRepository.requestSession(page.owner)
                            if (session == null) {
                                meldung(context.getString(R.string.handy_discover_session_changed))
                                _blatt.value = null
                                return@launchIO
                            }
                            AnfrageBlatt.Bereit(
                                seerrService.getProfilesAndFolders(if (istSerie) SeerrItemType.TV else SeerrItemType.MOVIE, session),
                                ohneOptionen = false,
                            )
                        } catch (ex: CancellationException) {
                            throw ex
                        } catch (ex: Exception) {
                            Timber.e(ex, "chillfin: Seerr profiles and folders failed")
                            AnfrageBlatt.Bereit(SeerrRequestData(), ohneOptionen = true)
                        }
                    // Only for this opening: a sheet closed (or opened again) meanwhile cancelled this job.
                    ensureActive()
                    _blatt.compareAndSet(AnfrageBlatt.Laedt, geladen)
                }
        }

        /** The loading of the sheet currently open, cancelled when it closes or opens again. */
        private var ladeJob: Job? = null

        fun anfrageSchliessen() {
            ladeJob?.cancel()
            _blatt.value = null
        }

        fun anfragen(
            page: SeerrRequestPage,
            daten: SeerrRequestData,
            is4k: Boolean,
            staffeln: List<Int>,
            profil: SeerrProfile?,
            ordner: SeerrRootFolder?,
        ) = sendRequest(page, R.string.handy_discover_request_sent, R.string.handy_discover_request_error) {
            seerrServerRepository.submitRequest(page, is4k, staffeln, daten.overrides(is4k, profil?.id, ordner?.path))
        }

        fun abbrechen(
            page: SeerrRequestPage,
            request: MediaRequest,
        ) = sendRequest(page, R.string.handy_discover_cancelled, R.string.handy_discover_cancel_error) {
            seerrServerRepository.cancelRequest(page, request)
        }

        private fun sendRequest(
            page: SeerrRequestPage,
            success: Int,
            failure: Int,
            send: suspend () -> Unit,
        ) {
            if (_detail.value.successValueOrNull()?.requestPage != page || !_sendet.compareAndSet(false, true)) return
            viewModelScope.launchIO {
                try {
                    send()
                    _blatt.value = null
                    meldung(context.getString(success))
                    aenderungen.geaendert()
                } catch (ex: CancellationException) {
                    throw ex
                } catch (_: StaleRequest) {
                    _blatt.value = null
                    meldung(context.getString(R.string.seerr_request_changed))
                } catch (ex: Exception) {
                    Timber.e(ex, "Seerr request for %s failed", item.id)
                    meldung(context.getString(failure, ex.localizedMessage ?: ""))
                } finally {
                    _sendet.value = false
                }
                laden(still = true)
            }
        }

        /** The Jellyfin item behind "Open in library"; null (with a message) if Jellyfin does not know it. */
        suspend fun bibliothekItem(id: UUID): BaseItem? =
            withContext(WholphinDispatchers.IO) {
                try {
                    BaseItem(api.userLibraryApi.getItem(id).content, false)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.w(ex, "chillfin: Jellyfin item %s from Seerr not found", id)
                    meldung(context.getString(R.string.handy_discover_not_in_library))
                    null
                }
            }

        private suspend fun meldung(text: String) =
            withContext(WholphinDispatchers.Main) {
                Toast.makeText(context, text, Toast.LENGTH_LONG).show()
            }
    }

@Composable
fun HandySeerrDetailSeite(
    ziel: HandySeerrDetailZiel,
    viewModel: HandySeerrDetailViewModel =
        hiltViewModel<HandySeerrDetailViewModel, HandySeerrDetailViewModel.Factory>(
            creationCallback = { it.create(ziel.item) },
        ),
) {
    val navigator = handyNavigator()
    val detail by viewModel.detail.collectAsState()
    val aehnlich by viewModel.aehnlich.collectAsState()
    val empfohlen by viewModel.empfohlen.collectAsState()
    val blatt by viewModel.blatt.collectAsState()
    val sendet by viewModel.sendet.collectAsState()
    val rechte by viewModel.rechte.collectAsState()
    val current = detail.successValueOrNull()
    var abbrechenFrage by remember(current?.requestPage) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            HandyKopf(detail.successValueOrNull()?.titel ?: ziel.item.title ?: "", onZurueck = { navigator.zurueck() })
        },
    ) { innen ->
        when (val d = detail) {
            DataLoadingState.Pending, DataLoadingState.Loading -> {
                HandyLaden(Modifier.padding(innen))
            }

            is DataLoadingState.Error -> {
                HandyFehler(
                    stringResource(R.string.handy_discover_error_details),
                    onNochmal = { viewModel.laden() },
                    modifier = Modifier.padding(innen),
                    detail = d.localizedMessage,
                )
            }

            is DataLoadingState.Success -> {
                DetailInhalt(
                    detail = d.data,
                    rechte = rechte,
                    sendet = sendet,
                    aehnlich = aehnlich,
                    empfohlen = empfohlen,
                    onAnfragen = { viewModel.anfrageOeffnen(d.data.requestPage) },
                    onAbbrechen = { abbrechenFrage = true },
                    onOeffnen = { id ->
                        scope.launch { viewModel.bibliothekItem(id)?.let { navigator.oeffnen(it) } }
                    },
                    onTrailer = { trailerOeffnen(context, it) },
                    onItem = { navigator.seerrOeffnen(it) },
                    modifier = Modifier.padding(innen),
                )
                blatt?.let { b ->
                    AnfrageBlattAnsicht(
                        blatt = b,
                        detail = d.data,
                        rechte = rechte,
                        sendet = sendet,
                        onSenden = { daten, is4k, staffeln, profil, ordner ->
                            viewModel.anfragen(d.data.requestPage, daten, is4k, staffeln, profil, ordner)
                        },
                        onSchliessen = { viewModel.anfrageSchliessen() },
                    )
                }
            }
        }
    }
    if (abbrechenFrage && current != null) {
        CancelRequestDialog(
            requests = current.abbrechbar,
            onCancel = { viewModel.abbrechen(current.requestPage, it) },
            onDismiss = { abbrechenFrage = false },
        )
    }
}

@Composable
internal fun CancelRequestDialog(
    requests: List<MediaRequest>,
    onCancel: (MediaRequest) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by remember(requests) { mutableStateOf(requests.singleOrNull()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.handy_discover_cancel_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.handy_discover_cancel_text))
                for (request in requests) {
                    val label = listOfNotNull(requestLabel(request), requestSeasonLabel(request)).joinToString(" · ")
                    if (requests.size == 1) {
                        Text(label)
                    } else {
                        val checked = request == selected
                        Row(
                            modifier = Modifier.fillMaxWidth().selectable(checked, role = Role.RadioButton) { selected = request },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = checked, onClick = null)
                            Text(label, Modifier.padding(12.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selected != null,
                onClick = {
                    selected?.let(onCancel)
                    onDismiss()
                },
            ) { Text(stringResource(R.string.handy_discover_cancel_request)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.handy_back)) }
        },
    )
}

private fun <T> DataLoadingState<T>.successValueOrNull(): T? = (this as? DataLoadingState.Success)?.data

/** Opens a trailer (YouTube etc.) in the matching app or the browser. */
private fun trailerOeffnen(
    context: Context,
    trailer: RemoteTrailer,
) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, trailer.url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (ex: Exception) { // not a coroutine: startActivity
        Timber.w(ex, "chillfin: no app for trailer %s", trailer.url)
        Toast.makeText(context, R.string.handy_discover_no_trailer_app, Toast.LENGTH_SHORT).show()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailInhalt(
    detail: SeerrDetail,
    rechte: SeerrRechte,
    sendet: Boolean,
    aehnlich: List<DiscoverItem>,
    empfohlen: List<DiscoverItem>,
    onAnfragen: () -> Unit,
    onAbbrechen: () -> Unit,
    onOeffnen: (UUID) -> Unit,
    onTrailer: (RemoteTrailer) -> Unit,
    onItem: (DiscoverItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val configuration = LocalConfiguration.current
    val quer = configuration.screenWidthDp > configuration.screenHeightDp
    val posterWidth = if (quer) 140.dp else 110.dp
    val density = LocalDensity.current
    val knoepfe = seerrKnoepfe(detail.verfuegbarkeit, detail.istSerie, rechte.irgendwas, detail.abbrechbar.isNotEmpty())
    LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        if (detail.backdropUrl != null && !quer) {
            item(key = "backdrop") {
                AsyncImage(
                    model = mitBildBreite(detail.backdropUrl, with(density) { configuration.screenWidthDp.dp.roundToPx() }),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .background(MaterialTheme.colorScheme.surfaceContainer),
                )
            }
        }
        item(key = "kopf") {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                AsyncImage(
                    model = mitBildBreite(detail.posterUrl, with(density) { posterWidth.roundToPx() }),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier =
                        Modifier
                            .width(posterWidth)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(detail.titel ?: "", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    val zeile =
                        buildList {
                            add(stringResource(if (detail.istSerie) R.string.handy_discover_type_show else R.string.handy_discover_type_movie))
                            detail.jahr?.let { add(it.toString()) }
                            detail.laufzeitMin?.let { add(stringResource(R.string.handy_duration_minutes, it)) }
                            detail.staffelZahl?.takeIf { it > 0 }?.let { add(pluralStringResource(R.plurals.handy_seasons_count, it, it)) }
                        }.joinToString(" · ")
                    Text(zeile, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (detail.genres.isNotEmpty()) {
                        Text(
                            detail.genres.joinToString(", "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        seerrStatusText(detail.verfuegbarkeit)?.let {
                            SeerrStatusPille(it, seerrStatusFarbe(detail.verfuegbarkeit))
                        }
                        detail.bewertung?.let {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(String.format("%.1f", it), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }
        item(key = "knoepfe") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                HauptKnopf(knoepfe.haupt, sendet, detail, onAnfragen, onOeffnen)
                if (knoepfe.zusaetzlichAnfragen) {
                    OutlinedButton(onClick = onAnfragen, enabled = !sendet) {
                        Icon(ImageVector.vectorResource(R.drawable.handy_download), contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.handy_discover_request_more))
                    }
                }
                if (knoepfe.abbrechen) {
                    OutlinedButton(
                        onClick = onAbbrechen,
                        enabled = !sendet,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.handy_discover_cancel_request))
                    }
                }
                detail.trailer?.let { t ->
                    OutlinedButton(onClick = { onTrailer(t) }) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.handy_discover_trailer))
                    }
                }
            }
        }
        if (!detail.tagline.isNullOrBlank() || !detail.ueberblick.isNullOrBlank()) {
            item(key = "text") {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    detail.tagline?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    detail.ueberblick?.takeIf { it.isNotBlank() }?.let { Beschreibung(it) }
                }
            }
        }
        if (detail.istSerie && detail.staffeln.isNotEmpty()) {
            item(key = "staffeln") {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.handy_discover_seasons), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    detail.staffeln.forEach { s -> StaffelStatusZeile(s) }
                }
            }
        }
        if (detail.personen.isNotEmpty()) {
            item(key = "personen") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SeerrReihenTitel(stringResource(R.string.handy_discover_cast), onMehr = null)
                    SeerrKachelReihe(detail.personen, onItem)
                }
            }
        }
        if (aehnlich.isNotEmpty()) {
            item(key = "aehnlich") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SeerrReihenTitel(stringResource(R.string.handy_discover_similar), onMehr = null)
                    SeerrKachelReihe(aehnlich, onItem)
                }
            }
        }
        if (empfohlen.isNotEmpty()) {
            item(key = "empfohlen") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SeerrReihenTitel(stringResource(R.string.handy_discover_recommended), onMehr = null)
                    SeerrKachelReihe(empfohlen, onItem)
                }
            }
        }
    }
}

@Composable
private fun HauptKnopf(
    aktion: SeerrHauptAktion,
    sendet: Boolean,
    detail: SeerrDetail,
    onAnfragen: () -> Unit,
    onOeffnen: (UUID) -> Unit,
) {
    val download = ImageVector.vectorResource(R.drawable.handy_download)
    val uhr = ImageVector.vectorResource(R.drawable.handy_schedule)
    val wahl: Triple<Int, ImageVector, (() -> Unit)?> =
        when (aktion) {
            SeerrHauptAktion.ANFRAGEN -> Triple(R.string.handy_discover_request, download, onAnfragen)
            SeerrHauptAktion.ANFRAGEN_GESPERRT -> Triple(R.string.handy_discover_request_not_allowed, download, null)
            SeerrHauptAktion.AUSSTEHEND -> Triple(R.string.handy_discover_status_pending, uhr, null)
            SeerrHauptAktion.AUSSTEHEND_AENDERN -> Triple(R.string.handy_discover_change_request, uhr, onAnfragen)
            SeerrHauptAktion.OEFFNEN ->
                Triple(R.string.handy_discover_open_in_library, Icons.Default.PlayArrow, detail.jellyfinId?.let { id -> { onOeffnen(id) } })
            SeerrHauptAktion.GESPERRT -> Triple(R.string.handy_discover_status_blocklisted, Icons.Default.Close, null)
            SeerrHauptAktion.GELOESCHT -> Triple(R.string.handy_discover_status_deleted, Icons.Default.Close, null)
        }
    val (text, symbol, onClick) = wahl
    Button(onClick = { onClick?.invoke() }, enabled = onClick != null && !sendet) {
        if (sendet) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            Icon(symbol, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(6.dp))
        Text(stringResource(text), fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun StaffelStatusZeile(staffel: RequestSeason) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(staffelName(staffel), style = MaterialTheme.typography.bodyMedium)
            staffel.season.episodeCount?.let {
                Text(
                    pluralStringResource(R.plurals.handy_discover_episode_count, it, it),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        seerrStatusText(staffel.availability)?.let { SeerrStatusPille(it, seerrStatusFarbe(staffel.availability)) }
    }
}

@Composable
private fun staffelName(staffel: RequestSeason): String =
    staffel.season.name?.takeIf { it.isNotBlank() }
        ?: staffel.season.seasonNumber?.let { stringResource(R.string.handy_discover_season_n, it) }
        ?: ""

// ---------------------------------------------------------------- Request sheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AnfrageBlattAnsicht(
    blatt: AnfrageBlatt,
    detail: SeerrDetail,
    rechte: SeerrRechte,
    sendet: Boolean,
    onSenden: (SeerrRequestData, Boolean, List<Int>, SeerrProfile?, SeerrRootFolder?) -> Unit,
    onSchliessen: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onSchliessen,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        when (blatt) {
            AnfrageBlatt.Laedt -> {
                Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            is AnfrageBlatt.Bereit -> {
                AnfrageFormular(blatt, detail, rechte, sendet, onSenden)
            }
        }
    }
}

@Composable
private fun AnfrageFormular(
    blatt: AnfrageBlatt.Bereit,
    detail: SeerrDetail,
    rechte: SeerrRechte,
    sendet: Boolean,
    onSenden: (SeerrRequestData, Boolean, List<Int>, SeerrProfile?, SeerrRootFolder?) -> Unit,
) {
    val daten = blatt.daten
    var is4k by rememberSaveable(rechte.normal, rechte.vierK) { mutableStateOf(startMit4k(rechte.normal)) }
    val saved = detail.requestPage.editing(is4k)
    val options = remember(is4k, daten, saved) { RequestOptions(daten, is4k, saved, useDefaults = false) }
    val defaultLabel = stringResource(if (saved == null) R.string.handy_discover_server_default else R.string.seerr_keep_destination)
    val staffeln = if (is4k) detail.staffeln4k else detail.staffeln
    val waehlbar = remember(staffeln) { selectableSeasons(staffeln) }
    val vorhanden = remember(staffeln) { existingSeasons(staffeln) }
    var auswahl by remember(is4k, staffeln) { mutableStateOf(initialSeasons(staffeln)) }
    val kannSenden = !sendet && (!detail.istSerie || auswahl.isNotEmpty())

    LazyColumn(
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.heightIn(max = 640.dp).navigationBarsPadding(),
    ) {
        item(key = "titel") {
            Text(
                stringResource(R.string.handy_discover_request_title, detail.titel ?: ""),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        }
        if (blatt.ohneOptionen) {
            item(key = "hinweis") {
                Text(
                    stringResource(R.string.handy_discover_options_error),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        if (rechte.normal && rechte.vierK) {
            item(key = "4k") {
                SchalterZeile(stringResource(R.string.handy_discover_request_4k), is4k) { is4k = !is4k }
            }
        }
        if (options.profiles.isNotEmpty()) {
            item(key = "profil") {
                Auswahl(
                    titel = stringResource(R.string.handy_discover_quality_profile),
                    gewaehlt = options.profile,
                    optionen = options.profiles,
                    text = { it.name },
                    standard = defaultLabel,
                    onWahl = { options.profile = it },
                )
            }
        }
        if (options.folders.isNotEmpty()) {
            item(key = "ordner") {
                Auswahl(
                    titel = stringResource(R.string.handy_discover_root_folder),
                    gewaehlt = options.folder,
                    optionen = options.folders,
                    text = { if (it.freeSpace.isBlank()) it.path else "${it.path} (${it.freeSpace})" },
                    standard = defaultLabel,
                    onWahl = { options.folder = it },
                )
            }
        }
        if (detail.istSerie) {
            item(key = "staffel-kopf") {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                SchalterZeile(
                    stringResource(R.string.handy_discover_select_all),
                    waehlbar.isNotEmpty() && auswahl.containsAll(waehlbar),
                    enabled = waehlbar.isNotEmpty(),
                ) { auswahl = alleUmschalten(auswahl, waehlbar) }
            }
            items(staffeln, key = { "staffel-${it.season.seasonNumber}" }) { s ->
                val nr = s.season.seasonNumber
                val an = nr != null && (nr in auswahl || nr in vorhanden)
                SchalterZeile(
                    titel = staffelName(s),
                    an = an,
                    enabled = nr != null && nr in waehlbar,
                    unter =
                        listOfNotNull(
                            s.season.episodeCount?.let { pluralStringResource(R.plurals.handy_discover_episode_count, it, it) },
                            seerrStatusText(s.availability)?.let { stringResource(it) },
                        ).joinToString(" · ").ifBlank { null },
                ) { if (nr != null) auswahl = staffelUmschalten(auswahl, nr, waehlbar) }
            }
            if (staffeln.isEmpty()) {
                item(key = "keine-staffeln") {
                    Text(stringResource(R.string.handy_discover_no_seasons), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item(key = "senden") {
            Button(
                onClick = { onSenden(daten, is4k, auswahl.sorted(), options.profile, options.folder) },
                enabled = kannSenden,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) {
                if (sendet) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(if (is4k) R.string.handy_discover_request_4k else R.string.handy_discover_request))
            }
        }
    }
}

@Composable
private fun SchalterZeile(
    titel: String,
    an: Boolean,
    enabled: Boolean = true,
    unter: String? = null,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, onClick = onClick)
                .padding(vertical = 6.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                titel,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            unter?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = an, onCheckedChange = { onClick() }, enabled = enabled)
    }
}

/** A labelled choice that opens a drop-down menu; the first entry [standard] stands for null (no choice). */
@Composable
private fun <T : Any> Auswahl(
    titel: String,
    gewaehlt: T?,
    optionen: List<T>,
    text: (T) -> String,
    standard: String,
    onWahl: (T?) -> Unit,
) {
    var offen by remember { mutableStateOf(false) }
    Column {
        Text(titel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable { offen = true }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(gewaehlt?.let(text) ?: standard, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = offen, onDismissRequest = { offen = false }) {
                DropdownMenuItem(
                    text = { Text(standard) },
                    trailingIcon = { if (gewaehlt == null) Icon(Icons.Default.Check, contentDescription = null) },
                    onClick = {
                        onWahl(null)
                        offen = false
                    },
                )
                optionen.forEach { o ->
                    DropdownMenuItem(
                        text = { Text(text(o)) },
                        trailingIcon = { if (o == gewaehlt) Icon(Icons.Default.Check, contentDescription = null) },
                        onClick = {
                            onWahl(o)
                            offen = false
                        },
                    )
                }
            }
        }
    }
}
