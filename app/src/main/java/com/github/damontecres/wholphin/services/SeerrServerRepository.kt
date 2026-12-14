package com.github.damontecres.wholphin.services

import com.github.damontecres.wholphin.api.seerr.SeerrApiClient
import com.github.damontecres.wholphin.api.seerr.model.AuthJellyfinPostRequest
import com.github.damontecres.wholphin.api.seerr.model.AuthLocalPostRequest
import com.github.damontecres.wholphin.api.seerr.model.PublicSettings
import com.github.damontecres.wholphin.api.seerr.model.User
import com.github.damontecres.wholphin.data.SeerrServerDao
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.SeerrAuthMethod
import com.github.damontecres.wholphin.data.model.SeerrPermission
import com.github.damontecres.wholphin.data.model.SeerrPluginLogin
import com.github.damontecres.wholphin.data.model.SeerrPluginSettings
import com.github.damontecres.wholphin.data.model.SeerrServer
import com.github.damontecres.wholphin.data.model.SeerrUser
import com.github.damontecres.wholphin.data.model.hasPermission
import com.github.damontecres.wholphin.ui.isNotNullOrBlank
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.model.api.ImageType
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages saves/loading Seerr servers from the local DB. Also will update the current [SeerrApi] as needed.
 */
@Singleton
class SeerrServerRepository
    @Inject
    constructor(
        private val seerrApi: SeerrApi,
        private val seerrServerDao: SeerrServerDao,
        private val serverRepository: ServerRepository,
    ) {
        private val _connection = MutableStateFlow<SeerrState>(SeerrState())
        val connection: StateFlow<SeerrState> = _connection
        // Account switching and manual saves share the publication and local database boundary.
        private val accountConnectionMutex = Mutex()

        val current: Flow<CurrentSeerr?> =
            _connection.map { (it.connection as? SeerrConnectionStatus.Success)?.current }
        val currentServer: Flow<SeerrServer?> =
            connection.map { (it.connection as? SeerrConnectionStatus.Success)?.current?.server }
        val currentUser: Flow<SeerrUser?> =
            connection.map { (it.connection as? SeerrConnectionStatus.Success)?.current?.user }
        val currentUserId: Flow<Int?> = current.map { it?.config?.id }

        /**
         * Whether Seerr integration is currently active of not
         */
        val active: Flow<Boolean> =
            connection.map { it.connection is SeerrConnectionStatus.Success && seerrApi.active }

        private fun clear() {
            seerrApi.update("", null)
            _connection.value = SeerrState()
        }

        private fun error(
            server: SeerrServer,
            user: SeerrUser,
            exception: Exception,
            pluginProvided: Boolean = false,
        ) {
            seerrApi.update("", null)
            _connection.value = SeerrState(SeerrConnectionStatus.Error(server, user, exception), pluginProvided)
        }

        /** Authenticate and fetch settings before touching the database or the active Seerr API. */
        internal suspend fun prepareServerForAccount(
            accountRowId: Int,
            url: String,
            authMethod: SeerrAuthMethod,
            username: String?,
            passwordOrApiKey: String,
        ): PreparedSeerrConnection {
            val usesApiKey = authMethod == SeerrAuthMethod.API_KEY
            val server = SeerrServer(url = url)
            val user =
                SeerrUser(
                    jellyfinUserRowId = accountRowId,
                    serverId = server.id,
                    authMethod = authMethod,
                    username = username.takeUnless { usesApiKey },
                    password = passwordOrApiKey.takeUnless { usesApiKey },
                    credential = passwordOrApiKey.takeIf { usesApiKey },
                )
            return prepareConnection(server, user, seerrApi.newClient(url, user.credential))
        }

        /** Returns false if the account had already changed by the time the save could start. */
        internal suspend fun saveServerForAccount(prepared: PreparedSeerrConnection): Boolean =
            accountConnectionMutex.withLock {
                val (server, user) = prepared.current
                if (!isCurrentAccount(user.jellyfinUserRowId)) return@withLock false
                currentCoroutineContext().ensureActive()
                withContext(NonCancellable) {
                    val saved = seerrServerDao.replaceUserServer(server, user)
                    // Finish any started database change for its owner. Only activate it if that
                    // account is still selected; a pending account switch will initialize its own.
                    if (isCurrentAccount(user.jellyfinUserRowId)) {
                        publish(
                            prepared.copy(current = prepared.current.copy(server = saved, user = user.copy(serverId = saved.id))),
                        )
                    }
                    true
                }
            }

        internal suspend fun clearForAccount(accountRowId: Int?) {
            accountConnectionMutex.withLock {
                currentCoroutineContext().ensureActive()
                if (isCurrentAccount(accountRowId)) clear()
            }
        }

        internal suspend fun restoreForAccount(
            accountRowId: Int,
            settings: SeerrPluginSettings?,
        ) {
            accountConnectionMutex.withLock {
                if (!isCurrentAccount(accountRowId)) return@withLock
                // A manual save may have completed while the listener checked the server plugin.
                val connected = _connection.value.connection as? SeerrConnectionStatus.Success
                if (connected?.current?.user?.jellyfinUserRowId == accountRowId) return@withLock
                if (settings != null && usePluginProvidedServerLocked(settings, accountRowId)) return@withLock
                if (!isCurrentAccount(accountRowId)) return@withLock
                val user = seerrServerDao.getUsersByJellyfinUser(accountRowId).lastOrNull() ?: return@withLock
                val server = seerrServerDao.getServer(user.serverId)?.server ?: return@withLock
                try {
                    val prepared = prepareConnection(server, user, seerrApi.newClient(server.url, user.credential))
                    currentCoroutineContext().ensureActive()
                    if (isCurrentAccount(accountRowId)) publish(prepared)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    currentCoroutineContext().ensureActive()
                    Timber.w(ex, "Error logging into %s", server.url)
                    if (isCurrentAccount(accountRowId)) error(server, user, ex)
                }
            }
        }

        private fun isCurrentAccount(accountRowId: Int?): Boolean = serverRepository.currentUser?.rowId == accountRowId

        /** A restored login can use a new HTTP client. Match the accounts and server that
         * supplied the page, then use the returned client for the whole operation. */
        internal suspend fun requestSession(expected: SeerrRequestOwner? = null): SeerrRequestSession? =
            accountConnectionMutex.withLock {
                val connected = _connection.value.connection as? SeerrConnectionStatus.Success ?: return@withLock null
                val account = connected.current.user.jellyfinUserRowId
                if (!isCurrentAccount(account)) return@withLock null
                val client = seerrApi.api
                val user = connected.current.config
                val owner = SeerrRequestOwner(account, client.baseUrl, user.id)
                if (expected != null && expected != owner) return@withLock null
                SeerrRequestSession(owner, client, user)
            }

        private suspend fun prepareConnection(
            server: SeerrServer,
            user: SeerrUser,
            api: SeerrApiClient,
            password: String? = user.password,
        ): PreparedSeerrConnection =
            PreparedSeerrConnection(
                CurrentSeerr(
                    server,
                    user,
                    seerrLogin(api, user.authMethod, user.username, password),
                    api.settingsApi.settingsPublicGet(),
                ),
                api,
            )

        private fun publish(
            prepared: PreparedSeerrConnection,
            pluginProvided: Boolean = false,
        ) {
            seerrApi.activate(prepared.api)
            _connection.value = SeerrState(SeerrConnectionStatus.Success(prepared.current), pluginProvided)
        }

        suspend fun removeServerForCurrentUser(accountRowId: Int): Boolean =
            accountConnectionMutex.withLock {
                if (!isCurrentAccount(accountRowId)) return@withLock false
                val user =
                    when (val conn = connection.value.connection) {
                        SeerrConnectionStatus.NotConfigured -> return@withLock false
                        is SeerrConnectionStatus.Error -> conn.user
                        is SeerrConnectionStatus.Success -> conn.current.user
                    }
                if (user.jellyfinUserRowId != accountRowId) return@withLock false
                val rows = seerrServerDao.deleteUser(user)
                if (isCurrentAccount(accountRowId)) clear()
                rows > 0
            }

        /**
         * Given the [SeerrPluginSettings], try to connect to the Seerr server
         *
         * @return true if successfully updated the SeerrApi and logged in
         */
        suspend fun usePluginProvidedServer(
            settings: SeerrPluginSettings,
            accountRowId: Int,
        ): Boolean =
            accountConnectionMutex.withLock {
                if (!isCurrentAccount(accountRowId)) return@withLock false
                usePluginProvidedServerLocked(settings, accountRowId)
            }

        private suspend fun usePluginProvidedServerLocked(
            settings: SeerrPluginSettings,
            accountRowId: Int,
        ): Boolean {
            if (settings.serverUrl.isNotNullOrBlank() && settings.login != null && settings.login != SeerrPluginLogin.None) {
                val server =
                    SeerrServer(
                        id = -1,
                        url = settings.serverUrl,
                    )
                val user =
                    SeerrUser(
                        jellyfinUserRowId = accountRowId,
                        serverId = server.id,
                        authMethod =
                            when (settings.login) {
                                is SeerrPluginLogin.ApiKey -> SeerrAuthMethod.API_KEY
                                is SeerrPluginLogin.Local -> SeerrAuthMethod.LOCAL
                            },
                        username =
                            when (settings.login) {
                                is SeerrPluginLogin.ApiKey -> null
                                is SeerrPluginLogin.Local -> settings.login.local.username
                            },
                        password = null,
                        credential = null,
                    )
                try {
                    val apiKey = (settings.login as? SeerrPluginLogin.ApiKey)?.apiKey
                    val password = (settings.login as? SeerrPluginLogin.Local)?.local?.password
                    val prepared = prepareConnection(server, user, seerrApi.newClient(server.url, apiKey), password)
                    currentCoroutineContext().ensureActive()
                    if (!isCurrentAccount(accountRowId)) return false
                    publish(prepared, pluginProvided = true)
                    return true
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    currentCoroutineContext().ensureActive()
                    Timber.w(ex, "Error adding plugin provided seerr")
                    if (isCurrentAccount(accountRowId)) error(server, user, ex, pluginProvided = true)
                    return false
                }
            }
            return false
        }
    }

