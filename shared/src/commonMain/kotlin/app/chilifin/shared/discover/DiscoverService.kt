package app.chilifin.shared.discover

// ChiliFin: the Seerr connection of one signed-in Jellyfin account, in the order Android's
// SeerrServerRepository uses: the companion plugin's settings on the Jellyfin server first, then a
// sign-in the user made on this device. Requests are bound to the account, the Seerr address and
// the Seerr user that supplied the page (as the phone's SeerrRequestOwner).

import app.chilifin.shared.auth.Session
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.exception.InvalidStatusException

/** Who a Seerr page belongs to; no secret in it. */
data class SeerrOwner(val accountKey: String, val seerrBase: String, val seerrUserId: Int)

/** Where the connection came from. */
enum class SeerrSource {
    /** The companion plugin on the Jellyfin server (`/wholphin/seerrsettings`). */
    SERVER,

    /** The user signed in on this device while the app runs. */
    MANUAL,
}

/** A checked Seerr sign-in of one account. Holds its own HTTP client (and its cookie). */
class SeerrConnection internal constructor(
    val owner: SeerrOwner,
    internal val client: SeerrClient,
    val user: SeerrUser,
    val settings: SeerrServerSettings,
    val source: SeerrSource,
) {
    /** The Seerr address, for "Open in Seerr" and the settings line. */
    val address: String get() = owner.seerrBase

    fun imageUrl(path: String?, size: SeerrImages.Size): String? = SeerrImages.url(path, size, settings, owner.seerrBase)

    override fun toString() = "SeerrConnection(source=$source, user=${user.id})"
}

/** Why Seerr cannot be used right now. */
enum class SeerrProblem {
    /** Seerr or the Jellyfin server did not answer. */
    UNREACHABLE,

    /** Seerr rejected the sign-in or the session ran out. */
    SIGN_IN,

    /** Address could not be used. */
    ADDRESS,

    /** Seerr answered something unexpected. */
    ANSWER,
}

sealed interface SeerrSetup {
    /** No plugin settings on the server and no sign-in on this device. */
    data object NotConfigured : SeerrSetup

    data class Failed(val problem: SeerrProblem, val source: SeerrSource?) : SeerrSetup

    data class Ready(val connection: SeerrConnection) : SeerrSetup
}

/** Result of [DiscoverService.request]. */
enum class SeerrRequestResult {
    SENT,

    /** The Seerr user or address changed since the page was loaded: nothing was sent. */
    OWNER_CHANGED,

    /** Seerr's current permissions or settings do not allow it: nothing was sent. */
    NOT_ALLOWED,

    /** Everything picked is requested or available by now: nothing was sent. */
    NOTHING_LEFT,
}

/**
 * Sign-ins made on this device, per Jellyfin account, only in memory while the app runs. The
 * password is not kept: after the sign-in only the connection (with Seerr's session cookie or the
 * API key) stays here. Another account never sees them.
 */
class SeerrDeviceLogins {
    private val mutex = Mutex()
    private val connections = HashMap<String, SeerrConnection>()

    internal suspend fun get(accountKey: String): SeerrConnection? = mutex.withLock { connections[accountKey] }

    internal suspend fun put(connection: SeerrConnection) = mutex.withLock { connections[connection.owner.accountKey] = connection }

    /** Forgets the sign-in of [accountKey], only if it is still [connection] (or any, without one). */
    suspend fun forget(accountKey: String, connection: SeerrConnection? = null) = mutex.withLock {
        if (connection == null || connections[accountKey] === connection) connections.remove(accountKey)
    }

    suspend fun clear() = mutex.withLock { connections.clear() }
}

/**
 * Seerr for [session]. [newTransport] gives every connection attempt its own transport, so
 * cookies of a failed or older sign-in never mix with a new one.
 */
