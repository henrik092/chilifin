package com.github.damontecres.wholphin.ui.chili

// ChiliFin's own file, not from Wholphin.
// Owns the account-wide playback profile (app.chilifin.shared.profile.PlaybackSync) of the
// signed-in session. One sync object and one local cache per server and user; a new session
// (other account, server address or token) gets a new object with its own API client, so nothing
// from one account is ever shown to or uploaded for another.

import android.content.Context
import android.content.SharedPreferences
import app.chilifin.player.ProfileState
import app.chilifin.shared.profile.PlaybackSync
import com.github.damontecres.wholphin.data.CurrentUser
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.JellyfinUser
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PlaybackProfileService
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        val serverRepository: ServerRepository,
    ) {
        private val store: SharedPreferences by lazy { context.getSharedPreferences(STORE, Context.MODE_PRIVATE) }

        // refresh() and select() must run on the UI dispatcher (PlaybackSync's contract).
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        private data class Session(
            val serverId: UUID,
            val url: String,
            val userId: UUID,
            val token: String?,
        )

        private class Entry(
            val session: Session,
            val sync: PlaybackSync,
        ) {
            // Uploads requested while one runs collapse into one more round (e.g. slider steps).
            val signals = Channel<Unit>(Channel.CONFLATED)
        }

        private val entries = HashMap<String, Entry>()

        /**
         * The sync of [current], created on first use. Cheap and side-effect free, so it can be
         * called from any flow or composition. Null when nobody is signed in.
         */
        fun syncFor(current: CurrentUser?): PlaybackSync? {
            val (server, user) = current ?: return null
            val session = Session(server.id, server.url, user.id, user.accessToken)
            val key = cacheKey(server.id, user.id)
            synchronized(entries) {
                val old = entries[key]
                if (old != null && old.session == session) return old.sync
                // Never use the mutable global client: an upload must not cross a user switch.
                val api = serverRepository.jellyfin.createApi(server.url, accessToken = user.accessToken)
                val sync = PlaybackSync(api, user.id, store.getString(key, null)) { encoded ->
                    // A late response from the previous token must not replace the new session's cache.
                    synchronized(entries) {
                        if (entries[key]?.session == session) store.edit().putString(key, encoded).apply()
                    }
                }
                val entry = Entry(session, sync)
                entries[key] = entry
                // The old session's last requested upload still finishes with its own client.
                old?.signals?.close()
                scope.launch { entry.signals.consumeEach { entry.sync.refresh() } }
                return sync
            }
        }

        /** The sync of the session signed in right now */
        fun current(): PlaybackSync? = syncFor(serverRepository.current.value)

        /** The signed-in account's explicit choices; empty without an account. Follows switches at once. */
        @OptIn(ExperimentalCoroutinesApi::class)
        val values: Flow<Map<String, String>> =
            serverRepository.current.flatMapLatest { syncFor(it)?.values ?: flowOf(emptyMap()) }

        /** The current account's choices right now, for code outside of flows */
        fun valuesNow(): Map<String, String> = current()?.values?.value.orEmpty()

        /** Offline downloads belong to the account that fetched them, even on a cold start. */
        fun cachedValues(serverId: UUID, userId: UUID): Map<String, String> =
            ProfileState.decode(store.getString(cacheKey(serverId, userId), null)).values()

        /** Pair each Room row with its own profile. Two independent account flows can briefly
         * combine a new user's Room data with the previous user's preferences during a switch. */
        @OptIn(ExperimentalCoroutinesApi::class)
        val users: Flow<Pair<JellyfinUser?, Map<String, String>>> =
            serverRepository.currentUserFlow.flatMapLatest { user ->
                val current = serverRepository.current.value
                val owner = current?.takeIf { it.server.id == user?.serverId && it.user.id == user.id }
                val profile = syncFor(owner)?.values ?: flowOf(emptyMap())
                profile.map { user to it }
            }

        /**
         * Applies explicit user choices to [sync] (default: the current session) and uploads them.
         * Call from the main thread. Returns false without a session; callers then keep the old
         * per-device behavior.
         */
        fun select(
            changes: Map<String, String>,
            sync: PlaybackSync? = current(),
        ): Boolean {
            if (sync == null) return false
            if (changes.isNotEmpty()) {
                sync.select(changes)
                refreshNow(sync)
            }
            return true
        }

        /** Starts a refresh outside of the screen's loop, e.g. right after a choice or on "retry" */
        fun refreshNow(sync: PlaybackSync) {
            val entry = synchronized(entries) { entries.values.firstOrNull { it.sync === sync } }
            if (entry == null || entry.signals.trySend(Unit).isFailure) {
                // A replaced session: upload its last choice once more with its own client.
                scope.launch { sync.refresh() }
            }
        }

        companion object {
            const val STORE = "chilifin-playback-profile"

            fun cacheKey(
                serverId: UUID,
                userId: UUID,
            ) = "$serverId:$userId"
        }
    }
