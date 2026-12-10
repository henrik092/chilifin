package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Discover tab (Seerr): rows like Wholphin's SeerrDiscoverPage (trending, popular movies, movie
// genres, upcoming movies, popular series, series genres, upcoming series). Own ViewModel that calls
// Wholphin's SeerrService directly; Wholphin's SeerrDiscoverViewModel navigates through the TV-only
// NavigationManager and drives the TV backdrop.

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.DiscoverItem
import com.github.damontecres.wholphin.data.model.SeerrItemType
import com.github.damontecres.wholphin.services.SeerrConnectionStatus
import com.github.damontecres.wholphin.services.SeerrServerRepository
import com.github.damontecres.wholphin.services.SeerrService
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.util.DataLoadingState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.jellyfin.sdk.model.api.ImageType
import timber.log.Timber
import javax.inject.Inject

/** Root of the Discover tab. */
@Serializable
data object HandyEntdeckenZiel : HandyZiel.EigeneSeite {
    @Composable
    override fun Inhalt() {
        HandyEntdeckenSeite()
    }
}

/** Page to set up / change the Seerr server (opened from the settings). */
@Serializable
data object HandySeerrEinrichtenZiel : HandyZiel.EigeneSeite {
    @Composable
    override fun Inhalt() {
        HandySeerrEinrichtenSeite()
    }
}

/** Whether Seerr is connected for the signed-in user; follows Wholphin's SeerrServerRepository. */
@HiltViewModel
class HandySeerrStatusViewModel
    @Inject
    constructor(
        seerrServerRepository: SeerrServerRepository,
    ) : ViewModel() {
        val aktiv: StateFlow<Boolean> =
            seerrServerRepository.active.stateIn(viewModelScope, SharingStarted.Eagerly, false)

        /** Set up but the last connection failed (Discover tab shows a hint then). */
        val fehler: StateFlow<Boolean> =
            seerrServerRepository.connection
                .map { it.connection is SeerrConnectionStatus.Error }
                .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    }

/** true while a Seerr server is set up for the signed-in user (shows the Discover tab). */
@Composable
fun rememberSeerrAktiv(): Boolean {
    val viewModel: HandySeerrStatusViewModel = hiltViewModel()
    val aktiv by viewModel.aktiv.collectAsState()
    return aktiv
}

/** A Seerr genre with a backdrop picture. */
data class SeerrGenre(
    val id: Int,
    val name: String,
    val bildUrl: String?,
)

/** Rows of the Discover tab, in this order (as on the TV). */
enum class EntdeckenReihe(
    val liste: HandySeerrListe,
) {
    TRENDING(HandySeerrListe.TRENDING),
    FILME(HandySeerrListe.FILME),
    FILME_KOMMEND(HandySeerrListe.FILME_KOMMEND),
    SERIEN(HandySeerrListe.SERIEN),
    SERIEN_KOMMEND(HandySeerrListe.SERIEN_KOMMEND),
}

data class EntdeckenZustand(
    val reihen: Map<EntdeckenReihe, DataLoadingState<List<DiscoverItem>>> = emptyMap(),
    val filmGenres: DataLoadingState<List<SeerrGenre>> = DataLoadingState.Pending,
    val serienGenres: DataLoadingState<List<SeerrGenre>> = DataLoadingState.Pending,
)

