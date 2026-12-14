package app.chilifin.shared.discover

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.Collections
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/**
 * The JDK transport against a loopback fake of Seerr in this test (a live Seerr request can start
 * a download). Checks what a fake transport cannot: cookies per transport and no redirects.
 */
class JdkSeerrTransportTest {
    private val cookies = Collections.synchronizedList(mutableListOf<String?>())
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/api/v1/auth/local") { ex ->
            ex.responseHeaders.add("Set-Cookie", "connect.sid=s1; Path=/; HttpOnly")
            ex.sendResponseHeaders(200, 2)
            ex.responseBody.use { it.write("{}".toByteArray()) }
        }
        createContext("/api/v1/auth/me") { ex ->
            cookies += ex.requestHeaders.getFirst("Cookie")
            val body = """{"id":7,"displayName":"T","permissions":32}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        createContext("/api/v1/redirect") { ex ->
            ex.responseHeaders.add("Location", "http://other.test/steal")
            ex.sendResponseHeaders(302, -1)
            ex.close()
        }
        start()
    }
    private val base = "http://127.0.0.1:${server.address.port}"

    @AfterTest
    fun stop() = server.stop(0)

    @Test
    fun `the session cookie stays with its own transport`() = runBlocking {
        val first = SeerrClient(base, JdkSeerrTransport())
        first.signIn(SeerrLogin.Local(base, "u", "p"))
        val other = SeerrClient(base, JdkSeerrTransport())
        other.me()
        assertEquals(listOf<String?>("connect.sid=s1", null), cookies.toList())
    }

    @Test
    fun `redirects are not followed`() = runBlocking {
        val response = JdkSeerrTransport().send(SeerrHttpRequest("GET", "$base/api/v1/redirect", headers = mapOf("X-Api-Key" to "k")))
        assertEquals(302, response.status)
    }

    @Test
    fun `a closed port is unreachable, without the address in the message`() = runBlocking {
        val port = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        val e = assertFailsWith<SeerrUnreachableException> { SeerrClient("http://127.0.0.1:$port", JdkSeerrTransport()).me() }
        assertNull(e.message?.takeIf { "127.0.0.1" in it })
    }
}
