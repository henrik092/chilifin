package com.github.damontecres.wholphin.ui.handy

// chillfin: own file for the phone UI (phase 2), not from Wholphin.
// Download for offline (step 2.7): the download button on movies and episodes, the choice
// between "Original" and "Smaller" with the expected sizes, and the warning when space runs short.

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.chilifin.player.MediaVersions
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.ui.chili.uiResources
import com.github.damontecres.wholphin.ui.chili.uiString
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.playback.SimpleMediaStream
import com.github.damontecres.wholphin.util.DataLoadingState
import com.github.damontecres.wholphin.util.WholphinDispatchers
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.LocationType
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject

/** Downloads for the pages: list, actions, free space. Shared by episode list, movie page and Downloads tab. */
@HiltViewModel
class HandyDownloadsViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val downloads: HandyDownloads,
        private val accounts: ServerRepository,
        val savedStart: SavedStartReader,
    ) : ViewModel() {
        val alle: StateFlow<Map<UUID, HandyDownload>> = downloads.alle
        val mobilErlaubt: StateFlow<Boolean> = downloads.mobilErlaubt.stateIn(viewModelScope, SharingStarted.Eagerly, false)

        /** Used and free bytes; null until counted. */
        private val _platz = MutableStateFlow<Pair<Long, Long>?>(null)
        val platz: StateFlow<Pair<Long, Long>?> = _platz

        fun platzZaehlen() =
            viewModelScope.launchIO {
                val bytes = downloads.belegtBytes() to downloads.freiBytes()
                // A scan superseded while walking the directory must not overwrite newer totals.
                withContext(WholphinDispatchers.Main) { _platz.value = bytes }
            }

        /**
         * Why queued downloads cannot run right now, as a string resource, or null if they can: no
         * Wi-Fi while mobile data is not allowed (also in airplane mode), or no network at all.
         */
        fun warteGrund(): Int? =
            when {
                !mobilErlaubt.value && aktuellesNetz(context) == HandyNetz.MOBIL -> R.string.handy_download_waiting_wifi
                !netzVorhanden(context) -> R.string.handy_download_waiting_network
                else -> null
            }

        fun loeschen(itemId: UUID) {
            viewModelScope.launchIO { downloads.loeschen(itemId) }
        }

        fun wiederholen(itemId: UUID) {
            viewModelScope.launchIO { downloads.wiederholen(itemId) }
        }

        fun mobilErlauben(erlaubt: Boolean) {
            viewModelScope.launchIO { downloads.mobilErlauben(erlaubt) }
        }

        fun dateiVon(
            d: HandyDownload,
            name: String?,
        ) = name?.let { downloads.datei(d, it) }?.takeIf { it.exists() }

        /**
         * true if [itemId] plays from the phone for the signed-in user: downloaded completely, the
         * file is there, and it was downloaded by this user on this server. A download of another
         * account streams like any other title, so its progress does not go to the wrong account.
         */
        fun lokalAbspielbar(
            itemId: UUID,
            serverId: UUID,
            userId: UUID,
        ): Boolean = playableDownload(itemId, serverId, userId) != null

        fun rememberOriginal(file: HandyDownload, item: BaseItemDto) {
            val owner = accounts.current.value ?: return
            val info = OfflineSpurWahl.originalInfo(file, item, owner.server.id, owner.user.id) ?: return
            viewModelScope.launchIO {
                if (dateiVon(file, file.datei)?.length() != file.geladenBytes) return@launchIO
                downloads.aendern(file) { current ->
                    if (current.spurInfo == null && current.datei == file.datei && current.zustand == DownloadZustand.FERTIG) {
                        current.copy(spurInfo = info)
                    } else {
                        current
                    }
                }
            }
        }

        fun playableDownload(
            itemId: UUID,
            serverId: UUID,
            userId: UUID,
        ): HandyDownload? =
            downloads.eintrag(itemId)?.takeIf {
                it.serverId == serverId && it.userId == userId && downloads.fertig(itemId)
            }
    }