@HiltViewModel
class HandyEntdeckenViewModel
    @Inject
    constructor(
        private val seerrService: SeerrService,
        aenderungen: HandySeerrAenderungen,
        seerrServerRepository: SeerrServerRepository,
    ) : ViewModel() {
        private val _zustand = MutableStateFlow(EntdeckenZustand())
        val zustand: StateFlow<EntdeckenZustand> = _zustand
        private val laufend = mutableMapOf<Any, Job>()

        init {
            allesLaden(still = false)
            // After a request on the detail page the status badges change: reload quietly.
            viewModelScope.launch {
                aenderungen.zaehler.drop(1).collect { allesLaden(still = true) }
            }
            // Another Seerr server or user (setup page, reconnect): the old rows must not stay.
            viewModelScope.launch {
                seerrServerRepository.current
                    .map { it?.server?.url to it?.config?.id }
                    .distinctUntilChanged()
                    .drop(1)
                    .collect { (url, _) -> if (url != null) allesLaden(still = false) }
            }
        }

        fun allesLaden(still: Boolean = false) {
            EntdeckenReihe.entries.forEach { reiheLaden(it, still) }
            genresLaden(SeerrItemType.MOVIE, still)
            genresLaden(SeerrItemType.TV, still)
        }

        fun reiheLaden(
            reihe: EntdeckenReihe,
            still: Boolean = false,
        ) {
            laufend[reihe]?.cancel()
            if (!still || _zustand.value.reihen[reihe] !is DataLoadingState.Success) {
                _zustand.update { it.copy(reihen = it.reihen + (reihe to DataLoadingState.Loading)) }
            }
            laufend[reihe] =
                viewModelScope.launchIO {
                    val ergebnis =
                        try {
                            val items =
                                when (reihe) {
                                    EntdeckenReihe.TRENDING -> seerrService.trending()
                                    EntdeckenReihe.FILME -> seerrService.discoverMovies()
                                    EntdeckenReihe.FILME_KOMMEND -> seerrService.upcomingMovies()
                                    EntdeckenReihe.SERIEN -> seerrService.discoverTv()
                                    EntdeckenReihe.SERIEN_KOMMEND -> seerrService.upcomingTv()
                                }
                            DataLoadingState.Success(items)
                        } catch (ex: CancellationException) {
                            throw ex
                        } catch (ex: Exception) {
                            Timber.e(ex, "chillfin: Seerr row %s failed", reihe)
                            // A failed quiet refresh keeps the old row.
                            if (still && _zustand.value.reihen[reihe] is DataLoadingState.Success) return@launchIO
                            DataLoadingState.Error(ex)
                        }
                    _zustand.update { it.copy(reihen = it.reihen + (reihe to ergebnis)) }
                }
        }

        fun genresLaden(
            typ: SeerrItemType,
            still: Boolean = false,
        ) {
            val film = typ == SeerrItemType.MOVIE
            if (still && (if (film) _zustand.value.filmGenres else _zustand.value.serienGenres) is DataLoadingState.Success) return
            laufend[typ]?.cancel()
            val setzen: (DataLoadingState<List<SeerrGenre>>) -> Unit = { wert ->
                _zustand.update { if (film) it.copy(filmGenres = wert) else it.copy(serienGenres = wert) }
            }
            setzen(DataLoadingState.Loading)
            laufend[typ] =
                viewModelScope.launchIO {
                    val ergebnis =
                        try {
                            val roh =
                                if (film) {
                                    seerrService.api.searchApi.discoverGenresliderMovieGet()
                                } else {
                                    seerrService.api.searchApi.discoverGenresliderTvGet()
                                }
                            DataLoadingState.Success(
                                roh.mapNotNull { g ->
                                    val id = g.id ?: return@mapNotNull null
                                    val name = g.name ?: return@mapNotNull null
                                    // Same picture choice as Wholphin: a random backdrop of the genre.
                                    val bild =
                                        g.backdrops?.randomOrNull()?.let { pfad ->
                                            seerrService.createImageUrl(
                                                imageType = ImageType.BACKDROP,
                                                path = pfad,
                                                mediaInfo = null,
                                                backdropWidth = 780,
                                                backdropHeight = 439,
                                            )
                                        }
                                    SeerrGenre(id, name, bild)
                                },
                            )
                        } catch (ex: CancellationException) {
                            throw ex
                        } catch (ex: Exception) {
                            Timber.e(ex, "chillfin: Seerr genres %s failed", typ)
                            DataLoadingState.Error(ex)
                        }
                    setzen(ergebnis)
                }
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HandyEntdeckenSeite(
    status: HandySeerrStatusViewModel = hiltViewModel(),
) {
    val navigator = handyNavigator()
    val aktiv by status.aktiv.collectAsState()
    val fehler by status.fehler.collectAsState()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.handy_tab_discover), fontWeight = FontWeight.Bold) },
                actions = {
                    if (aktiv) {
                        IconButton(onClick = { navigator.hinzufuegen(HandySeerrAnfragenZiel) }) {
                            Icon(
                                Icons.AutoMirrored.Filled.List,
                                contentDescription = stringResource(R.string.handy_discover_requests),
                            )
                        }
                    }
                    IconButton(onClick = { navigator.hinzufuegen(HandySeerrEinrichtenZiel) }) {
                        Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.handy_discover_setup_title))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { innen ->
        if (aktiv) {
            EntdeckenInhalt(Modifier.padding(innen))
        } else {
            // Seerr not (or no longer) connected: lead to the setup page.
            Column(
                Modifier.fillMaxSize().padding(innen).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    stringResource(if (fehler) R.string.handy_discover_not_connected_error else R.string.handy_discover_not_connected),
                    textAlign = TextAlign.Center,
                    color = if (fehler) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = { navigator.hinzufuegen(HandySeerrEinrichtenZiel) }, modifier = Modifier.padding(top = 16.dp)) {
                    Text(stringResource(R.string.handy_discover_setup_title))
                }
            }
        }
    }
}

