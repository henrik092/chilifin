package com.github.damontecres.wholphin.ui.handy

// chillfin: eigene Datei für die Handy-Oberfläche (Phase 2), nicht aus Wholphin.
// Suche mit Bildschirmtastatur. Gesucht wird mit Wholphins SearchViewModel (je Art eine Anfrage).

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.ui.search.SearchResult
import com.github.damontecres.wholphin.ui.search.SearchViewModel
import kotlinx.coroutines.delay
import org.jellyfin.sdk.model.api.BaseItemKind

/** Ergebnisgruppen in dieser Reihenfolge; andere Arten (Personen, Musik …) kann das Handy noch nicht öffnen. */
private val gruppen: List<Pair<BaseItemKind, Int>> =
    listOf(
        BaseItemKind.MOVIE to R.string.handy_group_movies,
        BaseItemKind.SERIES to R.string.handy_group_shows,
        BaseItemKind.EPISODE to R.string.handy_group_episodes,
        BaseItemKind.BOX_SET to R.string.handy_group_collections,
        BaseItemKind.VIDEO to R.string.handy_group_videos,
        BaseItemKind.MUSIC_VIDEO to R.string.handy_group_music_videos,
    )

/**
 * Reiter „Suche“. Wholphins SearchViewModel liest die Bibliotheken nur beim Erzeugen; deshalb
 * entsteht es erst, wenn sie bekannt sind ([sucheBereit]), spätestens nach drei Sekunden.
 */
@Composable
fun HandySuchSeite(sucheBereit: Boolean) {
    var abgewartet by remember { mutableStateOf(sucheBereit) }
    LaunchedEffect(sucheBereit) {
        if (!sucheBereit) delay(3000)
        abgewartet = true
    }
    if (abgewartet) {
        SuchInhalt()
    } else {
        HandyLaden()
    }
}

@Composable
private fun SuchInhalt(viewModel: SearchViewModel = hiltViewModel()) {
    val navigator = handyNavigator()
    val state by viewModel.state.collectAsState()
    var suche by rememberSaveable { mutableStateOf("") }
    val fokus = remember { FocusRequester() }
    val fokusManager = LocalFocusManager.current
    // Tastatur nur beim ersten Öffnen zeigen, nicht bei der Rückkehr von einem Ergebnis.
    var ersterStart by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        if (ersterStart) {
            ersterStart = false
            fokus.requestFocus()
        }
    }
    // Erst suchen, wenn eine Weile nicht getippt wurde.
    // Kommen die Suchbereiche erst nach dem Tippen an, dieselbe Suche erzwungen wiederholen.
    val bereiche = state.includedSearchableTypes.size
    var gesuchtMitBereichen by remember { mutableIntStateOf(-1) }
    // The query last handed to the ViewModel. Until the debounce has run, the results on screen
    // belong to an older query (or to none).
    var gesendet by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(suche, bereiche) {
        delay(400)
        val erzwingen = gesuchtMitBereichen != -1 && gesuchtMitBereichen != bereiche
        viewModel.search(suche.trim(), force = erzwingen)
        gesuchtMitBereichen = bereiche
        gesendet = suche.trim()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            OutlinedTextField(
                value = suche,
                onValueChange = { suche = it },
                placeholder = { Text(stringResource(R.string.handy_search_placeholder)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (suche.isNotEmpty()) {
                        IconButton(onClick = {
                            suche = ""
                            fokus.requestFocus()
                        }) { Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.handy_clear)) }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { fokusManager.clearFocus() }),
                colors =
                    OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        unfocusedBorderColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                modifier =
                    Modifier
                        .statusBarsPadding()
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .focusRequester(fokus),
            )
        },
    ) { innen ->
        val anfrage = suche.trim()
        val sichtbar = gruppen.filter { (art, _) -> art in state.includedSearchableTypes }
        val ergebnisse = sichtbar.map { (art, name) -> Triple(art, name, state.results[art]) }
        val wartet = anfrage != gesendet
        val sucht = ergebnisse.any { it.third == SearchResult.Searching }
        val hatTreffer = ergebnisse.any { (it.third as? SearchResult.Success)?.items?.any { i -> i != null } == true }
        val alleFertig = ergebnisse.all { it.third is SearchResult.Success || it.third is SearchResult.Error }
        val fehler = ergebnisse.mapNotNull { it.third as? SearchResult.Error }
        val oeffnen: (BaseItem) -> Unit = {
            fokusManager.clearFocus()
            navigator.oeffnen(it)
        }
        when {
            suche.isBlank() -> {
                Hinweis(stringResource(R.string.handy_search_prompt), Modifier.padding(innen))
            }

            hatTreffer -> {
                Ergebnisse(ergebnisse, innen, oeffnen)
            }

            // Debounce not run yet, or groups without any answer: neither "nothing found" nor an error yet.
            wartet || (!alleFertig && !sucht) -> {
                HandyLaden(Modifier.padding(innen))
            }

            sucht -> {
                Ergebnisse(ergebnisse, innen, oeffnen)
            }

            fehler.isNotEmpty() -> {
                // No hits and at least one group failed: "nothing found" would be misleading.
                HandyFehler(
                    fehler.first().ex.localizedMessage ?: stringResource(R.string.handy_search_error),
                    onNochmal = { viewModel.search(anfrage, force = true) },
                    modifier = Modifier.padding(innen),
                )
            }

            else -> {
                Hinweis(stringResource(R.string.handy_nothing_found, anfrage), Modifier.padding(innen))
            }
        }
    }
}

