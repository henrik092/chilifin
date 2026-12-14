package app.chilifin.shared.discover

// ChiliFin: Seerr over the JDK's HTTP client, as the offline downloads do (OfflineHttp.kt).

import kotlinx.coroutines.future.await
import java.io.IOException
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.CompletionException

/**
 * [SeerrTransport] for the PC. Every instance has its own cookie store (Seerr's session cookie of
 * one sign-in), follows no redirects (the API key header must not go to another address) and gives
 * up after [timeout]. Answers larger than [maxBytes] count as an error.
 */
class JdkSeerrTransport(
    private val timeout: Duration = Duration.ofSeconds(20),
    private val maxBytes: Int = 4 * 1024 * 1024,
) : SeerrTransport {
    private val client: HttpClient = HttpClient.newBuilder()
        .cookieHandler(CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER))
        .followRedirects(HttpClient.Redirect.NEVER)
        .connectTimeout(Duration.ofSeconds(10))
        .version(HttpClient.Version.HTTP_1_1)
        .build()

    override suspend fun send(request: SeerrHttpRequest): SeerrHttpResponse {
        val uri = try {
            URI(request.url)
        } catch (e: java.net.URISyntaxException) {
            throw SeerrAddressException()
        }
        val body = request.body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()
        val builder = HttpRequest.newBuilder(uri).timeout(timeout).method(request.method, body)
        request.headers.forEach { (k, v) -> builder.header(k, v) }
        val response = try {
            client.sendAsync(builder.build(), HttpResponse.BodyHandlers.ofByteArray()).await()
        } catch (e: CompletionException) {
            throw SeerrUnreachableException(e.cause as? IOException)
        } catch (e: IOException) {
            throw SeerrUnreachableException(e)
        } catch (e: IllegalArgumentException) {
            // A host name the JDK refuses (e.g. an unsupported character).
            throw SeerrAddressException()
        }
        val bytes = response.body()
        if (bytes.size > maxBytes) throw SeerrFormatException("too large")
        return SeerrHttpResponse(response.statusCode(), bytes.decodeToString())
    }
}