@Composable
private fun EntdeckenInhalt(
    modifier: Modifier = Modifier,
    viewModel: HandyEntdeckenViewModel = hiltViewModel(),
) {
    val navigator = handyNavigator()
    val zustand by viewModel.zustand.collectAsState()
    val reihen = zustand.reihen
    // Everything failed (e.g. Seerr not reachable): one error for the whole page instead of seven.
    val allesFehler =
        EntdeckenReihe.entries.all { reihen[it] is DataLoadingState.Error } &&
            zustand.filmGenres is DataLoadingState.Error && zustand.serienGenres is DataLoadingState.Error
    if (allesFehler) {
        HandyFehler(
            stringResource(R.string.handy_discover_error_page),
            onNochmal = { viewModel.allesLaden() },
            modifier = modifier,
            detail = (reihen[EntdeckenReihe.TRENDING] as? DataLoadingState.Error)?.localizedMessage,
        )
        return
    }
    val oeffnen: (DiscoverItem) -> Unit = { navigator.seerrOeffnen(it) }
    val filme = stringResource(R.string.handy_discover_movies)
    val serien = stringResource(R.string.handy_discover_shows)

    @Composable
    fun titel(reihe: EntdeckenReihe): String =
        when (reihe) {
            EntdeckenReihe.TRENDING -> stringResource(R.string.handy_discover_trending)
            EntdeckenReihe.FILME -> stringResource(R.string.handy_discover_popular_movies)
            EntdeckenReihe.FILME_KOMMEND -> stringResource(R.string.handy_discover_upcoming_movies)
            EntdeckenReihe.SERIEN -> stringResource(R.string.handy_discover_popular_shows)
            EntdeckenReihe.SERIEN_KOMMEND -> stringResource(R.string.handy_discover_upcoming_shows)
        }

    LazyColumn(
        state = rememberHandyListState(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        val reihe: (EntdeckenReihe) -> Unit = { r ->
            item(key = r.name, contentType = "reihe") {
                val t = titel(r)
                SeerrReihe(
                    titel = t,
                    zustand = reihen[r] ?: DataLoadingState.Pending,
                    onClick = oeffnen,
                    onNochmal = { viewModel.reiheLaden(r) },
                    onMehr = { navigator.hinzufuegen(HandySeerrMehrZiel(r.liste, null, t, neueNr())) },
                )
            }
        }
        reihe(EntdeckenReihe.TRENDING)
        reihe(EntdeckenReihe.FILME)
        item(key = "genres-film", contentType = "genres") {
            GenreReihe(
                titel = stringResource(R.string.handy_discover_genres_in, filme),
                zustand = zustand.filmGenres,
                onNochmal = { viewModel.genresLaden(SeerrItemType.MOVIE) },
                onClick = { g ->
                    navigator.hinzufuegen(HandySeerrMehrZiel(HandySeerrListe.FILME, g.id, g.name, neueNr()))
                },
            )
        }
        reihe(EntdeckenReihe.FILME_KOMMEND)
        reihe(EntdeckenReihe.SERIEN)
        item(key = "genres-serie", contentType = "genres") {
            GenreReihe(
                titel = stringResource(R.string.handy_discover_genres_in, serien),
                zustand = zustand.serienGenres,
                onNochmal = { viewModel.genresLaden(SeerrItemType.TV) },
                onClick = { g ->
                    navigator.hinzufuegen(HandySeerrMehrZiel(HandySeerrListe.SERIEN, g.id, g.name, neueNr()))
                },
            )
        }
        reihe(EntdeckenReihe.SERIEN_KOMMEND)
    }
}

/** Row of genre cards (backdrop with the genre's name). */
@Composable
private fun GenreReihe(
    titel: String,
    zustand: DataLoadingState<List<SeerrGenre>>,
    onNochmal: () -> Unit,
    onClick: (SeerrGenre) -> Unit,
) {
    when (zustand) {
        DataLoadingState.Pending, DataLoadingState.Loading -> {
            SeerrReihenTitel(titel, onMehr = null, sucht = true)
        }

        is DataLoadingState.Error -> {
            Column(Modifier.padding(horizontal = 16.dp)) {
                SeerrReihenTitel(titel, onMehr = null)
                Text(
                    stringResource(R.string.handy_discover_error_row),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = onNochmal) { Text(stringResource(R.string.handy_try_again)) }
            }
        }

        is DataLoadingState.Success -> {
            if (zustand.data.isEmpty()) return
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SeerrReihenTitel(titel, onMehr = null)
                LazyRow(
                    state = rememberHandyRowState(),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(zustand.data, key = { it.id }, contentType = { "genre" }) { genre ->
                        val bildAnfrage = handyBildAnfrage(genre.bildUrl, 480, 270)
                        Box(
                            Modifier
                                .width(180.dp)
                                .aspectRatio(16f / 9f)
                                .clip(HandyKachelForm)
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .clickable { onClick(genre) },
                        ) {
                            AsyncImage(
                                model = bildAnfrage,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .align(Alignment.BottomCenter)
                                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)))),
                            )
                            Text(
                                genre.name,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