/** Result groups in order; groups that are still searching show a small spinner next to their title. */
@Composable
private fun Ergebnisse(
    ergebnisse: List<Triple<BaseItemKind, Int, SearchResult?>>,
    innen: PaddingValues,
    onClick: (BaseItem) -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.fillMaxSize().padding(innen),
    ) {
        ergebnisse.forEach { (art, name, ergebnis) ->
            when (ergebnis) {
                SearchResult.Searching -> {
                    item(key = "sucht-$art") { GruppenTitel(stringResource(name), sucht = true) }
                }

                is SearchResult.Success -> {
                    val items = ergebnis.items.filterNotNull()
                    if (items.isNotEmpty()) {
                        item(key = "gruppe-$art") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                GruppenTitel(
                                    stringResource(R.string.handy_group_count, stringResource(name), items.size),
                                    sucht = false,
                                )
                                ErgebnisReihe(items, breit = art == BaseItemKind.EPISODE, onClick = onClick)
                            }
                        }
                    }
                }

                is SearchResult.Error -> {
                    item(key = "fehler-$art") {
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            GruppenTitel(stringResource(name), sucht = false)
                            Text(
                                ergebnis.ex.localizedMessage ?: stringResource(R.string.handy_search_error),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }

                else -> {}
            }
        }
    }
}

@Composable
private fun Hinweis(
    text: String,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.TopCenter) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 32.dp))
    }
}

@Composable
private fun GruppenTitel(
    text: String,
    sucht: Boolean,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.padding(horizontal = 16.dp),
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (sucht) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
    }
}

@Composable
private fun ErgebnisReihe(
    items: List<BaseItem>,
    breit: Boolean,
    onClick: (BaseItem) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(items, key = { it.id }) { item ->
            HandyKachel(
                item = item,
                breit = breit,
                onClick = onClick,
                modifier = Modifier.width(if (breit) 200.dp else 112.dp),
                untertitel =
                    if (breit) {
                        listOfNotNull(
                            item.data.parentIndexNumber?.let { s ->
                                item.indexNumber?.let { stringResource(R.string.handy_season_episode_short, s, it) }
                            },
                            item.name,
                        ).joinToString(" · ")
                    } else {
                        item.data.productionYear?.toString()
                    },
            )
        }
    }
}