class DiscoverService(
    private val session: Session,
    private val newTransport: () -> SeerrTransport,
    private val deviceLogins: SeerrDeviceLogins,
) {
    val accountKey: String get() = session.key

    /**
     * Finds the account's Seerr: the server plugin first, then a sign-in made on this device.
     * An error of the plugin does not hide a working sign-in on this device.
     */
    suspend fun connect(): SeerrSetup {
        var problem: SeerrProblem? = null
        val fromServer = try {
            pluginLogin()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = problemOf(e)
            null
        }
        if (fromServer != null) {
            val setup = open(fromServer, SeerrSource.SERVER)
            if (setup is SeerrSetup.Ready) return setup
            return deviceLogins.get(accountKey)?.let { SeerrSetup.Ready(it) } ?: setup
        }
        deviceLogins.get(accountKey)?.let { return SeerrSetup.Ready(it) }
        return problem?.let { SeerrSetup.Failed(it, SeerrSource.SERVER) } ?: SeerrSetup.NotConfigured
    }

    /** Only from an explicit sign-in of the user. Kept for this account while the app runs. */
    suspend fun signIn(login: SeerrLogin): SeerrSetup {
        val setup = open(login, SeerrSource.MANUAL)
        if (setup is SeerrSetup.Ready) deviceLogins.put(setup.connection)
        return setup
    }

    /** Signs out of a sign-in made on this device. */
    suspend fun forget(connection: SeerrConnection) {
        if (connection.owner.accountKey == accountKey) deviceLogins.forget(accountKey, connection)
    }

    private suspend fun pluginLogin(): SeerrLogin? {
        val response = try {
            // Through the SDK: the Jellyfin token only goes to the Jellyfin server.
            session.api.request(HttpMethod.GET, "/wholphin/seerrsettings")
        } catch (e: InvalidStatusException) {
            // 404: plugin not installed or nothing set up for this user.
            if (e.status == 404) return null
            throw e
        }
        if (response.body.isEmpty()) return null
        return SeerrJson.pluginSettings(SeerrJson.parse(response.body.decodeToString(), "plugin settings"))
    }

    private suspend fun open(login: SeerrLogin, source: SeerrSource): SeerrSetup {
        val base = try {
            SeerrAddress.normalize(login.address)
        } catch (e: SeerrAddressException) {
            return SeerrSetup.Failed(SeerrProblem.ADDRESS, source)
        }
        val client = SeerrClient(base, newTransport(), (login as? SeerrLogin.ApiKey)?.key)
        return try {
            val user = client.signIn(login)
            val settings = client.settings()
            SeerrSetup.Ready(SeerrConnection(SeerrOwner(accountKey, base, user.id), client, user, settings, source))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SeerrSetup.Failed(problemOf(e), source)
        }
    }

    suspend fun row(connection: SeerrConnection, row: SeerrRow, language: String, page: Int = 1): List<SeerrTitle> =
        checked(connection).row(row, page, language)

    suspend fun search(connection: SeerrConnection, query: String, language: String, page: Int = 1): List<SeerrTitle> {
        val text = query.trim()
        if (text.isEmpty()) return emptyList()
        return checked(connection).search(text, page, language)
    }

    suspend fun details(connection: SeerrConnection, type: SeerrMediaType, id: Int, language: String): SeerrDetails =
        checked(connection).details(type, id, language)

    /**
     * Sends a request, only after an explicit confirmation of the user. Checks right before
     * sending that [connection] is still this account's Seerr ([assigned]), then against Seerr's
     * current state: the same Seerr user, the permission for the type and quality, 4K switched on,
     * and only seasons that are still open. Seerr checks again itself.
     *
     * [SeerrRequestResult.OWNER_CHANGED] means the connection must not be used again: the caller
     * [forget]s it before connecting anew.
     */
    suspend fun request(connection: SeerrConnection, shown: SeerrDetails, is4k: Boolean, seasons: Set<Int>, language: String): SeerrRequestResult {
        checked(connection)
        val plugin = if (connection.source == SeerrSource.SERVER) pluginLogin() else null
        val client = assigned(connection, plugin) ?: return SeerrRequestResult.OWNER_CHANGED
        val type = shown.title.type
        val fresh = client.details(type, shown.title.id, language)
        currentCoroutineContext().ensureActive()
        val settings = client.settings()
        val user = client.me()
        if (user.id != connection.owner.seerrUserId) return SeerrRequestResult.OWNER_CHANGED
        if (!user.mayRequest(type, is4k) || (is4k && !SeerrRequestRules.fourKEnabled(settings, type))) {
            return SeerrRequestResult.NOT_ALLOWED
        }
        if (fresh.title.id != shown.title.id || fresh.title.type != type) {
            return SeerrRequestResult.NOTHING_LEFT
        }
        when (SeerrRequestRules.offer(fresh, user, settings, is4k)) {
            SeerrRequestOffer.REQUEST -> Unit
            SeerrRequestOffer.NOT_ALLOWED, SeerrRequestOffer.BLOCKED -> return SeerrRequestResult.NOT_ALLOWED
            SeerrRequestOffer.REQUESTED, SeerrRequestOffer.AVAILABLE -> return SeerrRequestResult.NOTHING_LEFT
        }
        val send = if (type == SeerrMediaType.TV) SeerrRequestRules.requestableSeasons(fresh, is4k, seasons) else emptyList()
        if (type == SeerrMediaType.TV && send.isEmpty()) return SeerrRequestResult.NOTHING_LEFT
        // Detail and permission reads may outlive the connection. Re-read its assignment
        // just before the only write. Do not retain the plugin login beyond this request.
        val current = when (connection.source) {
            SeerrSource.MANUAL -> deviceLogins.get(accountKey) === connection
            SeerrSource.SERVER -> plugin != null && plugin.matches(pluginLogin())
        }
        if (!current) return SeerrRequestResult.OWNER_CHANGED
        currentCoroutineContext().ensureActive()
        client.request(type, fresh.title.id, is4k, send)
        return SeerrRequestResult.SENT
    }

    /**
     * The client to send with, only while [connection] is still what this account is set up with;
     * null if not (then nothing may be sent). A sign-in on this device must still be kept for the
     * account. A server-provided one is checked against the plugin's current settings: they must
     * still exist and lead to the same Seerr address and Seerr user; the client of that fresh
     * sign-in is used. A Jellyfin error while reading the settings is thrown (nothing is sent).
     */
    private suspend fun assigned(connection: SeerrConnection, plugin: SeerrLogin?): SeerrClient? = when (connection.source) {
        SeerrSource.MANUAL -> connection.client.takeIf { deviceLogins.get(accountKey) === connection }
        SeerrSource.SERVER -> {
            val now = plugin?.let { open(it, SeerrSource.SERVER) }
            (now as? SeerrSetup.Ready)?.connection?.takeIf { it.owner == connection.owner }?.client
        }
    }

    private fun SeerrLogin.matches(other: SeerrLogin?): Boolean =
        address == other?.address && when (this) {
            is SeerrLogin.ApiKey -> other is SeerrLogin.ApiKey && key == other.key
            is SeerrLogin.Local -> other is SeerrLogin.Local && user == other.user && password == other.password
            is SeerrLogin.Jellyfin -> other is SeerrLogin.Jellyfin && user == other.user && password == other.password
        }

    /** The connection must belong to this account; a page of another account cannot use it. */
    private fun checked(connection: SeerrConnection): SeerrClient {
        check(connection.owner.accountKey == accountKey) { "Seerr connection of another account" }
        return connection.client
    }

    companion object {
        fun problemOf(e: Throwable): SeerrProblem = when (e) {
            is SeerrHttpException -> if (e.status == 401 || e.status == 403) SeerrProblem.SIGN_IN else SeerrProblem.ANSWER
            is SeerrUnreachableException -> SeerrProblem.UNREACHABLE
            is SeerrAddressException -> SeerrProblem.ADDRESS
            is SeerrFormatException -> SeerrProblem.ANSWER
            is InvalidStatusException -> SeerrProblem.ANSWER
            else -> SeerrProblem.UNREACHABLE
        }
    }
}
