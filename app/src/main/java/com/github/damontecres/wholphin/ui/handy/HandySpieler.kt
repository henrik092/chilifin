package com.github.damontecres.wholphin.ui.handy

// chillfin: own file for the phone UI (phase 2), not from Wholphin.
// Player with touch controls (step 2.4). The playback itself is Wholphin's PlaybackViewModel,
// the same as on the TV (player creation, stream choice, audio/subtitle change, intro segments,
// next up, progress reports to the server). Only the page around it is new.

import com.github.damontecres.wholphin.ui.playback.EpisodeNextUp
import androidx.compose.foundation.Canvas
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.github.damontecres.wholphin.ui.playback.SegmentButtonTimeout
import com.github.damontecres.wholphin.ui.playback.StillWatching
import com.github.damontecres.wholphin.ui.playback.SubtitleSearchStatus
import com.github.damontecres.wholphin.ui.playback.cancelSubtitleSearch
import com.github.damontecres.wholphin.ui.playback.downloadAndSwitchSubtitles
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
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.Role
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.children
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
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
import app.chilifin.player.ChapterPolicy
import app.chilifin.player.PlayerPolicy
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.PlaylistItem
import com.github.damontecres.wholphin.mpv.MPVLib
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
import com.github.damontecres.wholphin.ui.playback.ResumeSkipBack
import com.github.damontecres.wholphin.ui.playback.playerKeyboard
import com.github.damontecres.wholphin.ui.playback.playerTaps
import com.github.damontecres.wholphin.ui.tryRequestFocus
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
import kotlinx.coroutines.flow.collectLatest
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
    // Park a pending start before handing lifecycle events over to StreamSpieler.
    // Without this, a start that was still loading went on in the background, with sound.
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val wert = start
        if (wert == null) {
            LifecycleEventEffect(Lifecycle.Event.ON_STOP) { navigator.parkVideo(ziel) }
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
                exact = ziel.exact,
                queueIds = ziel.queueIds,
                queueIndex = ziel.queueIndex,
            )
        }
    StreamSpieler(destination, ziel) { navigator.spielerSchliessen(ziel) }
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
    source: HandyZiel.SpielerZiel,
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
    val navigator = handyNavigator()
    val instanz by viewModel.currentPlayer.collectAsState()
    val nextUp = remember(viewModel) { EpisodeNextUp() }
    fun stopPlayer() {
        // A pending start has no player to release yet. Do not let it finish off screen.
        nextUp.dismiss()
        viewModel.viewModelScope.coroutineContext.cancelChildren()
        viewModel.release()
    }
    PhoneVideoLifecycle(instanz, offline = false) {
        val state = viewModel.state.value
        val player = viewModel.currentPlayer.value?.player
        val selection = state.playlist.items.getOrNull(state.playlistIndex)
        val current = state.currentPlayback?.item
        val switching = selection != null && selection.id != current?.id
        if (state.loading is LoadingState.Error || (!switching && player?.playbackState == Player.STATE_ENDED) ||
            navigationManager.backStack.lastOrNull() != destination
        ) {
            schliessen()
        } else {
            val item = selection?.item ?: current
            if (item == null || selection is PlaylistItem.Intro) {
                navigator.parkVideo(source)
            } else {
                val original = source as? HandyZiel.Abspielen
                val initial = (destination as? Destination.Playback)?.takeIf { it.itemId == item.id }
                val position = returnPosition(
                    when {
                        switching || player == null -> null
                        player !is MpvPlayer -> player.currentPosition
                        // MPV sets READY before loading and can still expose the previous file's clock.
                        player.isReleased || player.isLoading || player.currentMediaItem?.mediaId != item.id.toString() -> null
                        else -> MPVLib.getPropertyDouble("time-pos/full")?.let { (it * 1000).toLong() }
                    },
                    player?.playbackState == Player.STATE_READY,
                    state.requestedPositionMs ?: initial?.positionMs ?: 0L,
                )
                val order = state.playlist.items.filterIsInstance<PlaylistItem.Media>()
                val index = state.playlist.items.take(state.playlistIndex).count { it is PlaylistItem.Media }
                val target = HandyZiel.Abspielen(
                    item.id, position, neueNr(),
                    transkodieren = original?.transkodieren == true, backend = original?.backend, exact = true,
                    queueIds = when {
                        order.isEmpty() -> initial?.queueIds.orEmpty()
                        else -> order.map { it.id }
                    },
                    queueIndex = if (order.isEmpty()) initial?.queueIndex ?: 0 else index,
                )
                val title = listOfNotNull(item.data.seriesName, item.name).joinToString(" · ")
                navigator.parkVideo(source, target, title)
            }
        }
        stopPlayer()
    }
    DisposableEffect(viewModel) {
        viewModel.viewModelScope.launch { nextUp.observe(viewModel) }
        onDispose { stopPlayer() }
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
            instanz?.let { SpielerInhalt(it, viewModel, state, nextUp, schliessen) }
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
    /** Short name (language) of the chosen audio / subtitle track for the label; null = from the track list. */
    val tonName: String? = null,
    val utName: String? = null,
)

