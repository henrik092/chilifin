package app.chilifin.shared.profile

import app.chilifin.player.ProfileState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.displayPreferencesApi
import org.jellyfin.sdk.model.UUID
import kotlin.time.Clock

/**
 * Account-wide playback settings of one signed-in session (one server and user). The merge rules
 * live in [ProfileState] and are shared with the browser. Create a new instance with a
 * session-bound [ApiClient] and that session's cache after every account switch.
 *
 * [initial] is the last string passed to [cache] for this server and user, or null.
 * Call [select] and [refresh] from the UI dispatcher. Callers refresh on start, on foreground or
 * reconnect, every 60 seconds while active and right after [select], through a conflated signal.
 */
class PlaybackSync(
    private val api: ApiClient,
    private val userId: UUID,
    initial: String?,
    private val cache: (String) -> Unit,
) {
    private val state = ProfileState.decode(initial)
    private var cached = initial
    private val current = MutableStateFlow(state.values())
    private val failure = MutableStateFlow(false)
    private val unsent = MutableStateFlow(state.hasPending)
    private val mutex = Mutex()

    /** Sparse validated overrides; missing keys fall back to device settings or defaults. */
    val values: StateFlow<Map<String, String>> = current
    val failed: StateFlow<Boolean> = failure

    /** True while explicit edits are not confirmed by the server. */
    val pending: StateFlow<Boolean> = unsent

    /** Applies explicit user choices at once and keeps them for upload, also across restarts. */
    fun select(changes: Map<String, String>) {
        if (state.select(changes, Clock.System.now().toEpochMilliseconds())) publish()
    }

    /**
     * Reads, merges and, only for pending edits, writes. Every round reads the current server
     * state first. Another device can still race the write. The next read confirms or repairs it.
     */
    suspend fun refresh() = mutex.withLock {
        try {
            for (round in 0..MAX_WRITES) {
                val remote = api.displayPreferencesApi.getDisplayPreferences(ProfileState.ID, userId, ProfileState.CLIENT).content
                currentCoroutineContext().ensureActive()
                val updates = state.merge(remote.customPrefs)
                publish()
                // Still unconfirmed after several writes: leave it for the next refresh.
                if (updates == null || round == MAX_WRITES) break
                api.displayPreferencesApi.updateDisplayPreferences(
                    ProfileState.ID,
                    userId,
                    ProfileState.CLIENT,
                    remote.copy(customPrefs = remote.customPrefs + updates),
                )
                currentCoroutineContext().ensureActive()
            }
            failure.value = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Keep local values and pending edits; the next refresh retries.
            failure.value = true
        }
    }

    private fun publish() {
        current.value = state.values()
        unsent.value = state.hasPending
        val encoded = state.encode()
        if (encoded != cached) {
            // If storing fails, the next change or refresh tries again.
            cache(encoded)
            cached = encoded
        }
    }

    private companion object {
        const val MAX_WRITES = 3
    }
}
