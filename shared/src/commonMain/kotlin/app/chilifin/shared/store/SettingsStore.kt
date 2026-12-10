package app.chilifin.shared.store

import kotlinx.serialization.Serializable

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
)

/**
 * Persistence for [AppSettings] and the access token. The token lives in its own place so a
 * platform can protect it more strictly (owner-only file, keystore).
 */
interface SettingsStore {
    fun loadSettings(): AppSettings?
    fun saveSettings(settings: AppSettings)
    /** Changes only the requested fields; persistent stores serialize concurrent updates. */
    fun updateSettings(update: (AppSettings) -> AppSettings) {
        loadSettings()?.let { saveSettings(update(it)) }
    }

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
