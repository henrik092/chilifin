package com.github.damontecres.wholphin.services

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.github.damontecres.wholphin.BuildConfig
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.applyProfileLanguage
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.ui.launchDefault
import com.github.damontecres.wholphin.ui.launchIO
import dagger.hilt.android.qualifiers.ActivityContext
import dagger.hilt.android.scopes.ActivityScoped
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.supervisorScope
import timber.log.Timber
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

/**
 * Listens for JF user switching in the app to also switch other settings like Seerr user/server
 */
@ActivityScoped
class UserSwitchListener
    @Inject
    constructor(
        @param:ActivityContext private val context: Context,
        private val serverRepository: ServerRepository,
        private val seerrServerRepository: SeerrServerRepository,
        private val homeSettingsService: HomeSettingsService,
        private val serverPluginApi: ServerPluginApi,
    ) {
        init {
            context as AppCompatActivity
            context.lifecycleScope.launchDefault {
                var hadUser = false
                serverRepository.currentUserFlow
                    .distinctUntilChanged { old, new ->
                        old?.rowId == new?.rowId && old?.uiLanguage == new?.uiLanguage
                    }.onEach { user ->
                        // A local language edit keeps the current account and its in-flight loads.
                        // The startup gate owns the initial signed-out state.
                        if (user != null || hadUser) applyProfileLanguage(context, user)
                        hadUser = user != null
                    }.distinctUntilChanged { old, new -> old?.rowId == new?.rowId }
                    .collectLatest { user ->
                        Timber.d("UserSwitch: %s", user?.id)
                        seerrServerRepository.clearForAccount(user?.rowId)
                        homeSettingsService.currentSettings.update { HomePageResolvedSettings.EMPTY }
                        if (user != null) {
                            switchUser(user)
                        }
                    }
            }
        }

        private suspend fun switchUser(user: JellyfinUser) =
            supervisorScope {
                // Check if plugin is installed, then for home settings & seerr settings
                launchIO {
                    val serverPluginInstalled =
                        try {
                            serverPluginApi.checkInstalled()
                        } catch (ex: CancellationException) {
                            throw ex
                        } catch (ex: Exception) {
                            Timber.e(ex, "Error checking for server plugin")
                            false
                        }
                    Timber.i("Server plugin installed: %s", serverPluginInstalled)
                    serverRepository.serverPluginInstalled.value = serverPluginInstalled

                    launchIO {
                        // Check for home settings
                        homeSettingsService.loadCurrentSettings(user)
                    }

                    if (BuildConfig.DISCOVER_ENABLED) {
                        // Check for seerr server
                        launchIO {
                            val settings = if (serverPluginInstalled) serverPluginApi.fetchSeerrSettings() else null
                            seerrServerRepository.restoreForAccount(user.rowId, settings)
                        }
                    }
                }
            }
    }
