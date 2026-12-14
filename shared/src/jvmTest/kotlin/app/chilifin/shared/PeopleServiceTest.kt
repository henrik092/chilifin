package app.chilifin.shared

import app.chilifin.shared.browse.Credit
import app.chilifin.shared.browse.PeopleService
import app.chilifin.shared.browse.PersonCredits
import app.chilifin.shared.browse.PersonRole
import app.chilifin.shared.browse.ageInYears
import app.chilifin.shared.browse.personImageUrl
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.HttpMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Cast rows, person pages and the people search against a fake Jellyfin. Made-up names only. */
class PeopleServiceTest {
    private val ada = "66666666-6666-6666-6666-666666666601"
    private val ben = "66666666-6666-6666-6666-666666666602"
    private val cleo = "66666666-6666-6666-6666-666666666603"
    private val otherSeries = "44444444-4444-4444-4444-444444444499"

    private fun person(id: String, name: String, type: String, role: String? = null, tag: String? = null) =
        """{"Id":"$id","Name":"$name","Type":"$type"${role?.let { ",\"Role\":\"$it\"" } ?: ""}${tag?.let { ",\"PrimaryImageTag\":\"$it\"" } ?: ""}}"""

    private fun itemWithPeople(id: String, vararg people: String) =
        """{"Name":"Apollo 11","Id":"$id","Type":"Movie","People":[${people.joinToString(",")}]}"""

    private fun FakeApiClient.onlyGets() = assertTrue(calls.all { it.method == HttpMethod.GET }, "only reads: $calls")

    @Test
    fun `cast asks only for the people field of the one item`() = runTest {
        val api = FakeApiClient().apply {
            routes["GET /Items"] = Fixtures.result(itemWithPeople(Ids.MOVIE, person(ada, "Ada Example", "Actor", "Navigator", "pa")))
        }
        val cast = PeopleService(testSession(api)).cast(Ids.MOVIE)
        assertEquals(listOf("Ada Example"), cast.map { it.name })
        assertEquals("pa", cast.single().imageTag)
        assertEquals(listOf(Credit(PersonRole.ACTOR, "Navigator")), cast.single().credits)
        val q = api.callsTo("/Items").single().query
        assertEquals("[${Ids.MOVIE}]", q["ids"].toString())
        assertEquals("[People]", q["fields"].toString())
        assertEquals(Ids.USER, q["userId"].toString())
        assertEquals(false, q["enableUserData"])
        api.onlyGets()
    }

    @Test
    fun `a person with several jobs is listed once with all credits, in Jellyfin's order`() = runTest {
        val api = FakeApiClient().apply {
            routes["GET /Items"] = Fixtures.result(
                itemWithPeople(
                    Ids.MOVIE,
                    person(ben, "Ben Sample", "Actor", " Pilot "),
                    person(ada, "Ada Example", "Director"),
                    person(cleo, "Cleo Test", "Composer"),
                    person(ada, "Ada Example", "Writer", tag = "pa"),
                    person(ada, "Ada Example", "Director"),
                    person(ben, "", "Producer"),
                ),
            )
        }
        val cast = PeopleService(testSession(api)).cast(Ids.MOVIE)
        assertEquals(listOf(ben, ada, cleo), cast.map { it.id })
        assertEquals(listOf(Credit(PersonRole.ACTOR, "Pilot"), Credit(PersonRole.PRODUCER)), cast[0].credits)
        assertEquals(listOf(Credit(PersonRole.DIRECTOR), Credit(PersonRole.WRITER)), cast[1].credits)
        assertEquals("pa", cast[1].imageTag, "an image tag of a later entry is kept")
        assertEquals(PersonRole.COMPOSER, cast[2].credits.single().role)
    }

    @Test
    fun `an answer for another item gives no cast`() = runTest {
        val api = FakeApiClient().apply {
            routes["GET /Items"] = Fixtures.result(itemWithPeople(Ids.SERIES, person(ada, "Ada Example", "Actor")))
        }
        assertTrue(PeopleService(testSession(api)).cast(Ids.MOVIE).isEmpty())
    }

    @Test
    fun `the person page head has name, dates, birthplace, biography and favorite`() = runTest {
        val api = FakeApiClient().apply {
            routes["GET /Items/{itemId}"] = """
                {"Name":"Ada Example","Id":"$ada","Type":"Person","Overview":"  Made-up biography.  ",
                 "PremiereDate":"1964-09-02T12:00:00.0000000Z","EndDate":"2020-01-15T12:00:00.0000000Z",
                 "ProductionLocations":["Springfield, Nowhere"],"ImageTags":{"Primary":"pa"},
                 "UserData":{"PlaybackPositionTicks":0,"PlayCount":0,"IsFavorite":true,"Played":false,"Key":"$ada","ItemId":"$ada"}}
            """.trimIndent()
        }
        val info = PeopleService(testSession(api)).person(ada)
        assertEquals("Ada Example", info.name)
        assertEquals("Made-up biography.", info.overview)
        assertEquals("1964-09-02", info.birthDate)
        assertEquals("2020-01-15", info.deathDate)
        assertEquals("Springfield, Nowhere", info.birthPlace)
        assertEquals("pa", info.imageTag)
        assertTrue(info.isFavorite)
        val call = api.callsTo("/Items/{itemId}").single()
        assertEquals(ada, call.pathParameters["itemId"].toString())
        assertEquals(Ids.USER, call.query["userId"].toString())
        api.onlyGets()
    }

