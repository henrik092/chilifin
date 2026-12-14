package app.chilifin.shared.theme

import app.chilifin.player.ThemeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.displayPreferencesApi
import org.jellyfin.sdk.model.UUID
import kotlin.time.Clock

/**
 * Only explicit choices carry a timestamp: `NAME:<time>` is an unsent edit, `NAME:c<time>` a
 * confirmed one, kept to repair a later rollback by another device. `NAME:r<time>` is a remote
 * edit taken over, kept so an older answer cannot replace it. A plain `NAME`, the confirmed and
 * the remote form never cause a POST on their own; older versions read all three as plain values.
 */
data class CachedTheme(
    val theme: PlayerTheme,
    val pendingAt: Long? = null,
    val confirmedAt: Long? = null,
    val observedAt: Long? = null,
) {
    fun encode(): String = when {
        pendingAt != null -> "${theme.name}:$pendingAt"
        confirmedAt != null -> "${theme.name}:c$confirmedAt"
        observedAt != null -> "${theme.name}:r$observedAt"
        else -> theme.name
    }

    companion object {
        fun decode(raw: String?): CachedTheme? {
            val theme = PlayerTheme.parse(raw?.substringBefore(':')) ?: return null
            val time = raw?.substringAfter(':', "").orEmpty()
            val marker = time.firstOrNull()
            if (marker == 'c' || marker == 'r') {
                val stamp = time.drop(1).takeIf { it.isNotEmpty() && it.all { c -> c in '0'..'9' } }
                    ?.toLongOrNull()?.takeIf { it > 0 }
                return if (marker == 'c') CachedTheme(theme, confirmedAt = stamp) else CachedTheme(theme, observedAt = stamp)
            }
            return CachedTheme(theme, time.toLongOrNull()?.takeIf { it > 0 })
        }
    }
}

/**
 * One instance per signed-in session. The merge rules live in [ThemeState] and are shared with
 * the browser. Call [select] and [refresh] from the UI dispatcher.
 */
class ThemeSync(
    private val api: ApiClient,
    private val userId: UUID,
    initial: CachedTheme?,
    private val cache: (CachedTheme) -> Unit,
) {
    private val state = ThemeState(initial?.theme?.name, initial?.pendingAt, initial?.confirmedAt, initial?.observedAt)
    private var cached = initial
    private val current = MutableStateFlow(initial?.theme)
    val theme: StateFlow<PlayerTheme?> = current
    private val failure = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = failure

    private val mutex = Mutex()
    private var queued = false

    /** Explicit choices are the only source of writes, even when choosing the current default. */
    fun select(value: PlayerTheme) {
        if (state.select(value.name, Clock.System.now().toEpochMilliseconds())) publish()
    }

    /**
     * Reads, merges and writes a pending choice. Calls during a running round collapse into one
     * follow-up round, which sees the latest choice, so rapid taps do not queue requests.
     */
    suspend fun refresh() {
        if (queued) return
        queued = true
        try {
            mutex.lock()
        } finally {
            queued = false
        }
        try {
            val remote = api.displayPreferencesApi.getDisplayPreferences(ThemeState.ID, userId, ThemeState.CLIENT).content
            currentCoroutineContext().ensureActive()
            val prefs = remote.customPrefs
            val updates = state.merge(prefs)
            publish()
            if (updates != null) {
                // Other keys of the document are written back unchanged.
                api.displayPreferencesApi.updateDisplayPreferences(
                    ThemeState.ID, userId, ThemeState.CLIENT, remote.copy(customPrefs = prefs + updates),
                )
                currentCoroutineContext().ensureActive()
                // A new selection made while this POST was running still needs its own upload.
                if (state.confirm(updates)) publish()
            }
            failure.value = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Keep the last local color and retry at the next foreground refresh.
            failure.value = true
        } finally {
            mutex.unlock()
        }
    }

    private fun publish() {
        val theme = PlayerTheme.parse(state.theme) ?: return
        current.value = theme
        val next = CachedTheme(theme, state.pendingAt, state.confirmedAt, state.observedAt)
        if (next != cached) {
            cached = next
            cache(next)
        }
    }
}
