package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Customize the home page rows with Wholphin's HomeSettingsViewModel (the same settings the TV
// uses: stored on this device or in the server user profile). Only the view options the phone
// home page reads are offered (poster or wide image, series image for episodes).

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.HomePageSettings
import com.github.damontecres.wholphin.data.model.HomeRowConfig
import com.github.damontecres.wholphin.data.model.HomeRowViewOptions
import com.github.damontecres.wholphin.data.model.SUPPORTED_HOME_PAGE_SETTINGS_VERSION
import com.github.damontecres.wholphin.preferences.AppPreference
import com.github.damontecres.wholphin.services.HomePageSettingsSource
import com.github.damontecres.wholphin.services.HomeRowConfigDisplay
import com.github.damontecres.wholphin.services.HomeSettingsService
import com.github.damontecres.wholphin.ui.AspectRatio
import com.github.damontecres.wholphin.ui.detail.possibleFavoriteTypes
import com.github.damontecres.wholphin.ui.formatTypeName
import com.github.damontecres.wholphin.ui.main.settings.HomePageSettingsState
import com.github.damontecres.wholphin.ui.main.settings.HomeRowConfigAction
import com.github.damontecres.wholphin.ui.main.settings.HomeRowPresets
import com.github.damontecres.wholphin.ui.main.settings.HomeSettingsViewModel
import com.github.damontecres.wholphin.ui.main.settings.Library
import com.github.damontecres.wholphin.ui.main.settings.LibraryRowType
import com.github.damontecres.wholphin.ui.main.settings.MetaRowType
import com.github.damontecres.wholphin.ui.main.settings.MoveDirection
import com.github.damontecres.wholphin.ui.main.settings.getSupportedRowTypes
import com.github.damontecres.wholphin.util.ExceptionHandler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

/** What the row menu offers for continue-watching rows. */
enum class WeiterArt { EINZELN, KOMBINIERT, KEINE }

fun weiterArt(config: HomeRowConfig): WeiterArt =
    when (config) {
        is HomeRowConfig.ContinueWatching, is HomeRowConfig.NextUp -> WeiterArt.EINZELN
        is HomeRowConfig.ContinueWatchingCombined -> WeiterArt.KOMBINIERT
        else -> WeiterArt.KEINE
    }

/** true if the phone shows the row's items as wide images. */
fun breiteBilder(
    optionen: HomeRowViewOptions,
    folgen: Boolean,
): Boolean = (if (folgen) optionen.episodeAspectRatio else optionen.aspectRatio) == AspectRatio.WIDE

/** View options with wide or poster images for items or for episodes. */
fun mitBreitenBildern(
    optionen: HomeRowViewOptions,
    folgen: Boolean,
    breit: Boolean,
): HomeRowViewOptions {
    val art = if (breit) AspectRatio.WIDE else AspectRatio.TALL
    return if (folgen) optionen.copy(episodeAspectRatio = art) else optionen.copy(aspectRatio = art)
}

/** Row types the phone can add for a library (collections and playlists need a search, not offered). */
fun handyZeilenArten(library: Library): List<LibraryRowType> =
    getSupportedRowTypes(library).filter { it != LibraryRowType.COLLECTION && it != LibraryRowType.PLAYLIST }

/** Index of a row after moving it, or null if it cannot move that way. */
fun verschobenNach(
    index: Int,
    anzahl: Int,
    richtung: MoveDirection,
): Int? {
    val ziel = if (richtung == MoveDirection.UP) index - 1 else index + 1
    return ziel.takeIf { index in 0 until anzahl && it in 0 until anzahl }
}

@Serializable
data object HandyStartseiteAnpassenZiel : HandyZiel.EigeneSeite {
    @Composable
    override fun Inhalt() {
        HandyStartseiteAnpassenSeite()
    }
}

/** Steps of the "add row" sheet. */
private sealed interface Hinzufuegen {
    data object Start : Hinzufuegen

    data class FuerBibliothek(
        val library: Library,
    ) : Hinzufuegen

    data object Favoriten : Hinzufuegen
}

