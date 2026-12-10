package app.chilifin.shared.auth

import app.chilifin.shared.runCatchingCancellable
import app.chilifin.shared.store.AppSettings
import app.chilifin.shared.store.SettingsStore
import app.chilifin.shared.store.StoredServer
import app.chilifin.shared.store.StoredUser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.authenticateUserByName
import org.jellyfin.sdk.api.client.extensions.authenticateWithQuickConnect
import org.jellyfin.sdk.api.client.extensions.quickConnectApi
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.api.client.extensions.userApi
import org.jellyfin.sdk.discovery.RecommendedServerInfoScore
import org.jellyfin.sdk.model.UUID
import org.jellyfin.sdk.model.api.AuthenticationResult
import org.jellyfin.sdk.model.serializer.toUUID
import kotlin.coroutines.cancellation.CancellationException

/** A server that answered, before anyone has signed in. */
data class ServerInfo(
    val id: String,
    val name: String,
    val address: String,
    val version: String?,
)

/** A signed-in user on a server; [api] carries the access token. */
class Session(
    val server: StoredServer,
    val user: StoredUser,
    val api: ApiClient,
) {
    val userId: UUID = user.id.toUUID()
}

/** The code to show while waiting for Quick Connect, and the secret to poll with. */
data class QuickConnectCode(val code: String, val secret: String)

sealed class SignInError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** No answer at the address, or not a Jellyfin server. */
    class Unreachable(cause: Throwable? = null) : SignInError("Server unreachable", cause)
    class WrongCredentials : SignInError("Wrong username or password")
    class QuickConnectDisabled : SignInError("Quick Connect is disabled on this server")
    class Other(cause: Throwable) : SignInError(cause.message ?: cause.toString(), cause)
}

/**
 * Connects to a server, signs in (password or Quick Connect), restores the session at start and
 * signs out. One active user at a time. [jellyfin] comes from the platform (it needs an Android
 * context on Android, the device id on every platform).
 */
class SessionManager(
    private val jellyfin: Jellyfin,
    private val store: SettingsStore,
) {
    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session.asStateFlow()

    val settings: AppSettings
        get() = store.loadSettings() ?: error("settings are created by the platform before the session manager")

    /** Restores the last session from the store without asking the server. */
    fun restore(): Session? {
        val s = store.loadSettings() ?: return null
        val server = s.server ?: return null
        val user = s.user ?: return null
        val token = store.loadToken() ?: return null
        return authenticatedSession(server, user, token)
            .also { _session.value = it }
    }

    /**
     * Servers in the local network that answer Jellyfin's UDP broadcast (port 7359), as they
     * come in (the same server can answer more than once). Ends after the SDK's timeout (about 3 s per round).
     */
    fun discoverLocal(): Flow<ServerInfo> =
        jellyfin.discovery.discoverLocalServers()
            .map { ServerInfo(id = it.id, name = it.name.ifBlank { it.address }, address = it.address, version = null) }

    /**
     * Finds the server behind what the user typed ("192.168.1.5", "jellyfin.local:8096",
     * "https://media.example.org"). Uses the SDK's address candidates and picks the best one that
     * answers.
     */
    suspend fun connect(input: String): ServerInfo {
        val candidates = jellyfin.discovery.getAddressCandidates(input.trim())
        if (candidates.isEmpty()) throw SignInError.Unreachable()
        val best = jellyfin.discovery
            .getRecommendedServers(candidates, RecommendedServerInfoScore.OK)
            .filter { it.systemInfo.isSuccess }
            .maxByOrNull { it.score.ordinal * -1_000_000L - it.responseTime }
            ?: throw SignInError.Unreachable()
        val info = best.systemInfo.getOrThrow()
        store.saveSettings(settings.copy(lastAddress = input.trim()))
        return ServerInfo(
            id = info.id ?: best.address,
            name = info.serverName ?: best.address,
            address = best.address,
            version = info.version,
        )
    }

    suspend fun signIn(server: ServerInfo, username: String, password: String): Session {
        val api = jellyfin.createApi(baseUrl = server.address)
        val result = try {
            api.userApi.authenticateUserByName(username, password).content
        } catch (e: InvalidStatusException) {
            throw if (e.status == 401 || e.status == 403) SignInError.WrongCredentials() else SignInError.Other(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw SignInError.Unreachable(e)
        }
        return finishSignIn(server, result)
    }

    suspend fun startQuickConnect(server: ServerInfo): QuickConnectCode {
        val api = jellyfin.createApi(baseUrl = server.address)
        val enabled = runCatchingCancellable { api.quickConnectApi.getQuickConnectEnabled().content }.getOrDefault(false)
        if (!enabled) throw SignInError.QuickConnectDisabled()
        val r = try {
            api.quickConnectApi.initiateQuickConnect().content
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw SignInError.Other(e)
        }
        return QuickConnectCode(r.code, r.secret)
    }

    /** null while the code has not been confirmed yet. */
    suspend fun pollQuickConnect(server: ServerInfo, code: QuickConnectCode): Session? {
        val api = jellyfin.createApi(baseUrl = server.address)
        val state = api.quickConnectApi.getQuickConnectState(code.secret).content
        if (!state.authenticated) return null
        val result = api.userApi.authenticateWithQuickConnect(code.secret).content
        return finishSignIn(server, result)
    }

    private fun finishSignIn(server: ServerInfo, result: AuthenticationResult): Session {
        val token = result.accessToken ?: throw SignInError.Other(IllegalStateException("no access token"))
        val userDto = result.user ?: throw SignInError.Other(IllegalStateException("no user"))
        val storedServer = StoredServer(server.id, server.name, server.address)
        val storedUser = StoredUser(userDto.id.toString(), userDto.name.orEmpty())
        store.saveToken(token)
        store.saveSettings(settings.copy(server = storedServer, user = storedUser))
        val session = authenticatedSession(storedServer, storedUser, token)
        _session.value = session
        return session
    }

    private fun authenticatedSession(server: StoredServer, user: StoredUser, token: String): Session {
        lateinit var session: Session
        val api = SessionApiClient(jellyfin.createApi(baseUrl = server.address, accessToken = token)) {
            // A response from a previous sign-in must not discard the current session.
            if (_session.value === session) onUnauthorized()
        }
        session = Session(server, user, api)
        return session
    }

    /** Ends the session on the server (best effort) and forgets the token locally. */
    suspend fun signOut() {
        val s = _session.value
        if (s != null) runCatchingCancellable { s.api.sessionApi.reportSessionEnded() }
        store.saveToken(null)
        store.saveSettings(settings.copy(user = null))
        _session.value = null
    }

    /** The stored server, to sign in again after a sign-out. */
    fun lastServer(): ServerInfo? = store.loadSettings()?.server?.let { ServerInfo(it.id, it.name, it.address, null) }

    /** The token was rejected by the server (e.g. revoked in the dashboard). */
    fun onUnauthorized() {
        store.saveToken(null)
        store.saveSettings(settings.copy(user = null))
        _session.value = null
    }
}
