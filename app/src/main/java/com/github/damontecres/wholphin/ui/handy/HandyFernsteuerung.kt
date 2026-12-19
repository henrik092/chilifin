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
import app.chilifin.shared.remote.RemoteTarget
import app.chilifin.shared.remote.remoteSessionOf
import app.chilifin.shared.remote.remoteTargets
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.services.FernStart
import com.github.damontecres.wholphin.services.HandyFernStarts
import com.github.damontecres.wholphin.services.TICKS_PRO_MS
import com.github.damontecres.wholphin.services.UserPreferencesService
import com.github.damontecres.wholphin.ui.chili.forPlayback
import com.github.damontecres.wholphin.ui.chili.uiString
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.PlayCommand
import org.jellyfin.sdk.model.api.PlaystateCommand
import org.jellyfin.sdk.model.api.SessionInfoDto
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject
import kotlin.math.abs

private const val ABFRAGE_MS = 2_000L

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
        preferences: UserPreferencesService,
    ) : ViewModel() {
        /** "Play" commands other devices sent to this phone; [HandyApp] opens the player for them. */
        val eingehendeStarts: SharedFlow<FernStart> = handyFernStarts.starts

        internal val steps =
            preferences.flow.map { current ->
                val playback = current.forPlayback().appPreferences.playbackPreferences
                spielerSpruenge(playback.skipForwardMs, playback.skipBackMs, playback.skipBackOnResumeSeconds)
            }.distinctUntilChanged()

        private val _ziel = MutableStateFlow<RemoteTarget?>(null)

        /** Chosen target, null = this phone. */
        val ziel: StateFlow<RemoteTarget?> = _ziel

        private val _ziele = MutableStateFlow<DataLoadingState<List<RemoteTarget>>>(DataLoadingState.Pending)
        val ziele: StateFlow<DataLoadingState<List<RemoteTarget>>> = _ziele

        private val _anzeige = MutableStateFlow<FernAnzeige?>(null)
        val anzeige: StateFlow<FernAnzeige?> = _anzeige

        // A new selection has its own identity, even when returning to the same device.
        // Selection changes, request bookkeeping and publication all run on Main.
        private class Auswahl(val target: RemoteTarget, val serverId: UUID, val userId: UUID) {
            val uhr = FernUhr()
            var verifiedAt: Long? = null
            val abfrage = MutableStateFlow<Job?>(null)
            var offeneBefehle = 0
        }

        private val auswahl = MutableStateFlow<Auswahl?>(null)
        private val letzteBefehle = mutableMapOf<String, Job>()

        private fun jetzt() = SystemClock.elapsedRealtime()

        private suspend fun sitzungen(userId: UUID): List<SessionInfoDto> =
            withContext(WholphinDispatchers.IO) {
                api.sessionApi.getSessions(controllableByUserId = userId).content
            }

        private fun current(a: Auswahl): Boolean =
            serverRepository.currentUser?.let { it.id == a.userId && it.serverId == a.serverId } == true

        private suspend fun confirm(a: Auswahl): SessionInfoDto? {
            if (!current(a)) return null
            val sessions = sitzungen(a.userId)
            currentCoroutineContext().ensureActive()
            if (!current(a)) return null
            val match = remoteSessionOf(sessions, a.target, a.userId, api.deviceInfo.id)
            a.verifiedAt = match?.let { jetzt() }
            return match
        }

        private var suche: Job? = null

        /** Keep the existing rows in place during automatic refreshes. */
        fun zieleLaden(leise: Boolean = false) {
            if (suche?.isActive == true) return
            if (!leise) _ziele.value = DataLoadingState.Loading
            suche = viewModelScope.launchIO {
                _ziele.value =
                    try {
                        val owner = serverRepository.currentUser ?: error(context.uiString(R.string.handy_no_user))
                        val targets = remoteTargets(sitzungen(owner.id), owner.id, api.deviceInfo.id)
                        val current = serverRepository.currentUser
                        DataLoadingState.Success(
                            if (current?.id == owner.id && current.serverId == owner.serverId) targets else emptyList(),
                        )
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
        fun waehlen(neu: RemoteTarget?) {
            val owner = serverRepository.currentUser
            if (neu?.sessionId != auswahl.value?.target?.sessionId || auswahl.value?.let(::current) == false) {
                auswahl.value?.abfrage?.value?.cancel()
                _anzeige.value = null
                auswahl.value = if (neu != null && owner != null) Auswahl(neu, owner.serverId, owner.id) else null
            }
            _ziel.value = if (owner == null) null else neu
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
                val sitzung = confirm(a)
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
                a.verifiedAt = null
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
                start = true,
                meldungBeiErfolg = { context.uiString(R.string.handy_remote_starting, item.name ?: "", z.name) },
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
            start: Boolean = false,
            meldungBeiErfolg: (() -> String)? = null,
            senden: suspend (String) -> Unit,
        ) {
            a.offeneBefehle++
            a.abfrage.value?.cancel()
            // Commands to the same session stay in order across selection changes.
            val vorheriger = letzteBefehle[a.target.sessionId]
            val befehl =
                viewModelScope.launch(start = CoroutineStart.LAZY) {
                    try {
                        vorheriger?.join()
                        // Always confirm a start. Only reuse a recent check within a burst of controls.
                        val fresh = !start && a.verifiedAt?.let { jetzt() - it in 0L..1_000L } == true
                        if (current(a) && (fresh || confirm(a) != null)) {
                            val sent = withContext(WholphinDispatchers.IO) {
                                if (!current(a)) return@withContext false
                                senden(a.target.sessionId)
                                true
                            }
                            if (!sent) return@launch
                            if (meldungBeiErfolg != null) hinweis(a, meldungBeiErfolg)
                        } else {
                            nichtErreichbar(a)
                        }
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        a.verifiedAt = null
                        Timber.w(ex, "chillfin: remote command failed")
                        nichtErreichbar(a)
                    } finally {
                        if (letzteBefehle[a.target.sessionId] === currentCoroutineContext()[Job]) {
                            letzteBefehle.remove(a.target.sessionId)
                        }
                        a.offeneBefehle--
                        // A burst of commands needs one status request, started after the last send.
                        abfrageStarten(a)
                    }
                }
            letzteBefehle[a.target.sessionId] = befehl
            befehl.start()
        }

        private fun nichtErreichbar(a: Auswahl) =
            hinweis(a) { context.uiString(R.string.handy_remote_unreachable, _ziel.value?.name.orEmpty()) }

        private fun hinweis(a: Auswahl, text: () -> String) {
            if (auswahl.value === a) Toast.makeText(context, text(), Toast.LENGTH_SHORT).show()
        }
    }
