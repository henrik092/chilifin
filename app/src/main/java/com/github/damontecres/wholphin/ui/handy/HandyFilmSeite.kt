package com.github.damontecres.wholphin.ui.handy

// chillfin: eigene Datei für die Handy-Oberfläche (Phase 2), nicht aus Wholphin.
// Filmseite. Daten aus Wholphins MovieViewModel (dasselbe wie am Fernseher).

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.ui.detail.movie.MovieViewModel
import com.github.damontecres.wholphin.util.DataLoadingState
import kotlin.time.Duration

@Composable
fun HandyFilmSeite(
    ziel: HandyZiel.Film,
    viewModel: MovieViewModel =
        hiltViewModel<MovieViewModel, MovieViewModel.Factory>(
            creationCallback = { it.create(ziel.id) },
        ),
) {
    val navigator = handyNavigator()
    val state by viewModel.state.collectAsState()
    // Bei der Rückkehr (später: nach dem Abspielen) neu laden, damit der Fortschritt stimmt.
    // Beim ersten Mal lädt das ViewModel selbst.
    var ersterStart by rememberSaveable { mutableStateOf(true) }
    LifecycleResumeEffect(ziel.id) {
        if (ersterStart) ersterStart = false else viewModel.init()
        onPauseOrDispose { }
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { HandyKopf(state.movie?.name ?: "", onZurueck = { navigator.zurueck() }) },
    ) { innen ->
        when (val laden = state.loading) {
            DataLoadingState.Pending, DataLoadingState.Loading -> {
                HandyLaden(Modifier.padding(innen))
            }

            is DataLoadingState.Error -> {
                HandyFehler(laden.localizedMessage, { viewModel.init() }, Modifier.padding(innen))
            }

            is DataLoadingState.Success -> {
                FilmInhalt(laden.data, onAbspielen = { navigator.abspielen(it) }, Modifier.padding(innen))
            }
        }
    }
}

/** „2019 · Drama, Krimi · 1 h 52 min · FSK 12“ */
@Composable
fun filmDetails(film: BaseItem): String =
    buildList {
        film.data.productionYear?.let { add(it.toString()) }
        film.data.genres
            ?.take(2)
            ?.takeIf { it.isNotEmpty() }
            ?.let { add(it.joinToString(", ")) }
        dauerText(laufzeit(film))?.let { add(it) }
        film.data.officialRating?.let { add(it) }
    }.joinToString(" · ")

@Composable
private fun FilmInhalt(
    film: BaseItem,
    onAbspielen: (BaseItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val quer = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AsyncImage(
                model = posterBild(film, 400),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier =
                    Modifier
                        .width(if (quer) 150.dp else 120.dp)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer),
            )
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    film.name ?: "",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                filmDetails(film).takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(4.dp))
                AbspielenKnopf(film, text = null, onAbspielen = onAbspielen)
                if (quer) {
                    film.data.overview?.let { Beschreibung(it) }
                }
            }
        }
        if (!quer) {
            film.data.overview?.let { Beschreibung(it) }
        }
    }
}

@Composable
fun Beschreibung(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
}

/**
 * Knopf „Abspielen“ bzw. „Fortsetzen“; bei angefangenen Titeln mit Fortschritt und Restzeit
 * darunter. [text] ersetzt die Beschriftung (z. B. „Folge 3 abspielen“).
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
