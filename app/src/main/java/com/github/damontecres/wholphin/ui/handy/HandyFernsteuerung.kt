package com.github.damontecres.wholphin.ui.handy

// chillfin: own file for the phone UI (phase 2), not from Wholphin.
// Remote control of another ChiliFin (the TV) from the phone (plan step 2.6): which devices can
// be controlled, start a title there, follow and control its playback.

import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import androidx.annotation.MainThread
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.services.FernStart
import com.github.damontecres.wholphin.services.HandyFernStarts
import com.github.damontecres.wholphin.services.TICKS_PRO_MS
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.util.DataLoadingState
import com.github.damontecres.wholphin.util.WholphinDispatchers
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.PlayCommand
import org.jellyfin.sdk.model.api.PlaystateCommand
import org.jellyfin.sdk.model.api.SessionInfoDto
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject
import kotlin.math.abs

private const val ABFRAGE_MS = 2_000L

/** A device the phone can control. Identified by its device ID, which stays the same when the
 * server creates a new session for it (the session ID does not). */
data class HandyFernZiel(
    val geraeteId: String,
    val name: String,
)

/** Readable name of a target, e.g. "ChiliFin – Fire TV". */
fun zielName(
    client: String?,
    geraet: String?,
): String {
    val c = client?.trim().orEmpty()
    val g = geraet?.trim().orEmpty()
    return when {
        c.isNotEmpty() && g.isNotEmpty() -> "$c – $g"
        g.isNotEmpty() -> g
        c.isNotEmpty() -> c
        else -> "?"
    }
}

/**
 * The sessions the phone can send "Play" to: they accept remote control right now (the server
 * only reports that while the app there is connected), play video, and are not the phone itself.
 * One entry per device, the most recently active session wins; sorted by name.
 */
fun steuerbareZiele(
    sitzungen: List<SessionInfoDto>,
    eigeneGeraeteId: String?,
): List<HandyFernZiel> =
    sitzungen
        .asSequence()
        .filter { it.supportsMediaControl && it.supportsRemoteControl }
        .filter { MediaType.VIDEO in it.playableMediaTypes }
        .filter { !it.deviceId.isNullOrBlank() && it.deviceId != eigeneGeraeteId && it.id != null }
        .groupBy { it.deviceId!! }
        .map { (_, liste) -> liste.maxBy { it.lastActivityDate } }
        .map { HandyFernZiel(it.deviceId!!, zielName(it.client, it.deviceName)) }
        .sortedBy { it.name.lowercase() }
        .toList()

/** The newest session of [geraeteId] that can still be controlled, or null. */
fun sitzungVon(
    sitzungen: List<SessionInfoDto>,
    geraeteId: String,
): SessionInfoDto? =
    sitzungen
        .filter { it.deviceId == geraeteId && it.id != null && it.supportsMediaControl && it.supportsRemoteControl }
        .maxByOrNull { it.lastActivityDate }

/** Start position in ticks for "Play"/"Resume" of [item] on the target: its resume position. */
fun startTicks(item: BaseItem): Long = item.resumeMs.coerceAtLeast(0L) * TICKS_PRO_MS

/**
 * Estimates the position of the target's playback between two updates.
 *
 * The TV reports its position to the server about every 5 s (and when it pauses); the phone
 * asks the server every 2 s. In between the position runs on with the phone's clock. Times
 * ([jetzt]) are milliseconds of a monotonic clock, positions milliseconds.
 *
 * After an own command (seek, pause) the phone shows the expected state at once. For a short
 * while ([SPERRE_MS]) a reported value that contradicts it is ignored, because it may still be
 * the TV's report from before the command.
 */
class FernUhr {
    // Called from the UI thread and from the polling coroutine, hence @Synchronized.
    private var itemId: UUID? = null
    private var rohPosition: Long? = null
    private var rohPausiert: Boolean? = null
    private var ankerPosition = 0L
    private var ankerZeit = 0L
    private var pausiert = true
    private var dauer: Long? = null
    private var sperreBis = Long.MIN_VALUE
    private var befehlOffen = false