    @Test
    fun `a person without dates or biography has empty fields`() = runTest {
        val api = FakeApiClient().apply {
            routes["GET /Items/{itemId}"] = """{"Name":"Cleo Test","Id":"$cleo","Type":"Person","Overview":"   "}"""
        }
        val info = PeopleService(testSession(api)).person(cleo)
        assertNull(info.overview)
        assertNull(info.birthDate)
        assertNull(info.deathDate)
        assertNull(info.birthPlace)
        assertNull(info.imageTag)
        assertFalse(info.isFavorite)
    }

    private fun episodeOf(id: String, seriesId: String) =
        """{"Name":"Episode","Id":"$id","Type":"Episode","IndexNumber":1,"ParentIndexNumber":1,"SeriesId":"$seriesId","SeriesName":"Show"}"""

    private val series = """{"Name":"Test Show","Id":"${Ids.SERIES}","Type":"Series"}"""

    @Test
    fun `credits load movies, shows and guest episodes with the person, newest first`() = runTest {
        val api = FakeApiClient()
        api.routes["GET /Items"] = {
            when (api.calls.last().query["includeItemTypes"].toString()) {
                "[Movie]" -> Fixtures.result(Fixtures.movie)
                "[Series]" -> Fixtures.result(series)
                "[Episode]" -> Fixtures.result(episodeOf(Ids.EP1, Ids.SERIES), episodeOf(Ids.EP2, otherSeries))
                else -> error("unexpected request")
            }
        }
        val credits = PeopleService(testSession(api)).credits(ada)
        assertEquals(listOf(Ids.MOVIE), credits.movies.map { it.id })
        assertEquals(listOf(Ids.SERIES), credits.series.map { it.id })
        assertEquals(listOf(Ids.EP2), credits.episodes.map { it.id }, "episodes of a show already listed are left out")
        assertFalse(credits.anyFailed)
        val calls = api.callsTo("/Items")
        assertEquals(setOf("[Movie]", "[Series]", "[Episode]"), calls.map { it.query["includeItemTypes"].toString() }.toSet())
        calls.forEach { c ->
            assertEquals("[$ada]", c.query["personIds"].toString())
            assertEquals(true, c.query["recursive"])
            assertEquals("[PremiereDate, ProductionYear, SortName]", c.query["sortBy"].toString())
            assertEquals("[Descending, Descending, Ascending]", c.query["sortOrder"].toString())
            assertEquals(PeopleService.CREDITS_LIMIT, c.query["limit"])
            assertEquals(Ids.USER, c.query["userId"].toString())
        }
        api.onlyGets()
    }

    @Test
    fun `a failing part of the credits leaves the others and is flagged`() = runTest {
        val api = FakeApiClient()
        api.routes["GET /Items"] = {
            when (api.calls.last().query["includeItemTypes"].toString()) {
                "[Movie]" -> Fixtures.result(Fixtures.movie)
                "[Series]" -> throw org.jellyfin.sdk.api.client.exception.InvalidStatusException(500)
                else -> Fixtures.result(episodeOf(Ids.EP1, Ids.SERIES))
            }
        }
        val credits = PeopleService(testSession(api)).credits(ada)
        assertEquals(1, credits.movies.size)
        assertTrue(credits.seriesFailed)
        assertTrue(credits.anyFailed)
        assertEquals(listOf(Ids.EP1), credits.episodes.map { it.id }, "without the show list no episode is hidden")
    }

    @Test
    fun `empty credits are empty, not failed`() {
        val credits = PersonCredits.of(Result.success(emptyList()), Result.success(emptyList()), Result.success(emptyList()))
        assertTrue(credits.isEmpty)
        assertFalse(credits.anyFailed)
        val withMovie = credits.copy(movies = listOf(MediaItem("m", "M", ItemKind.MOVIE)))
        assertFalse(withMovie.isEmpty)
    }

    @Test
    fun `people search sends the trimmed term as the user and maps photos`() = runTest {
        val api = FakeApiClient().apply {
            routes["GET /Persons"] = Fixtures.result(
                """{"Name":"Ada Example","Id":"$ada","Type":"Person","ImageTags":{"Primary":"pa"}}""",
                """{"Name":"Ada Other","Id":"$ben","Type":"Person"}""",
            )
        }
        val hits = PeopleService(testSession(api)).search("  ada ")
        assertEquals(listOf("Ada Example", "Ada Other"), hits.map { it.name })
        assertEquals(listOf("pa", null), hits.map { it.imageTag })
        assertTrue(hits.all { it.credits.isEmpty() })
        val q = api.callsTo("/Persons").single().query
        assertEquals("ada", q["searchTerm"])
        assertEquals(PeopleService.SEARCH_LIMIT, q["limit"])
        assertEquals(Ids.USER, q["userId"].toString())
        api.onlyGets()
    }

    @Test
    fun `a blank search sends nothing`() = runTest {
        val api = FakeApiClient()
        assertTrue(PeopleService(testSession(api)).search("   ").isEmpty())
        assertTrue(api.calls.isEmpty())
    }

    @Test
    fun `age counts full years`() {
        assertEquals(62, ageInYears("1964-09-02", "2026-12-13"))
        assertEquals(61, ageInYears("1964-12-14", "2026-12-13"))
        assertEquals(62, ageInYears("1964-12-13", "2026-12-13"))
        assertEquals(55, ageInYears("1964-09-02", "2020-01-15"))
        assertNull(ageInYears("2030-01-01", "2026-12-13"))
        assertNull(ageInYears("unknown", "2026-12-13"))
    }

    @Test
    fun `a person image needs a tag`() {
        val api = FakeApiClient()
        assertNull(api.personImageUrl(ada, null))
        val url = api.personImageUrl(ada, "pa", 240)!!
        assertTrue(url.contains("/Items/$ada/Images/Primary"), url)
        assertTrue(url.contains("tag=pa"), url)
        assertTrue(url.contains("fillWidth=240"), url)
    }
}
