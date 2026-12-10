package com.github.damontecres.wholphin.ui.handy

// chillfin: own file for the phone UI (phase 2), not from Wholphin.
// Player with touch controls (step 2.4). The playback itself is Wholphin's PlaybackViewModel,
// the same as on the TV (player creation, stream choice, audio/subtitle change, intro segments,
// next up, progress reports to the server). Only the page around it is new.

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.github.damontecres.wholphin.ui.playback.SegmentButtonTimeout
import com.github.damontecres.wholphin.ui.playback.StillWatching
import com.github.damontecres.wholphin.ui.playback.SubtitleSearchStatus
import com.github.damontecres.wholphin.ui.playback.cancelSubtitleSearch
import com.github.damontecres.wholphin.ui.playback.downloadAndSwitchSubtitles
import com.github.damontecres.wholphin.ui.playback.overlay.offsetByPercent
import com.github.damontecres.wholphin.ui.playback.searchForSubtitles
import android.content.Context
import android.content.pm.ActivityInfo
import android.provider.Settings
import android.view.Gravity
import android.view.OrientationEventListener
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.children
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.SubtitleView
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.media3.ui.compose.modifiers.resizeWithContentScale
import androidx.media3.ui.compose.state.rememberPlayPauseButtonState
import androidx.media3.ui.compose.state.rememberPresentationState
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.TrackIndex
import com.github.damontecres.wholphin.mpv.MpvPlayer
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.AssPlaybackMode
import com.github.damontecres.wholphin.preferences.PlayerBackend
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.ui.playback.MediaSegmentState
import com.github.damontecres.wholphin.ui.playback.PlaybackState
import com.github.damontecres.wholphin.ui.playback.PlaybackViewModel
import com.github.damontecres.wholphin.ui.playback.PlayerInstance
import com.github.damontecres.wholphin.ui.playback.PlayerState
import com.github.damontecres.wholphin.ui.playback.PopOut
import com.github.damontecres.wholphin.ui.playback.PopOutMoeglich
import com.github.damontecres.wholphin.ui.playback.SimpleMediaStream
import com.github.damontecres.wholphin.ui.playback.rememberPlayerState
import com.github.damontecres.wholphin.ui.preferences.subtitle.SubtitleSettings.applyTo
import com.github.damontecres.wholphin.ui.preferences.subtitle.SubtitleSettings.calculateEdgeSize
import com.github.damontecres.wholphin.ui.seekBack
import com.github.damontecres.wholphin.ui.seekForward
import com.github.damontecres.wholphin.util.LoadingState
import com.github.damontecres.wholphin.util.Media3SubtitleOverride
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.peerless2012.ass.media.widget.AssSubtitleView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaSegmentType
import timber.log.Timber
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Controls hide after this long without a touch while playing. */
private val AUSBLENDEN_NACH = 4.seconds

/** What the player starts with: quality limit for the current network and start position. */
data class SpielerStart(
    val limit: Long,
    val positionMs: Long,
)

/**
 * Prepares the start once, before the player is created: reads the quality limit for the current
 * network (step 2.5) and, for a resume, the current position from the server. The page that
 * opened the player may have loaded the item before the last stop report arrived (review finding
 * K3); asking right before the start gives the position the server has now. Kept in a ViewModel
 * so a rotation does not ask again.
 */
@HiltViewModel
class HandySpielerStartViewModel
    @Inject
    constructor(
        private val qualitaet: HandyQualitaet,
        private val api: ApiClient,
    ) : ViewModel() {
        private val _start = MutableStateFlow<SpielerStart?>(null)
        val start: StateFlow<SpielerStart?> = _start
        private var begonnen = false

        fun vorbereiten(ziel: HandyZiel.Abspielen) {
            if (begonnen) return
            begonnen = true
            viewModelScope.launchIO {
                val limit = limitLesen()
                val position = if (ziel.fortsetzen) aktuellePosition(ziel.id) ?: ziel.positionMs else ziel.positionMs
                _start.value = SpielerStart(limit, position)
            }
        }

        /** For a queue (HandySpielerListe): only the quality limit, the queue starts at its beginning. */
        fun vorbereitenListe() {
            if (begonnen) return
            begonnen = true
            viewModelScope.launchIO { _start.value = SpielerStart(limitLesen(), 0L) }
        }

        private suspend fun limitLesen(): Long =
            try {
                qualitaet.limitJetzt().second
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.w(ex, "chillfin: reading the quality limit failed, using the mobile default")
                HANDY_STANDARD_MOBIL
            }

        /** Resume position the server has now, null if it cannot be asked in time. */
        private suspend fun aktuellePosition(id: UUID): Long? =
            try {
                withTimeoutOrNull(3.seconds) {
                    val daten = api.itemsApi.getItemUserData(itemId = id).content
                    fortsetzPosition(daten.playbackPositionTicks)
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.w(ex, "chillfin: current position not available, using the page's")
                null
            }
    }

/** Resume position in ms from the server's ticks, like [BaseItem.resumeMs]. */
internal fun fortsetzPosition(ticks: Long): Long = (ticks / 10_000L).coerceAtLeast(0L)

/** Player page of the phone. Full screen, black, controls on top. */
@Composable
fun HandySpieler(
    ziel: HandyZiel.Abspielen,
    startViewModel: HandySpielerStartViewModel = hiltViewModel(),
) {
    LaunchedEffect(ziel) { startViewModel.vorbereiten(ziel) }
    val start by startViewModel.start.collectAsState()
    val navigator = handyNavigator()
    // Leaving the app closes the player page, also while it is still loading (review finding K1).
    // Without this, a start that was still loading went on in the background, with sound.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { navigator.spielerSchliessen(ziel) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val wert = start
        if (wert == null) {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        } else {
            SpielerMitLimit(ziel, wert)
        }
    }
}

