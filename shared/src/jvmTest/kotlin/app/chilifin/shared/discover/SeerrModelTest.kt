package app.chilifin.shared.discover

import app.chilifin.shared.discover.SeerrJsonFixtures.ADMIN
import app.chilifin.shared.discover.SeerrJsonFixtures.REQUEST
import app.chilifin.shared.discover.SeerrJsonFixtures.REQUEST_4K
import app.chilifin.shared.discover.SeerrJsonFixtures.REQUEST_MOVIE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SeerrModelTest {
    private val f = SeerrJsonFixtures

    @Test
    fun `lists keep movies and series once and drop people and broken entries`() {
        val body = f.list(
            f.movieResult(1, "One", status = 5, jellyfin = "AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE"),
            """{"id":2,"mediaType":"person","name":"Someone"}""",
            f.tvResult(1, "Show one"),
            """{"id":0,"mediaType":"movie","title":"No id"}""",
            """{"id":3,"mediaType":"movie"}""",
            f.movieResult(1, "One again"),
            """{"id":4,"mediaType":"movie","title":"Bad image","posterPath":"https://evil.example/x.jpg","backdropPath":"/../x.jpg"}""",
        )
        val titles = SeerrJson.titles(SeerrJson.parse(body, "list"))
        assertEquals(listOf("movie:1", "tv:1", "movie:4"), titles.map { it.key })
        val one = titles[0]
        assertEquals(SeerrAvailability.AVAILABLE, one.availability)
        assertEquals(2024, one.year)
        assertEquals("/p1.jpg", one.posterPath)
        assertEquals("aaaaaaaabbbbccccddddeeeeeeeeeeee", one.jellyfinItemId)
        assertNull(titles[2].posterPath)
        assertNull(titles[2].backdropPath)
    }

    @Test
    fun `lists of one type accept entries without media type`() {
        val body = """{"results":[{"id":5,"title":"Plain","releaseDate":""}]}"""
        val titles = SeerrJson.titles(SeerrJson.parse(body, "list"), SeerrMediaType.MOVIE)
        assertEquals(SeerrMediaType.MOVIE, titles.single().type)
        assertNull(titles.single().year)
    }

    @Test
    fun `not JSON or not an object is a format error without the answer in the message`() {
        val e = assertFailsWith<SeerrFormatException> { SeerrJson.parse("<html>secret page</html>", "list") }
        assertFalse("secret" in e.message.orEmpty())
        assertFailsWith<SeerrFormatException> { SeerrJson.parse("[1,2]", "list") }
    }

    @Test
    fun `series details read seasons without specials and the requests`() {
        val body = f.tvDetails(9, mapOf(1 to 5, 2 to null, 3 to 2), requests = "[${f.request(1, by = 7, seasons = listOf(3))},${f.request(3, by = 8, seasons = listOf(2))}]")
        val d = SeerrJson.details(SeerrJson.parse(body, "details"), SeerrMediaType.TV, 9)
        assertEquals(listOf(1, 2, 3), d.seasons.map { it.number })
        val states = d.seasonStates(is4k = false).associateBy { it.number }
        assertEquals(SeerrAvailability.AVAILABLE, states.getValue(1).availability)
        assertFalse(states.getValue(1).selectable)
        // Season 2 was only in a declined request: it can be requested.
        assertTrue(states.getValue(2).selectable)
        // Season 3 is pending in Seerr and in an open request.
        assertTrue(states.getValue(3).requested)
        assertFalse(states.getValue(3).selectable)
        // In 4K nothing is requested yet.
        assertTrue(d.seasonStates(is4k = true).all { it.selectable })
    }

    @Test
    fun `details of another id are rejected`() {
        assertFailsWith<SeerrFormatException> { SeerrJson.details(SeerrJson.parse(f.movieDetails(3), "d"), SeerrMediaType.MOVIE, 4) }
    }

    @Test
    fun `plugin settings give an API key or a Seerr login, None and missing address give nothing`() {
        val key = SeerrJson.pluginSettings(SeerrJson.parse("""{"version":1,"serverUrl":"$SEERR","login":{"type":"ApiKey","apiKey":"k-123"}}""", "p"))
        assertTrue(key is SeerrLogin.ApiKey && key.key == "k-123" && key.address == SEERR)
        val local = SeerrJson.pluginSettings(SeerrJson.parse("""{"serverUrl":"$SEERR","login":{"type":"Local","local":{"username":"u","password":"p"}}}""", "p"))
        assertTrue(local is SeerrLogin.Local && local.user == "u")
        assertNull(SeerrJson.pluginSettings(SeerrJson.parse("""{"serverUrl":"$SEERR","login":{"type":"None"}}""", "p")))
        assertNull(SeerrJson.pluginSettings(SeerrJson.parse("""{"login":{"type":"ApiKey","apiKey":"k"}}""", "p")))
        // Credentials never show up in text output.
        assertFalse("k-123" in key.toString())
    }

    @Test
    fun `permissions count through parents and admin`() {
        val requester = SeerrUser(1, "a", REQUEST)
        assertTrue(requester.mayRequest(SeerrMediaType.MOVIE, false))
        assertTrue(requester.mayRequest(SeerrMediaType.TV, false))
        assertFalse(requester.mayRequest(SeerrMediaType.MOVIE, true))
        val moviesOnly = SeerrUser(2, "b", REQUEST_MOVIE)
        assertTrue(moviesOnly.mayRequest(SeerrMediaType.MOVIE, false))
        assertFalse(moviesOnly.mayRequest(SeerrMediaType.TV, false))
        assertTrue(SeerrUser(3, "c", REQUEST_4K).mayRequest(SeerrMediaType.TV, true))
        assertTrue(SeerrUser(4, "d", ADMIN).mayRequest(SeerrMediaType.TV, true))
        assertFalse(SeerrUser(5, "e", 0).mayRequest(SeerrMediaType.MOVIE, false))
    }

    @Test
    fun `request offer follows availability, requests, permission and 4K settings`() {
        val user = SeerrUser(7, "t", REQUEST)
        val settings = SeerrServerSettings()
        fun movie(status: Int? = null, requests: String = "[]") =
            SeerrJson.details(SeerrJson.parse(f.movieDetails(1, status = status, requests = requests), "d"), SeerrMediaType.MOVIE, 1)
        assertEquals(SeerrRequestOffer.REQUEST, SeerrRequestRules.offer(movie(), user, settings, false))
        assertEquals(SeerrRequestOffer.AVAILABLE, SeerrRequestRules.offer(movie(5), user, settings, false))
        assertEquals(SeerrRequestOffer.REQUESTED, SeerrRequestRules.offer(movie(2), user, settings, false))
        assertEquals(SeerrRequestOffer.REQUESTED, SeerrRequestRules.offer(movie(requests = "[${f.request(2, by = 9)}]"), user, settings, false))
        assertEquals(SeerrRequestOffer.REQUEST, SeerrRequestRules.offer(movie(requests = "[${f.request(3, by = 9)}]"), user, settings, false))
        assertEquals(SeerrRequestOffer.BLOCKED, SeerrRequestRules.offer(movie(6), user, settings, false))
        assertEquals(SeerrRequestOffer.NOT_ALLOWED, SeerrRequestRules.offer(movie(), SeerrUser(7, "t", 0), settings, false))
        // 4K: off in Seerr, then on but without permission.
        assertEquals(SeerrRequestOffer.NOT_ALLOWED, SeerrRequestRules.offer(movie(), user, settings, true))
        assertEquals(SeerrRequestOffer.NOT_ALLOWED, SeerrRequestRules.offer(movie(), user, SeerrServerSettings(movie4kEnabled = true), true))
        assertEquals(SeerrRequestOffer.REQUEST, SeerrRequestRules.offer(movie(), SeerrUser(7, "t", REQUEST_4K), SeerrServerSettings(movie4kEnabled = true), true))
    }

    @Test
    fun `series offer depends on open seasons and only open seasons are sent`() {
        val user = SeerrUser(7, "t", REQUEST)
        fun tv(seasons: Map<Int, Int?>, requests: String = "[]") =
            SeerrJson.details(SeerrJson.parse(f.tvDetails(2, seasons, requests), "d"), SeerrMediaType.TV, 2)
        val partly = tv(mapOf(1 to 5, 2 to null))
        assertEquals(SeerrRequestOffer.REQUEST, SeerrRequestRules.offer(partly, user, SeerrServerSettings(), false))
        assertEquals(listOf(2), SeerrRequestRules.requestableSeasons(partly, false, setOf(0, 1, 2, 99)))
        assertEquals(SeerrRequestOffer.AVAILABLE, SeerrRequestRules.offer(tv(mapOf(1 to 5, 2 to 4)), user, SeerrServerSettings(), false))
        assertEquals(SeerrRequestOffer.REQUESTED, SeerrRequestRules.offer(tv(mapOf(1 to 5, 2 to null), "[${f.request(1, by = 3, seasons = listOf(2))}]"), user, SeerrServerSettings(), false))
        assertEquals(SeerrRequestOffer.NOT_ALLOWED, SeerrRequestRules.offer(tv(emptyMap()), user, SeerrServerSettings(), false))
    }

    @Test
    fun `addresses are normalized and unsafe ones rejected`() {
        assertEquals("http://192.168.1.5:5055", SeerrAddress.normalize(" 192.168.1.5:5055/ "))
        assertEquals("https://seerr.example.org/seerr", SeerrAddress.normalize("HTTPS://Seerr.Example.org/seerr/api/v1/"))
        assertEquals("http://[::1]:5055", SeerrAddress.normalize("http://[::1]:5055"))
        listOf(
            "", "ftp://seerr.test", "http://user:pw@seerr.test", "http://seerr.test/?x=1", "http://seerr.test/#a",
            "http://seerr.test:99999", "http://seerr test", "http://seerr.test/a/../b", "javascript://x",
        ).forEach { bad -> assertFailsWith<SeerrAddressException>(bad) { SeerrAddress.normalize(bad) } }
    }

    @Test
    fun `query values are percent encoded with spaces as hex 20`() {
        assertEquals("die%20Schl%C3%BCmpfe%26co%3F", SeerrClient.encode("die Schlümpfe&co?"))
    }

    @Test
    fun `images go to TMDB or to Seerr's proxy, only for plain paths`() {
        assertEquals("https://image.tmdb.org/t/p/w342/a.jpg", SeerrImages.url("/a.jpg", SeerrImages.Size.POSTER, SeerrServerSettings(), SEERR))
        assertEquals("$SEERR/imageproxy/tmdb/t/p/w342/a.jpg", SeerrImages.url("/a.jpg", SeerrImages.Size.POSTER, SeerrServerSettings(cacheImages = true), SEERR))
        assertNull(SeerrImages.url("//evil.example/a.jpg", SeerrImages.Size.POSTER, SeerrServerSettings(), SEERR))
        assertNull(SeerrImages.url("/a.jpg?x=1", SeerrImages.Size.POSTER, SeerrServerSettings(), SEERR))
    }
}
