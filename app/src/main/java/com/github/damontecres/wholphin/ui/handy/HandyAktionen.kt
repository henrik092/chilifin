package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Item menu (bottom sheet) for long press and "more" buttons: the actions of Wholphin's TV context
// menu (ui/components/ContextMenu.kt) for touch. The work is done by the same Wholphin services
// (FavoriteWatchManager, MediaManagementService, ServerReportService, PlaylistCreator,
// LatestNextUpService, ItemPlaybackRepository), never through the TV's NavigationManager.

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.chilifin.player.usesVideoThumbnail
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ChosenStreams
import com.github.damontecres.wholphin.data.ItemPlaybackRepository
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.PlaylistInfo
import com.github.damontecres.wholphin.preferences.PlayerBackend
import com.github.damontecres.wholphin.services.DeleteResult
import com.github.damontecres.wholphin.services.FavoriteWatchManager
import com.github.damontecres.wholphin.services.LatestNextUpService
import com.github.damontecres.wholphin.services.MediaManagementService
import com.github.damontecres.wholphin.services.PlaylistCreator
import com.github.damontecres.wholphin.services.ServerReportService
import com.github.damontecres.wholphin.services.UserPreferencesService
import com.github.damontecres.wholphin.ui.chili.uiString
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.util.DataLoadingState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject

/** An entry of the item menu. */
enum class HandyAktion {
    FORTSETZEN,
    ABSPIELEN,
    VON_ANFANG,
    ZUFALL,
    ABSPIELEN_MIT,
    DOWNLOAD,
    GESEHEN,
    FAVORIT,
    PLAYLIST,
    ZUR_SERIE,
    ZUR_STAFFEL,
    VERSION,
    AUDIO,
    UNTERTITEL,
    WAHL_LOESCHEN,
    MEDIENINFO,
    AUS_WEITERSCHAUEN,
    AUS_NAECHSTE,
    BERICHT,
    LOESCHEN,
}

/** Everything the choice of menu entries depends on (kept free of Android types for tests). */
data class HandyAktionsLage(
    val typ: BaseItemKind,
    val angefangen: Boolean,
    val gesehen: Boolean,
    val hatSerie: Boolean,
    val hatStaffel: Boolean,
    val hatMedien: Boolean,
    val quellen: Int,
    val audioSpuren: Int,
    val untertitel: Int,
    val wahlGespeichert: Boolean,
    val loeschbar: Boolean,
    /** Opened from a "Continue watching" row (TV: canRemoveContinueWatching). */
    val ausWeiterschauen: Boolean,
    /** Opened from a "Next up" row (TV: canRemoveNextUp). */
    val ausNaechste: Boolean,
    val herunterladbar: Boolean,
)

/** Items that play by themselves (one video). */
val handyEinzelnAbspielbar = setOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE, BaseItemKind.VIDEO, BaseItemKind.MUSIC_VIDEO)

/** Items that play as a queue of their children (PlaylistCreator supports these, as Wholphin's shuffle). */
val handyAlsListeAbspielbar = setOf(BaseItemKind.SERIES, BaseItemKind.SEASON, BaseItemKind.BOX_SET, BaseItemKind.PLAYLIST)

private val ohneNutzerdaten = setOf(BaseItemKind.GENRE, BaseItemKind.MUSIC_GENRE, BaseItemKind.STUDIO)

