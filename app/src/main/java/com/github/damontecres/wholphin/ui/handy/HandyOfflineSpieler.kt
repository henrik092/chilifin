package com.github.damontecres.wholphin.ui.handy

// chillfin: own file for the phone UI (phase 2), not from Wholphin.
// Offline player (step 2.7): plays a downloaded file from the phone with Media3, with the same
// controls as the streaming player. Wholphin's PlaybackViewModel is bound to the server (stream
// URLs, session reports), so this page has its own small ViewModel. The position is stored
// locally and sent to the server later by HandySyncWorker.

import android.content.res.Resources
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.datastore.core.DataStore
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import app.chilifin.player.TrackWishes
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.JellyfinUserPreferences
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.PlayerBackend
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.services.PlayerFactory
import com.github.damontecres.wholphin.services.TrackPolicyAdapter
import com.github.damontecres.wholphin.ui.playback.ResumeSkipBack
import com.github.damontecres.wholphin.ui.chili.PlaybackProfileMapping
import com.github.damontecres.wholphin.ui.chili.PlaybackProfileService
import com.github.damontecres.wholphin.ui.playback.PlayerInstance
import com.github.damontecres.wholphin.ui.playback.SimpleMediaStream
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Loading state of the offline player. */
sealed interface OfflineLaden {
    data object Laedt : OfflineLaden

    data object Fehler : OfflineLaden

    data class Bereit(
        val instanz: PlayerInstance,
        val prefs: AppPreferences,
        val eintrag: HandyDownload,
        val profile: Map<String, String> = emptyMap(),
    ) : OfflineLaden
}

/** Audio and subtitle tracks of the file; [SimpleMediaStream.index] is the index of the Media3 track group. */
data class OfflineSpuren(
    val ton: List<SimpleMediaStream> = emptyList(),
    val tonGewaehlt: Int? = null,
    val untertitel: List<SimpleMediaStream> = emptyList(),
    val untertitelGewaehlt: Int? = null,
)

