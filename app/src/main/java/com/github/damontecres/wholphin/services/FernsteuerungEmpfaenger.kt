package com.github.damontecres.wholphin.services

// chillfin: own file for remote control (plan step 2.6), not from Wholphin.
// Wholphin's TV app could only pause, seek and stop a running playback from outside
// (PlaybackViewModel.handlePlaystateRequest). This class adds Jellyfin's "Play" command, so the
// phone (or Jellyfin Web's cast menu) can start a title on the TV while ChiliFin is open there.

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.ui.handy.istHandy
import com.github.damontecres.wholphin.ui.nav.Destination
import dagger.hilt.android.qualifiers.ActivityContext
import dagger.hilt.android.scopes.ActivityScoped
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import org.jellyfin.sdk.model.api.PlayCommand
import org.jellyfin.sdk.model.api.PlayRequest
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.milliseconds

/** What a remote "Play" command asks for, reduced to what ChiliFin's players can do. */
data class FernStart(
    val itemId: UUID,
    val positionMs: Long,
    val zufall: Boolean,
)

/**
 * Turns Jellyfin's [PlayRequest] into a [FernStart], or null if ChiliFin does not support it.
 *
 * - Only "play now" and "shuffle" start something. "Play next", "play last" and "instant mix"
 *   need a queue, which Wholphin's player does not have; they are ignored.
 * - With several items (e.g. all episodes of a season from Jellyfin Web), the one at
 *   `StartIndex` is started. Wholphin's player then continues with the next episode by itself.
 * - `MediaSourceId`, `AudioStreamIndex` and `SubtitleStreamIndex` are ignored: the TV picks
 *   version and tracks as it always does (remembered per item, otherwise by its settings).
 */
fun fernStartAus(anfrage: PlayRequest): FernStart? {
    val zufall =
        when (anfrage.playCommand) {
            PlayCommand.PLAY_NOW -> false
            PlayCommand.PLAY_SHUFFLE -> true
            else -> return null
        }
    val ids = anfrage.itemIds.orEmpty()
    if (ids.isEmpty()) return null
    val index = (anfrage.startIndex ?: 0).coerceIn(0, ids.lastIndex)
    val positionMs = (anfrage.startPositionTicks ?: 0L).coerceAtLeast(0L) / TICKS_PRO_MS
    // The start position belongs to the item at StartIndex (Jellyfin Web sends it that way).
    return FernStart(ids[index], positionMs, zufall)
}

/**
 * The player page for [start]; [nr] (1 to 999) is a running number of remote starts.
 *
 * The navigation keeps a page's ViewModel by the page's key (the destination), and only drops it
 * once the closing page has left the screen. If the same title is started again at the same
 * position (e.g. after a playback error, or right after a stop from the phone), the new page would
 * otherwise get the old ViewModel back, with its released player or error. So every remote start
 * gets its own key: the position is moved by [nr] milliseconds, which nobody can see. Rejected: an
 * extra key field in Wholphin's `Destination.Playback`.
 */
fun fernZiel(
    start: FernStart,
    nr: Int,
): Destination.Playback =
    Destination.Playback(
        itemId = start.itemId,
        positionMs = start.positionMs + nr.coerceIn(1, MAX_FERN_NR),
        shuffle = start.zufall,
    )

/** Upper end of the running number in [fernZiel] (below one second). */
const val MAX_FERN_NR = 999

/** Jellyfin counts time in ticks of 100 ns. */
const val TICKS_PRO_MS = 10_000L

/**
 * Hands remote starts to the phone UI, which has its own navigation (`ui/handy`). The TV UI does
 * not need this; there [FernsteuerungEmpfaenger] navigates directly.
 */
@Singleton
class HandyFernStarts
    @Inject
    constructor() {
        private val _starts = MutableSharedFlow<FernStart>(extraBufferCapacity = 1)
        val starts: SharedFlow<FernStart> = _starts.asSharedFlow()

        fun senden(start: FernStart) {
            _starts.tryEmit(start)
        }
    }

/**
 * Acts on Jellyfin's "Play" command (websocket `Play` message, received by
 * [FernsteuerungsVerbindung]) while the app is in the foreground and a user is signed in.
 *
 * On the TV it opens Wholphin's player ([Destination.Playback]) on top of the current page, the
 * same destination the app's `PLAYBACK` intent uses. A player that is already open is closed
 * first. On the setup pages (server or user selection, PIN) nothing happens, so a remote command
 * never skips a sign-in. On the phone it passes the start to [HandyFernStarts]. Commands that
 * arrive while the app is in the background are dropped.
 *
 * Pause, seek and stop keep working through Wholphin's own handling in the player.
 */
@ActivityScoped
class FernsteuerungEmpfaenger
    @Inject
    constructor(
        @param:ActivityContext private val context: Context,
        private val verbindung: FernsteuerungsVerbindung,
        private val serverRepository: ServerRepository,
        private val navigationManager: NavigationManager,
        private val setupNavigationManager: SetupNavigationManager,
        private val handyFernStarts: HandyFernStarts,
    ) {
        private val activity = context as AppCompatActivity
        private val handy = istHandy(context)

        /** Running number of remote starts, see [fernZiel]. */
        private var nr = 0

        init {
            verbindung.starten()
            activity.lifecycleScope.launch {
                activity.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    // Back in the foreground: do not wait for the SDK's growing reconnect pause.
                    verbindung.imVordergrund()
                    if (!handy) launch { verbindung.tvVerbindungPruefen() }
                    verbindung.anfragen.collect { anfrage ->
                        // A failing start must not end the collection (and with it remote control).
                        try {
                            behandeln(anfrage)
                        } catch (ex: CancellationException) {
                            throw ex
                        } catch (ex: Exception) {
                            Timber.e(ex, "chillfin: remote play failed")
                        }
                    }
                }
            }
        }

        private suspend fun behandeln(anfrage: PlayRequest) {
            if (serverRepository.current.value == null) {
                Timber.w("chillfin: remote play ignored, nobody signed in")
                return
            }
            val start = fernStartAus(anfrage)
            if (start == null) {
                Timber.w("chillfin: remote play command %s not supported", anfrage.playCommand)
                return
            }
            starten(start)
        }

        private suspend fun starten(start: FernStart) {
            if (handy) {
                handyFernStarts.senden(start)
                return
            }
            if (setupNavigationManager.backStack.lastOrNull() !is SetupDestination.AppContent) {
                Timber.w("chillfin: remote play ignored, no user page open (setup or sign-in)")
                return
            }
            val oben = navigationManager.backStack.lastOrNull()
            if (oben is Destination.Playback || oben is Destination.PlaybackList) {
                // Close the running player first, so it stops and reports its position. The pause
                // lets the old page start leaving the screen before the new one comes in.
                navigationManager.goBack()
                delay(PAUSE_NACH_SCHLIESSEN)
            }
            nr = nr % MAX_FERN_NR + 1
            navigationManager.navigateTo(fernZiel(start, nr))
        }

        companion object {
            private val PAUSE_NACH_SCHLIESSEN = 700.milliseconds
        }
    }
