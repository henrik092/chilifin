package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (phase 2), not from Wholphin.
// Search with the on-screen keyboard. Own small ViewModel (HandySucheViewModel), one request per type.
// Feature parity: also people and playlists, and (while Seerr is connected) Seerr results that are
// not in the library yet, as in Wholphin's SearchViewModel.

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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.chilifin.player.usesVideoThumbnail
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.DiscoverItem
import com.github.damontecres.wholphin.services.SeerrService
import com.github.damontecres.wholphin.ui.SlimItemFields
import com.github.damontecres.wholphin.ui.components.baseItemKinds
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.main.settings.Library
import com.github.damontecres.wholphin.ui.search.SearchResult
import com.github.damontecres.wholphin.util.DataLoadingState
import com.github.damontecres.wholphin.util.SearchRelevance
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.successValue
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.personsApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import timber.log.Timber
import javax.inject.Inject

/** Title of a result group (order: [suchGruppen]). Music, photos and live TV are not shown on the phone. */
private fun gruppenTitel(art: BaseItemKind): Int =
    when (art) {
        BaseItemKind.MOVIE -> R.string.handy_group_movies
        BaseItemKind.SERIES -> R.string.handy_group_shows
        BaseItemKind.EPISODE -> R.string.handy_group_episodes
        BaseItemKind.PERSON -> R.string.handy_discover_group_people
        BaseItemKind.BOX_SET -> R.string.handy_group_collections
        BaseItemKind.PLAYLIST -> R.string.handy_discover_group_playlists
        BaseItemKind.VIDEO -> R.string.handy_group_videos
        else -> R.string.handy_group_music_videos
    }

/** Most results per group (as in Wholphin's search). */
private const val SUCH_LIMIT = 50

/** Score each hit at most once (fuzzy matches compute edit distance). Ties keep Jellyfin's order. */
internal inline fun <T> rankSearchResults(
    items: List<T>,
    score: (T) -> Int,
): List<T> {
    if (items.size < 2) return items
    return items.map { it to score(it) }.sortedBy { it.second }.map { it.first }
}

/**
 * Searches the item types the phone shows, one request per type, in its own ViewModel; people via
 * the persons API and Seerr via Wholphin's SeerrService, as in Wholphin's SearchViewModel. Live
 * TV, music and photos are not searched (the phone cannot show them).
 */
@HiltViewModel
class HandySucheViewModel
    @Inject
    constructor(
        private val api: ApiClient,
        private val seerrService: SeerrService,
    ) : ViewModel() {
        private val _ergebnisse = MutableStateFlow<Map<BaseItemKind, SearchResult>>(emptyMap())
        val ergebnisse: StateFlow<Map<BaseItemKind, SearchResult>> = _ergebnisse

        /** Seerr results (SuccessSeerr); null while Seerr is not searched. */
        private val _seerr = MutableStateFlow<SearchResult?>(null)
        val seerr: StateFlow<SearchResult?> = _seerr
        private var letzteAnfrage: String? = null
        private var letzteArten: List<BaseItemKind> = emptyList()
        private var letztesSeerr = false
        private var laufend: Job? = null

        fun suchen(
            anfrage: String,
            arten: List<BaseItemKind>,
            mitSeerr: Boolean,
            erzwingen: Boolean = false,
        ) {
            if (anfrage == letzteAnfrage && arten == letzteArten && mitSeerr == letztesSeerr && !erzwingen) return
            letzteAnfrage = anfrage
            letzteArten = arten
            letztesSeerr = mitSeerr
            laufend?.cancel()
            if (anfrage.isBlank()) {
                _ergebnisse.value = arten.associateWith { SearchResult.NoQuery }
                _seerr.value = if (mitSeerr) SearchResult.NoQuery else null
                return
            }
            _ergebnisse.value = arten.associateWith { SearchResult.Searching }
            // Seerr only once the libraries are known, like the other groups.
            val seerrSuchen = mitSeerr && arten.isNotEmpty()
            _seerr.value = if (seerrSuchen) SearchResult.Searching else null
            laufend =
                viewModelScope.launchIO {
                    if (seerrSuchen) {
                        launch {
                            val ergebnis =
                                try {
                                    SearchResult.SuccessSeerr(
                                        seerrSuchtreffer(
                                            seerrService.search(anfrage).map { seerrService.createDiscoverItem(it) },
                                        ),
                                    )
                                } catch (ex: CancellationException) {
                                    throw ex
                                } catch (ex: Exception) {
                                    Timber.e(ex, "chillfin: Seerr search failed")
                                    SearchResult.Error(ex)
                                }
                            // Publish on the same dispatcher as suchen so cancelled searches cannot replace newer hits.
                            withContext(WholphinDispatchers.Main) { _seerr.value = ergebnis }
                        }
                    }
                    arten.forEach { art ->
                        launch {
                            val ergebnis =
                                try {
                                    val items =
                                        if (art == BaseItemKind.PERSON) {
                                            api.personsApi
                                                .getPersons(
                                                    searchTerm = anfrage,
                                                    fields = SlimItemFields,
                                                    limit = SUCH_LIMIT,
                                                ).content.items
                                                .map { BaseItem(it, false) }
                                        } else {
                                            api.itemsApi
                                                .getItems(
                                                    GetItemsRequest(
                                                        searchTerm = anfrage,
                                                        recursive = true,
                                                        includeItemTypes = listOf(art),
                                                        fields = SlimItemFields,
                                                        limit = SUCH_LIMIT,
                                                        enableTotalRecordCount = false,
                                                    ),
                                                ).content.items
                                                .map { BaseItem(it, false) }
                                        }
                                    SearchResult.Success(rankSearchResults(items) { SearchRelevance.score(it, anfrage) })
                                } catch (ex: CancellationException) {
                                    throw ex
                                } catch (ex: Exception) {
                                    Timber.e(ex, "chillfin: search for %s failed", art)
                                    SearchResult.Error(ex)
                                }
                            withContext(WholphinDispatchers.Main) { _ergebnisse.update { it + (art to ergebnis) } }
                        }
                    }
                }
        }
    }

