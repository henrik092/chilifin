package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (phase 2), not from Wholphin.
// Movie page: header with poster, play, download, watched, favorite and the item menu; choice of
// version/audio/subtitles; description, ratings, tagline, director and writers; genres and studios;
// trailers, cast and crew, chapters, extras and similar movies (as Wholphin's MovieDetails).
// Data: HandyDetailViewModel (HandyDetailDaten.kt).

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.chilifin.player.usesVideoThumbnail
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.util.DataLoadingState
import kotlinx.coroutines.flow.filter
import org.jellyfin.sdk.model.api.CollectionType
import kotlin.time.Duration

@Composable
fun HandyFilmSeite(
    ziel: HandyZiel.Film,
    viewModel: HandyDetailViewModel =
        hiltViewModel<HandyDetailViewModel, HandyDetailViewModel.Factory>(
            creationCallback = { it.create(ziel.id, HandyDetailUmfang.VOLL) },
        ),
    downloadsViewModel: HandyDownloadsViewModel = hiltViewModel(),
    nutzerdaten: HandyNutzerdatenViewModel = hiltViewModel(),
) {
    val navigator = handyNavigator()
    val aktionen = handyAktionen()
    val zustand by viewModel.zustand.collectAsState()
    // Reload on return to the page (e.g. after playback), the first time the ViewModel loads by
    // itself. The stop report of the player may still be on its way then; the server's
    // "user data changed" message reloads the page once more when it has arrived (review K3).
    var ersterStart by rememberSaveable { mutableStateOf(true) }
    LifecycleResumeEffect(ziel.id) {
        if (ersterStart) ersterStart = false else viewModel.laden(still = true)
        onPauseOrDispose { }
    }
    LaunchedEffect(ziel.id) {
        nutzerdaten.aenderungen.filter { ziel.id in it }.collect { viewModel.laden(still = true) }
    }
    // Changes from the item menu or the buttons below (watched, favorite, tracks ...).
    BeiAenderung(ziel.id) { viewModel.laden(still = true) }
    // Deleted (here or from the item menu): the page has nothing left to show.
    LaunchedEffect(ziel.id) {
        viewModel.geloescht.filter { it.item.id == ziel.id }.collect { navigator.zurueck() }
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            HandyKopf(zustand.item?.name ?: "", onZurueck = { navigator.zurueck() }) {
                FernZielKnopf(Modifier.padding(end = 8.dp))
            }
        },
    ) { innen ->
        when (val wert = zustand.laden) {
            DataLoadingState.Pending, DataLoadingState.Loading -> {
                HandyLaden(Modifier.padding(innen))
            }

            is DataLoadingState.Error -> {
                HandyFehler(
                    stringResource(R.string.handy_error_movie),
                    onNochmal = { viewModel.laden() },
                    modifier = Modifier.padding(innen),
                    detail = wert.localizedMessage,
                )
            }

            is DataLoadingState.Success -> {
                val film = wert.data
                val savedFile by downloadsViewModel.alle.collectDownloadAsState(film.id)
                FilmInhalt(
                    film = film,
                    zustand = zustand,
                    savedFile = savedFile,
                    viewModel = viewModel,
                    modifier = Modifier.padding(innen),
                    download = {
                        HandyDownloadKnopf(
                            film,
                            savedFile,
                            downloadsViewModel,
                            rund = true,
                            mediaSourceId = gewaehlteDownloadVersionId(film.data.mediaSources.orEmpty(), zustand.gewaehlt?.source),
                        )
                    },
                    onMehr = { aktionen.oeffnen(film) },
                    onGeaendert = { aktionen.geaendert() },
                )
            }
        }
    }
}

/** "2019 · Drama, Crime · 1 h 52 min · FSK 12" */
@Composable
fun filmDetails(film: BaseItem): String =
    buildList {
        film.data.productionYear?.let { add(it.toString()) }
        film.data.genres
            ?.take(2)
            ?.takeIf { it.isNotEmpty() }
            ?.let { add(it.joinToString(", ")) }
        dauerText(laufzeit(film))?.let { add(it) }
        freigabeKurz(film.data.officialRating)?.let { add(it) }
    }.joinToString(" · ")

