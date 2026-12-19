package com.github.damontecres.wholphin.ui.setup.seerr

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.api.seerr.infrastructure.ClientException
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.SeerrAuthMethod
import com.github.damontecres.wholphin.services.SeerrServerRepository
import com.github.damontecres.wholphin.services.ServerPluginApi
import com.github.damontecres.wholphin.ui.chili.uiString
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.showToast
import com.github.damontecres.wholphin.util.LoadingState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import jakarta.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import timber.log.Timber

@HiltViewModel
class SwitchSeerrViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val seerrServerRepository: SeerrServerRepository,
        private val serverRepository: ServerRepository,
        private val serverPluginApi: ServerPluginApi,
    ) : ViewModel() {
        val currentUser = serverRepository.currentUserFlow
        val currentSeerrServer = seerrServerRepository.currentServer

        private val _state = MutableStateFlow<SwitchSeerrState>(SwitchSeerrState())
        val state: StateFlow<SwitchSeerrState> = _state

        init {
            if (serverRepository.serverPluginInstalled.value) {
                viewModelScope.launchIO {
                    try {
                        serverPluginApi.fetchSeerrSettings()?.serverUrl?.let { serverUrl ->
                            _state.update { it.copy(initialUrl = serverUrl) }
                        }
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.e(ex, "Error fetching seerr settings")
                    } finally {
                        _state.update { it.copy(loading = LoadingState.Success) }
                    }
                }
            } else {
                // Nothing to check so set success
                _state.update { it.copy(loading = LoadingState.Success) }
            }
        }

        fun submitServer(
            url: String,
            username: String,
            passwordOrApiKey: String,
            authMethod: SeerrAuthMethod,
        ) {
            val owner = serverRepository.currentUser?.rowId ?: return
            viewModelScope.launchIO {
                _state.update { it.copy(serverConnectionStatus = LoadingState.Loading) }
                val status =
                    try {
                        connect(owner, url, username, passwordOrApiKey, authMethod)
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        // A failed commit must not try the credentials on another address.
                        Timber.w("Could not save Seerr login (%s)", ex.javaClass.simpleName)
                        LoadingState.Error(context.uiString(R.string.chili_save_server))
                    }
                val active = serverRepository.currentUser?.rowId == owner
                if (active && status is LoadingState.Error) showToast(context, status.message ?: context.uiString(R.string.handy_discover_not_connected_error))
                _state.update { it.copy(serverConnectionStatus = if (active) status else LoadingState.Pending) }
            }
        }

        private suspend fun connect(
            owner: Int,
            address: String,
            username: String,
            passwordOrApiKey: String,
            authMethod: SeerrAuthMethod,
        ): LoadingState {
            val urls =
                try {
                    createUrls(address.trim())
                } catch (ex: IllegalArgumentException) {
                    return LoadingState.Error(context.uiString(R.string.chili_invalid_url), ex)
                }
            var invalidCredentials = false
            for (url in urls) {
                if (serverRepository.currentUser?.rowId != owner) return LoadingState.Pending
                val prepared =
                    try {
                        seerrServerRepository.prepareServerForAccount(owner, url.toString(), authMethod, username, passwordOrApiKey)
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: ClientException) {
                        if (ex.statusCode == 401 || ex.statusCode == 403) invalidCredentials = true
                        continue
                    } catch (ex: Exception) {
                        Timber.w("Seerr connection failed (%s)", ex.javaClass.simpleName)
                        continue
                    }
                return if (seerrServerRepository.saveServerForAccount(prepared)) LoadingState.Success else LoadingState.Pending
            }
            return LoadingState.Error(if (invalidCredentials) context.uiString(R.string.handy_discover_setup_error_login) else context.uiString(R.string.handy_discover_not_connected_error))
        }

        fun removeServer() {
            val owner = serverRepository.currentUser?.rowId ?: return
            viewModelScope.launchIO {
                val removed =
                    try {
                        seerrServerRepository.removeServerForCurrentUser(owner)
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        false
                    }
                if (!removed && serverRepository.currentUser?.rowId == owner) showToast(context, context.uiString(R.string.chili_remove_server))
            }
        }

        fun retryServerFromPlugin() {
            val owner = serverRepository.currentUser?.rowId ?: return
            viewModelScope.launchIO {
                val connected =
                    try {
                        val settings = serverPluginApi.fetchSeerrSettings()
                        if (settings == null) {
                            seerrServerRepository.clearForAccount(owner)
                            return@launchIO
                        }
                        seerrServerRepository.usePluginProvidedServer(settings, owner)
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        false
                    }
                if (!connected && serverRepository.currentUser?.rowId == owner) {
                    showToast(context, context.uiString(R.string.voice_error_server))
                }
            }
        }

        fun resetStatus() {
            _state.update { it.copy(serverConnectionStatus = LoadingState.Pending) }
        }
    }

data class SwitchSeerrState(
    val loading: LoadingState = LoadingState.Pending,
    val serverConnectionStatus: LoadingState = LoadingState.Pending,
    val initialUrl: String? = null,
)

fun createUrls(url: String): List<HttpUrl> {
    val urls = mutableListOf<HttpUrl>()
    if (url.startsWith("http://") || url.startsWith("https://")) {
        val httpUrl = url.toHttpUrl()
        urls.add(httpUrl)
        if (HttpUrl.defaultPort(httpUrl.scheme) == httpUrl.port) {
            urls.add(httpUrl.newBuilder().port(5055).build())
        }
    } else {
        val httpUrl = "http://$url".toHttpUrl()
        urls.add(httpUrl)
        if (httpUrl.port == 80) {
            urls.add(httpUrl.newBuilder().scheme("https").build())
            urls.add(httpUrl.newBuilder().port(5055).build())
            urls.add(
                httpUrl
                    .newBuilder()
                    .scheme("https")
                    .port(5055)
                    .build(),
            )
        } else {
            urls.add(httpUrl.newBuilder().scheme("https").build())
        }
    }
    return urls
}

fun createSeerrApiUrl(url: String): String =
    if (url.isBlank()) {
        url
    } else if (url.endsWith("/api/v1") || url.endsWith("/api/v1/")) {
        url
    } else {
        url
            .toHttpUrl()
            .newBuilder()
            .addPathSegment("api")
            .addPathSegment("v1")
            .build()
            .toString()
    }

fun migrateSeerrUrl(url: String): String {
    var url = url.removeSuffix("/api/v1/").removeSuffix("/api/v1")
    if (!url.endsWith("/")) url += "/"
    return url
}