@HiltViewModel(assistedFactory = HandyOfflineSpielerViewModel.Factory::class)
class HandyOfflineSpielerViewModel
    @AssistedInject
    constructor(
        @Assisted private val ziel: HandyZiel.OfflineAbspielen,
        private val downloads: HandyDownloads,
        private val playerFactory: PlayerFactory,
        private val prefsStore: DataStore<AppPreferences>,
        private val playbackProfile: PlaybackProfileService,
        private val serverRepository: ServerRepository,
        private val savedStart: SavedStartReader,
    ) : ViewModel(),
        Player.Listener {
        @AssistedFactory
        interface Factory {
            fun create(ziel: HandyZiel.OfflineAbspielen): HandyOfflineSpielerViewModel
        }

        private val _laden = MutableStateFlow<OfflineLaden>(OfflineLaden.Laedt)
        val laden: StateFlow<OfflineLaden> = _laden

        private val _cues = MutableStateFlow<List<Cue>>(emptyList())
        val cues: StateFlow<List<Cue>> = _cues

        private val _spuren = MutableStateFlow(OfflineSpuren())
        val spuren: StateFlow<OfflineSpuren> = _spuren

        /** true when the end was reached; the page closes then. */
        private val _ende = MutableStateFlow(false)
        val ende: StateFlow<Boolean> = _ende

        private var player: Player? = null
        private var mediaSession: MediaSession? = null
        private var visible = true
        private var geoeffnet: HandyDownload? = null
        private var fortschritt: OfflinePlaybackProgress? = null
        private var resources: Resources? = null
        private var fehlgeschlagen = false

        /** Account wishes for the automatic track choice, read before the player is prepared. */
        private var wuensche: TrackWishes? = null
        private var startTracks = ziel.startTracks

        /** Ids of the sidecar subtitles handed to Media3; the choice waits until they are listed. */
        private var sidecars: List<String> = emptyList()

        /** true after the automatic choice or a manual one; later track updates change nothing. */
        private var spurenGewaehlt = false

        init {
            viewModelScope.launch {
                try {
                    starten()
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.e(ex, "chillfin: offline playback of %s failed", ziel.id)
                    _laden.value = OfflineLaden.Fehler
                }
            }
        }

        /** Names of tracks need string resources; the page hands them over. */
        fun setzeResources(res: Resources) {
            resources = res
            player?.let { _spuren.value = spurenAus(it.currentTracks) }
        }

        private suspend fun starten() {
            val d = downloads.eintrag(ziel.id)
            val datei = d?.datei?.let { downloads.datei(d, it) }
            if (d == null || d.zustand != DownloadZustand.FERTIG || datei == null || !datei.exists() ||
                (ziel.fileIdentity != null && ziel.fileIdentity != d.returnIdentity())
            ) {
                Timber.w("chillfin: download %s missing for offline playback", ziel.id)
                _laden.value = OfflineLaden.Fehler
                return
            }
            val profile = playbackProfile.cachedValues(d.serverId, d.userId)
            val prefs = PlaybackProfileMapping.apply(prefsStore.data.first(), profile)
            wuensche = offlineWuensche(d, prefs, profile)
            if (startTracks == null && ziel.serverPositionMs == null) {
                // Downloads always plays the file, even if the preferred cut is a different one.
                startTracks = savedStart.read(d).tracks
            }
            // Same player and decoders as streaming on the phone (ExoPlayer with Wholphin's settings)
            val erzeugt = playerFactory.createVideoPlayer(PlayerBackend.EXO_PLAYER, prefs)
            val p = erzeugt.player
            player = p
            val untertitel =
                d.untertitel.mapNotNull { u ->
                    val f = downloads.datei(d, u.datei)
                    if (!f.exists()) return@mapNotNull null
                    MediaItem.SubtitleConfiguration
                        .Builder(Uri.fromFile(f))
                        .setId(u.datei)
                        .setMimeType(u.mimeTyp)
                        .setLanguage(u.sprache)
                        .setLabel(u.titel)
                        .setSelectionFlags(
                            (if (u.standard) C.SELECTION_FLAG_DEFAULT else 0) or (if (u.erzwungen) C.SELECTION_FLAG_FORCED else 0),
                        ).build()
                }
            val mediaItem =
                MediaItem
                    .Builder()
                    .setUri(Uri.fromFile(datei))
                    .setMediaId(d.itemId.toString())
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(d.titel).build())
                    .setSubtitleConfigurations(untertitel)
                    .build()
            sidecars = untertitel.mapNotNull { it.id }
            val start = ziel.resumeMs ?: startPosition(d.positionMs, d.gesehen, d.fortschrittAm, ziel.serverPositionMs, ziel.serverAm)
            Timber.i("chillfin: offline playback of %s (%s) from %d ms", d.itemId, d.art, start)
            geoeffnet = d
            fortschritt = OfflinePlaybackProgress(start)
            p.addListener(this)
            ResumeSkipBack.attach(p, prefs.playbackPreferences.skipBackOnResumeMinPauseMs.milliseconds)
            p.setMediaItem(mediaItem, start)
            p.prepare()
            mediaSession = playerFactory.createOfflineSession(p)
            p.playWhenReady = visible
            _laden.value = OfflineLaden.Bereit(PlayerInstance(p, PlayerBackend.EXO_PLAYER, erzeugt.assHandler, mediaSession), prefs, d, profile)
            // Keep the position every 10 s while playing, in case the app is killed.
            viewModelScope.launch {
                while (isActive) {
                    delay(10.seconds)
                    if (p.isPlaying) sichern(senden = false)
                }
            }
        }

        private fun sichern(
            senden: Boolean,
            amEnde: Boolean = false,
        ) {
            val p = player ?: return
            if (fehlgeschlagen) return
            val d = geoeffnet ?: return
            val positionMs = p.currentPosition
            val dauer = d.laufzeitMs ?: p.duration.takeIf { it != C.TIME_UNSET }
            val neu = if (fortschritt?.changed(positionMs, amEnde, p.isPlaying) == true) fortschrittBewerten(positionMs, dauer, amEnde) else null
            downloads.fortschrittMerken(d, neu, senden)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                fortschritt?.playbackStartedOrSeeked()
            } else if (player?.playbackState != Player.STATE_ENDED) {
                sichern(senden = true)
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) fortschritt?.playbackStartedOrSeeked()
        }

        /**
         * The account's wishes for the download's own account, also offline: the Room row of that
         * account with its cached ChiliFin profile on top, and the Jellyfin profile only while
         * that account is the active session (the app keeps it in memory, not on disk).
         */
        private suspend fun offlineWuensche(
            d: HandyDownload,
            prefs: AppPreferences,
            profile: Map<String, String>,
        ): TrackWishes? =
            try {
                val konto = withContext(Dispatchers.IO) { serverRepository.serverDao.getUser(d.serverId, d.userId) }
                val kontoPrefs =
                    konto?.appPreferences?.let { PlaybackProfileMapping.apply(it, profile) }
                        ?: profile.takeIf { it.isNotEmpty() }?.let {
                            PlaybackProfileMapping.apply(JellyfinUserPreferences(), it)
                        }
                val aktiv =
                    serverRepository.currentUser?.id == d.userId && serverRepository.currentServer?.id == d.serverId
                val config = serverRepository.currentUserDto?.takeIf { aktiv && it.id == d.userId }?.configuration
                TrackPolicyAdapter.wishes(UserPreferences(prefs, kontoPrefs, profile), config)
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                // Without wishes Media3's own choice stays, as before.
                Timber.w(ex, "chillfin: track wishes for offline playback of %s not read", d.itemId)
                null
            }

        /**
         * Applies the shared track rules once, when Media3 lists the file's tracks and all sidecar
         * subtitles ([erzwingen] once the player is ready, in case a sidecar never appears).
         * Runs on the player's thread (listener callbacks); a manual choice before stops it.
         */
        private fun spurenAutomatisch(
            tracks: Tracks,
            erzwingen: Boolean,
        ) {
            if (spurenGewaehlt) return
            val p = player ?: return
            val d = geoeffnet ?: return
            val w = wuensche ?: return
            val gruppen = offlineGruppen(tracks)
            if (!erzwingen && !OfflineSpurWahl.vollstaendig(gruppen, d, sidecars)) return
            if (gruppen.isEmpty()) return
            spurenGewaehlt = true
            val wahl = OfflineSpurWahl.waehlen(gruppen, d, w, startTracks)
            Timber.i(
                "chillfin: offline tracks of %s: audio group %s (%s), subtitle group %s",
                d.itemId,
                wahl.tonGruppe,
                wahl.tonGrund,
                wahl.untertitelGruppe,
            )
            val builder = p.trackSelectionParameters.buildUpon()
            wahl.tonGruppe?.let { tracks.groups.getOrNull(it) }?.let {
                builder.setOverrideForType(TrackSelectionOverride(it.mediaTrackGroup, 0))
            }
            val ut = wahl.untertitelGruppe?.let { tracks.groups.getOrNull(it) }
            if (ut == null) {
                builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            } else {
                builder
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setOverrideForType(TrackSelectionOverride(ut.mediaTrackGroup, 0))
            }
            p.trackSelectionParameters = builder.build()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) player?.let { spurenAutomatisch(it.currentTracks, erzwingen = true) }
            if (playbackState == Player.STATE_ENDED) {
                sichern(senden = true, amEnde = true)
                _ende.value = true
            }
        }

        /** A broken or unreadable file: show the error page instead of a black screen. */
        override fun onPlayerError(error: PlaybackException) {
            Timber.e(error, "chillfin: offline playback of %s failed", ziel.id)
            // The position of a failed player says nothing; keep the stored one.
            fehlgeschlagen = true
            _laden.value = OfflineLaden.Fehler
        }

        override fun onCues(cueGroup: CueGroup) {
            _cues.value = cueGroup.cues
        }

        override fun onTracksChanged(tracks: Tracks) {
            spurenAutomatisch(tracks, erzwingen = false)
            _spuren.value = spurenAus(tracks)
        }

        private fun spurenAus(tracks: Tracks): OfflineSpuren {
            val ton = mutableListOf<SimpleMediaStream>()
            val untertitel = mutableListOf<SimpleMediaStream>()
            var tonGewaehlt: Int? = null
            var utGewaehlt: Int? = null
            tracks.groups.forEachIndexed { index, gruppe ->
                if (gruppe.length == 0) return@forEachIndexed
                val format = gruppe.getTrackFormat(0)
                when (gruppe.type) {
                    C.TRACK_TYPE_AUDIO -> {
                        ton += spur(index, format, ton.size + 1)
                        if (gruppe.isSelected) tonGewaehlt = index
                    }

                    C.TRACK_TYPE_TEXT -> {
                        untertitel += spur(index, format, untertitel.size + 1)
                        if (gruppe.isSelected) utGewaehlt = index
                    }
                }
            }
            return OfflineSpuren(eindeutig(ton), tonGewaehlt, eindeutig(untertitel), utGewaehlt)
        }

        /** Two tracks with the same name (e.g. two "German" subtitles) get their number added. */
        private fun eindeutig(spuren: List<SimpleMediaStream>): List<SimpleMediaStream> {
            val doppelt = spuren.groupingBy { it.displayTitle }.eachCount().filterValues { it > 1 }.keys
            if (doppelt.isEmpty()) return spuren
            return spuren.mapIndexed { i, spur ->
                if (spur.displayTitle in doppelt) {
                    val nr = resources?.getString(R.string.handy_track_number, i + 1) ?: "#${i + 1}"
                    spur.copy(displayTitle = "${spur.displayTitle} · $nr")
                } else {
                    spur
                }
            }
        }

        /** "German · AC3 5.1" from the track's format; the label (e.g. "Signs & Songs") as second line. */
        private fun spur(
            index: Int,
            format: Format,
            nr: Int,
        ): SimpleMediaStream {
            val sprache =
                format.language
                    ?.takeIf { it.isNotBlank() && it != C.LANGUAGE_UNDETERMINED && it != "und" }
                    ?.let { Locale.forLanguageTag(it).displayLanguage.takeIf { name -> name.isNotBlank() } ?: it }
            val codec =
                (format.sampleMimeType ?: format.codecs)?.let { codecName(it) }
            val kanaele =
                format.channelCount.takeIf { it != Format.NO_VALUE }?.let {
                    when (it) {
                        1 -> "1.0"
                        2 -> "2.0"
                        6 -> "5.1"
                        8 -> "7.1"
                        else -> "$it ch"
                    }
                }
            val zusatz = listOfNotNull(codec, kanaele).joinToString(" ")
            val erzwungen =
                if (format.selectionFlags and C.SELECTION_FLAG_FORCED != 0) {
                    resources?.getString(R.string.handy_track_forced)
                } else {
                    null
                }
            val name =
                listOfNotNull(
                    sprache ?: resources?.getString(R.string.handy_track_number, nr) ?: "#$nr",
                    zusatz.takeIf { it.isNotBlank() },
                    erzwungen,
                ).joinToString(" · ")
            return SimpleMediaStream(index = index, streamTitle = format.label?.takeIf { it.isNotBlank() }, displayTitle = name)
        }

        private fun codecName(mime: String): String? =
            when (mime) {
                MimeTypes.AUDIO_AAC -> "AAC"
                MimeTypes.AUDIO_AC3 -> "AC3"
                MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "E-AC3"
                MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS -> "DTS"
                MimeTypes.AUDIO_TRUEHD -> "TrueHD"
                MimeTypes.AUDIO_OPUS -> "Opus"
                MimeTypes.AUDIO_FLAC -> "FLAC"
                MimeTypes.AUDIO_MPEG -> "MP3"
                MimeTypes.AUDIO_VORBIS -> "Vorbis"
                MimeTypes.TEXT_SSA -> "ASS"
                MimeTypes.APPLICATION_SUBRIP -> "SRT"
                MimeTypes.TEXT_VTT -> "VTT"
                MimeTypes.APPLICATION_PGS -> "PGS"
                MimeTypes.APPLICATION_VOBSUB -> "VobSub"
                else -> null
            }

        fun tonWaehlen(index: Int) {
            val p = player ?: return
            val gruppe = p.currentTracks.groups.getOrNull(index) ?: return
            spurenGewaehlt = true
            p.trackSelectionParameters =
                p.trackSelectionParameters
                    .buildUpon()
                    .setOverrideForType(TrackSelectionOverride(gruppe.mediaTrackGroup, 0))
                    .build()
        }

        /** A negative index (TrackIndex.DISABLED) turns subtitles off. */
        fun untertitelWaehlen(index: Int) {
            val p = player ?: return
            val gruppe = p.currentTracks.groups.getOrNull(index)
            spurenGewaehlt = true
            p.trackSelectionParameters =
                if (index < 0 || gruppe == null) {
                    p.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .build()
                } else {
                    p.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .setOverrideForType(TrackSelectionOverride(gruppe.mediaTrackGroup, 0))
                        .build()
                }
        }

        fun sichtbar() {
            visible = true
        }

        /** Leaving without a screen lock pauses and stores the position via [onIsPlayingChanged]. */
        fun pausieren() {
            visible = false
            player?.pause()
        }

        fun fileIdentity(): String? = (geoeffnet ?: downloads.eintrag(ziel.id))?.returnIdentity()

        fun stopForReturn() {
            viewModelScope.coroutineContext.cancelChildren()
            pausieren()
            releasePlayer()
        }

        override fun onCleared() = releasePlayer()

        private fun releasePlayer() {
            player?.let { p ->
                if (p.playbackState != Player.STATE_ENDED) sichern(senden = true)
                mediaSession?.release()
                mediaSession = null
                ResumeSkipBack.detach(p)
                p.removeListener(this)
                p.release()
            }
            player = null
        }
    }