/** What the choice dialog shows for one item or a whole season. */
data class DownloadWahl(
    val items: List<BaseItemDto>,
    val original: Long?,
    val kleiner: Long?,
    val darfOriginal: Boolean,
    /** Audio tracks for "smaller" (only for a single item with more than one track). */
    val tonSpuren: List<SimpleMediaStream>,
    val tonStandard: Int?,
    val bildUntertitel: Boolean,
    val frei: Long,
    /** Bytes that queued and running downloads still need ([ausstehendBytes]). */
    val ausstehend: Long,
    val wartetAufWlan: Boolean,
    /** Selected media source id for single-item downloads; null for season downloads or when unset. */
    val mediaSourceId: String? = null,
)

@HiltViewModel
class HandyDownloadWahlViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val api: ApiClient,
        private val serverRepository: ServerRepository,
        private val downloads: HandyDownloads,
    ) : ViewModel() {
        private val _wahl = MutableStateFlow<DataLoadingState<DownloadWahl>>(DataLoadingState.Pending)
        val wahl: StateFlow<DataLoadingState<DownloadWahl>> = _wahl
        private var ladeJob: Job? = null
        private var ladeFolge = 0L

        fun einzeln(
            itemId: UUID,
            mediaSourceId: String? = null,
        ) = laden(mediaSourceId) { listOf(api.userLibraryApi.getItem(itemId = itemId).content) }

        /** All episodes of a season that are not downloaded or queued yet. */
        fun staffel(
            serienId: UUID,
            staffelId: UUID,
        ) = laden(null) {
            api.tvShowsApi
                .getEpisodes(
                    seriesId = serienId,
                    seasonId = staffelId,
                    fields = listOf(ItemFields.MEDIA_SOURCES, ItemFields.OVERVIEW, ItemFields.CAN_DOWNLOAD),
                ).content.items
                .filter { it.locationType != LocationType.VIRTUAL && !it.mediaSources.isNullOrEmpty() }
                .filter { downloads.eintrag(it.id).let { d -> d == null || d.zustand == DownloadZustand.FEHLER } }
        }

        /** The dialog was closed: the next opening loads again (downloads and free space change). */
        fun zuruecksetzen() {
            ladeFolge++
            ladeJob?.cancel()
            ladeJob = null
            _wahl.value = DataLoadingState.Pending
        }

        /** Loads the choice; every opening of the dialog loads afresh, never shows an old list. */
        private fun laden(
            mediaSourceId: String?,
            holen: suspend () -> List<BaseItemDto>,
        ) {
            val anfrage = ++ladeFolge
            ladeJob?.cancel()
            _wahl.value = DataLoadingState.Loading
            ladeJob =
                viewModelScope.launchIO {
                    try {
                        val items = holen()
                        val angebot = downloadAngebotFuer(items, mediaSourceId)
                        if (angebot == null) {
                            val text = "${context.uiString(R.string.version)}: ${context.uiString(R.string.unavailable)}"
                            if (ladeFolge == anfrage) _wahl.value = DataLoadingState.Error(message = text)
                            return@launchIO
                        }
                        val tonSpuren =
                            angebot.tonStreams.map { SimpleMediaStream.from(context.uiResources, it, includeFlags = false) }
                        val ergebnis =
                            DataLoadingState.Success(
                                DownloadWahl(
                                    items = angebot.items,
                                    original = angebot.original,
                                    kleiner = angebot.kleiner,
                                    darfOriginal = angebot.darfOriginal,
                                    tonSpuren = tonSpuren,
                                    tonStandard = angebot.tonStandard,
                                    bildUntertitel = angebot.bildUntertitel,
                                    frei = downloads.freiBytes(),
                                    ausstehend = ausstehendBytes(downloads.alle.value.values),
                                    wartetAufWlan = !downloads.mobilErlaubt.first() && aktuellesNetz(context) == HandyNetz.MOBIL,
                                    mediaSourceId = angebot.mediaSourceId,
                                ),
                            )
                        if (ladeFolge == anfrage) _wahl.value = ergebnis
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.e(ex, "chillfin: download details not loaded")
                        if (ladeFolge == anfrage) _wahl.value = DataLoadingState.Error(exception = ex)
                    }
                }
        }

        /** Queues the downloads of the loaded choice. */
        fun starten(
            art: DownloadArt,
            tonSpur: Int?,
        ) {
            val wahl = (_wahl.value as? DataLoadingState.Success)?.data ?: return
            val current = serverRepository.current.value ?: return
            // Off the main thread, one write of the list for a whole season. Downloads that are
            // already there (also when this list is outdated) are not queued again (hinzufuegen).
            viewModelScope.launchIO {
                val jetzt = System.currentTimeMillis()
                val neue =
                    downloadEintraegeFuer(
                        items = wahl.items,
                        mediaSourceId = if (wahl.items.size == 1) wahl.mediaSourceId else null,
                        art = art,
                        tonSpur = tonSpur,
                        serverId = current.server.id,
                        userId = current.user.id,
                        erstelltAm = jetzt,
                    )
                if (neue.isNotEmpty()) downloads.hinzufuegen(neue)
            }
        }
    }