internal data class PreparedSeerrConnection(
    val current: CurrentSeerr,
    val api: SeerrApiClient,
)

/** Only this non-secret identity belongs to the displayed page. */
data class SeerrRequestOwner(
    val accountRowId: Int,
    val serverUrl: String,
    val userId: Int,
)

internal class SeerrRequestSession(
    val owner: SeerrRequestOwner,
    val client: SeerrApiClient,
    val user: SeerrUserConfig,
)

/**
 * A [SeerrUser] config
 */
typealias SeerrUserConfig = User

data class SeerrState(
    val connection: SeerrConnectionStatus = SeerrConnectionStatus.NotConfigured,
    val pluginProvided: Boolean = false,
)

sealed interface SeerrConnectionStatus {
    data object NotConfigured : SeerrConnectionStatus

    data class Error(
        val server: SeerrServer,
        val user: SeerrUser,
        val ex: Exception,
    ) : SeerrConnectionStatus

    data class Success(
        val current: CurrentSeerr,
    ) : SeerrConnectionStatus
}

data class CurrentSeerr(
    val server: SeerrServer,
    val user: SeerrUser,
    val config: SeerrUserConfig,
    val serverConfig: PublicSettings,
) {
    val requestMovieEnabled get() = config.canRequest(isSeries = false, is4k = false, serverConfig)
    val request4kMovieEnabled get() = config.canRequest(isSeries = false, is4k = true, serverConfig)
    val requestTvEnabled get() = config.canRequest(isSeries = true, is4k = false, serverConfig)
    val request4kTvEnabled get() = config.canRequest(isSeries = true, is4k = true, serverConfig)
}