@Composable
private fun SpielerMitLimit(
    ziel: HandyZiel.Abspielen,
    start: SpielerStart,
) {
    val navigator = handyNavigator()
    val destination =
        remember(ziel, start) {
            Destination.Playback(
                itemId = ziel.id,
                positionMs = start.positionMs,
                shuffle = ziel.zufall,
                maxBitrate = start.limit,
                forceTranscoding = ziel.transkodieren,
                backend = ziel.backend,
            )
        }
    StreamSpieler(destination) { navigator.spielerSchliessen(ziel) }
}

/**
 * Streaming player on Wholphin's PlaybackViewModel for [destination] (a single item,
 * `Destination.Playback`, or a queue, `Destination.PlaybackList`). Shared by HandySpieler and
 * HandySpielerListe.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun StreamSpieler(
    destination: Destination,
    schliessen: () -> Unit,
) {
    val viewModel =
        hiltViewModel<PlaybackViewModel, PlaybackViewModel.Factory>(
            creationCallback = { it.create(destination) },
        )

    // Wholphin's ViewModel leaves the player via NavigationManager.goBack() (end without a next
    // episode, stop from another Jellyfin client, return to the app after it was in the
    // background). On the phone that stack is not shown; the player puts its destination there
    // and closes as soon as it is gone.
    val navigationManager = viewModel.navigationManager
    DisposableEffect(destination) {
        navigationManager.backStack.add(destination)
        onDispose { navigationManager.backStack.remove(destination) }
    }
    LaunchedEffect(destination) {
        var warOben = false
        snapshotFlow { navigationManager.backStack.lastOrNull() == destination }.collect { oben ->
            if (oben) {
                warOben = true
            } else if (warOben) {
                schliessen()
            }
        }
    }
    // As on the TV: leaving the app stops playback and reports the position. While the player is
    // still being created, release() alone does nothing (Wholphin's ViewModel has no player yet)
    // and the start would continue in the background; so the ViewModel's running work is
    // cancelled first. The page is closed anyway (HandySpieler), so the ViewModel is not used again.
    LifecycleStartEffect(destination) {
        onStopOrDispose {
            if (viewModel.state.value.loading != LoadingState.Success) {
                viewModel.viewModelScope.coroutineContext.cancelChildren()
            }
            viewModel.release()
        }
    }

    val state by viewModel.state.collectAsState()
    when (val laden = state.loading) {
        is LoadingState.Error -> {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                HandyFehler(
                    stringResource(R.string.handy_player_error),
                    onNochmal = null,
                    detail = laden.localizedMessage.takeIf { it.isNotBlank() },
                )
                ZurueckKnopf(schliessen, Modifier.align(Alignment.TopStart))
            }
        }

        LoadingState.Pending, LoadingState.Loading -> {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
                ZurueckKnopf(schliessen, Modifier.align(Alignment.TopStart))
            }
        }

        LoadingState.Success -> {
            val instanz by viewModel.currentPlayer.collectAsState()
            instanz?.let { SpielerInhalt(it, viewModel, state, schliessen) }
        }
    }
}

@Composable
internal fun ZurueckKnopf(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(onClick = onClick, modifier = modifier) {
        Icon(
            Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = stringResource(R.string.handy_back),
            tint = Color.White,
        )
    }
}

/** Which track menu is open. */
private enum class Menue { TON, UNTERTITEL }

/**
 * What the controls show. Filled from Wholphin's PlaybackState (streaming) or by the offline
 * player (step 2.7), so both share the same controls.
 */
internal data class SpielerAnzeige(
    val titel: String,
    val untertitel: String?,
    val tonSpuren: List<SimpleMediaStream>,
    val tonGewaehlt: Int?,
    val utSpuren: List<SimpleMediaStream>,
    val utGewaehlt: Int?,
    val hatNaechste: Boolean,
    val hatVorherige: Boolean = false,
)

@Composable
private fun spielerAnzeige(state: PlaybackState): SpielerAnzeige {
    val item = state.currentPlayback?.item
    return SpielerAnzeige(
        titel = item?.let { titelZeile(it) } ?: "",
        untertitel = item?.let { untertitelZeile(it) },
        tonSpuren = state.currentMediaInfo.audioStreams,
        tonGewaehlt = state.currentPlayback?.audioIndex,
        utSpuren = state.currentMediaInfo.subtitleStreams,
        utGewaehlt = state.currentPlayback?.subtitleIndex,
        hatNaechste = state.hasNext,
        hatVorherige = state.hasPrevious,
    )
}

/** Which sheet of the streaming player is open. */
private enum class SpielerBlatt { MEHR, KAPITEL, WARTESCHLANGE, INFO }