/** "1.2 GB" in the device's language. */
fun groesseText(
    context: Context,
    bytes: Long,
): String = Formatter.formatShortFileSize(context, bytes)

/** Text for a stored error key of [DownloadFehler]. */
@Composable
fun fehlerText(schluessel: String?): String =
    when {
        schluessel == DownloadFehler.KEIN_PLATZ -> stringResource(R.string.handy_download_error_space)
        schluessel == DownloadFehler.ABGEMELDET -> stringResource(R.string.handy_download_error_signed_out)
        schluessel == DownloadFehler.NICHT_ERLAUBT -> stringResource(R.string.handy_download_not_allowed)
        schluessel == DownloadFehler.NETZ -> stringResource(R.string.handy_download_error_network)
        schluessel == DownloadFehler.UNVOLLSTAENDIG -> stringResource(R.string.handy_download_error_incomplete)
        schluessel == DownloadFehler.ABGEBROCHEN -> stringResource(R.string.handy_download_error_interrupted)
        schluessel == DownloadFehler.VERSION_NICHT_VERFUEGBAR ->
            "${stringResource(R.string.version)}: ${stringResource(R.string.unavailable)}"
        schluessel?.startsWith(DownloadFehler.HTTP) == true ->
            stringResource(R.string.handy_download_error_http, schluessel.removePrefix(DownloadFehler.HTTP))
        else -> stringResource(R.string.handy_download_failed)
    }

/**
 * Download button of an episode or movie: shows the state (not downloaded, queued, % progress,
 * downloaded, failed). Tapping opens the choice, or a small menu with delete/cancel/retry.
 */