/** The menu entries for an item, in the order they are shown. Mirrors Wholphin's buildContextMenuItems. */
fun aktionenFuer(lage: HandyAktionsLage): List<HandyAktion> =
    buildList {
        val einzeln = lage.typ in handyEinzelnAbspielbar
        if (einzeln) {
            if (lage.angefangen) {
                add(HandyAktion.FORTSETZEN)
                add(HandyAktion.VON_ANFANG)
            } else {
                add(HandyAktion.ABSPIELEN)
            }
        } else if (lage.typ in handyAlsListeAbspielbar) {
            add(HandyAktion.ABSPIELEN)
            add(HandyAktion.ZUFALL)
        }
        if (einzeln) add(HandyAktion.ABSPIELEN_MIT)
        if (lage.herunterladbar) add(HandyAktion.DOWNLOAD)
        if (lage.typ != BaseItemKind.PERSON && lage.typ !in ohneNutzerdaten) add(HandyAktion.GESEHEN)
        if (lage.typ !in ohneNutzerdaten) add(HandyAktion.FAVORIT)
        if (einzeln || lage.typ in handyAlsListeAbspielbar && lage.typ != BaseItemKind.PLAYLIST) add(HandyAktion.PLAYLIST)
        if (lage.hatSerie && (lage.typ == BaseItemKind.EPISODE || lage.typ == BaseItemKind.SEASON)) add(HandyAktion.ZUR_SERIE)
        if (lage.hatStaffel && lage.typ == BaseItemKind.EPISODE) add(HandyAktion.ZUR_STAFFEL)
        if (einzeln && lage.hatMedien) {
            if (lage.quellen > 1) add(HandyAktion.VERSION)
            if (lage.audioSpuren > 1) add(HandyAktion.AUDIO)
            if (lage.untertitel > 0) add(HandyAktion.UNTERTITEL)
            if (lage.wahlGespeichert) add(HandyAktion.WAHL_LOESCHEN)
        }
        if (lage.hatMedien) add(HandyAktion.MEDIENINFO)
        if (lage.ausWeiterschauen && !lage.gesehen && lage.angefangen) add(HandyAktion.AUS_WEITERSCHAUEN)
        if (lage.ausNaechste && lage.typ == BaseItemKind.EPISODE && lage.hatSerie) add(HandyAktion.AUS_NAECHSTE)
        if (lage.hatMedien) add(HandyAktion.BERICHT)
        if (lage.loeschbar) add(HandyAktion.LOESCHEN)
    }

/** true if the user saved a version or track choice that "Clear track choices" can remove (as the TV). */
fun wahlGespeichert(gewaehlt: ChosenStreams?): Boolean =
    gewaehlt?.itemPlayback != null || gewaehlt?.audioStc?.isNotEmpty() == true || gewaehlt?.subtitleStc?.isNotEmpty() == true

data class HandyAktionenZustand(
    val item: BaseItem? = null,
    /** true once the full item (with media sources) is loaded; tiles only carry a few fields. */
    val voll: Boolean = false,
    val gewaehlt: ChosenStreams? = null,
    val loeschbar: Boolean = false,
    val playlists: DataLoadingState<List<PlaylistInfo>> = DataLoadingState.Pending,
)