internal fun SeerrUserConfig.canRequest(
    isSeries: Boolean,
    is4k: Boolean,
    settings: PublicSettings?,
): Boolean =
    when {
        is4k && isSeries -> settings?.series4kEnabled == true && hasPermission(SeerrPermission.REQUEST_4K_TV)
        is4k -> settings?.movie4kEnabled == true && hasPermission(SeerrPermission.REQUEST_4K_MOVIE)
        isSeries -> hasPermission(SeerrPermission.REQUEST_TV)
        else -> hasPermission(SeerrPermission.REQUEST_MOVIE)
    }

suspend fun seerrLogin(
    client: SeerrApiClient,
    authMethod: SeerrAuthMethod,
    username: String?,
    password: String?,
): User =
    when (authMethod) {
        SeerrAuthMethod.LOCAL -> {
            client.authApi.authLocalPost(
                AuthLocalPostRequest(
                    email = username ?: "",
                    password = password ?: "",
                ),
            )
            client.usersApi.authMeGet()
        }

        SeerrAuthMethod.JELLYFIN -> {
            client.authApi.authJellyfinPost(
                AuthJellyfinPostRequest(
                    username = username ?: "",
                    password = password ?: "",
                ),
            )
            client.usersApi.authMeGet()
        }

        SeerrAuthMethod.API_KEY -> {
            client.usersApi.authMeGet()
        }
    }

fun CurrentSeerr?.imageUrlBuilder(
    imageType: ImageType,
    path: String?,
): String? {
    if (this == null) return null
    val cacheImages = serverConfig.cacheImages == true
    val base =
        if (cacheImages) {
            server.url.removeSuffix("/") + "/imageproxy/tmdb"
        } else {
            "https://image.tmdb.org"
        }
    val prefix =
        when (imageType) {
            ImageType.PRIMARY -> "/t/p/w500"
            ImageType.BACKDROP -> "/t/p/w1920_and_h1080_multi_faces"
            else -> throw IllegalArgumentException("Image type not supported: $imageType")
        }
    return "${base}${prefix}$path"
}
