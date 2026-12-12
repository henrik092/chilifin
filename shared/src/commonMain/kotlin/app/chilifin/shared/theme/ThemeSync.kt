package app.chilifin.shared.theme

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

// A separate client keeps read-modify-write independent of Wholphin's home screen preferences.
private const val CLIENT = "ChiliFin.Theme"
private const val ID = "default"
private const val COLOR = "theme"
private const val CHANGED = "changedAt"

/** Only unsent local edits have a timestamp. A plain cached value must never cause a POST. */
data class CachedTheme(val theme: PlayerTheme, val pendingAt: Long? = null) {
    fun encode(): String = if (pendingAt == null) theme.name else "${theme.name}:$pendingAt"

    companion object {
        fun decode(raw: String?): CachedTheme? {
            val theme = PlayerTheme.parse(raw?.substringBefore(':')) ?: return null
            return CachedTheme(theme, raw?.substringAfter(':', "")?.toLongOrNull()?.takeIf { it > 0 })
        }
    }
}

/** One instance per signed-in session. Call from the UI dispatcher, including refresh. */
class ThemeSync(
    private val api: ApiClient,
    private val userId: UUID,
    initial: CachedTheme?,
    private val cache: (CachedTheme) -> Unit,
) {
    private val current = MutableStateFlow(initial?.theme)
    val theme: StateFlow<PlayerTheme?> = current
    private val failure = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = failure

    private class Selection(val theme: PlayerTheme, val time: Long)
    private var pending = initial?.pendingAt?.let { Selection(initial.theme, it) }
    private val mutex = Mutex()
    private var lastObservedChange = initial?.pendingAt ?: 0L

    /** Explicit choices are the only source of writes, even when choosing the current default. */
    fun select(value: PlayerTheme) {
        // An explicit choice after seeing a remote edit supersedes it even on a slower clock.
        val next = if (lastObservedChange == Long.MAX_VALUE) Long.MAX_VALUE else lastObservedChange + 1
        val time = maxOf(Clock.System.now().toEpochMilliseconds(), next)
        lastObservedChange = time
        pending = Selection(value, time)
        current.value = value
        cache(CachedTheme(value, time))
    }

    suspend fun refresh() = mutex.withLock {
        try {
            val remote = api.displayPreferencesApi.getDisplayPreferences(ID, userId, CLIENT).content
            currentCoroutineContext().ensureActive()
            val prefs = remote.customPrefs
            val selected = pending
            val serverTheme = PlayerTheme.parse(prefs[COLOR])
            val changed = prefs[CHANGED]?.toLongOrNull() ?: 0L
            lastObservedChange = maxOf(lastObservedChange, changed)
            if (selected != null && selected.theme == serverTheme && selected.time == changed) {
                // A previous POST succeeded but its response never reached this device.
                pending = null
                cache(CachedTheme(selected.theme))
            } else if (selected != null && (prefs[COLOR] == null || selected.time >= changed)) {
                val updates = mapOf(COLOR to selected.theme.name, CHANGED to selected.time.toString())
                api.displayPreferencesApi.updateDisplayPreferences(
                    ID, userId, CLIENT, remote.copy(customPrefs = prefs + updates),
                )
                currentCoroutineContext().ensureActive()
                // A new selection made while this POST was running still needs its own upload.
                if (pending === selected) {
                    pending = null
                    cache(CachedTheme(selected.theme))
                }
            } else if (selected != null && serverTheme == null) {
                // A newer client chose a color we cannot render. Keep our local fallback,
                // but discard the stale upload, including its on-disk retry marker.
                pending = null
                cache(CachedTheme(selected.theme))
            } else if (serverTheme != null) {
                pending = null
                if (selected != null || current.value != serverTheme) {
                    current.value = serverTheme
                    cache(CachedTheme(serverTheme))
                }
            }
            failure.value = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Keep the last local color and retry at the next foreground refresh.
            failure.value = true
        }
    }
}
