package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Seerr list pages: "show all" grid of a Discover row or genre (Wholphin's DiscoverMoreResult with
// DiscoverRequestPager), the requests page (Wholphin's SeerrRequestsViewModel) and the credits of a
// person (Wholphin's DiscoverPersonPage). Own ViewModels on Wholphin's SeerrService / SeerrApi.

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.api.seerr.model.MediaRequest
import com.github.damontecres.wholphin.data.filter.DiscoverFilter
import com.github.damontecres.wholphin.data.model.DiscoverItem
import com.github.damontecres.wholphin.data.model.SeerrAvailability
import com.github.damontecres.wholphin.data.model.SeerrItemType
import com.github.damontecres.wholphin.services.SeerrApi
import com.github.damontecres.wholphin.services.SeerrRequestOwner
import com.github.damontecres.wholphin.services.SeerrRequestSession
import com.github.damontecres.wholphin.services.SeerrServerRepository
import com.github.damontecres.wholphin.services.SeerrService
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.util.DataLoadingState
import com.github.damontecres.wholphin.util.DiscoverMovieRequestHandler
import com.github.damontecres.wholphin.util.DiscoverRequestHandler
import com.github.damontecres.wholphin.util.DiscoverTvRequestHandler
import com.github.damontecres.wholphin.util.TrendingRequestHandler
import com.github.damontecres.wholphin.util.UpcomingMovieRequestHandler
import com.github.damontecres.wholphin.util.UpcomingTvRequestHandler
import com.github.damontecres.wholphin.util.WholphinDispatchers
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import timber.log.Timber
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject

/** The Seerr lists a "show all" grid can show. */
@Serializable
enum class HandySeerrListe {
    TRENDING,
    FILME,
    SERIEN,
    FILME_KOMMEND,
    SERIEN_KOMMEND,
}

/** Grid with all items of a Discover row; with [genreId] the movies or series of that genre. */
@Serializable
data class HandySeerrMehrZiel(
    val liste: HandySeerrListe,
    val genreId: Int?,
    val titel: String?,
    val nr: Long,
) : HandyZiel.EigeneSeite {
    override fun ohneNr(): HandyZiel = copy(nr = 0)

    @Composable
    override fun Inhalt() {
        HandySeerrMehrSeite(this)
    }
}

/** Requests on the Seerr server (own, or all for users who may see them). */
@Serializable
data object HandySeerrAnfragenZiel : HandyZiel.EigeneSeite {
    @Composable
    override fun Inhalt() {
        HandySeerrAnfragenSeite()
    }
}

/** Movies and series of a person known to Seerr (TMDB person id). */
@Serializable
data class HandySeerrPersonZiel(
    val id: Int,
    val name: String?,
    val nr: Long,
) : HandyZiel.EigeneSeite {
    override fun ohneNr(): HandyZiel = copy(nr = 0)

    @Composable
    override fun Inhalt() {
        HandySeerrPersonSeite(this)
    }
}

// ---------------------------------------------------------------- "Show all" grid

data class SeerrMehrZustand(
    val items: List<DiscoverItem> = emptyList(),
    val laedt: Boolean = false,
    val fehler: Exception? = null,
    val fertig: Boolean = false,
)

@HiltViewModel(assistedFactory = HandySeerrMehrViewModel.Factory::class)
class HandySeerrMehrViewModel
    @AssistedInject
    constructor(
        private val seerrApi: SeerrApi,
        private val seerrService: SeerrService,
        @Assisted private val liste: HandySeerrListe,
        @Assisted private val genreId: Int?,
    ) : ViewModel() {
        @AssistedFactory
        interface Factory {
            fun create(
                liste: HandySeerrListe,
                genreId: Int?,
            ): HandySeerrMehrViewModel
        }

        private val _zustand = MutableStateFlow(SeerrMehrZustand())
        val zustand: StateFlow<SeerrMehrZustand> = _zustand
        private var seite = 0
        private var laufend: Job? = null

        private val handler: DiscoverRequestHandler<*> =
            when (liste) {
                HandySeerrListe.TRENDING -> TrendingRequestHandler
                HandySeerrListe.FILME -> DiscoverMovieRequestHandler(DiscoverFilter(genreIds = genreId?.let { listOf(it) }))
                HandySeerrListe.SERIEN -> DiscoverTvRequestHandler(DiscoverFilter(genreIds = genreId?.let { listOf(it) }))
                HandySeerrListe.FILME_KOMMEND -> UpcomingMovieRequestHandler
                HandySeerrListe.SERIEN_KOMMEND -> UpcomingTvRequestHandler
            }

        init {
            weiter()
        }

        /** Loads the next page (Seerr pages are 1-based, 20 items each). */
        fun weiter() {
            val z = _zustand.value
            if (laufend?.isActive == true || z.fertig) return
            _zustand.update { it.copy(laedt = true, fehler = null) }
            laufend =
                viewModelScope.launchIO {
                    try {
                        val ergebnis = handler.execute(seerrApi, seite + 1)
                        val neu = ergebnis.items.mapNotNull { it?.let { roh -> seerrService.createDiscoverItem(roh) } }
                        seite += 1
                        _zustand.update {
                            val alle = it.items + neu
                            val gesamt = ergebnis.totalCount
                            it.copy(
                                items = alle,
                                laedt = false,
                                fertig = neu.isEmpty() || (gesamt != null && alle.size >= gesamt),
                            )
                        }
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.e(ex, "chillfin: Seerr list %s page %s failed", liste, seite + 1)
                        _zustand.update { it.copy(laedt = false, fehler = ex) }
                    }
                }
        }
    }

@Composable
fun HandySeerrMehrSeite(
    ziel: HandySeerrMehrZiel,
    viewModel: HandySeerrMehrViewModel =
        hiltViewModel<HandySeerrMehrViewModel, HandySeerrMehrViewModel.Factory>(
            creationCallback = { it.create(ziel.liste, ziel.genreId) },
        ),
) {
    val navigator = handyNavigator()
    val zustand by viewModel.zustand.collectAsState()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { HandyKopf(ziel.titel ?: "", onZurueck = { navigator.zurueck() }) },
    ) { innen ->
        SeerrRaster(
            items = zustand.items,
            laedt = zustand.laedt,
            fehler = zustand.fehler,
            fertig = zustand.fertig,
            onWeiter = { viewModel.weiter() },
            onClick = { navigator.seerrOeffnen(it) },
            modifier = Modifier.padding(innen),
        )
    }
}