/** Data and actions of the item menu. One instance for the whole app; [fuer] switches the item. */
@HiltViewModel
class HandyAktionenViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val api: ApiClient,
        private val serverRepository: ServerRepository,
        private val favoriteWatchManager: FavoriteWatchManager,
        private val mediaManagementService: MediaManagementService,
        private val serverReportService: ServerReportService,
        private val playlistCreator: PlaylistCreator,
        private val latestNextUpService: LatestNextUpService,
        private val itemPlaybackRepository: ItemPlaybackRepository,
        private val userPreferencesService: UserPreferencesService,
    ) : ViewModel() {
        private val _zustand = MutableStateFlow(HandyAktionenZustand())
        val zustand: StateFlow<HandyAktionenZustand> = _zustand
        private var laufend: Job? = null

        /** Shows [item] at once and loads its full data (media sources, tracks, delete permission). */
        fun fuer(item: BaseItem) {
            laufend?.cancel()
            _zustand.value = HandyAktionenZustand(item = item)
            laufend =
                viewModelScope.launchIO {
                    val voll = sicher(null) { BaseItem(api.userLibraryApi.getItem(item.id).content) } ?: item
                    val loeschbar = sicher(false) { mediaManagementService.canDelete(voll) }
                    val gewaehlt =
                        if (voll.type in handyEinzelnAbspielbar) {
                            sicher(null) { itemPlaybackRepository.getSelectedTracks(voll.id, voll, userPreferencesService.getCurrent()) }
                        } else {
                            null
                        }
                    _zustand.update { it.copy(item = voll, voll = true, gewaehlt = gewaehlt, loeschbar = loeschbar) }
                }
        }

        fun favorit(
            item: BaseItem,
            wert: Boolean,
            onFertig: () -> Unit,
        ) = ausfuehren(if (wert) R.string.handy_details_favorite_added else R.string.handy_details_favorite_removed, onFertig) {
            favoriteWatchManager.setFavorite(item.id, wert)
        }

        fun gesehen(
            item: BaseItem,
            wert: Boolean,
            onFertig: () -> Unit,
        ) = ausfuehren(if (wert) R.string.handy_details_marked_watched else R.string.handy_details_marked_unwatched, onFertig) {
            favoriteWatchManager.setWatched(item.id, wert)
        }

        /** As the TV's "Remove from continue watching" (HomeViewModel.setWatched(false)): clears the position. */
        fun ausWeiterschauen(
            item: BaseItem,
            onFertig: () -> Unit,
        ) = ausfuehren(R.string.handy_details_removed_continue, onFertig) { favoriteWatchManager.setWatched(item.id, false) }

        /** As the TV's "Remove series from next up" (HomeViewModel.removeFromNextUp). */
        fun ausNaechste(
            item: BaseItem,
            onFertig: () -> Unit,
        ) = ausfuehren(R.string.handy_details_removed_next_up, onFertig) {
            val nutzer = serverRepository.currentUser?.id ?: error(context.uiString(R.string.handy_no_user))
            latestNextUpService.removeFromNextUp(nutzer, item)
        }

        /** Deletes the item on the server (MediaManagementService, which also tells Wholphin's pages). */
        fun loeschen(
            item: BaseItem,
            onFertig: () -> Unit,
        ) = ausfuehren(R.string.handy_details_deleted, onFertig) {
            when (val r = mediaManagementService.deleteItem(item)) {
                is DeleteResult.Error -> throw r.ex
                DeleteResult.Success -> Unit
            }
        }

        /** Sends Wholphin's media report to the server log; the service shows its own toast. */
        fun bericht(item: BaseItem) {
            serverReportService.sendMediaReportFor(item.id)
        }

        fun playlistsLaden() {
            _zustand.update { it.copy(playlists = DataLoadingState.Loading) }
            viewModelScope.launchIO {
                try {
                    val liste = playlistCreator.getServerPlaylists("", null)
                    _zustand.update { it.copy(playlists = DataLoadingState.Success(liste)) }
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.e(ex, "chillfin: loading playlists failed")
                    _zustand.update { it.copy(playlists = DataLoadingState.Error(ex)) }
                }
            }
        }

        fun zurPlaylist(
            item: BaseItem,
            playlist: PlaylistInfo,
            onFertig: () -> Unit,
        ) = ausfuehren(R.string.handy_details_added_to_playlist, onFertig, playlist.name) {
            playlistCreator.addToServerPlaylist(playlist.id, item.id)
        }

        fun neuePlaylist(
            item: BaseItem,
            name: String,
            onFertig: () -> Unit,
        ) = ausfuehren(R.string.handy_details_playlist_created, onFertig, name) {
            playlistCreator.createServerPlaylist(name, listOf(item.id)) ?: error("no playlist id")
        }

        fun versionWaehlen(
            item: BaseItem,
            sourceId: UUID,
            onFertig: () -> Unit,
        ) = ausfuehren(R.string.handy_details_choice_saved, onFertig) {
            itemPlaybackRepository.savePlayVersion(item.id, sourceId)
        }

        fun spurWaehlen(
            item: BaseItem,
            typ: MediaStreamType,
            index: Int,
            onFertig: () -> Unit,
        ) = ausfuehren(R.string.handy_details_choice_saved, onFertig) {
            itemPlaybackRepository.saveTrackSelection(item, _zustand.value.gewaehlt?.itemPlayback, index, typ)
        }

        fun wahlLoeschen(
            item: BaseItem,
            onFertig: () -> Unit,
        ) = ausfuehren(R.string.handy_details_choice_cleared, onFertig) {
                itemPlaybackRepository.deleteChosenStreams(_zustand.value.gewaehlt)
            }

        /** Runs [aktion] on IO; afterwards a toast with [erfolg] (or the error) and [onFertig] on the main thread. */
        private fun ausfuehren(
            erfolg: Int,
            onFertig: () -> Unit,
            vararg argumente: Any,
            aktion: suspend () -> Unit,
        ) {
            viewModelScope.launchIO {
                val text =
                    try {
                        aktion()
                        withContext(Dispatchers.Main) { onFertig() }
                        context.uiString(erfolg, *argumente)
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.e(ex, "chillfin: item action failed")
                        context.uiString(R.string.handy_details_action_failed, ex.localizedMessage ?: "")
                    }
                withContext(Dispatchers.Main) { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
            }
        }
    }

/** Which part of the sheet is shown: the list of actions or one of the choices behind an entry. */
private enum class Ansicht { HAUPT, SPIELEN_MIT, PLAYLIST, VERSION, AUDIO, UNTERTITEL, INFO }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HandyAktionenBlatt(
    anfrage: HandyAktionsAnfrage,
    onSchliessen: () -> Unit,
    viewModel: HandyAktionenViewModel = hiltViewModel(),
    downloadsViewModel: HandyDownloadsViewModel = hiltViewModel(),
) {
    LaunchedEffect(anfrage) { viewModel.fuer(anfrage.item) }
    val zustand by viewModel.zustand.collectAsState()
    val navigator = handyNavigator()
    val aktionen = handyAktionen()
    // Until the ViewModel has switched, show the item from the request.
    val item = zustand.item?.takeIf { it.id == anfrage.item.id } ?: anfrage.item
    val savedFile by downloadsViewModel.alle.collectDownloadAsState(item.id)
    val voll = zustand.voll && zustand.item?.id == anfrage.item.id
    var ansicht by rememberSaveable(anfrage.item.id) { mutableStateOf(Ansicht.HAUPT) }
    var loeschenFragen by remember { mutableStateOf(false) }
    // Target state of "watched" for a whole series or season, asked first as on the detail pages.
    var gesehenFrage by remember { mutableStateOf<Boolean?>(null) }
    var download by remember(item.id) { mutableStateOf(false) }
    var downloadVersion by remember(item.id) { mutableStateOf<String?>(null) }

    val quelle =
        zustand.gewaehlt?.source ?: item.data.mediaSources?.firstOrNull()
    val lage =
        HandyAktionsLage(
            typ = item.type,
            angefangen = item.playbackPosition.isPositive(),
            gesehen = item.played,
            hatSerie = item.data.seriesId != null,
            hatStaffel = item.data.seriesId != null && item.data.seasonId != null,
            hatMedien = voll && !item.data.mediaSources.isNullOrEmpty(),
            quellen = item.data.mediaSources?.size ?: 0,
            audioSpuren = spurAnzahl(quelle, MediaStreamType.AUDIO),
            untertitel = spurAnzahl(quelle, MediaStreamType.SUBTITLE),
            wahlGespeichert = wahlGespeichert(zustand.gewaehlt),
            loeschbar = voll && zustand.loeschbar,
            ausWeiterschauen = anfrage.zeile.weiterschauen,
            ausNaechste = anfrage.zeile.naechste,
            herunterladbar =
                (voll && item.type in handyEinzelnAbspielbar && savedFile == null) ||
                    (item.type == BaseItemKind.SEASON && item.data.seriesId != null),
        )
    // Already on this series' page (as the TV's showGoTo = false): no "Go to series/season".
    val aufSerie = item.data.seriesId?.let { navigator.serieOben(it) } == true
    val eintraege =
        remember(lage, aufSerie) {
            aktionenFuer(lage).filterNot { aufSerie && (it == HandyAktion.ZUR_SERIE || it == HandyAktion.ZUR_STAFFEL) }
        }

    fun fertig() {
        aktionen.geaendert()
    }

    ModalBottomSheet(
        onDismissRequest = onSchliessen,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        when (ansicht) {
            Ansicht.HAUPT -> {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 12.dp)) {
                    BlattKopf(item)
                    eintraege.forEach { aktion ->
                        AktionsZeile(aktion, item) {
                            when (aktion) {
                                HandyAktion.FORTSETZEN, HandyAktion.ABSPIELEN -> {
                                    onSchliessen()
                                    if (item.type in handyEinzelnAbspielbar) {
                                        navigator.abspielen(item, zustand.gewaehlt)
                                    } else {
                                        navigator.listeAbspielen(item.id)
                                    }
                                }

                                HandyAktion.VON_ANFANG -> {
                                    onSchliessen()
                                    navigator.abspielenMit(item, 0L)
                                }

                                HandyAktion.ZUFALL -> {
                                    onSchliessen()
                                    navigator.listeAbspielen(item.id, zufall = true)
                                }

                                HandyAktion.ABSPIELEN_MIT -> {
                                    ansicht = Ansicht.SPIELEN_MIT
                                }

                                HandyAktion.DOWNLOAD -> {
                                    downloadVersion = gewaehlteDownloadVersionId(item.data.mediaSources.orEmpty(), quelle)
                                    download = true
                                }

                                HandyAktion.GESEHEN -> {
                                    if (item.type == BaseItemKind.SERIES || item.type == BaseItemKind.SEASON) {
                                        gesehenFrage = !item.played
                                    } else {
                                        viewModel.gesehen(item, !item.played, ::fertig)
                                        onSchliessen()
                                    }
                                }

                                HandyAktion.FAVORIT -> {
                                    viewModel.favorit(item, !item.favorite, ::fertig)
                                    onSchliessen()
                                }

                                HandyAktion.PLAYLIST -> {
                                    viewModel.playlistsLaden()
                                    ansicht = Ansicht.PLAYLIST
                                }

                                HandyAktion.ZUR_SERIE -> {
                                    onSchliessen()
                                    item.data.seriesId?.let { navigator.hinzufuegen(HandyZiel.Serie(it, null, null, null, null, neueNr())) }
                                }

                                HandyAktion.ZUR_STAFFEL -> {
                                    onSchliessen()
                                    navigator.oeffnen(item)
                                }

                                HandyAktion.VERSION -> {
                                    ansicht = Ansicht.VERSION
                                }

                                HandyAktion.AUDIO -> {
                                    ansicht = Ansicht.AUDIO
                                }

                                HandyAktion.UNTERTITEL -> {
                                    ansicht = Ansicht.UNTERTITEL
                                }

                                HandyAktion.WAHL_LOESCHEN -> {
                                    viewModel.wahlLoeschen(item, ::fertig)
                                    onSchliessen()
                                }

                                HandyAktion.MEDIENINFO -> {
                                    ansicht = Ansicht.INFO
                                }

                                HandyAktion.AUS_WEITERSCHAUEN -> {
                                    viewModel.ausWeiterschauen(item, ::fertig)
                                    onSchliessen()
                                }

                                HandyAktion.AUS_NAECHSTE -> {
                                    viewModel.ausNaechste(item, ::fertig)
                                    onSchliessen()
                                }

                                HandyAktion.BERICHT -> {
                                    viewModel.bericht(item)
                                    onSchliessen()
                                }

                                HandyAktion.LOESCHEN -> {
                                    loeschenFragen = true
                                }
                            }
                        }
                    }
                    if (!voll) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.Center) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    }
                }
            }

            Ansicht.SPIELEN_MIT -> {
                UnterAnsicht(stringResource(R.string.play_with), onZurueck = { ansicht = Ansicht.HAUPT }) {
                    SpielenMitListe { transkodieren, backend ->
                        onSchliessen()
                        navigator.abspielenMit(item, item.resumeMs, transkodieren, backend)
                    }
                }
            }

            Ansicht.PLAYLIST -> {
                UnterAnsicht(stringResource(R.string.add_to_playlist), onZurueck = { ansicht = Ansicht.HAUPT }) {
                    PlaylistWahl(
                        zustand.playlists,
                        onNochmal = { viewModel.playlistsLaden() },
                        onWahl = {
                            viewModel.zurPlaylist(item, it, ::fertig)
                            onSchliessen()
                        },
                        onNeu = {
                            viewModel.neuePlaylist(item, it, ::fertig)
                            onSchliessen()
                        },
                    )
                }
            }

            Ansicht.VERSION, Ansicht.AUDIO, Ansicht.UNTERTITEL -> {
                val gewaehlt = zustand.gewaehlt
                val optionen =
                    when (ansicht) {
                        Ansicht.VERSION -> versionOptionen(item.data.mediaSources.orEmpty(), gewaehlt?.source?.id?.toUUIDOrNull())
                        Ansicht.AUDIO -> spurOptionen(quelle, MediaStreamType.AUDIO, gewaehlt?.audioStream?.stream?.index)
                        else -> spurOptionen(quelle, MediaStreamType.SUBTITLE, gewaehlt?.subtitleStream?.stream?.index)
                    }
                val art =
                    stringResource(
                        when (ansicht) {
                            Ansicht.VERSION -> R.string.version
                            Ansicht.AUDIO -> R.string.audio
                            else -> R.string.subtitles
                        },
                    )
                UnterAnsicht(stringResource(R.string.choose_stream, art), onZurueck = { ansicht = Ansicht.HAUPT }) {
                    HandyWahlListe(titel = "", optionen = optionen) { wert ->
                        when (ansicht) {
                            Ansicht.VERSION -> wert.toUUIDOrNull()?.let { viewModel.versionWaehlen(item, it, ::fertig) }
                            Ansicht.AUDIO -> wert.toIntOrNull()?.let { viewModel.spurWaehlen(item, MediaStreamType.AUDIO, it, ::fertig) }
                            else -> wert.toIntOrNull()?.let { viewModel.spurWaehlen(item, MediaStreamType.SUBTITLE, it, ::fertig) }
                        }
                        onSchliessen()
                    }
                }
            }

            Ansicht.INFO -> {
                val ja = stringResource(R.string.yes)
                val nein = stringResource(R.string.no)
                Column(Modifier.fillMaxWidth()) {
                    UnterKopf(stringResource(R.string.media_information), onZurueck = { ansicht = Ansicht.HAUPT })
                    LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding()) {
                        medienInfoZeilen(item.data.mediaSources.orEmpty(), ja, nein)
                        item(key = "ende") { Spacer(Modifier.height(16.dp)) }
                    }
                }
            }
        }
    }

    gesehenFrage?.let { ziel ->
        val serie = item.type == BaseItemKind.SERIES
        WirklichDialog(
            titel = item.name ?: "",
            text =
                stringResource(
                    when {
                        serie && ziel -> R.string.mark_entire_series_as_played
                        serie -> R.string.mark_entire_series_as_unplayed
                        ziel -> R.string.handy_details_season_confirm_watched
                        else -> R.string.handy_details_season_confirm_unwatched
                    },
                ),
            onJa = {
                gesehenFrage = null
                viewModel.gesehen(item, ziel, ::fertig)
                onSchliessen()
            },
            onNein = { gesehenFrage = null },
        )
    }
    if (loeschenFragen) {
        HandyLoeschenDialog(
            titel = item.title ?: item.name ?: "",
            onLoeschen = {
                loeschenFragen = false
                viewModel.loeschen(item, ::fertig)
                onSchliessen()
            },
            onAbbrechen = { loeschenFragen = false },
        )
    }
    if (download) {
        val staffel = item.type == BaseItemKind.SEASON
        HandyDownloadDialog(
            schluessel = if (staffel) "staffel-${item.id}" else downloadDialogSchluessel(item.id, downloadVersion),
            laden = { wahl ->
                val serie = item.data.seriesId
                if (staffel && serie != null) wahl.staffel(serie, item.id) else wahl.einzeln(item.id, downloadVersion)
            },
            titel = stringResource(if (staffel) R.string.handy_download_season_title else R.string.handy_download_title),
            onSchliessen = {
                download = false
                onSchliessen()
            },
        )
    }
}

