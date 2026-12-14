package app.chilifin.shared.discover

// ChiliFin: a small client for the Seerr endpoints the Discover pages need (Seerr has no SDK for
// the JVM; Android uses a generated OkHttp client). Everything goes to the one Seerr address of
// the connection; the API key only as header, never in a URL, and no answer text in messages.

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** How to sign in to Seerr. [address] is what the user or the server plugin gave. */
sealed class SeerrLogin(val address: String) {
    class ApiKey(address: String, internal val key: String) : SeerrLogin(address)

    /** Seerr's own account (e-mail or user name and password). */
    class Local(address: String, internal val user: String, internal val password: String) : SeerrLogin(address)

    /** Seerr's "sign in with Jellyfin": the Jellyfin user name and password, checked by Seerr. */
    class Jellyfin(address: String, internal val user: String, internal val password: String) : SeerrLogin(address)

    // Never print credentials (logs, crash reports, test failures).
    override fun toString() = this::class.simpleName + "(…)"
}

/** One HTTP exchange with Seerr. */
data class SeerrHttpRequest(
    val method: String,
    val url: String,
    val body: String? = null,
    val headers: Map<String, String> = emptyMap(),
) {
    override fun toString() = "SeerrHttpRequest($method)"
}

class SeerrHttpResponse(val status: Int, val body: String)

/**
 * Moves the bytes. One transport belongs to one connection: Seerr's sign-in returns a session
 * cookie, and it must stay with that connection only (another account gets a new transport).
 * Throws [SeerrUnreachableException] when Seerr cannot be reached. No redirects are followed.
 */
fun interface SeerrTransport {
    suspend fun send(request: SeerrHttpRequest): SeerrHttpResponse
}

/** Seerr answered with an error status. */
class SeerrHttpException(val status: Int) : Exception("Seerr answered HTTP $status")

/** Seerr did not answer (network, timeout, TLS). The message names no address. */
class SeerrUnreachableException(cause: Throwable? = null) : Exception("Seerr is not reachable", cause)

/** The address the user typed is not a usable Seerr address. */
class SeerrAddressException : IllegalArgumentException("Not a valid Seerr address")

object SeerrAddress {
    private val AUTHORITY = Regex("^[A-Za-z0-9.-]+(:[0-9]{1,5})?$|^\\[[0-9A-Fa-f:.]+](:[0-9]{1,5})?$")

    /**
     * The Seerr base address without a trailing slash and without `/api/v1`, e.g.
     * `http://192.168.1.2:5055` or `https://seerr.example.org/seerr`. Without a scheme `http://` is
     * assumed (as on Android). Rejects user info, queries, fragments and other schemes.
     */
    fun normalize(input: String): String {
        var text = input.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() || it == '?' || it == '#' || it == '\\' || it == '@' }) throw SeerrAddressException()
        val lower = text.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            if ("://" in text) throw SeerrAddressException()
            text = "http://$text"
        }
        val scheme = text.substringBefore("://").lowercase()
        val rest = text.substringAfter("://")
        val authority = rest.substringBefore('/')
        var path = if ('/' in rest) "/" + rest.substringAfter('/') else ""
        if (!AUTHORITY.matches(authority)) throw SeerrAddressException()
        val port = authority.substringAfterLast(':', "").takeIf { !authority.endsWith("]") && authority.contains(':') }
        if (port != null && (port.toIntOrNull() ?: 0) !in 1..65535) throw SeerrAddressException()
        path = path.trimEnd('/')
        if (path.endsWith("/api/v1")) path = path.removeSuffix("/api/v1").trimEnd('/')
        if (path.split('/').any { it == ".." || it == "." }) throw SeerrAddressException()
        return "$scheme://${authority.lowercase()}$path"
    }
}

/** The Seerr endpoints used by Discover. [baseUrl] comes from [SeerrAddress.normalize]. */
class SeerrClient(
    val baseUrl: String,
    private val transport: SeerrTransport,
    private val apiKey: String? = null,
) {
    private suspend fun call(method: String, path: String, body: String? = null): String {
        val headers = buildMap {
            put("Accept", "application/json")
            if (body != null) put("Content-Type", "application/json")
            if (apiKey != null) put("X-Api-Key", apiKey)
        }
        val response = transport.send(SeerrHttpRequest(method, "$baseUrl/api/v1/$path", body, headers))
        if (response.status !in 200..299) throw SeerrHttpException(response.status)
        return response.body
    }

    private suspend fun get(path: String, what: String) = SeerrJson.parse(call("GET", path), what)

    suspend fun me(): SeerrUser = SeerrJson.user(get("auth/me", "user"))

    suspend fun settings(): SeerrServerSettings = SeerrJson.settings(get("settings/public", "settings"))

    /** Signs in; the session cookie stays in this client's transport. Returns the user. */
    suspend fun signIn(login: SeerrLogin): SeerrUser {
        when (login) {
            is SeerrLogin.ApiKey -> Unit
            is SeerrLogin.Local -> call("POST", "auth/local", buildJsonObject { put("email", login.user); put("password", login.password) }.toString())
            is SeerrLogin.Jellyfin -> call("POST", "auth/jellyfin", buildJsonObject { put("username", login.user); put("password", login.password) }.toString())
        }
        return me()
    }

    suspend fun row(row: SeerrRow, page: Int, language: String): List<SeerrTitle> {
        val type = when (row) {
            SeerrRow.POPULAR_MOVIES, SeerrRow.UPCOMING_MOVIES -> SeerrMediaType.MOVIE
            SeerrRow.POPULAR_TV, SeerrRow.UPCOMING_TV -> SeerrMediaType.TV
            SeerrRow.TRENDING -> null
        }
        return SeerrJson.titles(get("${row.path}?page=$page&language=${encode(language)}", "list"), type)
    }

    suspend fun search(query: String, page: Int, language: String): List<SeerrTitle> =
        SeerrJson.titles(get("search?query=${encode(query)}&page=$page&language=${encode(language)}", "search"))

    suspend fun details(type: SeerrMediaType, id: Int, language: String): SeerrDetails =
        SeerrJson.details(get("${type.apiName}/$id?language=${encode(language)}", "details"), type, id)

    /** Creates a request; Seerr picks server, profile and folder (its own defaults and rules). */
    suspend fun request(type: SeerrMediaType, id: Int, is4k: Boolean, seasons: List<Int>) {
        val body = buildJsonObject {
            put("mediaType", type.apiName)
            put("mediaId", id)
            put("is4k", is4k)
            if (type == SeerrMediaType.TV) put("seasons", JsonArray(seasons.map { JsonPrimitive(it) }))
        }
        call("POST", "request", body.toString())
    }

    override fun toString() = "SeerrClient(…)"

    companion object {
        /** Percent-encoding of a query value (UTF-8, space as %20: Seerr rejects "+"). */
        fun encode(value: String): String = buildString {
            for (b in value.encodeToByteArray()) {
                val c = b.toInt() and 0xff
                val ch = c.toChar()
                if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '-' || ch == '_' || ch == '.' || ch == '~') {
                    append(ch)
                } else {
                    append('%').append(HEX[c shr 4]).append(HEX[c and 0xf])
                }
            }
        }

        private const val HEX = "0123456789ABCDEF"
    }
}
