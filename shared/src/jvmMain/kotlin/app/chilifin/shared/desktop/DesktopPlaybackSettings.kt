package app.chilifin.shared.desktop

import app.chilifin.player.PlayerPolicy
import app.chilifin.shared.auth.Session
import app.chilifin.shared.playback.PlayerPrefs
import app.chilifin.shared.playback.syncFallback
import app.chilifin.shared.profile.PlaybackSync
import app.chilifin.shared.runCatchingCancellable
import app.chilifin.shared.store.SettingsStore
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The account player settings of one server/user session on the PC: the synced profile
 * ([PlaybackSync]), its local cache in `settings.json` under "serverId:userId", and this
 * device's earlier choices as fallback. A new session gets a new instance; nothing of one
 * account is ever written to or read from another account's entry.
 *
 * [select] and [refreshOnRequest] run on the UI dispatcher, like PlaybackSync requires.
 */
class DesktopPlaybackSettings(private val session: Session, private val store: SettingsStore) {
    private val cacheKey = profileKey(session.server.id, session.user.id)
    private val writeFailure = MutableStateFlow(false)
    private var unsaved: String? = null
    private val requests = Channel<Unit>(Channel.CONFLATED)

    /** The device's choices from before account sync. Read once; the PC app no longer changes them. */
    val fallback: Map<String, String> = runCatchingCancellable { store.loadSettings()?.playback?.syncFallback() }
        .getOrNull().orEmpty()

    private val sync = PlaybackSync(
        session.api,
        session.userId,
        runCatchingCancellable { store.loadSettings()?.playbackProfiles?.get(cacheKey) }.getOrNull(),
        ::save,
    )

    /** Explicit account choices only (sparse). */
    val values: StateFlow<Map<String, String>> = sync.values
    val failed: StateFlow<Boolean> = sync.failed
    val pending: StateFlow<Boolean> = sync.pending
    val cacheFailed: StateFlow<Boolean> = writeFailure

    /** What the player uses right now. Read at the start of each title for track defaults. */
    fun current(): PlayerPrefs = PlayerPrefs.effective(values.value, fallback).copy(profileLanguages = session.profileLanguages)

    private fun save(value: String) {
        val result = runCatchingCancellable {
            store.updateSettings { settings ->
                settings.copy(playbackProfiles = settings.playbackProfiles + (cacheKey to value))
            }
        }
        unsaved = if (result.isFailure) value else null
        writeFailure.value = result.isFailure
    }

    /**
     * Applies the fields the viewer just changed. Unknown keys and invalid values are dropped, so
     * only valid explicit edits reach the account.
     */
    fun select(changes: Map<String, String>) {
        val valid = changes.filter { (k, v) -> k in PlayerPrefs.SYNC_KEYS && PlayerPolicy.valid(k, v) }
        if (valid.isEmpty()) return
        sync.select(valid)
        requestRefresh()
    }

    fun requestRefresh() {
        requests.trySend(Unit)
    }

    internal suspend fun refresh() {
        unsaved?.let(::save)
        sync.refresh()
    }

    suspend fun refreshOnRequest() {
        for (request in requests) refresh()
    }

    companion object {
        fun profileKey(serverId: String, userId: String) = "$serverId:$userId"
    }
}