@OptIn(UnstableApi::class)
@Composable
private fun SpielerInhalt(
    instanz: PlayerInstance,
    viewModel: PlaybackViewModel,
    state: PlaybackState,
    onSchliessen: () -> Unit,
) {
    val player = instanz.player
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    LaunchedEffect(density) { viewModel.updateDensity(density) }
    LaunchedEffect(state.currentPlayback?.subtitleDelay) {
        (player as? MpvPlayer)?.subtitleDelay = state.currentPlayback?.subtitleDelay ?: Duration.ZERO
    }
    val quer = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    val prefs = viewModel.preferences.appPreferences
    val wiedergabe = prefs.playbackPreferences
    val spruenge =
        remember(wiedergabe) {
            spielerSpruenge(wiedergabe.skipForwardMs, wiedergabe.skipBackMs, wiedergabe.skipBackOnResumeSeconds)
        }

    // Speed and scale as on the TV (PlaybackPage): per player session, not saved.
    var geschwindigkeit by remember { mutableFloatStateOf(1f) }
    val geschwindigkeitErlaubt = geschwindigkeitMoeglich(instanz.backend, state.currentPlayback?.audioDecoder)
    LaunchedEffect(player, geschwindigkeit) { player.setPlaybackSpeed(geschwindigkeit) }
    var skalierung by remember(instanz.backend) { mutableStateOf(startSkalierung(instanz.backend, wiedergabe.globalContentScale)) }
    val skalierbar = skalierungWaehlbar(instanz.backend)

    var blatt by remember { mutableStateOf<SpielerBlatt?>(null) }
    var verzoegerungOffen by remember { mutableStateOf(false) }
    val suche by viewModel.subtitleSearchState.collectAsState()
    val nutzer by viewModel.currentUserDto.collectAsState()
    val darfUntertitelLaden = nutzer?.policy?.let { it.isAdministrator || it.enableSubtitleManagement } == true
    val kapitel = state.currentMediaInfo.chapters
    val kapitelMs = remember(kapitel) { kapitel.map { it.position.inWholeMilliseconds } }

    BackHandler(state.nextUp != null && player.isPlaying) {
        scope.launch { viewModel.cancelUpNextEpisode() }
    }
    BackHandler(verzoegerungOffen) { verzoegerungOffen = false }

    SpielerFlaeche(
        instanz = instanz,
        anzeige = spielerAnzeige(state),
        onTon = { viewModel.changeAudioStream(it) },
        onUntertitel = { viewModel.changeSubtitleStream(it) },
        onNaechste = { viewModel.playNextUp() },
        onZurueck = onSchliessen,
        onInteraktion = { viewModel.reportInteraction() },
        untertitel = { sichtbar, angehoben ->
            Untertitel(
                instanz = instanz,
                prefs = prefs,
                cues = state.subtitleCues,
                hdr = state.currentMediaInfo.videoStream?.hdr == true,
                aktiv = state.currentPlayback?.subtitleIndexEnabled == true,
                sichtbar = sichtbar,
                angehoben = angehoben,
            )
        },
        spruenge = spruenge,
        skalierung = skalierung,
        onSkalierung = if (skalierbar) ({ skalierung = it }) else null,
        onMehr = { blatt = SpielerBlatt.MEHR },
        festhalten = blatt != null || suche.status != SubtitleSearchStatus.Inactive,
        verbergen = verzoegerungOffen,
        onVorherige = {
            when (zurueckWahl(player.currentPosition, player.maxSeekToPreviousPosition, state.hasPrevious)) {
                ZurueckWahl.VORHERIGE -> viewModel.playPrevious()
                ZurueckWahl.NEUSTART -> player.seekTo(0)
            }
        },
        onWarteschlange = if (state.playlist.items.size > 1) ({ blatt = SpielerBlatt.WARTESCHLANGE }) else null,
        kapitel = kapitelMs,
        vorschau = { position ->
            SuchVorschau(position, state.currentMediaInfo.trickPlayInfo, viewModel::getTrickplayUrl)
        },
    ) { sichtbar ->
        // "Skip intro" etc. Without touching it disappears after the set time (default 5 s); while the controls are
        // shown it stays reachable as long as the segment runs.
        val segment = state.currentSegment
        if (segment != null && state.nextUp == null && (!segment.interacted || sichtbar)) {
            SegmentKnopf(
                segment = segment,
                anzeigeDauer = SegmentButtonTimeout.duration(wiedergabe),
                onUeberspringen = { viewModel.updateSegment(segment.segment.id, false) },
                onZeitAbgelaufen = { viewModel.updateSegment(segment.segment.id, true) },
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(end = 16.dp, bottom = if (sichtbar) 136.dp else 24.dp),
            )
        }

        state.nextUp?.let { naechste ->
            NaechsteFolge(
                naechste = naechste,
                viewModel = viewModel,
                onAbbrechen = {
                    if (player.isPlaying) {
                        scope.launch { viewModel.cancelUpNextEpisode() }
                    } else {
                        onSchliessen()
                    }
                },
                modifier =
                    Modifier
                        .align(if (quer) Alignment.BottomEnd else Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(16.dp),
            )
        }

        if (verzoegerungOffen) {
            UntertitelVerzoegerungLeiste(
                verzoegerung = state.currentPlayback?.subtitleDelay ?: Duration.ZERO,
                onAendern = {
                    viewModel.updateSubtitleDelay(it)
                    viewModel.reportInteraction()
                },
                onSchliessen = { verzoegerungOffen = false },
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(12.dp),
            )
        }
    }

    when (blatt) {
        SpielerBlatt.MEHR -> {
            SpielerMehrBlatt(
                eintraege =
                    MehrEintraege(
                        geschwindigkeit = geschwindigkeit,
                        geschwindigkeitMoeglich = geschwindigkeitErlaubt,
                        onGeschwindigkeit = { geschwindigkeit = it },
                        skalierung = skalierung.takeIf { skalierbar },
                        onSkalierung = { skalierung = it },
                        verzoegerung = (state.currentPlayback?.subtitleDelay ?: Duration.ZERO).takeIf { player is MpvPlayer },
                        onVerzoegerung = { verzoegerungOffen = true },
                        bitrate = bitrateWahlAus(state.maxBitrate),
                        onBitrate = { viewModel.changeMaxBitrate(bitrateZumSenden(it)) },
                        untertitelSuche = darfUntertitelLaden,
                        onUntertitelSuche = { viewModel.searchForSubtitles() },
                        kapitelAnzahl = kapitel.size,
                        onKapitel = { blatt = SpielerBlatt.KAPITEL },
                        onInfo = { blatt = SpielerBlatt.INFO },
                    ),
                onSchliessen = {
                    // Entries that open another sheet call this first and then set their sheet
                    if (blatt == SpielerBlatt.MEHR) blatt = null
                    viewModel.reportInteraction()
                },
            )
        }

        SpielerBlatt.KAPITEL -> {
            KapitelBlatt(
                kapitel = kapitel,
                positionMs = player.currentPosition,
                onWahl = { player.seekTo(it.position.inWholeMilliseconds) },
                onSchliessen = { blatt = null },
            )
        }

        SpielerBlatt.WARTESCHLANGE -> {
            WarteschlangeBlatt(
                eintraege = state.playlist.items,
                aktuell = state.playlistIndex,
                onWahl = {
                    viewModel.reportInteraction()
                    viewModel.playItemInPlaylist(it)
                },
                onSchliessen = { blatt = null },
            )
        }

        SpielerBlatt.INFO -> {
            WiedergabeInfoBlatt(
                wiedergabe = state.currentPlayback,
                analyse = state.analyticsState,
                maxBitrate = state.maxBitrate,
                onSchliessen = { blatt = null },
            )
        }

        null -> {}
    }

    // Subtitle search: playback pauses while it is open and continues afterwards (as on the TV)
    if (suche.status != SubtitleSearchStatus.Inactive) {
        val liefVorher = remember { player.isPlaying }
        LaunchedEffect(Unit) { player.pause() }
        UntertitelSucheBlatt(
            status = suche.status,
            sprache = suche.language,
            onSuchen = { viewModel.searchForSubtitles(it) },
            onLaden = { viewModel.downloadAndSwitchSubtitles(it.id, liefVorher) },
            onSchliessen = {
                if (liefVorher) player.play()
                viewModel.cancelSubtitleSearch()
            },
        )
    }
}

/**
 * The player surface with gestures and controls, shared by streaming and offline playback.
 * [untertitel] draws the subtitles over the picture; [ueberlagerung] adds buttons on top (skip
 * intro, next episode), it gets whether the controls are shown.
 *
 * [skalierung]: picture scale, null = the backend's default; [onSkalierung] enables pinch to
 * fill/fit. [onMehr] shows the "more" button. [festhalten]: a sheet is open, the controls do not
 * hide. [verbergen]: the controls are hidden (e.g. while the subtitle delay panel is open).
 * [onVorherige]/[onWarteschlange]: queue buttons. [kapitel]: chapter starts in ms for marks on the
 * time bar. [vorschau]: drawn above the time bar while it is dragged.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun SpielerFlaeche(
    instanz: PlayerInstance,
    anzeige: SpielerAnzeige,
    onTon: (Int) -> Unit,
    onUntertitel: (Int) -> Unit,
    onNaechste: () -> Unit,
    onZurueck: () -> Unit,
    onInteraktion: () -> Unit,
    untertitel: @Composable (sichtbar: Boolean, angehoben: Boolean) -> Unit,
    spruenge: SpielerSpruenge = SpielerSpruenge.STANDARD,
    skalierung: ContentScale? = null,
    onSkalierung: ((ContentScale) -> Unit)? = null,
    onMehr: (() -> Unit)? = null,
    festhalten: Boolean = false,
    verbergen: Boolean = false,
    onVorherige: () -> Unit = {},
    onWarteschlange: (() -> Unit)? = null,
    kapitel: List<Long> = emptyList(),
    vorschau: @Composable (positionMs: Long) -> Unit = { SuchVorschau(it, null, null) },
    ueberlagerung: @Composable BoxScope.(steuerungSichtbar: Boolean) -> Unit = {},
) {
    val player = instanz.player
    // Pop-out window (PopOut.kt): only the picture and subtitles are shown in it
    PopOutMoeglich(player)
    val popOut = PopOut.imFenster
    val quer = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    val vollbild = vollbildImQuerformat(quer)

    val presentationState = rememberPresentationState(player, false)
    // MPV scales the picture itself (as in Wholphin's PlaybackPage)
    val bildSkalierung =
        skalierung ?: if (instanz.backend == PlayerBackend.MPV) ContentScale.FillBounds else ContentScale.Fit
    val spielerZustand by rememberPlayerState(player)
    val playPause = rememberPlayPauseButtonState(player)
    var puffert by remember { mutableStateOf(false) }
    LaunchedEffect(spielerZustand) {
        // Short buffering should not make the spinner flash
        if (spielerZustand == PlayerState.BUFFERING) {
            delay(250)
            puffert = true
        } else {
            puffert = false
        }
    }

    var sichtbar by remember { mutableStateOf(true) }
    var beruehrt by remember { mutableIntStateOf(0) }
    var menue by remember { mutableStateOf<Menue?>(null) }
    var ziehen by remember { mutableStateOf<Float?>(null) }
    val interaktion = {
        beruehrt++
        onInteraktion()
    }
    LaunchedEffect(sichtbar, beruehrt, playPause.showPlay, menue, ziehen, festhalten) {
        if (sichtbar && !playPause.showPlay && menue == null && ziehen == null && !festhalten) {
            delay(AUSBLENDEN_NACH)
            sichtbar = false
        }
    }

    var position by remember { mutableLongStateOf(player.currentPosition.coerceAtLeast(0)) }
    var dauer by remember { mutableLongStateOf(player.duration.coerceAtLeast(0)) }
    LaunchedEffect(player, sichtbar) {
        while (sichtbar) {
            position = player.currentPosition.coerceAtLeast(0)
            dauer = player.duration.coerceAtLeast(0)
            delay(500)
        }
    }
    val aktuelleSkalierung by rememberUpdatedState(bildSkalierung)
    val skalierungAendern by rememberUpdatedState(onSkalierung)

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(player, spruenge) {
                detectTapGestures(
                    onTap = {
                        sichtbar = !sichtbar
                        interaktion()
                    },
                    onDoubleTap = { punkt ->
                        if (punkt.x < size.width / 2) player.seekBack(spruenge.zurueck) else player.seekForward(spruenge.vor)
                        position = player.currentPosition.coerceAtLeast(0)
                        interaktion()
                    },
                )
            }.pointerInput(Unit) {
                // Pinch: spread = fill the screen, pinch = fit (only where the scale can change)
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var faktor = 1f
                    do {
                        val ereignis = awaitPointerEvent()
                        if (skalierungAendern != null && ereignis.changes.count { it.pressed } >= 2) {
                            faktor *= ereignis.calculateZoom()
                            ereignis.changes.forEach { it.consume() }
                        }
                    } while (ereignis.changes.any { it.pressed })
                    skalierungNachZoom(faktor, aktuelleSkalierung)?.let { neu ->
                        skalierungAendern?.invoke(neu)
                        interaktion()
                    }
                }
            },
    ) {
        // Picture and subtitles share the area of the video (letterboxed in portrait)
        Box(
            Modifier
                .align(Alignment.Center)
                .resizeWithContentScale(bildSkalierung, presentationState.videoSizeDp),
        ) {
            PlayerSurface(
                player = player,
                surfaceType = SURFACE_TYPE_SURFACE_VIEW,
                modifier = Modifier.fillMaxSize(),
            )
            if (presentationState.coverSurface) {
                Box(Modifier.matchParentSize().background(Color.Black))
            }
            // In landscape the picture fills the height; lift the subtitles above the time bar
            // while the controls are shown.
            untertitel(!presentationState.coverSurface, quer && sichtbar && !verbergen && !popOut)
        }

        if (presentationState.coverSurface || (puffert && (!sichtbar || verbergen))) {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        }

        AnimatedVisibility(
            visible = sichtbar && !verbergen && !popOut,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Steuerung(
                player = player,
                anzeige = anzeige,
                zeigePlay = playPause.showPlay,
                puffert = puffert,
                position = ziehen?.let { (it * dauer).toLong() } ?: position,
                dauer = dauer,
                quer = quer,
                spruenge = spruenge,
                ziehenAnteil = ziehen,
                kapitel = kapitel,
                vorschau = vorschau,
                onVollbild = vollbild,
                menue = menue,
                onMenue = {
                    menue = it
                    interaktion()
                },
                onMehr =
                    onMehr?.let { mehr ->
                        {
                            mehr()
                            interaktion()
                        }
                    },
                onPlayPause = {
                    val warPausiert = playPause.showPlay
                    playPause.onClick()
                    // As on the TV: optionally jump back a little when playback resumes
                    if (warPausiert && player.playbackState != Player.STATE_ENDED) {
                        spruenge.beimFortsetzen?.let { player.seekBack(it) }
                    }
                    interaktion()
                },
                onSprung = { vor ->
                    if (vor) player.seekForward(spruenge.vor) else player.seekBack(spruenge.zurueck)
                    position = player.currentPosition.coerceAtLeast(0)
                    interaktion()
                },
                onZiehen = {
                    ziehen = it
                    interaktion()
                },
                onZiehenFertig = {
                    ziehen?.let { anteil ->
                        val ziel = (anteil * dauer).toLong()
                        player.seekTo(ziel)
                        position = ziel
                    }
                    ziehen = null
                    interaktion()
                },
                onTon = onTon,
                onUntertitel = onUntertitel,
                onNaechste = {
                    onNaechste()
                    interaktion()
                },
                onVorherige = {
                    onVorherige()
                    interaktion()
                },
                onWarteschlange =
                    onWarteschlange?.let { liste ->
                        {
                            liste()
                            interaktion()
                        }
                    },
                onZurueck = onZurueck,
            )
        }

        // In the pop-out window the overlay stays composed (next-up countdown, segment timer) but
        // is not drawn.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (popOut) 0f else 1f }) {
            ueberlagerung(sichtbar && !verbergen && !popOut)
        }
    }
}

/**
 * Landscape: hide status and navigation bar (swipe brings them back for a moment). Returns what
 * the full-screen button does: it turns the screen to landscape (true) or portrait (false).
 */
@Composable
private fun vollbildImQuerformat(quer: Boolean): (Boolean) -> Unit {
    val activity = LocalActivity.current
    val view = LocalView.current
    DisposableEffect(quer, activity) {
        val window = activity?.window
        val steuerung = window?.let { WindowCompat.getInsetsController(it, view) }
        steuerung?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (quer) {
            steuerung?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            steuerung?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { steuerung?.show(WindowInsetsCompat.Type.systemBars()) }
    }
    // The full-screen button fixes the orientation; leaving the player gives it back.
    val vorher = remember(activity) { activity?.requestedOrientation }
    DisposableEffect(activity) {
        onDispose {
            if (vorher != null) activity?.requestedOrientation = vorher
        }
    }
    // Fixed orientation after the button (true = landscape), null = the sensor decides. Once the
    // phone is actually held that way, rotation is given back to the sensor, so turning the phone
    // works again (review finding K8; before, "leave full screen" locked portrait until the
    // player closed). With auto-rotate off in the system the fixed orientation stays.
    var erzwungen by remember { mutableStateOf<Boolean?>(null) }
    val context = LocalContext.current
    DisposableEffect(erzwungen, activity) {
        val ziel = erzwungen
        val lauscher =
            object : OrientationEventListener(context) {
                override fun onOrientationChanged(grad: Int) {
                    if (ziel == null || !gehaltenWie(grad, ziel) || !autoDrehenAn(context)) return
                    activity?.requestedOrientation = vorher ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    erzwungen = null
                }
            }
        if (ziel != null && lauscher.canDetectOrientation()) lauscher.enable()
        onDispose { lauscher.disable() }
    }
    return { querGewuenscht ->
        activity?.requestedOrientation =
            if (querGewuenscht) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }
        erzwungen = querGewuenscht
    }
}

/** true if the system's auto-rotate is on. */
private fun autoDrehenAn(context: Context): Boolean =
    Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1

/**
 * true if the phone is held in landscape ([quer]) or portrait, from the angle of
 * [OrientationEventListener] (0 = upright, 90/270 = on its side). Angles near the diagonal count
 * as neither, so a phone held at a slant does not flip back and forth.
 */
internal fun gehaltenWie(
    grad: Int,
    quer: Boolean,
): Boolean {
    if (grad < 0) return false
    val g = grad % 360
    return if (quer) {
        g in 60..120 || g in 240..300
    } else {
        g <= 30 || g >= 330 || g in 150..210
    }
}

@Composable
private fun Steuerung(
    player: Player,
    anzeige: SpielerAnzeige,
    zeigePlay: Boolean,
    puffert: Boolean,
    position: Long,
    dauer: Long,
    quer: Boolean,
    spruenge: SpielerSpruenge,
    ziehenAnteil: Float?,
    kapitel: List<Long>,
    vorschau: @Composable (positionMs: Long) -> Unit,
    menue: Menue?,
    onMenue: (Menue?) -> Unit,
    onMehr: (() -> Unit)?,
    onPlayPause: () -> Unit,
    onSprung: (Boolean) -> Unit,
    onZiehen: (Float) -> Unit,
    onZiehenFertig: () -> Unit,
    onTon: (Int) -> Unit,
    onUntertitel: (Int) -> Unit,
    onNaechste: () -> Unit,
    onVorherige: () -> Unit,
    onWarteschlange: (() -> Unit)?,
    onZurueck: () -> Unit,
    onVollbild: (Boolean) -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        // Dark only behind the bars at the top and bottom, so the picture stays clear.
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(120.dp)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent))),
        )
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(160.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f)))),
        )
    Box(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        // Top: back, title, audio track, subtitles, more. Rarely used things are in "more".
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.align(Alignment.TopStart).fillMaxWidth().padding(4.dp),
        ) {
            ZurueckKnopf(onZurueck)
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(
                    anzeige.titel,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                anzeige.untertitel?.let {
                    Text(
                        it,
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (anzeige.tonSpuren.isNotEmpty()) {
                SpurMenue(
                    symbol = R.drawable.handy_audiotrack,
                    beschreibung = stringResource(R.string.handy_audio_track),
                    offen = menue == Menue.TON,
                    onOffen = { onMenue(if (it) Menue.TON else null) },
                    spuren = anzeige.tonSpuren,
                    gewaehlt = anzeige.tonGewaehlt,
                    mitAus = false,
                    onWahl = onTon,
                )
            }
            if (anzeige.utSpuren.isNotEmpty()) {
                SpurMenue(
                    symbol = R.drawable.handy_subtitles,
                    beschreibung = stringResource(R.string.handy_subtitles),
                    offen = menue == Menue.UNTERTITEL,
                    onOffen = { onMenue(if (it) Menue.UNTERTITEL else null) },
                    spuren = anzeige.utSpuren,
                    gewaehlt = anzeige.utGewaehlt,
                    mitAus = true,
                    onWahl = onUntertitel,
                )
            }
            onMehr?.let { mehr ->
                IconButton(onClick = mehr) {
                    Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.handy_player_more), tint = Color.White)
                }
            }
        }

        // Bottom (ChiliFin, Henrik 2026-12-07): times, a thin time bar, below it on the left
        // previous, back, play/pause, forward, next, on the right queue and full screen. Nothing
        // sits in the middle of the picture, as on the PC and the TV.
        val mitListe = anzeige.hatVorherige || anzeige.hatNaechste
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 24.dp, bottom = 4.dp),
        ) {
            if (ziehenAnteil != null) {
                Box(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                    Box(Modifier.offsetByPercent(ziehenAnteil.coerceIn(0f, 1f))) { vorschau(position) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text(zeitText(position), color = Color.White, style = MaterialTheme.typography.labelMedium)
                Text(
                    " / ${zeitText(dauer)}",
                    color = Color.White.copy(alpha = 0.6f),
                    style = MaterialTheme.typography.labelMedium,
                )
                Box(Modifier.weight(1f))
                Text(
                    "-" + zeitText((dauer - position).coerceAtLeast(0)),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            Zeitleiste(
                anteil = if (dauer > 0) (position.toFloat() / dauer).coerceIn(0f, 1f) else 0f,
                marken = remember(kapitel, dauer) { kapitelAnteile(kapitel, dauer) },
                aktiv = dauer > 0 && player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM),
                onZiehen = onZiehen,
                onZiehenFertig = onZiehenFertig,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (mitListe) {
                    ListenKnopf(
                        symbol = R.drawable.baseline_skip_previous_24,
                        beschreibung = stringResource(R.string.handy_player_previous),
                        aktiv = anzeige.hatVorherige,
                        onClick = onVorherige,
                    )
                }
                SprungKnopf(vor = false, sprung = spruenge.zurueck, onClick = { onSprung(false) })
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    if (puffert) {
                        CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 2.5.dp)
                    } else {
                        IconButton(onClick = onPlayPause, modifier = Modifier.size(48.dp)) {
                            Icon(
                                painterResource(if (zeigePlay) R.drawable.baseline_play_arrow_24 else R.drawable.baseline_pause_24),
                                contentDescription = stringResource(R.string.handy_play_pause),
                                tint = Color.White,
                                modifier = Modifier.size(34.dp),
                            )
                        }
                    }
                }
                SprungKnopf(vor = true, sprung = spruenge.vor, onClick = { onSprung(true) })
                if (mitListe) {
                    ListenKnopf(
                        symbol = R.drawable.baseline_skip_next_24,
                        beschreibung = stringResource(R.string.handy_player_next),
                        aktiv = anzeige.hatNaechste,
                        onClick = onNaechste,
                    )
                }
                Box(Modifier.weight(1f))
                onWarteschlange?.let { liste ->
                    IconButton(onClick = liste) {
                        Icon(
                            Icons.AutoMirrored.Filled.List,
                            contentDescription = stringResource(R.string.handy_player_queue),
                            tint = Color.White,
                        )
                    }
                }
                IconButton(
                    onClick = { onVollbild(!quer) },
                ) {
                    Icon(
                        painterResource(if (quer) R.drawable.handy_fullscreen_exit else R.drawable.handy_fullscreen),
                        contentDescription = stringResource(if (quer) R.string.handy_fullscreen_exit else R.string.handy_fullscreen),
                        tint = Color.White,
                    )
                }
            }
        }
    }
    }
}