@Composable
fun HandyDownloadKnopf(
    item: BaseItem,
    eintrag: HandyDownload?,
    downloadsViewModel: HandyDownloadsViewModel,
    modifier: Modifier = Modifier,
    rund: Boolean = false,
    mediaSourceId: String? = null,
) {
    var waehlen by rememberSaveable(item.id) { mutableStateOf(false) }
    if (eintrag != null && eintrag.spurInfo == null && eintrag.zustand == DownloadZustand.FERTIG) {
        LaunchedEffect(eintrag.storageId, item.data.mediaSources) {
            downloadsViewModel.rememberOriginal(eintrag, item.data)
        }
    }
    // A detail refresh behind the dialog must not switch from a removed cut to the first file.
    var downloadVersion by rememberSaveable(item.id) { mutableStateOf<String?>(null) }
    var menue by remember { mutableStateOf(false) }
    var loeschen by remember { mutableStateOf(false) }
    val zustandText =
        when (eintrag?.zustand) {
            null -> stringResource(R.string.handy_download)
            DownloadZustand.WARTET -> stringResource(R.string.handy_download_queued)
            DownloadZustand.LAEUFT -> stringResource(R.string.handy_download_notification_title)
            DownloadZustand.FERTIG -> stringResource(R.string.handy_download_done)
            DownloadZustand.FEHLER -> stringResource(R.string.handy_download_failed)
        }
    Box(modifier) {
        val onClick = {
            if (eintrag == null) {
                downloadVersion = mediaSourceId
                waehlen = true
            } else {
                menue = true
            }
        }
        val symbol: @Composable () -> Unit = {
            DownloadZustandSymbol(
                eintrag,
                // "Download" alone for a title not downloaded yet, otherwise "Download: Queued" etc.
                if (eintrag == null) zustandText else stringResource(R.string.handy_download_state, zustandText),
            )
        }
        if (rund) {
            // Same round look as its neighbours in the detail buttons (DetailKnoepfe).
            FilledTonalIconButton(
                onClick = onClick,
                colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            ) { symbol() }
        } else {
            IconButton(onClick = onClick) { symbol() }
        }
        DropdownMenu(expanded = menue, onDismissRequest = { menue = false }) {
            if (eintrag?.zustand == DownloadZustand.FEHLER) {
                Text(
                    fehlerText(eintrag.fehler),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.handy_try_again)) },
                    leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                    onClick = {
                        menue = false
                        downloadsViewModel.wiederholen(item.id)
                    },
                )
            }
            val laeuft = eintrag?.zustand == DownloadZustand.WARTET || eintrag?.zustand == DownloadZustand.LAEUFT
            DropdownMenuItem(
                text = { Text(stringResource(if (laeuft) R.string.handy_download_cancel else R.string.handy_download_delete)) },
                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                onClick = {
                    menue = false
                    if (laeuft) downloadsViewModel.loeschen(item.id) else loeschen = true
                },
            )
        }
    }
    if (waehlen) {
        HandyDownloadDialog(
            schluessel = downloadDialogSchluessel(item.id, downloadVersion),
            laden = { it.einzeln(item.id, downloadVersion) },
            titel = stringResource(R.string.handy_download_title),
            onSchliessen = { waehlen = false },
        )
    }
    if (loeschen && eintrag != null) {
        LoeschenDialog(eintrag, onLoeschen = { downloadsViewModel.loeschen(item.id) }, onSchliessen = { loeschen = false })
    }
}