    /** A new state from the server. */
    @Synchronized
    fun meldung(
        neuesItem: UUID?,
        position: Long,
        istPausiert: Boolean,
        laufzeit: Long?,
        jetzt: Long,
    ) {
        dauer = laufzeit
        if (neuesItem != itemId) {
            itemId = neuesItem
            setzen(position, istPausiert, jetzt)
            rohPosition = position
            rohPausiert = istPausiert
            sperreBis = Long.MIN_VALUE
            befehlOffen = false
            return
        }
        val geaendert = position != rohPosition || istPausiert != rohPausiert
        rohPosition = position
        rohPausiert = istPausiert
        // A failed command can leave the report unchanged, even after the lock expires.
        if (!geaendert && !(befehlOffen && jetzt >= sperreBis)) return
        val erwartet = position(jetzt)
        if (jetzt < sperreBis) {
            // Only accept what fits the own command.
            if (istPausiert != pausiert || abs(position - erwartet) > TOLERANZ_SPERRE_MS) return
        }
        befehlOffen = false
        if (istPausiert == pausiert && !istPausiert && abs(position - erwartet) < GLAETTUNG_MS) {
            // Small difference while playing: keep running smoothly instead of jumping back.
            return
        }
        setzen(position, istPausiert, jetzt)
    }

    /** Own seek to [ziel]. */
    @Synchronized
    fun gesucht(
        ziel: Long,
        jetzt: Long,
    ) {
        setzen(begrenzen(ziel), pausiert, jetzt)
        befehlOffen = true
        sperreBis = jetzt + SPERRE_MS
    }

    /** Own pause or resume. */
    @Synchronized
    fun pausiertGesetzt(
        p: Boolean,
        jetzt: Long,
    ) {
        setzen(position(jetzt), p, jetzt)
        befehlOffen = true
        sperreBis = jetzt + SPERRE_MS
    }

    @Synchronized
    fun position(jetzt: Long): Long =
        begrenzen(if (pausiert) ankerPosition else ankerPosition + (jetzt - ankerZeit).coerceAtLeast(0))

    @Synchronized
    fun istPausiert(): Boolean = pausiert

    private fun setzen(
        position: Long,
        p: Boolean,
        jetzt: Long,
    ) {
        ankerPosition = position
        ankerZeit = jetzt
        pausiert = p
    }

    private fun begrenzen(position: Long): Long {
        val d = dauer
        return if (d != null && d > 0) position.coerceIn(0, d) else position.coerceAtLeast(0)
    }

    companion object {
        const val SPERRE_MS = 6_000L
        const val TOLERANZ_SPERRE_MS = 15_000L
        const val GLAETTUNG_MS = 3_000L
    }
}

/** What the remote panel shows. [item] is null when nothing plays on the target. */
data class FernAnzeige(
    val erreichbar: Boolean,
    val item: BaseItem?,
    val dauerMs: Long?,
    val pausiert: Boolean,
)

/**
 * State of the remote control for the whole phone app (created once in [HandyApp]): chosen
 * target, list of targets, what plays there. Kept in memory only: after the app restarts, the
 * phone plays locally again.
 */
