package app.chilifin.shared.offline

import app.chilifin.shared.runCatchingCancellable
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlinx.coroutines.future.await

/**
 * Raw bytes of a download. The SDK builds every URL (it has no streaming download on the JVM:
 * `libraryApi.getDownload` reads the whole file into memory), this only moves the bytes. The
 * authorization goes in a header, never into a URL, and only to the server's own address.
 */
interface MediaFetcher {
    /**
     * Opens [url]; the caller closes the response. Throws [IOException] for network errors.
     * Cancelling the caller abandons a request still waiting for the server's answer.
     */
    suspend fun open(url: String, headers: Map<String, String>): MediaResponse
}

interface MediaResponse : AutoCloseable {
    val status: Int

    /** Header value, case-insensitive; null if absent. */
    fun header(name: String): String?
    val body: InputStream
}

/** [MediaFetcher] on the JDK's HTTP client: no redirects, a connect timeout, HTTP/1.1. */
class JdkMediaFetcher(
    private val client: HttpClient = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NEVER)
        .connectTimeout(Duration.ofSeconds(15))
        .version(HttpClient.Version.HTTP_1_1)
        .build(),
) : MediaFetcher {
    override suspend fun open(url: String, headers: Map<String, String>): MediaResponse {
        val request = HttpRequest.newBuilder(URI(url)).GET()
            // Until the answer's headers; a conversion can take a moment to start.
            .timeout(Duration.ofMinutes(2))
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        val response = try {
            client.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream()).await()
        } catch (e: java.util.concurrent.CompletionException) {
            throw (e.cause as? IOException) ?: IOException(e.cause?.javaClass?.simpleName ?: "request failed")
        }
        return object : MediaResponse {
            override val status = response.statusCode()
            override fun header(name: String): String? = response.headers().firstValue(name).orElse(null)
            override val body: InputStream = response.body()
            override fun close() = body.close()
        }
    }
}

/** Checks that the SDK built a URL for the server itself, before the authorization is attached. */
object OfflineUrls {
    /** true if [url] has the scheme, host and port of [baseUrl] and is http(s). */
    fun sameOrigin(url: String, baseUrl: String): Boolean {
        val a = runCatchingCancellable { URI(url) }.getOrNull() ?: return false
        val b = runCatchingCancellable { URI(baseUrl) }.getOrNull() ?: return false
        val scheme = a.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return false
        if (a.userInfo != null) return false
        return scheme == b.scheme?.lowercase() &&
            a.host != null && a.host.equals(b.host, ignoreCase = true) &&
            port(a) == port(b)
    }

    private fun port(u: URI): Int = if (u.port >= 0) u.port else if (u.scheme.equals("https", true)) 443 else 80

    /** Total size from a Content-Range header ("bytes 0-99/1000", "bytes *\/1000"); null if unknown. */
    fun contentRangeTotal(header: String?): Long? = header?.substringAfter('/', "")?.trim()?.toLongOrNull()

    /** Start of a Content-Range header ("bytes 100-199/1000" → 100). */
    fun contentRangeStart(header: String?): Long? =
        header?.trim()?.removePrefix("bytes")?.trim()?.substringBefore('-')?.trim()?.toLongOrNull()
}