/** "Search" tab. Searches the groups for which the user has a library shown on the phone. */
@Composable
fun HandySuchSeite(
    bibliotheken: DataLoadingState<List<Library>>,
    onBibliothekenNochmal: () -> Unit,
    viewModel: HandySucheViewModel = hiltViewModel(),
) {
    val navigator = handyNavigator()
    val ergebnisseJetzt by viewModel.ergebnisse.collectAsState()
    val seerrJetzt by viewModel.seerr.collectAsState()
    val seerrAktiv = rememberSeerrAktiv()
    // Groups with a library (plus people); empty while the libraries are not known.
    val arten =
        remember(bibliotheken) {
            suchArten(bibliotheken.successValue?.flatMap { it.collectionType.baseItemKinds }?.toSet())
        }
    var suche by rememberSaveable { mutableStateOf("") }
    val fokus = remember { FocusRequester() }
    val fokusManager = LocalFocusManager.current
    // Show the keyboard only on first opening, not when returning from a result.
    var ersterStart by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        if (ersterStart) {
            ersterStart = false
            fokus.requestFocus()
        }
    }
    // Search only after typing has paused for a while; again when the libraries arrive later.
    // The query last handed to the ViewModel. Until the debounce has run, the results on screen
    // belong to an older query (or to none).
    var gesendet by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(suche, arten, seerrAktiv) {
        delay(400)
        viewModel.suchen(suche.trim(), arten, seerrAktiv)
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
        val ergebnisse = arten.map { art -> Triple(art, gruppenTitel(art), ergebnisseJetzt[art]) }
        // The Seerr group counts only while it belongs to the current search.
        val seerrGruppe = seerrJetzt.takeIf { seerrAktiv && arten.isNotEmpty() }
        val fehler = (ergebnisse.map { it.third } + seerrGruppe).filterIsInstance<SearchResult.Error>()
        val oeffnen: (BaseItem) -> Unit = {
            fokusManager.clearFocus()
            navigator.oeffnen(it)
        }
        val seerrOeffnen: (DiscoverItem) -> Unit = {
            fokusManager.clearFocus()
            navigator.seerrOeffnen(it)
        }
        val anzeige =
            suchAnzeige(
                anfrageLeer = suche.isBlank(),
                bibliotheken = bibliotheken,
                gruppenLeer = arten.isEmpty(),
                ergebnisse = ergebnisse.map { it.third } + listOfNotNull(seerrGruppe),
                wartet = anfrage != gesendet,
            )
        when (anzeige) {
            SuchAnzeige.AUFFORDERUNG -> {
                Hinweis(stringResource(R.string.handy_search_prompt), Modifier.padding(innen))
            }

            // No group to show: the libraries are not known yet, failed, or none can be searched.
            // "Nothing found" would be wrong here.
            SuchAnzeige.BIBLIOTHEKEN_FEHLER -> {
                HandyFehler(
                    stringResource(R.string.handy_error_libraries),
                    onNochmal = onBibliothekenNochmal,
                    modifier = Modifier.padding(innen),
                    detail = (bibliotheken as? DataLoadingState.Error)?.localizedMessage,
                )
            }

            SuchAnzeige.KEINE_GRUPPEN -> {
                Hinweis(stringResource(R.string.handy_search_no_libraries), Modifier.padding(innen))
            }

            SuchAnzeige.LADEN -> {
                HandyLaden(Modifier.padding(innen))
            }

            SuchAnzeige.ERGEBNISSE -> {
                Ergebnisse(ergebnisse, seerrGruppe, innen, oeffnen, seerrOeffnen)
            }

            SuchAnzeige.FEHLER -> {
                // No hits and at least one group failed: "nothing found" would be misleading.
                HandyFehler(
                    stringResource(R.string.handy_search_error),
                    onNochmal = { viewModel.suchen(anfrage, arten, seerrAktiv, erzwingen = true) },
                    modifier = Modifier.padding(innen),
                    detail = fehler.firstOrNull()?.ex?.localizedMessage,
                )
            }

            SuchAnzeige.NICHTS_GEFUNDEN -> {
                Hinweis(stringResource(R.string.handy_nothing_found, anfrage), Modifier.padding(innen))
            }
        }
    }
}