/** Confirmation before a load or reset overwrites the rows. */
private enum class Bestaetigen(
    val text: Int,
) {
    LADEN_SERVER(R.string.overwrite_local_settings),
    LADEN_WEB(R.string.overwrite_local_settings),
    LADEN_PLUGIN(R.string.overwrite_local_settings),
    ZURUECKSETZEN(R.string.overwrite_local_settings),
    SPEICHERN_SERVER(R.string.overwrite_server_settings),
}

/**
 * The applied home settings, which also reflect successful saves made in this editor.
 */
@HiltViewModel
class HandyStartseiteStandViewModel
    @Inject
    constructor(
        homeSettingsService: HomeSettingsService,
    ) : ViewModel() {
        val aktuell = homeSettingsService.currentSettings.asStateFlow()
    }

internal fun startseiteUngespeichert(
    jetzt: HomePageSettings?,
    gespeichert: HomePageSettings,
): Boolean = jetzt != null && jetzt != gespeichert

private fun HomePageSettingsState.editorSettings(): HomePageSettings? =
    if (source == HomePageSettingsSource.UNSET) {
        null
    } else {
        HomePageSettings(rows.map { it.config }, SUPPORTED_HOME_PAGE_SETTINGS_VERSION)
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HandyStartseiteAnpassenSeite(
    viewModel: HomeSettingsViewModel = hiltViewModel(),
    appViewModel: HandyAppEinstellungenViewModel = hiltViewModel(),
    stand: HandyStartseiteStandViewModel = hiltViewModel(),
) {
    val navigator = handyNavigator()
    val scope = rememberCoroutineScope()
    val state by viewModel.state.collectAsState()
    val aktuell by stand.aktuell.collectAsState()
    val pluginAktiv by viewModel.serverPluginActive.collectAsState()
    val prefs by appViewModel.prefs.collectAsState()
    var hinzufuegen by remember { mutableStateOf<Hinzufuegen?>(null) }
    var zeilenMenue by remember { mutableStateOf<HandyZeilenMenue?>(null) }
    var speichernFragen by rememberSaveable { mutableStateOf(false) }
    var verlassenFragen by rememberSaveable { mutableStateOf(false) }
    var reiterNachVerlassen by rememberSaveable { mutableStateOf<HandyReiter?>(null) }
    var speichert by remember { mutableStateOf(false) }
    var vorlagenOffen by rememberSaveable { mutableStateOf(false) }
    var bestaetigen by rememberSaveable { mutableStateOf<Bestaetigen?>(null) }
    val geaendert = startseiteUngespeichert(state.editorSettings(), aktuell.asHomePageSettings())

    fun verlassenAnfragen(tab: HandyReiter? = null): Boolean {
        if (speichert) return true
        val editor = viewModel.state.value.editorSettings()
        if (!startseiteUngespeichert(editor, stand.aktuell.value.asHomePageSettings())) return false
        reiterNachVerlassen = tab
        verlassenFragen = true
        return true
    }

    val tabAnfrage by rememberUpdatedState<(HandyReiter) -> Boolean> { verlassenAnfragen(it) }
    DisposableEffect(navigator) {
        val unregister = navigator.interceptHomeEditorTabs { tabAnfrage(it) }
        onDispose(unregister)
    }

    fun zurueck() {
        if (!verlassenAnfragen()) navigator.leaveHomeEditor(null)
    }

    fun dialogSchliessen() {
        speichernFragen = false
        verlassenFragen = false
        reiterNachVerlassen = null
    }

    fun speichern(
        danachVerlassen: Boolean,
        job: () -> Job,
    ) {
        if (speichert) return
        val soll = viewModel.state.value.editorSettings() ?: return
        val tab = reiterNachVerlassen
        speichert = true
        scope.launch(ExceptionHandler(autoToast = true)) {
            try {
                job().join()
                // A failed save already showed Wholphin's toast; the requested exit stays pending.
                if (stand.aktuell.value.asHomePageSettings() == soll) {
                    dialogSchliessen()
                    if (danachVerlassen && viewModel.state.value.editorSettings() == soll) {
                        navigator.leaveHomeEditor(tab)
                    }
                }
            } finally {
                speichert = false
            }
        }
    }
    BackHandler(geaendert || speichert) { zurueck() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            HandyKopf(stringResource(R.string.handy_settings_home), onZurueck = { zurueck() }) {
                TextButton(enabled = geaendert && !speichert, onClick = { speichernFragen = true }) {
                    Text(stringResource(R.string.save))
                }
            }
        },
    ) { innen ->
        LazyColumn(
            modifier = Modifier.padding(innen),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
        ) {
            item(key = "quelle") {
                if (state.source != HomePageSettingsSource.UNSET) {
                    HandyHinweis(stringResource(R.string.handy_settings_home_source, stringResource(state.source.stringResId)))
                }
            }
            item(key = "t-reihen") { HandyAbschnitt(stringResource(R.string.handy_settings_home_rows)) }
            if (state.rows.isEmpty() && state.source == HomePageSettingsSource.UNSET) {
                item(key = "laden") { HandyLadenKlein() }
            }
            zeilen(
                state.rows,
                onVerschieben = { index, richtung ->
                    if (verschobenNach(index, state.rows.size, richtung) != null) viewModel.moveRow(richtung, index)
                },
                onMenue = { index, row -> zeilenMenue = HandyZeilenMenue(index, row.id) },
            )
            item(key = "neu") {
                OutlinedButton(
                    onClick = { hinzufuegen = Hinzufuegen.Start },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text(stringResource(R.string.add_row), modifier = Modifier.padding(start = 8.dp))
                }
            }

            item(key = "t-ansicht") { HandyAbschnitt(stringResource(R.string.handy_settings_home_display)) }
            item(key = "vorlagen") {
                HandyWertZeile(
                    titel = stringResource(R.string.display_presets),
                    wert = stringResource(R.string.display_presets_description),
                    onClick = { vorlagenOffen = true },
                )
            }
            prefs?.let { p ->
                handyAppEinstellungen(
                    p,
                    listOf(AppPreference.HomePageItems, AppPreference.RewatchNextUp, AppPreference.MaxDaysNextUp),
                    appViewModel::aendern,
                )
            }

            item(key = "t-sync") { HandyAbschnitt(stringResource(R.string.handy_settings_home_sync)) }
            item(key = "sync") {
                HandyWertZeile(stringResource(R.string.save_to_server), null, { bestaetigen = Bestaetigen.SPEICHERN_SERVER })
                HandyWertZeile(stringResource(R.string.load_from_server), null, { bestaetigen = Bestaetigen.LADEN_SERVER })
                HandyWertZeile(stringResource(R.string.load_from_web_client), null, { bestaetigen = Bestaetigen.LADEN_WEB })
                if (pluginAktiv) {
                    HandyWertZeile(stringResource(R.string.load_from_server_plugin), null, { bestaetigen = Bestaetigen.LADEN_PLUGIN })
                }
                HandyWertZeile(stringResource(R.string.handy_settings_home_reset), null, { bestaetigen = Bestaetigen.ZURUECKSETZEN })
            }
        }
    }

    hinzufuegen?.let { schritt ->
        ModalBottomSheet(
            onDismissRequest = { hinzufuegen = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            ZeileHinzufuegenBlatt(
                schritt = schritt,
                bibliotheken = state.libraries,
                onSchritt = { hinzufuegen = it },
                onMeta = {
                    hinzufuegen = null
                    viewModel.addRow(it)
                },
                onBibliothek = { library, art ->
                    hinzufuegen = null
                    viewModel.addRow(library, art)
                },
                onFavorit = {
                    hinzufuegen = null
                    viewModel.addFavoriteRow(it)
                },
            )
        }
    }

    zeilenMenue?.let { menue ->
        // A row that vanished (e.g. after loading other settings) simply shows no menu.
        val row = state.rows.firstOrNull { it.id == menue.zeilenId }
        if (row != null) {
            ModalBottomSheet(onDismissRequest = { zeilenMenue = null }) {
                ZeilenMenueBlatt(
                    row = row,
                    onAnsicht = { viewModel.updateViewOptions(row.id, it) },
                    onAktion = {
                        zeilenMenue = null
                        viewModel.onConfigAction(row, it)
                    },
                    onLoeschen = {
                        zeilenMenue = null
                        val index = state.rows.indexOfFirst { it.id == row.id }
                        if (index >= 0) viewModel.deleteRow(index)
                    },
                )
            }
        }
    }

    if (vorlagenOffen) {
        val vorlagen =
            listOf(
                stringResource(R.string.display_preset_default) to HomeRowPresets.WholphinDefault,
                stringResource(R.string.display_preset_compact) to HomeRowPresets.WholphinCompact,
                stringResource(R.string.display_preset_series_thumb) to HomeRowPresets.SeriesThumbs,
                stringResource(R.string.display_preset_episode_thumbnails) to HomeRowPresets.EpisodeThumbnails,
            )
        HandyWahlDialog(
            titel = stringResource(R.string.display_presets),
            texte = vorlagen.map { it.first },
            gewaehlt = -1,
            onWahl = {
                vorlagenOffen = false
                viewModel.applyPreset(vorlagen[it].second)
            },
            onSchliessen = { vorlagenOffen = false },
        )
    }

    bestaetigen?.let { was ->
        AlertDialog(
            onDismissRequest = { bestaetigen = null },
            title = { Text(stringResource(R.string.confirm)) },
            text = { Text(stringResource(was.text)) },
            confirmButton = {
                TextButton(onClick = {
                    bestaetigen = null
                    when (was) {
                        Bestaetigen.LADEN_SERVER -> viewModel.loadFromRemote()
                        Bestaetigen.LADEN_WEB -> viewModel.loadFromRemoteWeb()
                        Bestaetigen.LADEN_PLUGIN -> viewModel.loadFromRemotePlugin()
                        Bestaetigen.ZURUECKSETZEN -> viewModel.resetToDefault()
                        Bestaetigen.SPEICHERN_SERVER -> speichern(false) { viewModel.saveToRemote() }
                    }
                }) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = { TextButton(onClick = { bestaetigen = null }) { Text(stringResource(R.string.handy_cancel)) } },
        )
    }

    if (speichernFragen || verlassenFragen) {
        val verlassen = verlassenFragen
        AlertDialog(
            onDismissRequest = { if (!speichert) dialogSchliessen() },
            title = { Text(stringResource(if (verlassen) R.string.handy_settings_home_unsaved else R.string.save)) },
            text = {
                Column {
                    TextButton(
                        enabled = !speichert,
                        onClick = { speichern(danachVerlassen = verlassen) { viewModel.saveToLocal() } },
                    ) { Text(stringResource(R.string.save_to_local)) }
                    TextButton(
                        enabled = !speichert,
                        onClick = { speichern(danachVerlassen = verlassen) { viewModel.saveToRemote() } },
                    ) { Text(stringResource(R.string.save_to_server)) }
                    if (verlassen) {
                        TextButton(enabled = !speichert, onClick = {
                            val tab = reiterNachVerlassen
                            dialogSchliessen()
                            navigator.leaveHomeEditor(tab)
                        }) { Text(stringResource(R.string.handy_settings_home_discard), color = MaterialTheme.colorScheme.error) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(enabled = !speichert, onClick = { dialogSchliessen() }) { Text(stringResource(R.string.handy_cancel)) }
            },
        )
    }
}

private data class HandyZeilenMenue(
    val index: Int,
    val zeilenId: Int,
)

private fun LazyListScope.zeilen(
    rows: List<HomeRowConfigDisplay>,
    onVerschieben: (Int, MoveDirection) -> Unit,
    onMenue: (Int, HomeRowConfigDisplay) -> Unit,
) {
    items(rows.size, key = { "zeile-${rows[it].id}" }) { index ->
        val row = rows[index]
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable { onMenue(index, row) }
                    .heightIn(min = 56.dp)
                    .padding(start = 16.dp, end = 4.dp),
        ) {
            Text(
                row.title.getString(),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(enabled = index > 0, onClick = { onVerschieben(index, MoveDirection.UP) }) {
                Icon(Icons.Default.KeyboardArrowUp, contentDescription = stringResource(R.string.handy_settings_move_up))
            }
            IconButton(enabled = index < rows.lastIndex, onClick = { onVerschieben(index, MoveDirection.DOWN) }) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = stringResource(R.string.handy_settings_move_down))
            }
            IconButton(onClick = { onMenue(index, row) }) {
                Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.handy_settings_row_options))
            }
        }
    }
}

@Composable
private fun ZeileHinzufuegenBlatt(
    schritt: Hinzufuegen,
    bibliotheken: List<Library>,
    onSchritt: (Hinzufuegen) -> Unit,
    onMeta: (MetaRowType) -> Unit,
    onBibliothek: (Library, LibraryRowType) -> Unit,
    onFavorit: (org.jellyfin.sdk.model.api.BaseItemKind) -> Unit,
) {
    LazyColumn(Modifier.navigationBarsPadding()) {
        when (schritt) {
            Hinzufuegen.Start -> {
                item(key = "titel") { BlattTitel(stringResource(R.string.add_row)) }
                items(
                    listOf(MetaRowType.CONTINUE_WATCHING, MetaRowType.NEXT_UP, MetaRowType.COMBINED_CONTINUE_WATCHING),
                    key = { "meta-$it" },
                ) { art ->
                    BlattZeile(stringResource(art.stringId)) { onMeta(art) }
                }
                item(key = "favoriten") {
                    BlattZeile(stringResource(R.string.favorites), weiter = true) { onSchritt(Hinzufuegen.Favoriten) }
                }
                item(key = "t-bib") {
                    HorizontalDivider()
                    HandyAbschnitt(stringResource(R.string.library))
                }
                items(bibliotheken, key = { "bib-${it.itemId}" }) { library ->
                    BlattZeile(library.name, weiter = true) { onSchritt(Hinzufuegen.FuerBibliothek(library)) }
                }
            }

            is Hinzufuegen.FuerBibliothek -> {
                item(key = "titel") { BlattTitel(stringResource(R.string.add_row_for, schritt.library.name)) }
                items(handyZeilenArten(schritt.library), key = { "art-$it" }) { art ->
                    BlattZeile(stringResource(art.stringId)) { onBibliothek(schritt.library, art) }
                }
            }

            Hinzufuegen.Favoriten -> {
                item(key = "titel") { BlattTitel(stringResource(R.string.add_row_for, stringResource(R.string.favorites))) }
                items(bibliotheken.possibleFavoriteTypes(true), key = { "fav-$it" }) { art ->
                    BlattZeile(stringResource(formatTypeName(art))) { onFavorit(art) }
                }
            }
        }
    }
}

@Composable
private fun ZeilenMenueBlatt(
    row: HomeRowConfigDisplay,
    onAnsicht: (HomeRowViewOptions) -> Unit,
    onAktion: (HomeRowConfigAction) -> Unit,
    onLoeschen: () -> Unit,
) {
    val optionen = row.config.viewOptions
    Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
        BlattTitel(row.title.getString())
        when (weiterArt(row.config)) {
            WeiterArt.EINZELN -> {
                BlattZeile(stringResource(R.string.combine_continue_next)) { onAktion(HomeRowConfigAction.Combine) }
            }

            WeiterArt.KOMBINIERT -> {
                BlattZeile(stringResource(R.string.split_into_separate_rows)) { onAktion(HomeRowConfigAction.Split) }
            }

            WeiterArt.KEINE -> {
                // The phone shows continue-watching rows as a list; image options only matter for the others.
                HandySchalterZeile(
                    titel = stringResource(R.string.handy_settings_home_wide),
                    wert = breiteBilder(optionen, folgen = false),
                    onWechsel = { onAnsicht(mitBreitenBildern(optionen, folgen = false, breit = it)) },
                )
                HandySchalterZeile(
                    titel = stringResource(R.string.handy_settings_home_wide_episodes),
                    wert = breiteBilder(optionen, folgen = true),
                    onWechsel = { onAnsicht(mitBreitenBildern(optionen, folgen = true, breit = it)) },
                )
                HandySchalterZeile(
                    titel = stringResource(R.string.use_series),
                    untertitel = stringResource(R.string.handy_settings_home_use_series_text),
                    wert = optionen.useSeries,
                    onWechsel = { onAnsicht(optionen.copy(useSeries = it)) },
                )
            }
        }
        HorizontalDivider()
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onLoeschen)
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 16.dp),
        ) {
            Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Text(stringResource(R.string.handy_settings_home_remove_row), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun BlattTitel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun BlattZeile(
    text: String,
    weiter: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .heightIn(min = 52.dp)
                .padding(horizontal = 16.dp),
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (weiter) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