/** Header of the sheet: small poster, title and e.g. "S1 · E3 · 24 min". */
@Composable
private fun BlattKopf(item: BaseItem) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        val breit = item.type == BaseItemKind.EPISODE || usesVideoThumbnail(item.type.name) || isFolderLike(item.type)
        PhoneTileArtwork(
            model = if (breit) breitesBild(item, 300) else posterBild(item, 200),
            kind = item.type,
            contentDescription = null,
            contentScale = if (usesVideoThumbnail(item.type.name)) ContentScale.Fit else ContentScale.Crop,
            compactFallback = true,
            modifier =
                Modifier
                    .width(if (breit) 96.dp else 48.dp)
                    .aspectRatio(if (breit) 16f / 9f else 2f / 3f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        )
        Column(Modifier.weight(1f)) {
            Text(
                item.title ?: item.name ?: "",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val unter =
                listOfNotNull(
                    folgenText(item),
                    item.name?.takeIf { item.type == BaseItemKind.EPISODE },
                ).joinToString(" · ")
            if (unter.isNotBlank()) {
                Text(
                    unter,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun AktionsZeile(
    aktion: HandyAktion,
    item: BaseItem,
    onClick: () -> Unit,
) {
    val text: String
    val symbol: @Composable () -> Unit
    fun zeichen(id: Int): @Composable () -> Unit =
        { Icon(painterResource(id), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    fun bild(
        vektor: ImageVector,
        farbe: Color = Color.Unspecified,
    ): @Composable () -> Unit =
        {
            Icon(vektor, contentDescription = null, tint = if (farbe == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else farbe)
        }
    when (aktion) {
        HandyAktion.FORTSETZEN -> {
            text = stringResource(R.string.resume)
            symbol = bild(Icons.Default.PlayArrow)
        }

        HandyAktion.ABSPIELEN -> {
            text = stringResource(R.string.play)
            symbol = bild(Icons.Default.PlayArrow)
        }

        HandyAktion.VON_ANFANG -> {
            text = stringResource(R.string.handy_details_play_from_start)
            symbol = bild(Icons.Default.Refresh)
        }

        HandyAktion.ZUFALL -> {
            text = stringResource(R.string.shuffle)
            symbol = zeichen(R.drawable.handy_details_shuffle)
        }

        HandyAktion.ABSPIELEN_MIT -> {
            text = stringResource(R.string.play_with)
            symbol = bild(Icons.Default.Settings)
        }

        HandyAktion.DOWNLOAD -> {
            text = stringResource(if (item.type == BaseItemKind.SEASON) R.string.handy_download_season else R.string.handy_download)
            symbol = zeichen(R.drawable.handy_download)
        }

        HandyAktion.GESEHEN -> {
            text = stringResource(if (item.played) R.string.mark_unwatched else R.string.mark_watched)
            symbol = if (item.played) zeichen(R.drawable.handy_details_unwatched) else bild(Icons.Default.CheckCircle)
        }

        HandyAktion.FAVORIT -> {
            text = stringResource(if (item.favorite) R.string.remove_favorite else R.string.add_favorite)
            symbol = bild(if (item.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, if (item.favorite) Color(0xFFE53935) else Color.Unspecified)
        }

        HandyAktion.PLAYLIST -> {
            text = stringResource(R.string.add_to_playlist)
            symbol = zeichen(R.drawable.handy_details_playlist_add)
        }

        HandyAktion.ZUR_SERIE -> {
            text = stringResource(R.string.go_to_series)
            symbol = bild(Icons.AutoMirrored.Filled.ArrowForward)
        }

        HandyAktion.ZUR_STAFFEL -> {
            text = stringResource(R.string.handy_details_go_to_season)
            symbol = bild(Icons.AutoMirrored.Filled.List)
        }

        HandyAktion.VERSION -> {
            text = stringResource(R.string.choose_stream, stringResource(R.string.version))
            symbol = bild(Icons.Default.Settings)
        }

        HandyAktion.AUDIO -> {
            text = stringResource(R.string.choose_stream, stringResource(R.string.audio))
            symbol = zeichen(R.drawable.handy_audiotrack)
        }

        HandyAktion.UNTERTITEL -> {
            text = stringResource(R.string.choose_stream, stringResource(R.string.subtitles))
            symbol = zeichen(R.drawable.handy_subtitles)
        }

        HandyAktion.WAHL_LOESCHEN -> {
            text = stringResource(R.string.clear_track_choices)
            symbol = bild(Icons.Default.Clear)
        }

        HandyAktion.MEDIENINFO -> {
            text = stringResource(R.string.media_information)
            symbol = bild(Icons.Default.Info)
        }

        HandyAktion.AUS_WEITERSCHAUEN -> {
            text = stringResource(R.string.remove_continue_watching)
            symbol = bild(Icons.Default.Clear)
        }

        HandyAktion.AUS_NAECHSTE -> {
            text = stringResource(R.string.remove_next_up)
            symbol = bild(Icons.Default.Clear)
        }

        HandyAktion.BERICHT -> {
            text = stringResource(R.string.send_media_info_log_to_server)
            symbol = bild(Icons.AutoMirrored.Filled.Send)
        }

        HandyAktion.LOESCHEN -> {
            text = stringResource(R.string.delete)
            symbol = bild(Icons.Default.Delete, MaterialTheme.colorScheme.error)
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 13.dp),
    ) {
        symbol()
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = if (aktion == HandyAktion.LOESCHEN) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun UnterKopf(
    titel: String,
    onZurueck: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        IconButton(onClick = onZurueck) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.handy_back))
        }
        Text(titel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun UnterAnsicht(
    titel: String,
    onZurueck: () -> Unit,
    inhalt: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 12.dp)) {
        UnterKopf(titel, onZurueck)
        inhalt()
    }
}

/**
 * "Play with": each player of the settings except "prefer MPV" and the external player (the phone's
 * player cannot hand off; PlaybackViewModel throws for it, see handyBackendErlaubt), then
 * "Transcoding" (as the TV's buildPlayWith).
 */
@Composable
fun SpielenMitListe(onWahl: (Boolean, PlayerBackend?) -> Unit) {
    val resources = LocalResources.current
    val eintraege =
        remember(resources) {
            PlayerBackend.entries
                .filterNot { it == PlayerBackend.UNRECOGNIZED }
                .zip(resources.getStringArray(R.array.player_backend_options))
                .filterNot { it.first == PlayerBackend.PREFER_MPV || it.first == PlayerBackend.EXTERNAL_PLAYER }
        }
    eintraege.forEach { (backend, titel) ->
        EinfacheZeile(titel) { onWahl(false, backend) }
    }
    EinfacheZeile(stringResource(R.string.transcoding)) { onWahl(true, null) }
}

@Composable
private fun EinfacheZeile(
    text: String,
    onClick: () -> Unit,
) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
    )
}

/** Existing playlists the user may edit, plus "Create new playlist" with a name field. */
@Composable
private fun PlaylistWahl(
    playlists: DataLoadingState<List<PlaylistInfo>>,
    onNochmal: () -> Unit,
    onWahl: (PlaylistInfo) -> Unit,
    onNeu: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.create_playlist)) },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { onNeu(name.trim()) }, enabled = name.isNotBlank()) {
            Icon(Icons.Default.Add, contentDescription = stringResource(R.string.create_playlist))
        }
    }
    when (playlists) {
        DataLoadingState.Pending, DataLoadingState.Loading -> {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() }
        }

        is DataLoadingState.Error -> {
            Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.handy_details_playlists_error), color = MaterialTheme.colorScheme.error)
                HandyFehlerDetail(playlists.localizedMessage)
                TextButton(onClick = onNochmal) { Text(stringResource(R.string.handy_try_again)) }
            }
        }

        is DataLoadingState.Success -> {
            if (playlists.data.isEmpty()) {
                Text(
                    stringResource(R.string.handy_details_no_playlists),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                )
            }
            playlists.data.forEach { playlist ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxWidth().clickable { onWahl(playlist) }.padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Column(Modifier.weight(1f)) {
                        Text(playlist.name, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            pluralStringResource(R.plurals.handy_details_playlist_count, playlist.count, playlist.count),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** Confirmation before deleting an item on the server. */
@Composable
fun HandyLoeschenDialog(
    titel: String,
    onLoeschen: () -> Unit,
    onAbbrechen: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onAbbrechen,
        title = { Text(stringResource(R.string.handy_details_delete_title)) },
        text = { Text(stringResource(R.string.handy_details_delete_text, titel)) },
        confirmButton = {
            TextButton(onClick = onLoeschen) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = {
            TextButton(onClick = onAbbrechen) { Text(stringResource(R.string.cancel)) }
        },
    )
}
