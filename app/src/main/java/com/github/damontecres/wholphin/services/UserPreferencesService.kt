package com.github.damontecres.wholphin.services

import androidx.datastore.core.DataStore
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.ui.chili.PlaybackProfileMapping
import com.github.damontecres.wholphin.ui.chili.PlaybackProfileService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.takeWhile
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Get the current user's [UserPreferences]
 */
@Singleton
class UserPreferencesService
    @Inject
    constructor(
        private val serverRepository: ServerRepository,
        private val preferencesDataStore: DataStore<AppPreferences>,
        private val playbackProfile: PlaybackProfileService,
    ) {
        // ChiliFin: the account's explicit language choices replace the per-device ones (only the
        // settings page writes those, from Room). The device's AppPreferences stay untouched here,
        // because some pages write the whole object back; players use UserPreferences.forPlayback().
        val flow: Flow<UserPreferences> =
            combine(
                preferencesDataStore.data,
                playbackProfile.users,
            ) { appPrefs, (user, profile) ->
                UserPreferences(
                    appPrefs,
                    user?.appPreferences?.let { PlaybackProfileMapping.apply(it, profile) },
                    profile,
                )
            }

        suspend fun getCurrent(): UserPreferences = flow.first()

        /** A queue may outlive a profile refresh. Keep following the account that started it,
         * stopping on sign-out or a server/user switch rather than switching a running queue. */
        fun forCurrentSession(): Flow<UserPreferences> {
            val owner = serverRepository.current.value
            return flow.takeWhile {
                val current = serverRepository.current.value
                owner != null && current?.server?.id == owner.server.id && current.user.id == owner.user.id
            }
        }
    }