/** Grid of Seerr tiles that loads the next page near its end. */
@Composable
private fun SeerrRaster(
    items: List<DiscoverItem>,
    laedt: Boolean,
    fehler: Exception?,
    fertig: Boolean,
    onWeiter: () -> Unit,
    onClick: (DiscoverItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    when {
        items.isEmpty() && fehler != null -> {
            HandyFehler(
                stringResource(R.string.handy_discover_error_page),
                onNochmal = onWeiter,
                modifier = modifier,
                detail = fehler.localizedMessage,
            )
        }

        items.isEmpty() && !fertig -> {
            HandyLaden(modifier)
        }

        items.isEmpty() -> {
            Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.TopCenter) {
                Text(stringResource(R.string.handy_discover_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        else -> {
            val zustand = rememberHandyGridState()
            LaunchedEffect(zustand, items.size, fertig) {
                snapshotFlow { zustand.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                    .map { it >= items.size - 8 }
                    .distinctUntilChanged()
                    .collect { nahAmEnde -> if (nahAmEnde && !fertig) onWeiter() }
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(108.dp),
                state = zustand,
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = modifier.fillMaxSize(),
            ) {
                itemsIndexed(items, key = { i, it -> "${it.type}-${it.id}-$i" }, contentType = { _, _ -> "seerr" }) { _, item ->
                    SeerrKachel(item, onClick)
                }
                if (laedt || fehler != null) {
                    item(key = "ende", span = { GridItemSpan(maxLineSpan) }, contentType = "ende") {
                        Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                            if (fehler != null) {
                                TextButton(onClick = onWeiter) { Text(stringResource(R.string.handy_try_again)) }
                            } else {
                                HandyLadenKlein()
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Person credits

@HiltViewModel(assistedFactory = HandySeerrPersonViewModel.Factory::class)
class HandySeerrPersonViewModel
    @AssistedInject
    constructor(
        private val seerrService: SeerrService,
        @Assisted private val id: Int,
    ) : ViewModel() {
        @AssistedFactory
        interface Factory {
            fun create(id: Int): HandySeerrPersonViewModel
        }

        private val _credits = MutableStateFlow<DataLoadingState<List<DiscoverItem>>>(DataLoadingState.Loading)
        val credits: StateFlow<DataLoadingState<List<DiscoverItem>>> = _credits

        init {
            laden()
        }

        fun laden() {
            _credits.value = DataLoadingState.Loading
            viewModelScope.launchIO {
                _credits.value =
                    try {
                        DataLoadingState.Success(seerrService.personCredits(id))
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.e(ex, "chillfin: Seerr credits of %s failed", id)
                        DataLoadingState.Error(ex)
                    }
            }
        }
    }

@Composable
fun HandySeerrPersonSeite(
    ziel: HandySeerrPersonZiel,
    viewModel: HandySeerrPersonViewModel =
        hiltViewModel<HandySeerrPersonViewModel, HandySeerrPersonViewModel.Factory>(
            creationCallback = { it.create(ziel.id) },
        ),
) {
    val navigator = handyNavigator()
    val credits by viewModel.credits.collectAsState()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { HandyKopf(ziel.name ?: "", onZurueck = { navigator.zurueck() }) },
    ) { innen ->
        when (val c = credits) {
            DataLoadingState.Pending, DataLoadingState.Loading -> {
                HandyLaden(Modifier.padding(innen))
            }

            is DataLoadingState.Error -> {
                HandyFehler(
                    stringResource(R.string.handy_discover_error_page),
                    onNochmal = { viewModel.laden() },
                    modifier = Modifier.padding(innen),
                    detail = c.localizedMessage,
                )
            }

            is DataLoadingState.Success -> {
                SeerrRaster(
                    items = c.data.filter { it.type == SeerrItemType.MOVIE || it.type == SeerrItemType.TV },
                    laedt = false,
                    fehler = null,
                    fertig = true,
                    onWeiter = {},
                    onClick = { navigator.seerrOeffnen(it) },
                    modifier = Modifier.padding(innen),
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Requests

/** A request with its movie or series; [item] is null if Seerr could not load the details. */
data class AnfrageEintrag(
    val anfrage: MediaRequest,
    val item: DiscoverItem?,
)

data class AnfragenZustand(
    val alle: Boolean = false,
    val darfAlle: Boolean = false,
    val liste: DataLoadingState<List<AnfrageEintrag>> = DataLoadingState.Loading,
    val mehrLaedt: Boolean = false,
    val kannMehr: Boolean = false,
    val mehrFehler: Boolean = false,
    /** "Mine" without a known Seerr user id: Seerr would return everyone's requests, so none are shown. */
    val ohneNutzer: Boolean = false,
)

private const val ANFRAGEN_SEITE = 20

/** Seasons and 4K requests can share a title. Share only this page's lookups, never the request rows. */
private suspend fun requestEntries(
    requests: List<MediaRequest>,
    details: suspend (SeerrItemType, Int) -> DiscoverItem?,
): List<AnfrageEintrag> =
    coroutineScope {
        val permits = Semaphore(3)
        val titles = mutableMapOf<Pair<SeerrItemType, Int>, Deferred<DiscoverItem?>>()
        val lookups =
            requests.map { request ->
                val id = request.media?.tmdbId ?: return@map null
                val type = SeerrItemType.fromString(request.type)
                if (type != SeerrItemType.MOVIE && type != SeerrItemType.TV) return@map null
                titles.getOrPut(type to id) {
                    async { permits.withPermit { details(type, id) } }
                }
            }
        requests.mapIndexed { index, request -> AnfrageEintrag(request, lookups[index]?.await()) }
    }

@HiltViewModel
class HandySeerrAnfragenViewModel
    @Inject
    constructor(
        private val seerrService: SeerrService,
        private val seerrServerRepository: SeerrServerRepository,
        aenderungen: HandySeerrAenderungen,
    ) : ViewModel() {
        private val _zustand = MutableStateFlow(AnfragenZustand())
        val zustand: StateFlow<AnfragenZustand> = _zustand
        private var laufend: Job? = null
        private var pageOwner: SeerrRequestOwner? = null

        init {
            laden()
            viewModelScope.launch { aenderungen.zaehler.drop(1).collect { laden() } }
        }

        fun alleZeigen(alle: Boolean) {
            if (alle == _zustand.value.alle) return
            _zustand.update { it.copy(alle = alle) }
            laden()
        }

        /** Bind each page to one login. A lost session also invalidates rows from earlier pages. */
        private suspend fun currentSession(expected: SeerrRequestOwner? = null): SeerrRequestSession? {
            val session = seerrServerRepository.requestSession(expected)
            if (session == null) {
                pageOwner = null
                // Keep the selected tab: after "Retry" the user is back where they were.
                _zustand.update { AnfragenZustand(alle = it.alle, liste = DataLoadingState.Success(emptyList()), ohneNutzer = true) }
            }
            return session
        }

        /** Loads the first page again. */
        fun laden() {
            laufend?.cancel()
            _zustand.update { it.copy(liste = DataLoadingState.Loading, mehrLaedt = false, mehrFehler = false, ohneNutzer = false) }
            laufend =
                viewModelScope.launch {
                    try {
                        val session = currentSession() ?: return@launch
                        val darfAlle = darfAlleAnfragenSehen(session.user)
                        val alle = _zustand.value.alle && darfAlle
                        val (eintraege, kannMehr) = seiteLaden(emptyList(), alle, session)
                        currentSession(session.owner) ?: return@launch
                        pageOwner = session.owner
                        _zustand.update {
                            it.copy(darfAlle = darfAlle, liste = DataLoadingState.Success(eintraege), kannMehr = kannMehr)
                        }
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        ensureActive()
                        Timber.e(ex, "chillfin: loading Seerr requests failed")
                        _zustand.update { it.copy(liste = DataLoadingState.Error(ex)) }
                    }
                }
        }

        fun mehr() {
            val z = _zustand.value
            val bisher = (z.liste as? DataLoadingState.Success)?.data ?: return
            if (z.mehrLaedt || !z.kannMehr) return
            _zustand.update { it.copy(mehrLaedt = true, mehrFehler = false) }
            laufend =
                viewModelScope.launch {
                    try {
                        val session = currentSession(pageOwner) ?: return@launch
                        val (zusammen, kannMehr) = seiteLaden(bisher, z.alle && z.darfAlle, session)
                        currentSession(session.owner) ?: return@launch
                        _zustand.update {
                            it.copy(liste = DataLoadingState.Success(zusammen), kannMehr = kannMehr, mehrLaedt = false)
                        }
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        ensureActive()
                        Timber.e(ex, "chillfin: loading more Seerr requests failed")
                        _zustand.update { it.copy(mehrLaedt = false, mehrFehler = true) }
                    }
                }
        }

        /** One page of requests with their details (at most 3 detail requests at a time, as in Wholphin). */
        private suspend fun seiteLaden(
            bisher: List<AnfrageEintrag>,
            alle: Boolean,
            session: SeerrRequestSession,
        ): Pair<List<AnfrageEintrag>, Boolean> =
            withContext(WholphinDispatchers.IO) {
                val antwort =
                    session.client.requestApi.requestGet(
                        take = ANFRAGEN_SEITE,
                        skip = bisher.size,
                        requestedBy = if (alle) null else session.user.id,
                    )
                val anfragen = antwort.results.orEmpty().distinctBy { it.id }
                // A new request can shift the pages. Discard repeats before fetching their details.
                val requests = seiteAnhaengen(bisher.map { it.anfrage }, anfragen) { it.id }
                val neu = requestEntries(requests.drop(bisher.size)) { type, id -> details(session, type, id) }
                val seiten = antwort.pageInfo?.pages
                val seite = antwort.pageInfo?.page
                val kannMehr =
                    if (seiten != null && seite != null) seite < seiten else anfragen.size >= ANFRAGEN_SEITE
                (bisher + neu) to kannMehr
            }

        private suspend fun details(
            session: SeerrRequestSession,
            type: SeerrItemType,
            tmdb: Int,
        ): DiscoverItem? =
            try {
                when (type) {
                    SeerrItemType.MOVIE -> seerrService.createDiscoverItem(session.client.moviesApi.movieMovieIdGet(movieId = tmdb))
                    SeerrItemType.TV -> seerrService.createDiscoverItem(session.client.tvApi.tvTvIdGet(tvId = tmdb))
                    else -> null
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.w(ex, "chillfin: Seerr details for %s %s failed", type, tmdb)
                null
            }
    }

@Composable
fun HandySeerrAnfragenSeite(viewModel: HandySeerrAnfragenViewModel = hiltViewModel()) {
    val navigator = handyNavigator()
    val zustand by viewModel.zustand.collectAsState()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { HandyKopf(stringResource(R.string.handy_discover_requests), onZurueck = { navigator.zurueck() }) },
    ) { innen ->
        Column(Modifier.fillMaxSize().padding(innen)) {
            if (zustand.darfAlle) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 16.dp),
                ) {
                    FilterChip(
                        selected = !zustand.alle,
                        onClick = { viewModel.alleZeigen(false) },
                        label = { Text(stringResource(R.string.handy_discover_requests_mine)) },
                    )
                    FilterChip(
                        selected = zustand.alle,
                        onClick = { viewModel.alleZeigen(true) },
                        label = { Text(stringResource(R.string.handy_discover_requests_all)) },
                    )
                }
            }
            when (val liste = zustand.liste) {
                DataLoadingState.Pending, DataLoadingState.Loading -> {
                    HandyLaden()
                }

                is DataLoadingState.Error -> {
                    HandyFehler(
                        stringResource(R.string.handy_discover_error_requests),
                        onNochmal = { viewModel.laden() },
                        detail = liste.localizedMessage,
                    )
                }

                is DataLoadingState.Success -> {
                    if (zustand.ohneNutzer) {
                        HandyFehler(
                            stringResource(R.string.handy_discover_requests_no_user),
                            onNochmal = { viewModel.laden() },
                        )
                    } else if (liste.data.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.TopCenter) {
                            Text(
                                stringResource(R.string.handy_discover_requests_empty),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        val listenZustand = rememberHandyListState()
                        LaunchedEffect(listenZustand, liste.data.size) {
                            snapshotFlow { listenZustand.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                                .map { it >= liste.data.size - 4 }
                                .distinctUntilChanged()
                                .collect { if (it) viewModel.mehr() }
                        }
                        LazyColumn(
                            state = listenZustand,
                            contentPadding = PaddingValues(vertical = 8.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(liste.data, key = { it.anfrage.id }, contentType = { "anfrage" }) { eintrag ->
                                AnfrageZeile(
                                    eintrag,
                                    zeigeNutzer = zustand.alle,
                                    onClick = { eintrag.item?.let { navigator.seerrOeffnen(it) } },
                                )
                            }
                            if (zustand.mehrLaedt || zustand.mehrFehler) {
                                item(key = "ende", contentType = "ende") {
                                    Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                                        if (zustand.mehrFehler) {
                                            TextButton(onClick = { viewModel.mehr() }) { Text(stringResource(R.string.handy_try_again)) }
                                        } else {
                                            HandyLadenKlein()
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Status pill text and colour of a request. */
@Composable
private fun AnfragePille(anzeige: AnfrageAnzeige) {
    val (text, farbe) =
        when (anzeige) {
            AnfrageAnzeige.WARTET -> R.string.handy_discover_request_waiting to seerrStatusFarbe(SeerrAvailability.PENDING)
            AnfrageAnzeige.GENEHMIGT -> R.string.handy_discover_request_approved to seerrStatusFarbe(SeerrAvailability.PROCESSING)
            AnfrageAnzeige.IN_ARBEIT -> R.string.handy_discover_status_processing to seerrStatusFarbe(SeerrAvailability.PROCESSING)
            AnfrageAnzeige.TEILWEISE -> R.string.handy_discover_status_partial to seerrStatusFarbe(SeerrAvailability.PARTIALLY_AVAILABLE)
            AnfrageAnzeige.VERFUEGBAR -> R.string.handy_discover_status_available to seerrStatusFarbe(SeerrAvailability.AVAILABLE)
            AnfrageAnzeige.ABGELEHNT -> R.string.handy_discover_request_declined to MaterialTheme.colorScheme.error
            AnfrageAnzeige.FEHLGESCHLAGEN -> R.string.handy_discover_request_failed to MaterialTheme.colorScheme.error
        }
    SeerrStatusPille(text, farbe)
}

/** "12 Mar 2025" from Seerr's ISO timestamp; null if it cannot be read. */
private fun anfrageDatum(iso: String?): String? =
    iso?.let {
        try {
            DateTimeFormatter
                .ofLocalizedDate(FormatStyle.MEDIUM)
                .format(Instant.parse(it).atZone(ZoneId.systemDefault()).toLocalDate())
        } catch (_: Exception) { // not a coroutine: date parsing
            null
        }
    }

@Composable
private fun AnfrageZeile(
    eintrag: AnfrageEintrag,
    zeigeNutzer: Boolean,
    onClick: () -> Unit,
) {
    val anfrage = eintrag.anfrage
    val item = eintrag.item
    Row(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(enabled = item != null, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        val bildAnfrage = handyBildAnfrage(mitBildBreite(item?.posterUrl, 200), 200, 300)
        Box(
            Modifier
                .width(64.dp)
                .aspectRatio(2f / 3f)
                .clip(HandyKleineForm)
                .background(MaterialTheme.colorScheme.surfaceContainer),
        ) {
            AsyncImage(
                model = bildAnfrage,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                item?.title ?: stringResource(R.string.handy_discover_unknown_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val typ =
                when (SeerrItemType.fromString(anfrage.type)) {
                    SeerrItemType.MOVIE -> stringResource(R.string.handy_discover_type_movie)
                    SeerrItemType.TV -> stringResource(R.string.handy_discover_type_show)
                    else -> null
                }
            val staffeln =
                anfrage.seasons
                    ?.mapNotNull { it.seasonNumber }
                    ?.sorted()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { stringResource(R.string.handy_discover_request_seasons, it.joinToString(", ")) }
            val vierK = if (anfrage.is4k == true) "4K" else null
            Text(
                listOfNotNull(typ, item?.releaseDate?.year?.toString(), vierK, staffeln).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            AnfragePille(anfrageAnzeige(anfrage))
            val wer = if (zeigeNutzer) anfrage.requestedBy?.let { it.username ?: it.email } else null
            val wann = anfrageDatum(anfrage.createdAt)
            listOfNotNull(wer, wann).takeIf { it.isNotEmpty() }?.let {
                Text(
                    it.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