@Composable
private fun FilmInhalt(
    film: BaseItem,
    zustand: HandyDetailZustand,
    savedFile: HandyDownload?,
    viewModel: HandyDetailViewModel,
    modifier: Modifier,
    download: @Composable () -> Unit,
    onMehr: () -> Unit,
    onGeaendert: () -> Unit,
) {
    val navigator = handyNavigator()
    val quer = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    LazyColumn(
        state = rememberHandyListState(),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item(key = "kopf", contentType = "kopf") {
            val details: @Composable (Modifier) -> Unit = { detailsModifier ->
                Column(detailsModifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(film.name ?: "", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    filmDetails(film).takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    bewertungText(film.data.communityRating, film.data.criticRating, null)?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(2.dp))
                    AbspielenKnopf(film, text = null, onAbspielen = { navigator.abspielen(it, zustand.gewaehlt) })
                    if (quer) film.data.overview?.let { AufklappText(it) }
                }
            }
            val video = usesVideoThumbnail(film.type.name)
            val artwork: @Composable (Modifier) -> Unit = { imageModifier ->
                AsyncImage(
                    model =
                        if (video) {
                            handyBildAnfrage(breitesBild(film, 800), 800, 450)
                        } else {
                            handyBildAnfrage(posterBild(film, 400), 400, 600)
                        },
                    contentDescription = null,
                    contentScale = if (video) ContentScale.Fit else ContentScale.Crop,
                    modifier =
                        imageModifier
                            .aspectRatio(if (video) 16f / 9f else 2f / 3f)
                            .clip(HandyKachelForm)
                            .background(MaterialTheme.colorScheme.surfaceContainer),
                )
            }
            val padding = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            if (video && !quer) {
                Column(padding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    artwork(Modifier.fillMaxWidth())
                    details(Modifier)
                }
            } else {
                Row(padding, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    artwork(Modifier.width(if (video) 240.dp else if (quer) 150.dp else 120.dp))
                    details(Modifier.weight(1f))
                }
            }
        }
        item(key = "knoepfe", contentType = "knoepfe") {
            // Full width below the header: next to the poster there is not enough room on a phone.
            DetailKnoepfe(
                film,
                onGesehen = { viewModel.gesehen(film.id, !film.played, onGeaendert) },
                onFavorit = { viewModel.favorit(film.id, !film.favorite, onGeaendert) },
                onMehr = onMehr,
                modifier = Modifier.padding(horizontal = 12.dp),
            ) {
                VonAnfangKnopf(film)
                download()
            }
        }
        item(key = "spuren", contentType = "spuren") {
            SpurWahlKnoepfe(
                film,
                zustand.gewaehlt,
                onVersion = viewModel::versionWaehlen,
                onSpur = viewModel::spurWaehlen,
                onZuruecksetzen = viewModel::wahlLoeschen,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                download = savedFile,
            )
        }
        if (!quer) {
            item(key = "beschreibung", contentType = "beschreibung") {
                film.data.overview?.let { AufklappText(it, Modifier.padding(horizontal = 16.dp)) }
            }
        }
        item(key = "fakten", contentType = "fakten") {
            DetailFakten(film, zustand.personen, Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        }
        item(key = "chips", contentType = "chips") {
            GenreStudioChips(film.data.genreItems.orEmpty(), film.data.studios.orEmpty(), CollectionType.MOVIES)
        }
        item(key = "trailer", contentType = "trailer") { TrailerZeile(zustand.trailer) }
        item(key = "personen", contentType = "personen") { PersonenZeile(zustand.personen) }
        item(key = "kapitel", contentType = "kapitel") { KapitelZeile(film, zustand.kapitel) }
        item(key = "extras", contentType = "extras") { ExtrasZeile(zustand.extras) }
        item(key = "aehnliche", contentType = "aehnliche") { ItemZeile(stringResource(R.string.more_like_this), zustand.aehnliche) }
    }
}

/** For a started item: small "play from the start" button next to "Resume". */
@Composable
fun VonAnfangKnopf(item: BaseItem) {
    if (item.playbackPosition <= Duration.ZERO) return
    val navigator = handyNavigator()
    FilledTonalIconButton(
        onClick = { navigator.abspielenMit(item, 0L) },
        colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.handy_details_play_from_start))
    }
}

/** A few lines; tapping expands the full text. */
@Composable
fun AufklappText(
    text: String,
    modifier: Modifier = Modifier,
    zeilen: Int = 4,
) {
    var offen by rememberSaveable { mutableStateOf(false) }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = if (offen) Int.MAX_VALUE else zeilen,
        overflow = TextOverflow.Ellipsis,
        modifier =
            modifier
                .fillMaxWidth()
                .clickable { offen = !offen }
                .padding(vertical = 6.dp),
    )
}

@Composable
fun Beschreibung(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
}

/**
 * "Play" or "Resume" button; for started items with progress and remaining time below it.
 * [text] replaces the label (e.g. "Play episode 3").
 */
@Composable
fun AbspielenKnopf(
    item: BaseItem,
    text: String?,
    onAbspielen: (BaseItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val angefangen = item.playbackPosition > Duration.ZERO
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Button(onClick = { onAbspielen(item) }) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text ?: stringResource(if (angefangen) R.string.handy_resume else R.string.handy_play),
                fontWeight = FontWeight.SemiBold,
            )
        }
        val wert = fortschritt(item)
        if (angefangen && wert != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HandyFortschritt(wert, Modifier.width(120.dp))
                dauerText(restzeit(item))?.let {
                    Text(
                        stringResource(R.string.handy_time_left, it),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
