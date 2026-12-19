package app.chilifin.shared.store

import app.chilifin.player.QualityLimits
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** The server the app is connected to. */
@Serializable
data class StoredServer(
    val id: String,
    val name: String,
    val address: String,
)

/** A user on a server. Access tokens are stored separately ([SettingsStore.loadAccounts]). */
@Serializable
data class StoredUser(
    val id: String,
    val name: String,
)

/**
 * Everything the app remembers except saved accounts and their tokens. [deviceId] identifies this
 * installation and never changes; the first account taken over from a single-account version
 * keeps it as its server device id. [server] is the last server signed in to (start of the next
 * sign-in). [user] is only read once, to take over a sign-in from before saved accounts.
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
    /**
     * Local copy of each account's synced player profile, keyed by "serverId:userId". The value
     * is PlaybackSync's own cache format; one account never reads another account's entry.
     */
    val playbackProfiles: Map<String, String> = emptyMap(),
    /** Local navigation choices. Server and user form the key, just as for player profiles. */
    val browsing: Map<String, BrowseSettings> = emptyMap(),
    /** Local UI language tag, or null for the system default. */
    val uiLanguage: String? = null,
    /** Set on a new installation only. Legacy settings already follow the user's preference. */
    val languageSetupPending: Boolean = false,
)

/**
 * Device-local playback choices. Zero means no episode limit, bitrate limit or resolution limit
 * respectively. Bitrate, maximum resolution and ASS space stay per device. The other fields are the fallback for account
 * settings that an account has not chosen yet (PlayerPrefs.effective); the PC app no longer
 * changes them.
 */
@Serializable
data class PlaybackSettings(
    val autoPlayNext: Boolean = true,
    val stillWatchingEpisodes: Int = 3,
    val skipButtonSeconds: Int = 5,
    val bitrateMbps: Int = 0,
    val reserveAssSpace: Boolean = false,
    /**
     * Maximum picture height in pixels (QualityLimits, the same values as Android's
     * `MaxResolution`); 0 = no limit. Stored under the shared key "maxResolution".
     */
    val maxResolution: Int = QualityLimits.NO_LIMIT,
    /** Look of text subtitles on this device; never synced to the account. */
    val captions: CaptionSettings = CaptionSettings(),
    // Kept in a separate file so a running pre-upgrade player cannot erase these choices.
    @Transient val skipBackSeconds: Int = DEFAULT_SKIP_BACK_SECONDS,
    @Transient val skipForwardSeconds: Int = DEFAULT_SKIP_FORWARD_SECONDS,
) {
    fun normalized() = copy(
        stillWatchingEpisodes = stillWatchingEpisodes.takeIf { it in episodeLimits } ?: 3,
        skipButtonSeconds = skipButtonSeconds.coerceIn(3, 15),
        bitrateMbps = bitrateMbps.takeIf { it in bitrateLimits } ?: 0,
        maxResolution = QualityLimits.resolution(maxResolution),
        captions = captions.normalized(),
        skipBackSeconds = normalizeManualSkip(skipBackSeconds, DEFAULT_SKIP_BACK_SECONDS),
        skipForwardSeconds = normalizeManualSkip(skipForwardSeconds, DEFAULT_SKIP_FORWARD_SECONDS),
    )

    val maxBitrate: Int? get() = bitrateMbps.takeIf { it in bitrateLimits && it > 0 }?.times(1_000_000)

    /** The height limit as a valid choice; anything unknown means no limit (0). */
    val maxHeight: Int get() = QualityLimits.resolution(maxResolution)

    companion object {
        const val DEFAULT_SKIP_BACK_SECONDS = 10
        const val DEFAULT_SKIP_FORWARD_SECONDS = 30
        const val MIN_MANUAL_SKIP_SECONDS = 5
        const val MAX_MANUAL_SKIP_SECONDS = 60
        const val MANUAL_SKIP_STEP_SECONDS = 5
        val episodeLimits = listOf(0, 2, 3, 5)
        val bitrateLimits = listOf(0) + QualityLimits.bitrateMbps
        val manualSkipSeconds = (MIN_MANUAL_SKIP_SECONDS..MAX_MANUAL_SKIP_SECONDS step MANUAL_SKIP_STEP_SECONDS).toList()

        private fun normalizeManualSkip(seconds: Int, default: Int): Int {
            if (seconds <= 0) return default
            val clamped = seconds.coerceIn(MIN_MANUAL_SKIP_SECONDS, MAX_MANUAL_SKIP_SECONDS)
            return ((clamped + MANUAL_SKIP_STEP_SECONDS / 2) / MANUAL_SKIP_STEP_SECONDS) * MANUAL_SKIP_STEP_SECONDS
        }
    }
}

/**
 * Persistence for [AppSettings] and the saved accounts. Accounts with their tokens live in their
 * own place so a platform can protect them more strictly (owner-only file, keystore).
 */
interface SettingsStore {
    fun loadSettings(): AppSettings?
    fun saveSettings(settings: AppSettings)

    /** The single token of versions before saved accounts; read once to take it over. */
    fun loadToken(): String?

    /** null deletes the token. */
    fun saveToken(token: String?)

    /**
     * Saved accounts; empty when there are none or the stored list cannot be read. Entries that
     * cannot be used ([StoredAccount.isUsable]) are left out and reported by [accountsProblem].
     */
    fun loadAccounts(): StoredAccounts

    /**
     * Saves the accounts. A store that found damaged or unusable account data keeps a copy of it
     * before it writes over it, and throws instead of writing over data it could not copy.
     */
    fun saveAccounts(accounts: StoredAccounts)

    /**
     * Where a copy of damaged or unusable account data was kept since this store was opened (a
     * path; the account file itself if it could not be read), or null when the stored accounts
     * were fine. Such data is never used to sign in.
     */
    fun accountsProblem(): String? = null

    /**
     * Reads, changes and saves the settings. A store that can be used from several threads makes
     * this one step against its own [loadSettings] and [saveSettings]. Without settings it does
     * nothing.
     */
    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        loadSettings()?.let { saveSettings(transform(it)) }
    }
}

/** In-memory store for tests and for running without persistence. */
class MemorySettingsStore(
    private var settings: AppSettings? = null,
    private var token: String? = null,
    private var accounts: StoredAccounts = StoredAccounts(),
) : SettingsStore {
    override fun loadSettings() = settings
    override fun saveSettings(settings: AppSettings) { this.settings = settings }
    override fun loadToken() = token
    override fun saveToken(token: String?) { this.token = token }
    override fun loadAccounts() = accounts
    override fun saveAccounts(accounts: StoredAccounts) { this.accounts = accounts }
}