@Composable
private fun spielerAnzeige(state: PlaybackState): SpielerAnzeige {
    val item = state.currentPlayback?.item
    val streams = state.currentPlayback?.mediaSourceInfo?.mediaStreams
    val kurz = { index: Int? ->
        index?.takeIf { it >= 0 }?.let { i -> streams?.firstOrNull { it.index == i } }?.let { spurKurzName(it.language, it.title) }
    }
    return SpielerAnzeige(
        titel = item?.let { titelZeile(it) } ?: "",
        untertitel = item?.let { untertitelZeile(it) },
        tonSpuren = state.currentMediaInfo.audioStreams,
        tonGewaehlt = state.selectedAudio,
        utSpuren = state.currentMediaInfo.subtitleStreams,
        utGewaehlt = state.selectedSubtitle,
        hatNaechste = state.hasNext,
        hatVorherige = state.hasPrevious,
        tonName = kurz(state.selectedAudio),
        utName = kurz(state.selectedSubtitle),
    )
}

/** Which sheet of the streaming player is open. */
private enum class SpielerBlatt { MEHR, KAPITEL, WARTESCHLANGE, INFO }

/** The shortcut and the More sheet share one speed for the current player session. */
internal class SpielerTempo(
    val wert: Float,
    val erlaubt: Boolean,
    val onWahl: (Float) -> Unit,
)

