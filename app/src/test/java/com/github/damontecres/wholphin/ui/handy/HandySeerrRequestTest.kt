package com.github.damontecres.wholphin.ui.handy

import com.github.damontecres.wholphin.api.seerr.model.MediaRequest
import com.github.damontecres.wholphin.api.seerr.model.User
import com.github.damontecres.wholphin.data.SeerrServerDao
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.SeerrAuthMethod
import com.github.damontecres.wholphin.data.model.SeerrServer
import com.github.damontecres.wholphin.services.SeerrApi
import com.github.damontecres.wholphin.services.SeerrServerRepository
import com.sun.net.httpserver.HttpServer
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit

/** Exercise the generated Seerr API, cookies and phone request bodies against loopback only. */
class HandySeerrRequestTest {
    private data class Write(val method: String, val path: String, val cookie: String?, val body: String)

    @Test
    fun `validating a different login keeps the active cookie and only updates our pending season request`() {
        val writes = ConcurrentLinkedQueue<Write>()
        val timeouts = ConcurrentLinkedQueue<Pair<String, Pair<Int, Int>>>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v1/") { exchange ->
            val path = exchange.requestURI.path.removePrefix("/api/v1")
            val body = exchange.requestBody.bufferedReader().use { it.readText() }
            val cookie = exchange.requestHeaders.getFirst("Cookie")
            val json =
                when (path) {
                    "/auth/local" -> {
                        val id = if (body.contains("first@example.invalid")) 1 else 2
                        exchange.responseHeaders.add("Set-Cookie", "connect.sid=test$id; Path=/; HttpOnly")
                        """{"id":$id}"""
                    }
                    "/auth/me" -> """{"id":${if (cookie == "connect.sid=test1") 1 else 2}}"""
                    "/settings/public" -> """{"initialized":true}"""
                    else -> {
                        writes.add(Write(exchange.requestMethod, path, cookie, body))
                        """{"id":72,"status":1}"""
                    }
                }.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, json.size.toLong())
            exchange.responseBody.use { it.write(json) }
        }
        server.start()
        val base = "http://127.0.0.1:${server.address.port}"
        val http =
            OkHttpClient.Builder()
                .connectTimeout(11, TimeUnit.SECONDS)
                .readTimeout(17, TimeUnit.SECONDS)
                .addNetworkInterceptor { chain ->
                    timeouts.add(chain.request().url.encodedPath to (chain.connectTimeoutMillis() to chain.readTimeoutMillis()))
                    chain.proceed(chain.request())
                }.build()
        try {
            runBlocking {
                var account = 10
                val users = mockk<ServerRepository>()
                every { users.currentUser } returns mockk { every { rowId } answers { account } }
                val dao = mockk<SeerrServerDao>()
                coEvery { dao.replaceUserServer(any(), any()) } returns SeerrServer(1, base)
                val api = SeerrApi(http)
                val repository = SeerrServerRepository(api, dao, users)
                assertNull(repository.requestSession())
                suspend fun prepare(email: String) =
                    repository.prepareServerForAccount(account, base, SeerrAuthMethod.LOCAL, email, "test")
                val first = prepare("first@example.invalid")
                assertTrue(repository.saveServerForAccount(first))
                val page = checkNotNull(repository.requestSession())
                assertTrue(page.client === first.api)
                val other = prepare("other@example.invalid")
                assertEquals(2, other.current.config.id)
                assertNull(repository.requestSession(page.owner.copy(userId = other.current.config.id)))
                assertNull(repository.requestSession(page.owner.copy(serverUrl = "https://other.invalid")))
                val restored = prepare("first@example.invalid")
                assertTrue(repository.saveServerForAccount(restored))
                val session = checkNotNull(repository.requestSession(page.owner))
                assertTrue(session.client === restored.api)
                assertTrue(session.client !== page.client)
                val user = session.user
                assertEquals(1, user.id)
                val defaults = SeerrUeberschreibung(null, null, null)
                session.client.sendPhoneRequest(123, false, false, emptyList(), defaults, user.id, emptyList())
                val pending = MediaRequest(id = 72, status = 1, requestedBy = User(id = 1))
                val others = listOf(pending.copy(id = 70, requestedBy = User(id = 2)), pending.copy(id = 71, is4k = true))
                session.client.sendPhoneRequest(456, true, false, listOf(1), defaults, user.id, others)
                session.client.sendPhoneRequest(456, true, false, listOf(1, 3), defaults, user.id, others + pending)
                assertTrue(repository.saveServerForAccount(other))
                assertNull(repository.requestSession(page.owner))
                account = 20
                assertNull(repository.requestSession())
                assertNull(repository.requestSession(page.owner))
                assertFalse(repository.saveServerForAccount(other))
                assertTrue(repository.saveServerForAccount(prepare("first@example.invalid")))
                assertNull(repository.requestSession(page.owner))
                assertEquals(3, writes.size)
                assertTrue(writes.all { it.cookie == "connect.sid=test1" })
                assertEquals(listOf("POST /request", "POST /request", "PUT /request/72"), writes.map { "${it.method} ${it.path}" })
                val (movie, series, update) = writes.map { Json.parseToJsonElement(it.body).jsonObject }
                assertEquals("\"movie\"", movie["mediaType"].toString())
                assertEquals("123", movie["mediaId"].toString())
                assertFalse("seasons" in movie)
                assertEquals("\"tv\"", series["mediaType"].toString())
                assertEquals("[1]", series["seasons"].toString())
                assertEquals("[1,3]", update["seasons"].toString())
                for (request in listOf(movie, series, update)) {
                    assertTrue(request.keys.none { it in setOf("profileId", "serverId", "rootFolder") })
                }
                assertEquals(15, timeouts.size)
                timeouts.forEach { (path, limits) ->
                    assertEquals(if ("/request" in path) 11_000 to 17_000 else 2_000 to 6_000, limits)
                }
            }
        } finally {
            server.stop(0)
            http.connectionPool.evictAll()
            http.dispatcher.executorService.shutdown()
        }
    }
}
