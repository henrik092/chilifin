package app.chilifin.shared.store

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** The server the app is connected to. */
@Serializable
data class StoredServer(
    val id: String,
    val name: String,
    val address: String,
)

/** The signed-in user. The access token is stored separately ([SettingsStore.loadToken]). */
@Serializable
data class StoredUser(
    val id: String,
    val name: String,
)

/**
 * Everything the app remembers except the access token. [deviceId] identifies this installation
 * on the server ("Devices" in the Jellyfin dashboard) and never changes.
 */
@Serializable
data class AppSettings(
    val deviceId: String,
    val server: StoredServer? = null,
    val user: StoredUser? = null,
    val lastAddress: String? = null,
    val volume: Int = 100,
    val themes: Map<String, String> = emptyMap(),
    val playback: PlaybackSettings = PlaybackSettings(),
)

/** Device-local playback choices. Zero means no episode limit or no bitrate limit respectively. */
@Serializable
data class PlaybackSettings(
    val autoPlayNext: Boolean = true,
    val stillWatchingEpisodes: Int = 3,
    val skipButtonSeconds: Int = 5,
    val bitrateMbps: Int = 0,
    val reserveAssSpace: Boolean = false,
    // Kept in a separate file so a running pre-upgrade player cannot erase these choices.
    @Transient val skipBackSeconds: Int = DEFAULT_SKIP_BACK_SECONDS,
    @Transient val skipForwardSeconds: Int = DEFAULT_SKIP_FORWARD_SECONDS,
) {
    fun normalized() = copy(
        stillWatchingEpisodes = stillWatchingEpisodes.takeIf { it in episodeLimits } ?: 3,
        skipButtonSeconds = skipButtonSeconds.coerceIn(3, 15),
        bitrateMbps = bitrateMbps.takeIf { it in bitrateLimits } ?: 0,
        skipBackSeconds = normalizeManualSkip(skipBackSeconds, DEFAULT_SKIP_BACK_SECONDS),
        skipForwardSeconds = normalizeManualSkip(skipForwardSeconds, DEFAULT_SKIP_FORWARD_SECONDS),
    )

    val maxBitrate: Int? get() = bitrateMbps.takeIf { it in bitrateLimits && it > 0 }?.times(1_000_000)

    companion object {
        const val DEFAULT_SKIP_BACK_SECONDS = 10
        const val DEFAULT_SKIP_FORWARD_SECONDS = 30
        const val MIN_MANUAL_SKIP_SECONDS = 5
        const val MAX_MANUAL_SKIP_SECONDS = 60
        const val MANUAL_SKIP_STEP_SECONDS = 5
        val episodeLimits = listOf(0, 2, 3, 5)
        val bitrateLimits = listOf(0, 2, 4, 8, 12, 20, 40, 80)
        val manualSkipSeconds = (MIN_MANUAL_SKIP_SECONDS..MAX_MANUAL_SKIP_SECONDS step MANUAL_SKIP_STEP_SECONDS).toList()

        private fun normalizeManualSkip(seconds: Int, default: Int): Int {
            if (seconds <= 0) return default
            val clamped = seconds.coerceIn(MIN_MANUAL_SKIP_SECONDS, MAX_MANUAL_SKIP_SECONDS)
            return ((clamped + MANUAL_SKIP_STEP_SECONDS / 2) / MANUAL_SKIP_STEP_SECONDS) * MANUAL_SKIP_STEP_SECONDS
        }
    }
}

/**
 * Persistence for [AppSettings] and the access token. The token lives in its own place so a
 * platform can protect it more strictly (owner-only file, keystore).
 */
interface SettingsStore {
    fun loadSettings(): AppSettings?
    fun saveSettings(settings: AppSettings)
    fun loadToken(): String?

    /** null deletes the token. */
    fun saveToken(token: String?)
}

/** In-memory store for tests and for running without persistence. */
class MemorySettingsStore(
    private var settings: AppSettings? = null,
    private var token: String? = null,
) : SettingsStore {
    override fun loadSettings() = settings
    override fun saveSettings(settings: AppSettings) { this.settings = settings }
    override fun loadToken() = token
    override fun saveToken(token: String?) { this.token = token }
}