/** Symbol for the state of a download, with the percentage while it runs. */
@Composable
fun DownloadZustandSymbol(
    eintrag: HandyDownload?,
    beschreibung: String?,
) {
    when (eintrag?.zustand) {
        null -> {
            Icon(painterResource(R.drawable.handy_download), contentDescription = beschreibung)
        }

        DownloadZustand.WARTET -> {
            Icon(
                painterResource(R.drawable.handy_schedule),
                contentDescription = beschreibung,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        DownloadZustand.LAEUFT -> {
            val anteil = eintrag.anteil()
            Box(contentAlignment = Alignment.Center) {
                if (anteil != null) {
                    CircularProgressIndicator(progress = { anteil }, modifier = Modifier.size(30.dp), strokeWidth = 2.5.dp)
                    Text("${(anteil * 100).toInt()}", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                } else {
                    CircularProgressIndicator(Modifier.size(30.dp), strokeWidth = 2.5.dp)
                }
            }
        }

        DownloadZustand.FERTIG -> {
            Icon(
                painterResource(R.drawable.handy_download_done),
                contentDescription = beschreibung,
                tint = MaterialTheme.colorScheme.primary,
            )
        }

        DownloadZustand.FEHLER -> {
            Icon(Icons.Default.Warning, contentDescription = beschreibung, tint = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
fun LoeschenDialog(
    eintrag: HandyDownload,
    onLoeschen: () -> Unit,
    onSchliessen: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onSchliessen,
        title = { Text(stringResource(R.string.handy_download_delete_title)) },
        text = { Text(stringResource(R.string.handy_download_delete_text, eintrag.titel)) },
        confirmButton = {
            TextButton(onClick = {
                onLoeschen()
                onSchliessen()
            }) { Text(stringResource(R.string.handy_delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onSchliessen) { Text(stringResource(R.string.handy_cancel)) } },
    )
}

/** Button "Download season" above the episode list. */
@Composable
fun StaffelDownloadKnopf(
    serienId: UUID,
    staffelId: UUID,
    modifier: Modifier = Modifier,
) {
    var offen by rememberSaveable(staffelId) { mutableStateOf(false) }
    OutlinedButton(onClick = { offen = true }, modifier = modifier) {
        Icon(painterResource(R.drawable.handy_download), contentDescription = null, modifier = Modifier.size(18.dp))
        Text(stringResource(R.string.handy_download_season), modifier = Modifier.padding(start = 8.dp))
    }
    if (offen) {
        HandyDownloadDialog(
            schluessel = "staffel-$staffelId",
            laden = { it.staffel(serienId, staffelId) },
            titel = stringResource(R.string.handy_download_season_title),
            onSchliessen = { offen = false },
        )
    }
}

/**
 * Choice "Original" or "Smaller" with the expected sizes, free space and a warning if it is not
 * enough. Asks for the notification permission (Android 13+) when the first download starts.
 */
@Composable
fun HandyDownloadDialog(
    schluessel: String,
    laden: (HandyDownloadWahlViewModel) -> Unit,
    titel: String,
    onSchliessen: () -> Unit,
) {
    val viewModel = hiltViewModel<HandyDownloadWahlViewModel>(key = "download-wahl-$schluessel")
    // Load on every opening: the ViewModel lives as long as the page, and an old list would queue
    // downloads that finished meanwhile again (finished ones are protected in hinzufuegen as well).
    LaunchedEffect(schluessel) { laden(viewModel) }
    DisposableEffect(viewModel) { onDispose { viewModel.zuruecksetzen() } }
    val zustand by viewModel.wahl.collectAsState()
    val context = LocalContext.current
    var art by rememberSaveable(schluessel) { mutableStateOf<DownloadArt?>(null) }
    var tonSpur by rememberSaveable(schluessel) { mutableStateOf<Int?>(null) }
    var trotzdem by rememberSaveable(schluessel) { mutableStateOf(false) }
    val erlaubnis = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    val wahl = (zustand as? DataLoadingState.Success)?.data
    val gewaehlt =
        art?.takeIf { it != DownloadArt.ORIGINAL || wahl?.darfOriginal != false }
            ?: if (wahl?.darfOriginal == false) DownloadArt.KLEINER else DownloadArt.ORIGINAL
    val gewaehlteTonSpur =
        tonSpur?.takeIf { idx -> wahl?.tonSpuren?.any { it.index == idx } == true } ?: wahl?.tonStandard
    val erwartet = if (gewaehlt == DownloadArt.ORIGINAL) wahl?.original else wahl?.kleiner
    // Queued downloads will take their space too
    val zuWenig = wahl != null && !genugPlatz(wahl.frei - wahl.ausstehend, erwartet)

    AlertDialog(
        onDismissRequest = onSchliessen,
        title = { Text(titel) },
        text = {
            Column(
                Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (val z = zustand) {
                    DataLoadingState.Pending, DataLoadingState.Loading -> {
                        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }

                    is DataLoadingState.Error -> {
                        Text(stringResource(R.string.handy_download_details_error), color = MaterialTheme.colorScheme.error)
                        HandyFehlerDetail(z.localizedMessage)
                    }

                    is DataLoadingState.Success -> {
                        val w = z.data
                        w.items.singleOrNull()?.let { item ->
                            val version = downloadQuelle(item, w.mediaSourceId)
                            MediaVersions.label(version?.name, item.mediaSources.orEmpty().size > 1)?.let { label ->
                                Text("${stringResource(R.string.version)} · $label", fontWeight = FontWeight.SemiBold)
                            }
                        }
                        if (w.items.isEmpty()) {
                            Text(stringResource(R.string.handy_download_season_none))
                            return@Column
                        }
                        if (w.items.size > 1) {
                            Text(
                                pluralStringResource(R.plurals.handy_download_season_count, w.items.size, w.items.size),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        ArtZeile(
                            titel = stringResource(R.string.handy_download_original),
                            hinweis =
                                if (w.darfOriginal) {
                                    stringResource(R.string.handy_download_original_hint)
                                } else {
                                    stringResource(R.string.handy_download_not_allowed)
                                },
                            groesse = w.original?.let { groesseText(context, it) },
                            ungefaehr = false,
                            gewaehlt = gewaehlt == DownloadArt.ORIGINAL,
                            aktiv = w.darfOriginal,
                            onClick = {
                                art = DownloadArt.ORIGINAL
                                trotzdem = false
                            },
                        )
                        val savesSpace = kleinerLohntSich(w.original, w.kleiner)
                        ArtZeile(
                            titel = stringResource(R.string.handy_download_smaller),
                            hinweis =
                                stringResource(
                                    if (savesSpace) {
                                        R.string.handy_download_smaller_hint
                                    } else {
                                        R.string.handy_download_smaller_no_gain
                                    },
                                ),
                            groesse = w.kleiner?.takeIf { savesSpace }?.let { groesseText(context, it) },
                            ungefaehr = true,
                            gewaehlt = gewaehlt == DownloadArt.KLEINER,
                            aktiv = true,
                            onClick = {
                                art = DownloadArt.KLEINER
                                trotzdem = false
                            },
                        )
                        if (gewaehlt == DownloadArt.KLEINER && w.tonSpuren.isNotEmpty()) {
                            TonWahl(w.tonSpuren, gewaehlteTonSpur, onWahl = { tonSpur = it })
                        }
                        if (gewaehlt == DownloadArt.KLEINER && w.bildUntertitel) {
                            Text(
                                stringResource(R.string.handy_download_image_subtitles),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            stringResource(R.string.handy_download_free, groesseText(context, w.frei)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (zuWenig) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                Text(
                                    stringResource(
                                        R.string.handy_download_space_warning,
                                        groesseText(context, erwartet ?: 0),
                                        groesseText(context, w.frei),
                                    ),
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        if (w.wartetAufWlan) {
                            Text(
                                stringResource(R.string.handy_download_wifi_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (wahl != null && wahl.items.isNotEmpty()) {
                TextButton(onClick = {
                    if (zuWenig && !trotzdem) {
                        trotzdem = true
                        return@TextButton
                    }
                    viewModel.starten(gewaehlt, gewaehlteTonSpur)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
                    ) {
                        erlaubnis.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    onSchliessen()
                }) {
                    Text(
                        stringResource(if (zuWenig && trotzdem) R.string.handy_download_anyway else R.string.handy_download_start),
                        color = if (zuWenig) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        dismissButton = { TextButton(onClick = onSchliessen) { Text(stringResource(R.string.handy_cancel)) } },
    )
}

@Composable
private fun ArtZeile(
    titel: String,
    hinweis: String,
    groesse: String?,
    ungefaehr: Boolean,
    gewaehlt: Boolean,
    aktiv: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(enabled = aktiv, onClick = onClick)
                .padding(vertical = 4.dp),
    ) {
        RadioButton(selected = gewaehlt, onClick = onClick, enabled = aktiv)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    titel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (aktiv) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    when {
                        groesse == null -> stringResource(R.string.handy_download_size_unknown)
                        ungefaehr -> stringResource(R.string.handy_download_size_about, groesse)
                        else -> groesse
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(hinweis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TonWahl(
    spuren: List<SimpleMediaStream>,
    gewaehlt: Int?,
    onWahl: (Int) -> Unit,
) {
    var offen by remember { mutableStateOf(false) }
    val aktuell = spuren.firstOrNull { it.index == gewaehlt } ?: spuren.first()
    Box(Modifier.padding(start = 48.dp)) {
        TextButton(onClick = { offen = true }) {
            Icon(painterResource(R.drawable.handy_audiotrack), contentDescription = null, modifier = Modifier.size(18.dp))
            Text(
                aktuell.displayTitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        DropdownMenu(expanded = offen, onDismissRequest = { offen = false }) {
            spuren.forEach { spur ->
                DropdownMenuItem(
                    text = { Text(spur.displayTitle) },
                    onClick = {
                        offen = false
                        onWahl(spur.index)
                    },
                )
            }
        }
    }
}