/** Time bar: thin slider (HandySchmalerRegler) with small gaps where chapters start. */
@Composable
private fun Zeitleiste(
    anteil: Float,
    marken: List<Float>,
    aktiv: Boolean,
    onZiehen: (Float) -> Unit,
    onZiehenFertig: () -> Unit,
) {
    HandySchmalerRegler(
        anteil = anteil,
        onZiehen = onZiehen,
        onZiehenFertig = onZiehenFertig,
        farbe = MaterialTheme.colorScheme.primary,
        aktiv = aktiv,
        marken = marken,
        beschriftung = stringResource(R.string.handy_seek_bar),
    )
}

/** Previous/next item of the queue. */
@Composable
private fun ListenKnopf(
    @DrawableRes symbol: Int,
    beschreibung: String,
    aktiv: Boolean,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = aktiv, modifier = Modifier.size(44.dp)) {
        Icon(
            painterResource(symbol),
            contentDescription = beschreibung,
            tint = Color.White.copy(alpha = if (aktiv) 1f else 0.35f),
            modifier = Modifier.size(26.dp),
        )
    }
}

/** Round arrow with the skip amount in seconds in it; mirrored for forward. */
@Composable
private fun SprungKnopf(
    vor: Boolean,
    sprung: Duration,
    onClick: () -> Unit,
) {
    val zahl = sprungZahl(sprung)
    IconButton(onClick = onClick, modifier = Modifier.size(44.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painterResource(R.drawable.handy_replay),
                contentDescription =
                    stringResource(if (vor) R.string.handy_player_seek_forward else R.string.handy_player_seek_back, zahl),
                tint = Color.White,
                modifier = Modifier.size(32.dp).scale(scaleX = if (vor) -1f else 1f, scaleY = 1f),
            )
            Text(
                zahl.toString(),
                color = Color.White,
                fontSize = if (zahl >= 100) 7.sp else 8.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun SpurMenue(
    @DrawableRes symbol: Int,
    beschreibung: String,
    offen: Boolean,
    onOffen: (Boolean) -> Unit,
    spuren: List<SimpleMediaStream>,
    gewaehlt: Int?,
    mitAus: Boolean,
    onWahl: (Int) -> Unit,
) {
    Box {
        IconButton(onClick = { onOffen(true) }) {
            Icon(painterResource(symbol), contentDescription = beschreibung, tint = Color.White)
        }
        DropdownMenu(expanded = offen, onDismissRequest = { onOffen(false) }) {
            Text(
                beschreibung,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (mitAus) {
                SpurEintrag(
                    text = stringResource(R.string.handy_subtitles_off),
                    zusatz = null,
                    aktiv = gewaehlt == null || gewaehlt < 0,
                ) {
                    onOffen(false)
                    onWahl(TrackIndex.DISABLED)
                }
            }
            spuren.forEach { spur ->
                SpurEintrag(
                    text = spur.displayTitle,
                    zusatz = spur.streamTitle?.takeIf { it != spur.displayTitle },
                    aktiv = gewaehlt == spur.index,
                ) {
                    onOffen(false)
                    onWahl(spur.index)
                }
            }
        }
    }
}

@Composable
private fun SpurEintrag(
    text: String,
    zusatz: String?,
    aktiv: Boolean,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Column {
                Text(text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                zusatz?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        leadingIcon = {
            if (aktiv) {
                Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            } else {
                Box(Modifier.size(24.dp))
            }
        },
        onClick = onClick,
        modifier = Modifier.widthIn(min = 200.dp, max = 360.dp),
    )
}

@Composable
private fun SegmentKnopf(
    segment: MediaSegmentState,
    anzeigeDauer: Duration,
    onUeberspringen: () -> Unit,
    onZeitAbgelaufen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!segment.interacted) {
        LaunchedEffect(segment.segment.id) {
            delay(anzeigeDauer)
            onZeitAbgelaufen()
        }
    }
    val text =
        when (segment.segment.type) {
            MediaSegmentType.INTRO -> R.string.handy_skip_intro
            MediaSegmentType.OUTRO -> R.string.handy_skip_credits
            MediaSegmentType.RECAP -> R.string.handy_skip_recap
            MediaSegmentType.PREVIEW -> R.string.handy_skip_preview
            MediaSegmentType.COMMERCIAL -> R.string.handy_skip_commercial
            MediaSegmentType.UNKNOWN -> R.string.handy_skip_intro
        }
    Button(onClick = onUeberspringen, modifier = modifier) {
        Text(stringResource(text), fontWeight = FontWeight.SemiBold)
    }
}

/** Card "Next episode" at the end of an episode, with Wholphin's auto-play countdown. */
@Composable
private fun NaechsteFolge(
    naechste: BaseItem,
    viewModel: PlaybackViewModel,
    onAbbrechen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val prefs = viewModel.preferences.appPreferences.playbackPreferences
    val start = remember(naechste.id) { viewModel.nextUpStart() }
    val fragen = start == StillWatching.NextUpStart.ASK
    var autoStart by remember(naechste.id) { mutableStateOf(start == StillWatching.NextUpStart.AUTO_PLAY) }
    var rest by remember(naechste.id) { mutableLongStateOf(prefs.autoPlayNextDelaySeconds) }
    if (autoStart) {
        LaunchedEffect(naechste.id) {
            while (rest > 0) {
                delay(1.seconds)
                rest--
            }
            if (autoStart) viewModel.playNextUpAutomatically()
        }
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.widthIn(max = 420.dp).fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = breitesBild(naechste, 320),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier =
                        Modifier
                            .width(128.dp)
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(if (fragen) R.string.still_watching else R.string.handy_next_episode),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        folgenTitel(naechste),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (autoStart && rest > 0) {
                        Text(
                            stringResource(R.string.handy_next_episode_in, rest.toInt()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = {
                    autoStart = false
                    onAbbrechen()
                }) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.handy_cancel))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
                TextButton(onClick = {
                    autoStart = false
                    onAbbrechen()
                }) { Text(stringResource(R.string.handy_cancel)) }
                Button(onClick = {
                    autoStart = false
                    viewModel.reportInteraction()
                    viewModel.playNextUp()
                }) { Text(stringResource(if (fragen) R.string.still_watching_continue else R.string.handy_play_now)) }
            }
        }
    }
}

/**
 * Subtitles drawn by Media3 (and libass), styled with Wholphin's subtitle settings. [cues] are the
 * current subtitle lines, [aktiv] whether a subtitle track is chosen.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun Untertitel(
    instanz: PlayerInstance,
    prefs: AppPreferences,
    cues: List<Cue>,
    hdr: Boolean,
    aktiv: Boolean,
    sichtbar: Boolean,
    angehoben: Boolean,
) {
    val density = LocalDensity.current
    val abstandUnten by animateDpAsState(if (angehoben) 128.dp else 0.dp)
    val einstellungen =
        remember(prefs, hdr) {
            val oberflaeche = prefs.interfacePreferences
            if (oberflaeche.subtitlesPreferences.useSeparateHdr && hdr) {
                oberflaeche.hdrSubtitlesPreferences
            } else {
                oberflaeche.subtitlesPreferences
            }
        }
    val bildDeckkraft = remember(einstellungen) { einstellungen.imageSubtitleOpacity / 100f }
    val bildUntertitel = remember(cues) { cues.firstOrNull()?.bitmap != null }
    var anzahl by remember(density) { mutableIntStateOf(0) }
    val zeigen = sichtbar && aktiv
    var angewendet by remember { mutableStateOf(einstellungen) }
    AndroidView(
        factory = { context ->
            SubtitleView(context).apply {
                einstellungen.applyTo(this)
                instanz.assHandler?.let { assHandler ->
                    if (prefs.playbackPreferences.overrides.assPlaybackMode == AssPlaybackMode.ASS_LIBASS) {
                        addView(
                            AssSubtitleView(context, assHandler).apply {
                                layoutParams =
                                    FrameLayout
                                        .LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                        ).apply { gravity = Gravity.CENTER }
                            },
                        )
                    }
                }
            }
        },
        update = { ansicht ->
            if (angewendet != einstellungen) {
                einstellungen.applyTo(ansicht)
                angewendet = einstellungen
            }
            ansicht.setCues(cues)
            if (cues.size > anzahl) {
                // Media3 creates a painter per cue, so the style is applied again for new cues
                Media3SubtitleOverride(einstellungen.calculateEdgeSize(density)).apply(ansicht)
                anzahl = cues.size
            }
            ansicht.children.firstOrNull { it is AssSubtitleView }?.let {
                val lp = it.layoutParams
                if (lp.width != ViewGroup.LayoutParams.MATCH_PARENT) {
                    it.layoutParams =
                        FrameLayout
                            .LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            ).apply { gravity = Gravity.CENTER }
                }
            }
        },
        onReset = { it.setCues(null) },
        modifier =
            Modifier
                .fillMaxSize()
                .padding(bottom = abstandUnten)
                .graphicsLayer {
                    alpha =
                        when {
                            !zeigen -> 0f
                            bildUntertitel -> bildDeckkraft
                            else -> 1f
                        }
                },
    )
}

/** Top line: the movie, or the series of an episode. */
private fun titelZeile(item: BaseItem): String = (if (item.type == BaseItemKind.EPISODE) item.data.seriesName else item.name) ?: ""

/** Second line for episodes: "S1 · E3 · Name". */
@Composable
private fun untertitelZeile(item: BaseItem): String? = if (item.type == BaseItemKind.EPISODE) folgenTitel(item) else null

@Composable
private fun folgenTitel(item: BaseItem): String = folgenTitelText(item)

/** "1:02:03" or "4:05". Negative values count as 0. */
fun zeitText(ms: Long): String {
    val sekunden = ms.coerceAtLeast(0) / 1000
    val h = sekunden / 3600
    val m = (sekunden % 3600) / 60
    val s = sekunden % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
}