@Composable
internal fun rememberSpielerTempo(
    player: Player,
    erlaubt: Boolean,
): SpielerTempo {
    var wert by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(player, wert) { player.setPlaybackSpeed(wert) }
    return remember(wert, erlaubt) {
        SpielerTempo(wert, erlaubt) { if (erlaubt) wert = it }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun SpielerInhalt(
    instanz: PlayerInstance,
    viewModel: PlaybackViewModel,
    state: PlaybackState,
    nextUp: EpisodeNextUp,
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
    val current by viewModel.livePreferences.collectAsState()
    val prefs = (current ?: viewModel.preferences).appPreferences
    val wiedergabe = prefs.playbackPreferences
    val spruenge =
        remember(wiedergabe) {
            spielerSpruenge(wiedergabe.skipForwardMs, wiedergabe.skipBackMs, wiedergabe.skipBackOnResumeSeconds)
        }

    // Speed and scale as on the TV (PlaybackPage): per player session, not saved.
    val tempo = rememberSpielerTempo(player, geschwindigkeitMoeglich(instanz.backend, state.currentPlayback?.audioDecoder))
    var skalierung by remember(instanz.backend) { mutableStateOf(startSkalierung(instanz.backend, wiedergabe.globalContentScale)) }
    val skalierbar = skalierungWaehlbar(instanz.backend)

    var blatt by remember { mutableStateOf<SpielerBlatt?>(null) }
    var verzoegerungOffen by remember { mutableStateOf(false) }
    val suche by viewModel.subtitleSearchState.collectAsState()
    val nutzer by viewModel.currentUserDto.collectAsState()
    val darfUntertitelLaden = nutzer?.policy?.let { it.isAdministrator || it.enableSubtitleManagement } == true
    val kapitel = state.currentMediaInfo.chapters
    val kapitelMs = remember(kapitel) { kapitel.map { it.position.inWholeMilliseconds } }

    BackHandler(verzoegerungOffen) { verzoegerungOffen = false }

    SpielerFlaeche(
        instanz = instanz,
        anzeige = spielerAnzeige(state),
        tempo = tempo,
        onTon = { viewModel.changeAudioStream(it) },
        onUntertitel = { viewModel.changeSubtitleStream(it) },
        onNaechste = { viewModel.playNextUp() },
        onSkipSegment = {
            state.offeredSegment?.let { viewModel.updateSegment(it.segment.id, false) }
        },
        onPreviousItem = { if (state.hasPrevious) viewModel.playPrevious() },
        onZurueck = onSchliessen,
        dismissCredits =
            if (state.nextUp != null && !state.endCard) {
                {
                    nextUp.dismiss()
                    scope.launch { viewModel.cancelUpNextEpisode() }
                }
            } else {
                null
            },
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
        segmentKnopf = { sichtbar ->
            // The button times out by itself and stays available with the controls during the segment.
            val segment = state.offeredSegment
            if (segment != null && state.nextUp == null && (!segment.interacted || sichtbar)) {
                SegmentKnopf(
                    segment = segment,
                    anzeigeDauer = SegmentButtonTimeout.duration(wiedergabe),
                    onUeberspringen = { viewModel.updateSegment(segment.segment.id, false) },
                    onZeitAbgelaufen = { viewModel.updateSegment(segment.segment.id, true) },
                )
            }
        },
    ) {
        val card by nextUp.card.collectAsState()
        card?.let {
            NaechsteFolge(
                card = it,
                viewModel = viewModel,
                onDismiss = nextUp::dismiss,
                onAbbrechen = {
                    nextUp.cancelCountdown()
                    if (!state.endCard) {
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
                        tempo = tempo,
                        skalierung = skalierung.takeIf { skalierbar },
                        onSkalierung = { skalierung = it },
                        verzoegerung = (state.currentPlayback?.subtitleDelay ?: Duration.ZERO).takeIf { player is MpvPlayer },
                        onVerzoegerung = { verzoegerungOffen = true },
                        bitrate = bitrateWahlAus(state.selectedBitrate),
                        onBitrate = { viewModel.changeMaxBitrate(bitrateZumSenden(it)) },
                        maxHeight = state.selectedHeight,
                        onMaxHeight = viewModel::changeMaxHeight,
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
 * [untertitel] draws the subtitles over the picture. [segmentKnopf] is placed alongside the
 * controls and gets their visibility. [ueberlagerung] adds overlays such as the next episode card.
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
    tempo: SpielerTempo,
    onTon: (Int) -> Unit,
    onUntertitel: (Int) -> Unit,
    onNaechste: () -> Unit,
    onZurueck: () -> Unit,
    onInteraktion: () -> Unit,
    untertitel: @Composable (sichtbar: Boolean, angehoben: Boolean) -> Unit,
    spruenge: SpielerSpruenge = SpielerSpruenge.STANDARD,
    shortcuts: String? = null,
    skalierung: ContentScale? = null,
    onSkalierung: ((ContentScale) -> Unit)? = null,
    onMehr: (() -> Unit)? = null,
    festhalten: Boolean = false,
    verbergen: Boolean = false,
    onVorherige: () -> Unit = {},
    onPreviousItem: () -> Unit = {},
    dismissCredits: (() -> Unit)? = null,
    onSkipSegment: () -> Unit = {},
    onWarteschlange: (() -> Unit)? = null,
    kapitel: List<Long> = emptyList(),
    vorschau: @Composable (positionMs: Long) -> Unit = { SuchVorschau(it, null, null) },
    segmentKnopf: (@Composable (steuerungSichtbar: Boolean) -> Unit)? = null,
    ueberlagerung: @Composable BoxScope.() -> Unit = {},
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
    LaunchedEffect(popOut) {
        if (!popOut) sichtbar = true
    }
    var beruehrt by remember { mutableIntStateOf(0) }
    var menue by remember { mutableStateOf<Menue?>(null) }
    var ziehen by remember { mutableStateOf<Float?>(null) }
    var swipe by remember(player) { mutableStateOf<SwipeSeek?>(null) }
    val volume = remember(player) { PhoneVolume(player) }
    val levels = rememberPlayerLevels(popOut, volume)
    var level by remember(player) { mutableStateOf<PlayerLevel?>(null) }
    val interaktion = {
        beruehrt++
        onInteraktion()
    }
    // Transport buttons report interaction after the action. Keyboard item navigation reports it before.
    fun runControlAction(action: () -> Unit) {
        action()
        interaktion()
    }

    LaunchedEffect(tempo.erlaubt) {
        if (!tempo.erlaubt && menue == Menue.TEMPO) menue = null
    }
    // Drags and swipes write these on every pointer event. The body only reads whether one is
    // active, so a gesture does not recompose the whole player surface each frame.
    val ziehenAktiv by remember { derivedStateOf { ziehen != null } }
    val swipeAktiv by remember(player) { derivedStateOf { swipe != null } }
    LaunchedEffect(sichtbar, playPause.showPlay, menue, ziehenAktiv, festhalten, swipeAktiv) {
        if (sichtbar && !playPause.showPlay && menue == null && !ziehenAktiv && !swipeAktiv && !festhalten) {
            // Every interaction restarts the countdown. Read here instead of as an effect key, so a
            // touch does not recompose the player surface.
            snapshotFlow { beruehrt }.collectLatest {
                delay(AUSBLENDEN_NACH)
                sichtbar = false
            }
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
    val bildLage =
        BildLage(
            verhaeltnis = presentationState.videoSizeDp?.takeIf { it.width > 0f && it.height > 0f }?.let { it.width / it.height },
            fuellt = bildSkalierung == ContentScale.Crop || bildSkalierung == ContentScale.FillHeight,
        )
    val skalierungAendern by rememberUpdatedState(onSkalierung)
    val focus = remember { FocusRequester() }
    val inputEnabled = !popOut && !festhalten && !verbergen && menue == null && !ziehenAktiv && !swipeAktiv
    // A focused transport button can disappear while the keyboard is still in use.
    LaunchedEffect(player, popOut, inputEnabled, sichtbar) {
        if (inputEnabled) focus.tryRequestFocus()
    }

    // Keep gestures, the on-screen arrow and keyboard navigation on the same path.
    // Sheets and the subtitle delay editor still own Back while they are visible.
    fun back() {
        when (PlayerPolicy.exitTarget(panel = dismissCredits != null, fullscreen = quer)) {
            "panel" -> dismissCredits?.invoke()
            "fullscreen" -> vollbild(false)
            else -> onZurueck()
        }
    }
    BackHandler(inputEnabled && (dismissCredits != null || quer)) { back() }

    fun togglePlayback() {
        val resume = playPause.showPlay && player.playbackState != Player.STATE_ENDED
        if (resume) {
            ResumeSkipBack.resume(player, spruenge.beimFortsetzen) { playPause.onClick() }
        } else {
            playPause.onClick()
        }
        interaktion()
    }

    fun jump(forward: Boolean) {
        if (forward) player.seekForward(spruenge.vor) else player.seekBack(spruenge.zurueck)
        position = player.currentPosition.coerceAtLeast(0)
        interaktion()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .playerTaps(
                source = player to player.currentMediaItem?.mediaId,
                enabled = inputEnabled,
                onClick = {
                    sichtbar = true
                    togglePlayback()
                },
                onDoubleClick = {
                    interaktion()
                    vollbild(!quer)
                },
                onTap = {
                    sichtbar = !sichtbar
                    interaktion()
                },
                onDoubleTap = ::jump,
            )
            .onPreviewKeyEvent { key ->
                // Keep Android in charge of the key, even when its stream is already at maximum.
                val event = key.nativeKeyEvent
                if (event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP && event.action == android.view.KeyEvent.ACTION_DOWN) {
                    volume.clearAdjustment()
                }
                false
            }
            .playerKeyboard(inputEnabled, television = false, bindings = shortcuts) { action ->
                if (action == "louder") volume.clearAdjustment()
                sichtbar = true
                when (action) {
                    "toggle" -> togglePlayback()
                    "back", "forward" -> jump(action == "forward")
                    else -> {
                        interaktion()
                        when (action) {
                            "previous" -> onPreviousItem()
                            "next" -> if (anzeige.hatNaechste) onNaechste()
                            "skip" -> onSkipSegment()
                            "nextChapter", "previousChapter" -> {
                                ChapterPolicy.target(
                                    kapitel.map { it / 1000.0 },
                                    player.currentPosition / 1000.0,
                                    next = action == "nextChapter",
                                )?.let { target ->
                                    position = (target * 1000).toLong()
                                    player.seekTo(position)
                                }
                            }
                            "fullscreen" -> vollbild(!quer)
                            "exit" -> back()
                        }
                    }
                }
            }
            .focusRequester(focus)
            .focusable()
            .playerDrags(
                player = player,
                enabled = !popOut && !festhalten && !verbergen && menue == null,
                onPreview = { swipe = it },
                levels = levels,
                onLevel = { next ->
                    // Count each level drag once, including a swipe at the volume limit.
                    if (level == null && next != null) interaktion()
                    level = next
                },
                onSeek = {
                    position = it
                    interaktion()
                },
                onZoom = { faktor ->
                    skalierungNachZoom(faktor, aktuelleSkalierung)?.let { neu ->
                        skalierungAendern?.invoke(neu)
                        interaktion()
                    }
                },
            ),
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

        val steuerungSichtbar = sichtbar && !verbergen && !popOut
        SteuerungMitSegment(
            segmentKnopf = segmentKnopf,
            steuerungSichtbar = steuerungSichtbar,
            popOut = popOut,
        ) {
            Steuerung(
                player = player,
                anzeige = anzeige,
                tempo = tempo,
                zeigePlay = playPause.showPlay,
                puffert = puffert,
                // Read in the time line only: the 500 ms tick and gestures do not recompose the rest.
                position = { swipe?.targetMs ?: ziehen?.let { (it * dauer).toLong() } ?: position },
                dauer = dauer,
                quer = quer,
                bild = bildLage,
                spruenge = spruenge,
                ziehenAnteil = { ziehen },
                kapitel = kapitel,
                vorschau = vorschau,
                onVollbild = vollbild,
                menue = menue,
                onMenue = {
                    menue = it
                    interaktion()
                },
                onMehr = onMehr?.let { showMore -> { runControlAction(showMore) } },
                onPlayPause = ::togglePlayback,
                onSprung = ::jump,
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
                onNaechste = { runControlAction(onNaechste) },
                onVorherige = { runControlAction(onVorherige) },
                onWarteschlange = onWarteschlange?.let { showQueue -> { runControlAction(showQueue) } },
                onZurueck = ::back,
            )
        }

        if (!popOut) GestenVorschau(swipe = { swipe }, level = { level })

        // Hide overlays in picture-in-picture. The player session owns the countdown.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (popOut) 0f else 1f }) {
            ueberlagerung()
        }
    }
}

/**
 * Swipe-seek and level previews. [swipe] and [level] change on every pointer event; they are read
 * in this scope, so a gesture recomposes only the preview and not the player surface.
 */
@Composable
private fun BoxScope.GestenVorschau(
    swipe: () -> SwipeSeek?,
    level: () -> PlayerLevel?,
) {
    swipe()?.let { SwipeSeekPreview(it, Modifier.align(Alignment.Center)) }
    level()?.let { PlayerLevelPreview(it, Modifier.align(Alignment.Center)) }
}

@Composable
internal fun SteuerungMitSegment(
    segmentKnopf: (@Composable (steuerungSichtbar: Boolean) -> Unit)?,
    steuerungSichtbar: Boolean,
    popOut: Boolean,
    steuerung: @Composable () -> Unit,
) {
    val insets = WindowInsets.safeDrawing
    Layout(
        contents =
            listOf(
                {
                    AnimatedVisibility(
                        visible = steuerungSichtbar,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        steuerung()
                    }
                },
                {
                    if (segmentKnopf != null) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal))
                                    .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.CenterEnd,
                        ) {
                            segmentKnopf(steuerungSichtbar)
                        }
                    }
                },
            ),
        modifier = Modifier.fillMaxSize(),
    ) { (steuerungMess, segmentMess), constraints ->
        val controls = steuerungMess.firstOrNull()?.measure(constraints)
        val button = segmentMess.firstOrNull()?.measure(constraints.copy(minHeight = 0))
        val buttonY =
            if (button != null && button.height > 0 && !popOut) {
                val controlsTop = controls?.get(UntereSteuerungOben) ?: AlignmentLine.Unspecified
                val controlsBottom = controls?.get(UntereSteuerungUnten) ?: AlignmentLine.Unspecified
                val bottom = constraints.maxHeight - insets.getBottom(this) - 24.dp.roundToPx()
                val top = bottom - button.height
                val gap = 8.dp.roundToPx()
                val overlapsControls =
                    controlsTop != AlignmentLine.Unspecified && controlsBottom != AlignmentLine.Unspecified &&
                        top < controlsBottom + gap && bottom + gap > controlsTop
                (if (overlapsControls) controlsTop - gap - button.height else top).coerceAtLeast(insets.getTop(this))
            } else {
                0
            }
        layout(constraints.maxWidth, constraints.maxHeight) {
            controls?.place(0, 0)
            // Keep the segment timer composed in the pop-out window.
            if (!popOut) button?.place(0, buttonY)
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
internal fun SegmentKnopf(
    segment: MediaSegmentState,
    anzeigeDauer: Duration,
    onUeberspringen: () -> Unit,
    onZeitAbgelaufen: () -> Unit,
) {
    // The line at the bottom of the label runs out while the button is shown by itself.
    val rest = remember(segment.segment.id) { Animatable(1f) }
    if (!segment.interacted) {
        LaunchedEffect(segment.segment.id) {
            launch { rest.animateTo(0f, tween(anzeigeDauer.inWholeMilliseconds.toInt(), easing = LinearEasing)) }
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
    val akzent = MaterialTheme.colorScheme.primary
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier
                .minimumInteractiveComponentSize()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.78f))
                .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(20.dp))
                .clickable(role = Role.Button, onClick = onUeberspringen)
                .drawBehind {
                    if (!segment.interacted) {
                        val dicke = 2.dp.toPx()
                        drawRect(akzent, Offset(0f, size.height - dicke), Size(size.width * rest.value, dicke))
                    }
                }.padding(horizontal = 18.dp, vertical = 6.dp),
    ) {
        Text(stringResource(text), color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}

/** Card "Next episode" at the end of an episode, with Wholphin's auto-play countdown. */
@Composable
internal fun NaechsteFolge(
    card: EpisodeNextUp.Card,
    viewModel: PlaybackViewModel,
    onDismiss: () -> Unit,
    onAbbrechen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val naechste = card.item
    val fragen = card.mode == StillWatching.NextUpStart.ASK
    val autoStart = card.mode == StillWatching.NextUpStart.AUTO_PLAY
    val rest = card.secondsLeft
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
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                modifier = Modifier.align(Alignment.End),
            ) {
                TextButton(onClick = {
                    // Cancel while the card is visible so the timer also stays off at the end.
                    onAbbrechen()
                    onDismiss()
                }) { Text(stringResource(R.string.handy_cancel)) }
                Button(onClick = {
                    onDismiss()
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