/** Page of the offline player. [onSchliessen] leaves it (back button, end of playback). */
@OptIn(UnstableApi::class)
@Composable
fun HandyOfflineSpieler(
    ziel: HandyZiel.OfflineAbspielen,
    onPauseVideo: (HandyZiel.OfflineAbspielen, String?) -> Unit,
    onSchliessen: () -> Unit,
) {
    val viewModel =
        hiltViewModel<HandyOfflineSpielerViewModel, HandyOfflineSpielerViewModel.Factory>(
            creationCallback = { it.create(ziel) },
        )
    val resources = LocalContext.current.resources
    LaunchedEffect(resources) { viewModel.setzeResources(resources) }
    val laden by viewModel.laden.collectAsState()
    val ende by viewModel.ende.collectAsState()
    LaunchedEffect(ende) { if (ende) onSchliessen() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.sichtbar() }
    PhoneVideoLifecycle((laden as? OfflineLaden.Bereit)?.instanz, offline = true) {
        val current = viewModel.laden.value
        val ready = current as? OfflineLaden.Bereit
        if (viewModel.ende.value || current is OfflineLaden.Fehler) {
            onSchliessen()
        } else {
            val position = ready?.instanz?.player?.currentPosition?.coerceAtLeast(0)
            onPauseVideo(
                ziel.copy(resumeMs = position ?: ziel.resumeMs, fileIdentity = viewModel.fileIdentity()),
                ready?.eintrag?.titel,
            )
        }
        viewModel.stopForReturn()
    }
    DisposableEffect(viewModel) {
        onDispose { viewModel.pausieren() }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (val zustand = laden) {
            OfflineLaden.Laedt -> {
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                    ZurueckKnopf(onSchliessen, Modifier.align(Alignment.TopStart))
                }
            }

            OfflineLaden.Fehler -> {
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    HandyFehler(stringResource(R.string.handy_offline_player_error), onNochmal = null)
                    ZurueckKnopf(onSchliessen, Modifier.align(Alignment.TopStart))
                }
            }

            is OfflineLaden.Bereit -> {
                OfflineInhalt(zustand, viewModel, onSchliessen)
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun OfflineInhalt(
    bereit: OfflineLaden.Bereit,
    viewModel: HandyOfflineSpielerViewModel,
    onSchliessen: () -> Unit,
) {
    val spuren by viewModel.spuren.collectAsState()
    val cues by viewModel.cues.collectAsState()
    val d = bereit.eintrag
    val anzeige =
        SpielerAnzeige(
            titel = d.serienName ?: d.titel,
            untertitel = offlineFolgenZeile(d),
            tonSpuren = spuren.ton,
            tonGewaehlt = spuren.tonGewaehlt,
            utSpuren = spuren.untertitel,
            utGewaehlt = spuren.untertitelGewaehlt,
            hatNaechste = false,
        )
    // Speed, zoom and skip amounts as in the streaming player (no server features offline).
    // The offline player is always ExoPlayer and decodes the audio itself, so the speed can change.
    val wiedergabe = bereit.prefs.playbackPreferences
    val spruenge =
        remember(wiedergabe) {
            spielerSpruenge(wiedergabe.skipForwardMs, wiedergabe.skipBackMs, wiedergabe.skipBackOnResumeSeconds)
        }
    val tempo = rememberSpielerTempo(bereit.instanz.player, erlaubt = true)
    var skalierung by remember { mutableStateOf(startSkalierung(bereit.instanz.backend, wiedergabe.globalContentScale)) }
    var mehrOffen by remember { mutableStateOf(false) }
    SpielerFlaeche(
        instanz = bereit.instanz,
        shortcuts = bereit.profile["shortcuts"] ?: app.chilifin.player.PlayerPolicy.DEFAULT_SHORTCUTS,
        anzeige = anzeige,
        tempo = tempo,
        onTon = { viewModel.tonWaehlen(it) },
        onUntertitel = { viewModel.untertitelWaehlen(it) },
        onNaechste = {},
        onZurueck = onSchliessen,
        onInteraktion = {},
        untertitel = { sichtbar, angehoben ->
            Untertitel(
                instanz = bereit.instanz,
                prefs = bereit.prefs,
                cues = cues,
                hdr = false,
                aktiv = spuren.untertitelGewaehlt != null,
                sichtbar = sichtbar,
                angehoben = angehoben,
            )
        },
        spruenge = spruenge,
        skalierung = skalierung,
        onSkalierung = { skalierung = it },
        onMehr = { mehrOffen = true },
        festhalten = mehrOffen,
    )
    if (mehrOffen) {
        SpielerMehrBlatt(
            eintraege =
                MehrEintraege(
                    tempo = tempo,
                    skalierung = skalierung,
                    onSkalierung = { skalierung = it },
                ),
            onSchliessen = { mehrOffen = false },
        )
    }
}

/** Second line for episodes: "S1 · E3 · Name"; null for movies. */
@Composable
fun offlineFolgenZeile(d: HandyDownload): String? {
    if (d.serienId == null) return null
    val nummer =
        if (d.staffelNummer != null && d.folgenNummer != null) {
            stringResource(R.string.handy_season_episode_short, d.staffelNummer, d.folgenNummer)
        } else {
            null
        }
    return listOfNotNull(nummer, d.titel).joinToString(" · ")
}
