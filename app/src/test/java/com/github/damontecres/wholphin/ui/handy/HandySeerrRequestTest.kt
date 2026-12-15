package com.github.damontecres.wholphin.ui.handy

import com.github.damontecres.wholphin.api.seerr.model.MediaInfo
import com.github.damontecres.wholphin.api.seerr.model.MediaRequest
import com.github.damontecres.wholphin.api.seerr.model.MovieDetails
import com.github.damontecres.wholphin.api.seerr.model.Season
import com.github.damontecres.wholphin.api.seerr.model.TvDetails
import com.github.damontecres.wholphin.api.seerr.model.User
import com.github.damontecres.wholphin.data.SeerrServerDao
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.SeerrAuthMethod
import com.github.damontecres.wholphin.data.model.SeerrServer
import com.github.damontecres.wholphin.services.SeerrApi
import com.github.damontecres.wholphin.services.SeerrServerRepository
import com.github.damontecres.wholphin.ui.detail.discover.RequestOverrides
import com.github.damontecres.wholphin.ui.detail.discover.SeerrRequestPage
import com.github.damontecres.wholphin.ui.detail.discover.cancelRequest
import com.github.damontecres.wholphin.ui.detail.discover.initialSeasons
import com.github.damontecres.wholphin.ui.detail.discover.seriesPage
import com.github.damontecres.wholphin.ui.detail.discover.submitRequest
import com.sun.net.httpserver.HttpServer
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Exercise the generated Seerr API, cookies and Android request bodies against loopback only. */
class HandySeerrRequestTest {
    private data class Write(val method: String, val path: String, val cookie: String?, val body: String)

    @Test
    fun `validating a different login keeps the active cookie and only updates our pending season request`() {
        val writes = ConcurrentLinkedQueue<Write>()
        val timeouts = ConcurrentLinkedQueue<Pair<String, Pair<Int, Int>>>()
        val requests = AtomicReference<List<MediaRequest>>(emptyList())
        val rights = 32 or 4096 or 8192 // standard, 4K TV and destination overrides
        val tv = TvDetails(id = 456, seasons = listOf(Season(seasonNumber = 1), Season(seasonNumber = 3)))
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
                    "/auth/me" -> """{"id":${if (cookie == "connect.sid=test1") 1 else 2},"permissions":$rights}"""
                    "/movie/123" -> Json.encodeToString(MovieDetails(id = 123, mediaInfo = MediaInfo(requests = requests.get())))
                    "/tv/456" -> Json.encodeToString(tv.copy(mediaInfo = MediaInfo(requests = requests.get())))
                    "/settings/public" -> """{"initialized":true,"series4kEnabled":true}"""
                    else -> {
                        writes.add(Write(exchange.requestMethod, path, cookie, body))
                        if (exchange.requestMethod == "DELETE") {
                            requests.updateAndGet { all -> all.filterNot { it.id.toString() == path.substringAfterLast('/') } }
                            exchange.sendResponseHeaders(204, -1)
                            exchange.close()
                            return@createContext
                        }
                        if (exchange.requestMethod == "PUT") {
                            val seasons = Json.parseToJsonElement(body).jsonObject.getValue("seasons").jsonArray
                            val saved = seasons.joinToString { """{"seasonNumber":$it,"status":1}""" }
                            """{"id":${path.substringAfterLast('/')},"status":1,"seasons":[$saved]}"""
                        } else {
                            """{"id":72,"status":1}"""
                        }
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
                val defaults = RequestOverrides(null, null, null)
                repository.submitRequest(SeerrRequestPage(page.owner, 123, false, emptyList()), false, emptyList(), defaults)
                val pending = MediaRequest(id = 72, status = 1, requestedBy = User(id = 1))
                val uhd = Json.decodeFromString<MediaRequest>(
                    """{"id":71,"status":1,"requestedBy":{"id":1},"is4k":true,"serverId":4,"profileId":7,"rootFolder":"/tv"}""",
                )
                val others = listOf(pending.copy(id = 70, requestedBy = User(id = 2)), uhd)
                suspend fun seriesPage() = session.seriesPage(tv.copy(mediaInfo = MediaInfo(requests = requests.get())))
                requests.set(others)
                repository.submitRequest(seriesPage(), false, listOf(1), defaults)
                // Season 1 was requested again after the old copy was removed. Adding 3 must keep 1.
                val old = pending.copy(id = 69, status = 5, seasons = listOf(Season(seasonNumber = 1, status = 5)))
                val renewed = pending.copy(seasons = listOf(Season(seasonNumber = 1, status = 1)))
                requests.set(others + old + renewed)
                val shown = seriesPage()
                val selected = initialSeasons(shown.seasons)
                repository.submitRequest(shown, false, (selected + 3).toList(), defaults)
                requests.set(others + pending)
                repository.submitRequest(seriesPage(), true, listOf(3), defaults)
                val seriesSelection = seriesPage()
                requests.set(listOf(others.last(), pending, others.first()))
                repository.cancelRequest(seriesSelection, pending)
                assertEquals(others.reversed(), requests.get())
                val foreign = others.first().copy(id = 81)
                val own = pending.copy(id = 82)
                requests.set(listOf(foreign, own))
                repository.cancelRequest(SeerrRequestPage(page.owner, 123, false, requests.get()), own)
                assertEquals(listOf(foreign), requests.get())

                assertTrue(repository.saveServerForAccount(other))
                assertNull(repository.requestSession(page.owner))
                account = 20
                assertNull(repository.requestSession())
                assertNull(repository.requestSession(page.owner))
                assertFalse(repository.saveServerForAccount(other))
                assertTrue(repository.saveServerForAccount(prepare("first@example.invalid")))
                assertNull(repository.requestSession(page.owner))
                assertEquals(6, writes.size)
                assertTrue(writes.all { it.cookie == "connect.sid=test1" })
                assertEquals(
                    listOf("POST /request", "POST /request", "PUT /request/72", "PUT /request/71", "DELETE /request/72", "DELETE /request/82"),
                    writes.map { "${it.method} ${it.path}" },
                )
                val (movie, series, update) = writes.take(3).map { Json.parseToJsonElement(it.body).jsonObject }
                assertEquals("\"movie\"", movie["mediaType"].toString())
                assertEquals("123", movie["mediaId"].toString())
                assertFalse("seasons" in movie)
                assertEquals("\"tv\"", series["mediaType"].toString())
                assertEquals("[1]", series["seasons"].toString())
                assertEquals("[1,3]", update["seasons"].toString())
                for (request in listOf(movie, series, update)) {
                    assertTrue(request.keys.none { it in setOf("profileId", "serverId", "rootFolder") })
                }
                assertEquals(
                    Json.parseToJsonElement("""{"mediaType":"tv","is4k":true,"seasons":[3],"serverId":4,"profileId":7,"rootFolder":"/tv"}"""),
                    Json.parseToJsonElement(writes.elementAt(3).body),
                )
                assertEquals(30, timeouts.size)
                timeouts.forEach { (path, limits) ->
                    val request = "/request" in path || path.endsWith("/tv/456") || path.endsWith("/movie/123")
                    assertEquals(if (request) 11_000 to 17_000 else 2_000 to 6_000, limits)
                }
            }
        } finally {
            server.stop(0)
            http.connectionPool.evictAll()
            http.dispatcher.executorService.shutdown()
        }
    }
}