/** Result groups in order; groups that are still searching show a small spinner next to their title. */
@Composable
private fun Ergebnisse(
    ergebnisse: List<Triple<BaseItemKind, Int, SearchResult?>>,
    seerr: SearchResult?,
    innen: PaddingValues,
    onClick: (BaseItem) -> Unit,
    onSeerrClick: (DiscoverItem) -> Unit,
) {
    LazyColumn(
        state = rememberHandyListState(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.fillMaxSize().padding(innen),
    ) {
        ergebnisse.forEach { (art, name, ergebnis) ->
            when (ergebnis) {
                SearchResult.Searching -> {
                    item(key = "sucht-$art", contentType = "sucht") { GruppenTitel(stringResource(name), sucht = true) }
                }

                is SearchResult.Success -> {
                    val items = ergebnis.items.filterNotNull()
                    if (items.isNotEmpty()) {
                        item(key = "gruppe-$art", contentType = "gruppe") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                GruppenTitel(
                                    stringResource(R.string.handy_group_count, stringResource(name), items.size),
                                    sucht = false,
                                )
                                ErgebnisReihe(
                                    items,
                                    breit = art == BaseItemKind.EPISODE || usesVideoThumbnail(art.name),
                                    onClick = onClick,
                                )
                            }
                        }
                    }
                }

                is SearchResult.Error -> {
                    item(key = "fehler-$art", contentType = "fehler") {
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            GruppenTitel(stringResource(name), sucht = false)
                            Text(
                                stringResource(R.string.handy_search_error),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            HandyFehlerDetail(ergebnis.ex.localizedMessage)
                        }
                    }
                }

                else -> {}
            }
        }
        // Seerr: titles that are not in the library yet and can be requested.
        val seerrTitel = R.string.handy_discover_search_group
        when (seerr) {
            SearchResult.Searching -> {
                item(key = "seerr-sucht", contentType = "sucht") { GruppenTitel(stringResource(seerrTitel), sucht = true) }
            }

            is SearchResult.SuccessSeerr -> {
                if (seerr.items.isNotEmpty()) {
                    item(key = "seerr", contentType = "seerr") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            GruppenTitel(
                                stringResource(R.string.handy_group_count, stringResource(seerrTitel), seerr.items.size),
                                sucht = false,
                            )
                            SeerrKachelReihe(seerr.items, onSeerrClick)
                        }
                    }
                }
            }

            is SearchResult.Error -> {
                item(key = "seerr-fehler", contentType = "fehler") {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        GruppenTitel(stringResource(seerrTitel), sucht = false)
                        Text(
                            stringResource(R.string.handy_search_error),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        HandyFehlerDetail(seerr.ex.localizedMessage)
                    }
                }
            }

            else -> {}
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
        state = rememberHandyRowState(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(items, key = { it.id }, contentType = { if (breit || usesVideoThumbnail(it.type.name)) "breit" else "poster" }) { item ->
            val wide = breit || usesVideoThumbnail(item.type.name)
            HandyKachel(
                item = item,
                breit = wide,
                onClick = onClick,
                modifier = Modifier.width(if (wide) 200.dp else 112.dp),
                untertitel =
                    if (item.type == BaseItemKind.EPISODE) {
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
