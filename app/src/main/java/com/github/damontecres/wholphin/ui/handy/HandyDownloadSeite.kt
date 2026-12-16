package com.github.damontecres.wholphin.ui.handy

// chillfin: own file for the phone UI (phase 2), not from Wholphin.
// Download for offline (step 2.7): the Downloads tab (series and movies, progress, size, play,
// delete, total space used) and the offline area that the app shows when the server cannot be
// reached at start. Only the signed-in tab can fetch missing artwork.

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import app.chilifin.player.usesVideoThumbnail
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.CurrentUser
import com.github.damontecres.wholphin.ui.LocalImageUrlService
import org.jellyfin.sdk.model.api.ImageType
import timber.log.Timber
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds

/**
 * List of all downloads. [onAbspielen] plays a finished download, [kopfAktion] adds a button to
 * the top bar (e.g. "Connect" in the offline area).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HandyDownloadsSeite(
    onAbspielen: (UUID) -> Unit,
    current: CurrentUser? = null,
    titel: String = stringResource(R.string.handy_tab_downloads),
    kopfAktion: @Composable () -> Unit = {},
    viewModel: HandyDownloadsViewModel = hiltViewModel(),
) {
    val alle by viewModel.alle.collectAsState()
    val platz by viewModel.platz.collectAsState()
    val mobil by viewModel.mobilErlaubt.collectAsState()
    val context = LocalContext.current
    // Count the space again when a download finishes or is deleted, and on every return.
    val fertige = alle.values.count { it.zustand == DownloadZustand.FERTIG }
    LifecycleResumeEffect(alle.size, fertige) {
        val scan = viewModel.platzZaehlen()
        onPauseOrDispose { scan.cancel() }
    }
    var netzPruefung by remember { mutableStateOf(0) }
    LifecycleResumeEffect(Unit) {
        netzPruefung++
        onPauseOrDispose { }
    }
    // Check again when the network changes while the page is open (e.g. airplane mode).
    DisposableEffect(Unit) {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val rueckruf =
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    netzPruefung++
                }

                override fun onLost(network: Network) {
                    netzPruefung++
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities,
                ) {
                    netzPruefung++
                }
            }
        val angemeldet =
            try {
                cm?.registerDefaultNetworkCallback(rueckruf)
                cm != null
            } catch (ex: Exception) { // not a coroutine: DisposableEffect callback registration
                Timber.w(ex, "chillfin: network changes not observed")
                false
            }
        onDispose { if (angemeldet) cm?.unregisterNetworkCallback(rueckruf) }
    }
    val warteGrund = remember(netzPruefung, mobil, alle.size) { viewModel.warteGrund() }
    val artworkAccount = current.takeIf { warteGrund == null }
    var zuLoeschen by remember { mutableStateOf<HandyDownload?>(null) }
    val (serien, filme) = remember(alle) { fuerListe(alle.values) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(titel, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = { kopfAktion() },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { innen ->
        LazyColumn(
            state = rememberHandyListState(),
            contentPadding = PaddingValues(bottom = 24.dp),
            modifier = Modifier.fillMaxSize().padding(innen),
        ) {
            item(key = "platz", contentType = "platz") {
                platz?.let { (belegt, frei) ->
                    Text(
                        stringResource(
                            R.string.handy_downloads_summary,
                            groesseText(context, belegt),
                            groesseText(context, frei),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }
            if (alle.isEmpty()) {
                item(key = "leer", contentType = "leer") {
                    Text(
                        stringResource(R.string.handy_downloads_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            if (serien.isNotEmpty()) {
                item(key = "serien", contentType = "abschnitt") { DownloadAbschnitt(stringResource(R.string.handy_downloads_series)) }
                serien.forEach { folgen ->
                    val erste = folgen.first()
                    item(key = "serie-${erste.serienId}", contentType = "serie") { SerienKopfZeile(erste, viewModel, artworkAccount) }
                    folgen.forEach { d ->
                        item(key = "dl-${d.itemId}", contentType = "dl") {
                            DownloadZeile(d, viewModel, artworkAccount, warteGrund, onAbspielen, onLoeschen = { zuLoeschen = it })
                        }
                    }
                }
            }
            if (filme.isNotEmpty()) {
                item(key = "filme", contentType = "abschnitt") { DownloadAbschnitt(stringResource(R.string.handy_downloads_movies)) }
                filme.forEach { d ->
                    item(key = "dl-${d.itemId}", contentType = "dl") {
                        DownloadZeile(d, viewModel, artworkAccount, warteGrund, onAbspielen, onLoeschen = { zuLoeschen = it })
                    }
                }
            }
        }
    }

    zuLoeschen?.let { d ->
        LoeschenDialog(d, onLoeschen = { viewModel.loeschen(d.itemId) }, onSchliessen = { zuLoeschen = null })
    }
}

@Composable
private fun DownloadAbschnitt(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

// The worker saves artwork only when it reaches this entry. Until then let Coil load
// visible previews, keeping progress updates out of both the file and URL lookup.
@Composable
private fun downloadArtwork(
    d: HandyDownload,
    viewModel: HandyDownloadsViewModel,
    account: CurrentUser?,
    seriesPoster: Boolean = false,
): Any? {
    val name = if (seriesPoster) d.poster else d.bild
    val local = remember(d.storageId, name) { viewModel.dateiVon(d, name) }
    if (local != null) return local
    if (account == null || d.serverId != account.server.id || d.userId != account.user.id) return null

    val urls = LocalImageUrlService.current
    val id = if (seriesPoster) d.serienId ?: return null else d.itemId
    return remember(urls, account, id, seriesPoster) {
        urls.getItemImageUrl(id, ImageType.PRIMARY, fillWidth = if (seriesPoster) 300 else 640)
    }
}

@Composable
private fun SerienKopfZeile(
    erste: HandyDownload,
    viewModel: HandyDownloadsViewModel,
    artworkAccount: CurrentUser?,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        AsyncImage(
            model = downloadArtwork(erste, viewModel, artworkAccount, seriesPoster = true),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier =
                Modifier
                    .width(40.dp)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer),
        )
        Text(
            erste.serienName ?: "",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DownloadZeile(
    d: HandyDownload,
    viewModel: HandyDownloadsViewModel,
    artworkAccount: CurrentUser?,
    warteGrund: Int?,
    onAbspielen: (UUID) -> Unit,
    onLoeschen: (HandyDownload) -> Unit,
) {
    val context = LocalContext.current
    val fertig = d.zustand == DownloadZustand.FERTIG
    val episode = d.serienId != null
    val wide = episode || usesVideoThumbnail(d.typ.name)
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = fertig) { onAbspielen(d.itemId) }
                    .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        ) {
            Box(
                Modifier
                    .width(if (wide) 112.dp else 56.dp)
                    .aspectRatio(if (wide) 16f / 9f else 2f / 3f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer),
            ) {
                AsyncImage(
                    model = downloadArtwork(d, viewModel, artworkAccount),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                // Progress watched on the phone
                if (fertig && !d.gesehen && d.positionMs > 0 && (d.laufzeitMs ?: 0) > 0) {
                    HandyFortschritt(
                        (d.positionMs.toFloat() / d.laufzeitMs!!).coerceIn(0f, 1f),
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(4.dp),
                        spur = Color.Black.copy(alpha = 0.5f),
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    if (episode) offlineFolgenZeile(d) ?: d.titel else d.titel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                ZustandZeile(d, warteGrund)
                if (d.zustand == DownloadZustand.LAEUFT) {
                    val anteil = d.anteil()
                    if (anteil != null) {
                        LinearProgressIndicator(progress = { anteil }, modifier = Modifier.fillMaxWidth().padding(top = 2.dp))
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 2.dp))
                    }
                }
            }
            if (d.zustand == DownloadZustand.FEHLER) {
                IconButton(onClick = { viewModel.wiederholen(d.itemId) }) {
                    Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.handy_try_again))
                }
            }
            IconButton(onClick = {
                if (fertig || d.zustand == DownloadZustand.FEHLER) onLoeschen(d) else viewModel.loeschen(d.itemId)
            }) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription =
                        stringResource(
                            if (fertig || d.zustand == DownloadZustand.FEHLER) {
                                R.string.handy_download_delete
                            } else {
                                R.string.handy_download_cancel
                            },
                        ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outline)
    }
}

/** "Original · 252 MB · 18 min", "45 % · 120 MB of 252 MB", "Waiting for Wi-Fi", error text. */
@Composable
private fun ZustandZeile(
    d: HandyDownload,
    warteGrund: Int?,
) {
    val context = LocalContext.current
    val artText =
        stringResource(
            if (d.art == DownloadArt.ORIGINAL) {
                R.string.handy_download_original
            } else {
                R.string.handy_download_smaller
            },
        )
    val farbe = MaterialTheme.colorScheme.onSurfaceVariant
    when (d.zustand) {
        DownloadZustand.FERTIG -> {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val teile =
                    listOfNotNull(
                        artText,
                        groesseText(context, d.gesamtBytes ?: d.geladenBytes),
                        dauerText(d.laufzeitMs?.milliseconds),
                    )
                Text(teile.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = farbe)
                if (d.gesehen) {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = stringResource(R.string.handy_watched),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        DownloadZustand.LAEUFT -> {
            val gesamt = d.gesamtBytes ?: d.erwartetBytes.takeIf { it > 0 }
            val text =
                if (gesamt != null) {
                    stringResource(
                        R.string.handy_download_progress,
                        groesseText(context, d.geladenBytes),
                        if (d.gesamtBytes != null) {
                            groesseText(context, gesamt)
                        } else {
                            stringResource(R.string.handy_download_size_about, groesseText(context, gesamt))
                        },
                    )
                } else {
                    stringResource(R.string.handy_download_progress_unknown, groesseText(context, d.geladenBytes))
                }
            Text("$artText · $text", style = MaterialTheme.typography.bodySmall, color = farbe)
        }

        DownloadZustand.WARTET -> {
            // An interrupted original keeps its part and continues from there; show how far it got.
            val gesamt = d.gesamtBytes
            val teile =
                listOfNotNull(
                    artText,
                    stringResource(warteGrund ?: R.string.handy_download_queued),
                    if (d.geladenBytes > 0 && gesamt != null) {
                        stringResource(R.string.handy_download_progress, groesseText(context, d.geladenBytes), groesseText(context, gesamt))
                    } else {
                        null
                    },
                )
            Text(teile.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = farbe)
        }

        DownloadZustand.FEHLER -> {
            Text(fehlerText(d.fehler), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

/**
 * Offline area at app start: shown instead of the server or user selection when there are
 * downloads and the server cannot be reached. [onVerbinden] tries to sign in again.
 */
@Composable
fun HandyOfflineBereich(
    verbindet: Boolean,
    onVerbinden: () -> Unit,
) {
    val viewModel: HandyDownloadsViewModel = hiltViewModel()
    val context = LocalContext.current
    val store = remember(context) { PhoneVideoReturn(context, "offline") }
    fun available(page: PausedVideo): Boolean {
        val target = page.download ?: return false
        val file = viewModel.alle.value[target.id] ?: return false
        return target.fileIdentity == file.returnIdentity() && viewModel.lokalAbspielbar(file.itemId, file.serverId, file.userId)
    }
    // Before sign-in only restore a video opened here, with the very same local download.
    var spielt by remember { mutableStateOf<HandyZiel.OfflineAbspielen?>(null) }
    var paused by remember(store) {
        val saved = store.read()
        val valid = saved?.takeIf(::available)
        if (saved != null && valid == null) store.clear()
        mutableStateOf(valid)
    }
    fun closePage() {
        store.clear()
        paused = null
    }
    val ziel = spielt
    val page = paused
    if (page != null) {
        BackHandler { closePage() }
        PausedPlayer(page, ::closePage) {
            val valid = store.read() == page && available(page)
            closePage()
            if (valid) spielt = page.download?.copy(nr = neueNr())
        }
    } else if (ziel != null) {
        BackHandler { spielt = null }
        EigenerViewModelSpeicher(ziel) {
            HandyOfflineSpieler(
                ziel,
                onPauseVideo = { target, title ->
                    if (spielt == ziel) {
                        paused = PausedVideo("offline", System.currentTimeMillis(), title, download = target).also(store::save)
                        spielt = null
                    }
                },
                onSchliessen = { spielt = null },
            )
        }
    } else {
        HandyDownloadsSeite(
            onAbspielen = { spielt = HandyZiel.OfflineAbspielen(it, null, null, neueNr()) },
            titel = stringResource(R.string.handy_downloads_offline),
            kopfAktion = {
                if (verbindet) {
                    CircularProgressIndicator(Modifier.padding(end = 16.dp).size(20.dp), strokeWidth = 2.dp)
                } else {
                    TextButton(onClick = onVerbinden) {
                        Text(stringResource(R.string.handy_offline_connect))
                    }
                }
            },
        )
    }
}

/**
 * Gives [inhalt] its own ViewModel store that lives as long as [schluessel] stays the same and is
 * cleared when it leaves the composition (so ViewModels there get onCleared). Hilt ViewModels are
 * created with the factory and extras of the surrounding owner (the activity).
 */
@Composable
private fun EigenerViewModelSpeicher(
    schluessel: Any,
    inhalt: @Composable () -> Unit,
) {
    val aussen = checkNotNull(LocalViewModelStoreOwner.current)
    val besitzer = remember(schluessel) { EigenerBesitzer(aussen) }
    DisposableEffect(besitzer) { onDispose { besitzer.viewModelStore.clear() } }
    CompositionLocalProvider(LocalViewModelStoreOwner provides besitzer) { inhalt() }
}

private class EigenerBesitzer(
    aussen: ViewModelStoreOwner,
) : ViewModelStoreOwner,
    HasDefaultViewModelProviderFactory {
    private val fabrik = aussen as? HasDefaultViewModelProviderFactory
    override val viewModelStore = ViewModelStore()
    override val defaultViewModelProviderFactory: ViewModelProvider.Factory
        get() = fabrik?.defaultViewModelProviderFactory ?: ViewModelProvider.NewInstanceFactory()
    override val defaultViewModelCreationExtras: CreationExtras
        get() = fabrik?.defaultViewModelCreationExtras ?: CreationExtras.Empty
}
