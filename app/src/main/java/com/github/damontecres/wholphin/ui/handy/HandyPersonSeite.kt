@file:UseSerializers(UUIDSerializer::class)

package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Person page (cast and crew): picture, birth and death, biography, favorite and the filmography
// as rows (movies, series, episodes). Data: Wholphin's PersonViewModel (ui/detail/PersonPage.kt),
// which loads without TV navigation.

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.ui.detail.PersonState
import com.github.damontecres.wholphin.ui.detail.PersonViewModel
import com.github.damontecres.wholphin.util.DataLoadingState
import com.github.damontecres.wholphin.util.RowLoadingState
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import org.jellyfin.sdk.model.serializer.UUIDSerializer
import java.time.LocalDate
import java.time.Period
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID

@Serializable
data class HandyPersonZiel(
    val id: UUID,
    val nr: Long,
) : HandyZiel.EigeneSeite {
    override fun ohneNr(): HandyZiel = copy(nr = 0)

    @Composable
    override fun Inhalt() {
        HandyPersonSeite(this)
    }
}

/** Age in whole years at [bis] (death or today); null without a birth date or for nonsense dates. */
fun alterInJahren(
    geburt: LocalDate?,
    bis: LocalDate,
): Int? {
    if (geburt == null || geburt.isAfter(bis)) return null
    return Period.between(geburt, bis).years
}

@Composable
fun HandyPersonSeite(ziel: HandyPersonZiel) {
    // PersonViewModel loads only in its init block; "Try again" creates a fresh one under a new key.
    var versuch by rememberSaveable(ziel.id) { mutableIntStateOf(0) }
    val viewModel =
        hiltViewModel<PersonViewModel, PersonViewModel.Factory>(
            key = "handy-person-${ziel.id}-$versuch",
            creationCallback = { it.create(ziel.id) },
        )
    val navigator = handyNavigator()
    val aktionen = handyAktionen()
    val zustand by viewModel.state.collectAsState()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            HandyKopf((zustand.person as? DataLoadingState.Success)?.data?.name ?: "", onZurueck = { navigator.zurueck() })
        },
    ) { innen ->
        when (val laden = zustand.person) {
            DataLoadingState.Pending, DataLoadingState.Loading -> {
                HandyLaden(Modifier.padding(innen))
            }

            is DataLoadingState.Error -> {
                HandyFehler(
                    stringResource(R.string.handy_details_error_person),
                    onNochmal = { versuch++ },
                    modifier = Modifier.padding(innen),
                    detail = laden.localizedMessage,
                )
            }

            is DataLoadingState.Success -> {
                // PersonViewModel reports no completion; it loads the person again after the write.
                // Other pages reload (geaendert) only once that fresh person shows the new value.
                var erwartet by remember(ziel.id) { mutableStateOf<Boolean?>(null) }
                LaunchedEffect(laden.data.favorite, erwartet) {
                    if (erwartet != null && laden.data.favorite == erwartet) {
                        erwartet = null
                        aktionen.geaendert()
                    }
                }
                PersonInhalt(
                    person = laden.data,
                    zustand = zustand,
                    onFavorit = {
                        erwartet = !laden.data.favorite
                        viewModel.setFavorite(!laden.data.favorite)
                    },
                    modifier = Modifier.padding(innen),
                )
            }
        }
    }
}

@Composable
private fun PersonInhalt(
    person: BaseItem,
    zustand: PersonState,
    onFavorit: () -> Unit,
    modifier: Modifier,
) {
    val quer = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    LazyColumn(
        state = rememberHandyListState(),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item(key = "kopf", contentType = "kopf") {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Box(
                    Modifier
                        .width(if (quer) 130.dp else 120.dp)
                        .aspectRatio(2f / 3f)
                        .clip(HandyKachelForm)
                        .background(MaterialTheme.colorScheme.surfaceContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(48.dp),
                    )
                    AsyncImage(
                        model = handyBildAnfrage(posterBild(person, 400), 400, 600),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(person.name ?: "", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    LebensDaten(person)
                    FilledTonalButton(onClick = onFavorit) {
                        if (person.favorite) {
                            Icon(Icons.Default.Favorite, contentDescription = null, tint = Color(0xFFE53935), modifier = Modifier.size(18.dp))
                        } else {
                            Icon(Icons.Default.FavoriteBorder, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Text(
                            stringResource(if (person.favorite) R.string.remove_favorite else R.string.add_favorite),
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        }
        item(key = "bio", contentType = "bio") {
            person.data.overview?.takeIf { it.isNotBlank() }?.let { AufklappText(it, Modifier.padding(horizontal = 16.dp), zeilen = 5) }
        }
        item(key = "filme", contentType = "reihe") { FilmografieZeile(pluralStringResource(R.plurals.movies, 2), zustand.movies, breit = false) }
        item(key = "serien", contentType = "reihe") { FilmografieZeile(pluralStringResource(R.plurals.tv_shows, 2), zustand.series, breit = false) }
        item(key = "folgen", contentType = "reihe") { FilmografieZeile(stringResource(R.string.episodes), zustand.episodes, breit = true) }
        val nichts =
            listOf(zustand.movies, zustand.series, zustand.episodes).all { it is RowLoadingState.Success && it.items.isEmpty() }
        if (nichts) {
            item(key = "leer", contentType = "leer") {
                Text(
                    stringResource(R.string.handy_details_nothing_found),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

/** "Born 3 May 1970 in Berlin (55 years)" and "Died ...". */
@Composable
private fun LebensDaten(person: BaseItem) {
    val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    val geburt = person.data.premiereDate?.toLocalDate()
    val tod = person.data.endDate?.toLocalDate()
    val ort = person.data.productionLocations?.firstOrNull()?.takeIf { it.isNotBlank() }
    val alter = alterInJahren(geburt, tod ?: LocalDate.now())
    val stil = MaterialTheme.typography.bodyMedium
    val farbe = MaterialTheme.colorScheme.onSurfaceVariant
    if (geburt != null) {
        val text =
            if (ort != null) {
                stringResource(R.string.handy_details_born_in, geburt.format(format), ort)
            } else {
                stringResource(R.string.handy_details_born, geburt.format(format))
            }
        val mitAlter = if (alter != null && tod == null) "$text (${stringResource(R.string.handy_details_age, alter)})" else text
        Text(mitAlter, style = stil, color = farbe)
    }
    if (tod != null) {
        val text = stringResource(R.string.handy_details_died, tod.format(format))
        Text(if (alter != null) "$text (${stringResource(R.string.handy_details_age, alter)})" else text, style = stil, color = farbe)
    }
}

@Composable
private fun FilmografieZeile(
    titel: String,
    zeile: RowLoadingState,
    breit: Boolean,
) {
    when (zeile) {
        RowLoadingState.Pending, RowLoadingState.Loading -> {
            Column(Modifier.fillMaxWidth()) {
                DetailUeberschrift(titel)
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            }
        }

        is RowLoadingState.Error -> {
            Column(Modifier.fillMaxWidth()) {
                DetailUeberschrift(titel)
                Text(
                    stringResource(R.string.handy_error_row),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                HandyFehlerDetail(zeile.localizedMessage, Modifier.padding(horizontal = 16.dp))
            }
        }

        is RowLoadingState.Success -> {
            ItemZeile(titel, zeile.items, breit = breit)
        }
    }
}
