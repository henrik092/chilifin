package app.chilifin.shared.discover

import app.chilifin.shared.FakeApiClient
import app.chilifin.shared.auth.Session
import app.chilifin.shared.store.StoredServer
import app.chilifin.shared.store.StoredUser

/** Made-up Seerr address; nothing is ever sent there (the transport is a fake). */
const val SEERR = "http://seerr.test:5055"

/**
 * A Seerr without network: answers from [routes] ("GET discover/trending" → JSON, or an Int
 * status), keyed by method and the path after `/api/v1/` without the query. Records every request.
 */
class FakeSeerr(val routes: MutableMap<String, Any> = mutableMapOf()) : SeerrTransport {
    val requests = mutableListOf<SeerrHttpRequest>()

    override suspend fun send(request: SeerrHttpRequest): SeerrHttpResponse {
        requests += request
        val path = request.url.substringAfter("/api/v1/").substringBefore('?')
        return when (val answer = routes["${request.method} $path"] ?: 404) {
            is Int -> SeerrHttpResponse(answer, "{}")
            is String -> SeerrHttpResponse(200, answer)
            is Function0<*> -> SeerrHttpResponse(200, answer() as String)
            else -> error("bad answer $answer")
        }
    }

    fun posts(path: String) = requests.filter { it.method == "POST" && it.url.substringAfter("/api/v1/").substringBefore('?') == path }
}

object SeerrJsonFixtures {
    /** Seerr permission bit fields. */
    const val REQUEST = 32
    const val REQUEST_MOVIE = 262144
    const val REQUEST_4K = 1024
    const val ADMIN = 2

    fun user(id: Int = 7, permissions: Int = REQUEST, name: String = "Tester") =
        """{"id":$id,"displayName":"$name","email":"tester@example.org","permissions":$permissions}"""

    fun settings(movie4k: Boolean = false, series4k: Boolean = false, cache: Boolean = false) =
        """{"initialized":true,"movie4kEnabled":$movie4k,"series4kEnabled":$series4k,"cacheImages":$cache}"""

    fun movieResult(id: Int, title: String, status: Int? = null, jellyfin: String? = null) =
        """{"id":$id,"mediaType":"movie","title":"$title","releaseDate":"2024-05-01","posterPath":"/p$id.jpg",""" +
            """"mediaInfo":${if (status == null) "null" else """{"status":$status,"jellyfinMediaId":${jellyfin?.let { "\"$it\"" } ?: "null"}}"""}}"""

    fun tvResult(id: Int, name: String, status: Int? = null) =
        """{"id":$id,"mediaType":"tv","name":"$name","firstAirDate":"2021-01-10","posterPath":"/t$id.jpg"${if (status != null) ""","mediaInfo":{"status":$status}""" else ""}}"""

    fun list(vararg entries: String) = """{"page":1,"totalPages":1,"results":[${entries.joinToString(",")}]}"""

    fun movieDetails(id: Int, title: String = "Movie $id", status: Int? = null, status4k: Int? = null, requests: String = "[]") =
        """{"id":$id,"title":"$title","overview":"About it","runtime":120,"voteAverage":7.4,"genres":[{"id":1,"name":"Drama"}],""" +
            """"releaseDate":"2024-05-01","posterPath":"/p$id.jpg","mediaInfo":{"status":${status ?: 1},"status4k":${status4k ?: 1},"requests":$requests}}"""

    /** A series with [seasons] (number to status of Seerr's media season, null = unknown). */
    fun tvDetails(id: Int, seasons: Map<Int, Int?>, requests: String = "[]", withSpecials: Boolean = true) =
        """{"id":$id,"name":"Show $id","firstAirDate":"2021-01-10","seasons":[""" +
            ((if (withSpecials) listOf("""{"seasonNumber":0,"name":"Specials","episodeCount":3}""") else emptyList()) +
                seasons.keys.map { """{"seasonNumber":$it,"name":"Season $it","episodeCount":10}""" }).joinToString(",") +
            """],"mediaInfo":{"status":1,"seasons":[""" +
            seasons.filterValues { it != null }.map { (n, s) -> """{"seasonNumber":$n,"status":$s,"status4k":1}""" }.joinToString(",") +
            """],"requests":$requests}}"""

    fun request(status: Int, by: Int, seasons: List<Int> = emptyList(), is4k: Boolean = false) =
        """{"id":1,"status":$status,"is4k":$is4k,"requestedBy":{"id":$by},"seasons":[${seasons.joinToString(",") { """{"seasonNumber":$it,"status":$status}""" }}]}"""
}

fun seerrSession(api: FakeApiClient = FakeApiClient(), user: String = "11111111-1111-1111-1111-111111111111") =
    Session(StoredServer("server-1", "Test server", api.baseUrl!!), StoredUser(user, "tester"), api)