@HiltViewModel
class HandyFernsteuerungViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val api: ApiClient,
        private val serverRepository: ServerRepository,
        handyFernStarts: HandyFernStarts,
    ) : ViewModel() {
        /** "Play" commands other devices sent to this phone; [HandyApp] opens the player for them. */
        val eingehendeStarts: SharedFlow<FernStart> = handyFernStarts.starts

        private val _ziel = MutableStateFlow<HandyFernZiel?>(null)

        /** Chosen target, null = this phone. */
        val ziel: StateFlow<HandyFernZiel?> = _ziel

        private val _ziele = MutableStateFlow<DataLoadingState<List<HandyFernZiel>>>(DataLoadingState.Pending)
        val ziele: StateFlow<DataLoadingState<List<HandyFernZiel>>> = _ziele

        private val _anzeige = MutableStateFlow<FernAnzeige?>(null)
        val anzeige: StateFlow<FernAnzeige?> = _anzeige

        // A new selection has its own identity, even when returning to the same device.
        // Selection changes, request bookkeeping and publication all run on Main.
        private class Auswahl(val geraeteId: String) {
            val uhr = FernUhr()
            var sitzungId: String? = null
            val abfrage = MutableStateFlow<Job?>(null)
            var offeneBefehle = 0
        }

        private val auswahl = MutableStateFlow<Auswahl?>(null)
        private val letzteBefehle = mutableMapOf<String, Job>()

        private fun jetzt() = SystemClock.elapsedRealtime()

        private suspend fun sitzungen(): List<SessionInfoDto> =
            withContext(WholphinDispatchers.IO) {
                val userId = serverRepository.currentUser?.id ?: error(context.getString(R.string.handy_no_user))
                api.sessionApi.getSessions(controllableByUserId = userId).content
            }

        private var suche: Job? = null

        /** Keep the existing rows in place during automatic refreshes. */
        fun zieleLaden(leise: Boolean = false) {
            if (suche?.isActive == true) return
            if (!leise) _ziele.value = DataLoadingState.Loading
            suche = viewModelScope.launchIO {
                _ziele.value =
                    try {
                        DataLoadingState.Success(steuerbareZiele(sitzungen(), api.deviceInfo.id))
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.w(ex, "chillfin: loading remote targets failed")
                        DataLoadingState.Error(exception = ex)
                    }
            }
        }

        /** Chooses a target; null switches back to this phone. */
        @MainThread
        fun waehlen(neu: HandyFernZiel?) {
            if (neu?.geraeteId != auswahl.value?.geraeteId) {
                auswahl.value?.abfrage?.value?.cancel()
                _anzeige.value = null
                auswahl.value = neu?.let { Auswahl(it.geraeteId) }
            }
            _ziel.value = neu
        }

        /** Follows the current selection while the remote panel is visible. */
        @MainThread
        suspend fun statusVerfolgen() {
            auswahl.collectLatest { a ->
                if (a == null) return@collectLatest
                abfrageStarten(a)
                a.abfrage.collectLatest { laufendeAbfrage ->
                    laufendeAbfrage?.join()
                    delay(ABFRAGE_MS)
                    abfrageStarten(a)
                }
            }
        }

        private fun abfrageStarten(a: Auswahl) {
            if (auswahl.value !== a || a.offeneBefehle > 0 || a.abfrage.value?.isActive == true) return
            val abfrage = viewModelScope.launch(start = CoroutineStart.LAZY) { aktualisieren(a) }
            a.abfrage.value = abfrage
            abfrage.start()
        }

        private suspend fun aktualisieren(a: Auswahl) {
            try {
                val sitzung = sitzungVon(sitzungen(), a.geraeteId)
                currentCoroutineContext().ensureActive()
                a.sitzungId = sitzung?.id
                if (sitzung == null) {
                    _anzeige.value = FernAnzeige(erreichbar = false, item = null, dauerMs = null, pausiert = true)
                    return
                }
                val np: BaseItemDto? = sitzung.nowPlayingItem
                val dauer = np?.runTimeTicks?.div(TICKS_PRO_MS)
                val pausiert = sitzung.playState?.isPaused ?: true
                a.uhr.meldung(
                    np?.id,
                    (sitzung.playState?.positionTicks ?: 0L) / TICKS_PRO_MS,
                    pausiert,
                    dauer,
                    jetzt(),
                )
                _anzeige.value =
                    FernAnzeige(
                        erreichbar = true,
                        item = np?.let { BaseItem(it, false) },
                        dauerMs = dauer,
                        pausiert = a.uhr.istPausiert(),
                    )
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                currentCoroutineContext().ensureActive()
                Timber.w(ex, "chillfin: reading the target's state failed")
                _anzeige.value = _anzeige.value?.copy(erreichbar = false)
                    ?: FernAnzeige(erreichbar = false, item = null, dauerMs = null, pausiert = true)
            }
        }

        /** Current (estimated) position on the target in ms. */
        fun position(): Long = auswahl.value?.uhr?.position(jetzt()) ?: 0L

        /**
         * Starts [item] on the chosen target at its resume position. Returns false if no target
         * is chosen (then the phone plays it itself).
         */
        @MainThread
        fun abspielen(item: BaseItem): Boolean {
            val a = auswahl.value ?: return false
            val z = _ziel.value ?: return false
            befehlAusfuehren(
                a,
                meldungBeiErfolg = { context.getString(R.string.handy_remote_starting, item.name ?: "", z.name) },
            ) { id ->
                api.sessionApi.play(
                    sessionId = id,
                    playCommand = PlayCommand.PLAY_NOW,
                    itemIds = listOf(item.id),
                    startPositionTicks = startTicks(item),
                )
            }
            return true
        }

        @MainThread
        fun pauseUmschalten() {
            val a = auswahl.value ?: return
            val pausiertJetzt = a.uhr.istPausiert()
            befehl(a, if (pausiertJetzt) PlaystateCommand.UNPAUSE else PlaystateCommand.PAUSE) {
                a.uhr.pausiertGesetzt(!pausiertJetzt, jetzt())
            }
        }

        @MainThread
        fun springen(deltaMs: Long) {
            suchen(position() + deltaMs)
        }

        @MainThread
        fun suchen(zielMs: Long) {
            val a = auswahl.value ?: return
            val ms = zielMs.coerceAtLeast(0)
            befehl(a, PlaystateCommand.SEEK, ms * TICKS_PRO_MS) { a.uhr.gesucht(ms, jetzt()) }
        }

        @MainThread
        fun stoppen() {
            val a = auswahl.value ?: return
            befehl(a, PlaystateCommand.STOP) {}
        }

        private fun befehl(
            a: Auswahl,
            kommando: PlaystateCommand,
            ticks: Long? = null,
            vorher: () -> Unit,
        ) {
            vorher()
            _anzeige.value = _anzeige.value?.copy(pausiert = a.uhr.istPausiert())
            befehlAusfuehren(a) { id ->
                api.sessionApi.sendPlaystateCommand(
                    sessionId = id,
                    command = kommando,
                    seekPositionTicks = ticks,
                )
            }
        }

        private fun befehlAusfuehren(
            a: Auswahl,
            meldungBeiErfolg: (() -> String)? = null,
            senden: suspend (String) -> Unit,
        ) {
            a.offeneBefehle++
            a.abfrage.value?.cancel()
            // Commands to the same device stay in order across selection changes.
            val vorheriger = letzteBefehle[a.geraeteId]
            val befehl =
                viewModelScope.launch(start = CoroutineStart.LAZY) {
                    try {
                        vorheriger?.join()
                        val id = a.sitzungId ?: sitzungVon(sitzungen(), a.geraeteId)?.id
                        if (id != null) {
                            a.sitzungId = id
                            withContext(WholphinDispatchers.IO) { senden(id) }
                            if (meldungBeiErfolg != null) hinweis(a, meldungBeiErfolg)
                        } else {
                            nichtErreichbar(a)
                        }
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.w(ex, "chillfin: remote command failed")
                        nichtErreichbar(a)
                    } finally {
                        if (letzteBefehle[a.geraeteId] === currentCoroutineContext()[Job]) {
                            letzteBefehle.remove(a.geraeteId)
                        }
                        a.offeneBefehle--
                        // A burst of commands needs one status request, started after the last send.
                        abfrageStarten(a)
                    }
                }
            letzteBefehle[a.geraeteId] = befehl
            befehl.start()
        }

        private fun nichtErreichbar(a: Auswahl) =
            hinweis(a) { context.getString(R.string.handy_remote_unreachable, _ziel.value?.name.orEmpty()) }

        private fun hinweis(a: Auswahl, text: () -> String) {
            if (auswahl.value === a) Toast.makeText(context, text(), Toast.LENGTH_SHORT).show()
        }
    }
