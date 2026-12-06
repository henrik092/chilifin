package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (phase 2), not from Wholphin.
// Movie page. Data from Wholphin's MovieViewModel (the same as on the TV).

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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.launch
import kotlin.time.Duration

@Composable
fun HandyFilmSeite(
    ziel: HandyZiel.Film,
    viewModel: MovieViewModel =
        hiltViewModel<MovieViewModel, MovieViewModel.Factory>(
            creationCallback = { it.create(ziel.id) },
        ),
    downloadsViewModel: HandyDownloadsViewModel = hiltViewModel(),
) {
    val navigator = handyNavigator()
    val state by viewModel.state.collectAsState()
    val downloads by downloadsViewModel.alle.collectAsState()
    // Reload on return (later: after playback) so the progress is up to date.
    // The first time, the ViewModel loads by itself.
    var ersterStart by rememberSaveable { mutableStateOf(true) }
    LifecycleResumeEffect(ziel.id) {
        if (ersterStart) ersterStart = false else viewModel.init()
        onPauseOrDispose { }
    }
    // MovieViewModel.init() does not set Loading itself; without this flag "Try again" would keep
    // showing the old error until the new answer arrives.
    var neuLaden by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            HandyKopf(state.movie?.name ?: "", onZurueck = { navigator.zurueck() }) {
                FernZielKnopf(Modifier.padding(end = 8.dp))
            }
        },
    ) { innen ->
        when (val laden = state.loading) {
            DataLoadingState.Pending, DataLoadingState.Loading -> {
                HandyLaden(Modifier.padding(innen))
            }

            is DataLoadingState.Error -> {
                if (neuLaden) {
                    HandyLaden(Modifier.padding(innen))
                } else {
                    HandyFehler(
                        stringResource(R.string.handy_error_movie),
                        onNochmal = {
                            neuLaden = true
                            scope.launch {
                                try {
                                    viewModel.init().join()
                                } finally {
                                    neuLaden = false
                                }
                            }
                        },
                        modifier = Modifier.padding(innen),
                        detail = laden.localizedMessage,
                    )
                }
            }

            is DataLoadingState.Success -> {
                FilmInhalt(
                    laden.data,
                    onAbspielen = { navigator.abspielen(it) },
                    Modifier.padding(innen),
                    download = { HandyDownloadKnopf(laden.data, downloads[laden.data.id], downloadsViewModel) },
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
        film.data.officialRating?.let { add(it) }
    }.joinToString(" · ")

@Composable
private fun FilmInhalt(
    film: BaseItem,
    onAbspielen: (BaseItem) -> Unit,
    modifier: Modifier = Modifier,
    download: @Composable () -> Unit = {},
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
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    AbspielenKnopf(film, text = null, onAbspielen = onAbspielen)
                    // Download button (step 2.7)
                    download()
                }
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
