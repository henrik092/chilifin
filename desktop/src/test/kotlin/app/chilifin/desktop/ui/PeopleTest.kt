package app.chilifin.desktop.ui

import app.chilifin.desktop.ui.screens.foundNothing
import app.chilifin.desktop.ui.screens.initialsOf
import app.chilifin.desktop.ui.screens.isLoading
import app.chilifin.shared.auth.Session
import app.chilifin.shared.browse.Credit
import app.chilifin.shared.browse.PeopleService
import app.chilifin.shared.browse.PersonRef
import app.chilifin.shared.browse.PersonRole
import app.chilifin.shared.store.StoredServer
import app.chilifin.shared.store.StoredUser
import kotlinx.coroutines.runBlocking
import org.jellyfin.sdk.api.client.HttpMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Cast row, person page and people search of the PC app against a fake Jellyfin. Made-up names. */
class PeopleTest {
    private val ada = "66666666-6666-6666-6666-666666666601"

    private fun FakeBrowseApi.session(userId: String = TestItems.USER) =
        Session(StoredServer("server-1", "Test server", baseUrl), StoredUser(userId, "tester"), this)

    private fun FakeBrowseApi.people() = PeopleService(session())

    private fun personApi() = FakeBrowseApi().apply {
        routes["GET /Items/{itemId}"] = """
            {"Name":"Ada Example","Id":"$ada","Type":"Person","PremiereDate":"1964-09-02T12:00:00.0000000Z",
             "UserData":${TestItems.userData(ada, favorite = true)}}
        """.trimIndent()
        routes["GET /Items"] = TestItems.result(TestItems.movie())
    }

    @Test
    fun `a person page loads the person and the titles, only reading`() = runBlocking {
        val api = personApi()
        val page = PersonPage(ada, "Ada Example", api.people(), Tab.SEARCH)
        assertEquals(Tab.SEARCH, page.tab, "the page stays in the tab it was opened from")
        page.person.refresh()
        page.credits.refresh()
        assertEquals("Ada Example", page.person.value?.name)
        assertEquals(true, page.person.value?.isFavorite)
        assertEquals(listOf(TestItems.MOVIE), page.credits.value?.movies?.map { it.id })
        assertTrue(api.writes.isEmpty())
        assertEquals(1, api.callsTo(HttpMethod.GET, "/Items/{itemId}").size)
        assertEquals(3, api.callsTo(HttpMethod.GET, "/Items").size, "movies, shows and episodes")
    }

    @Test
    fun `a confirmed favorite change shows on the person page without a new read`() = runBlocking {
        val api = personApi()
        val page = PersonPage(ada, "Ada Example", api.people(), Tab.HOME)
        page.person.refresh()
        page.person.updateValue { it.copy(isFavorite = false) }
        assertEquals(false, page.person.value?.isFavorite)
        assertEquals(1, api.calls.size)
    }

    @Test
    fun `a detail page keeps its cast loader and asks for the cast once`() = runBlocking {
        val api = FakeBrowseApi().apply {
            routes["GET /Items"] = TestItems.result(
                """{"Name":"Apollo 11","Id":"${TestItems.MOVIE}","Type":"Movie","People":[{"Id":"$ada","Name":"Ada Example","Type":"Actor","Role":"Navigator"}]}""",
            )
        }
        val session = api.session()
        val page = Page.Movie(TestItems.MOVIE, api.browse(), Tab.HOME)
        val other = Page.Series(TestItems.SERIES, null, api.browse(), Tab.HOME)
        var services = 0
        val loader = castLoader(page.cast, session, TestItems.MOVIE) { services++; PeopleService(it) }
        assertSame(loader, castLoader(page.cast, session, TestItems.MOVIE) { error("not created again") })
        assertNotSame(loader, castLoader(other.cast, session, TestItems.SERIES))
        assertNotSame(loader, castLoader(page.cast, api.session(TestItems.OTHER_USER), TestItems.MOVIE), "another account asks for itself")
        loader.refresh()
        assertEquals(listOf("Ada Example"), loader.value?.map { it.name })
        assertEquals(1, services)
        assertEquals(1, api.calls.size)
        assertEquals("[People]", api.calls.single().query["fields"].toString())
    }

    @Test
    fun `the people search state tells loading, hits and nothing apart`() {
        val search = PersonSearch()
        assertTrue(search.foundNothing, "before a search")
        assertFalse(search.isLoading)
        search.results = Load.Loading
        assertTrue(search.isLoading)
        assertFalse(search.foundNothing)
        search.results = Load.Ready(emptyList())
        assertTrue(search.foundNothing)
        search.results = Load.Ready(listOf(PersonRef(ada, "Ada Example")))
        assertFalse(search.foundNothing)
        search.results = Load.Failed(IllegalStateException("offline"))
        assertFalse(search.foundNothing, "a failure shows its note instead of \"nothing found\"")
        val before = search.attempt
        search.retry()
        assertEquals(before + 1, search.attempt)
    }

    @Test
    fun `initials stand in for a missing photo`() {
        assertEquals("AE", initialsOf("Ada Example"))
        assertEquals("AS", initialsOf("Ada van der Sample"))
        assertEquals("C", initialsOf("Cleo"))
        assertEquals("JP", initialsOf("Jean-Paul"))
        assertEquals("", initialsOf("  "))
    }

    @Test
    fun `credit lines show the character for actors and the job for the crew`() {
        val en = EnglishStrings.people
        val de = GermanStrings.people
        assertEquals("Navigator", en.creditLine(listOf(Credit(PersonRole.ACTOR, "Navigator"))))
        assertEquals("Actor", en.creditLine(listOf(Credit(PersonRole.ACTOR))))
        assertEquals("Schauspiel", de.creditLine(listOf(Credit(PersonRole.ACTOR))))
        assertEquals("Director · Writer", en.creditLine(listOf(Credit(PersonRole.DIRECTOR), Credit(PersonRole.WRITER))))
        assertEquals("Regie · Drehbuch", de.creditLine(listOf(Credit(PersonRole.DIRECTOR), Credit(PersonRole.WRITER))))
        assertEquals("Producer", en.creditLine(listOf(Credit(PersonRole.PRODUCER), Credit(PersonRole.PRODUCER, "x"))))
        assertNull(en.creditLine(emptyList()))
    }

    @Test
    fun `every role has a text in both languages`() {
        PersonRole.entries.forEach { role ->
            assertTrue(EnglishPeopleLabels.role(role).isNotBlank())
            assertTrue(GermanPeopleLabels.role(role).isNotBlank())
        }
    }

    @Test
    fun `life lines give dates in the language, the age and the birthplace`() {
        val en = EnglishStrings.people
        val de = GermanStrings.people
        assertEquals(
            listOf("Born September 2, 1964 (age 62)", "Born in Springfield"),
            en.lifeLines("1964-09-02", null, "Springfield", today = "2026-12-13"),
        )
        assertEquals(
            listOf("Geboren am 2. September 1964", "Gestorben am 15. Januar 2020 (55 Jahre)"),
            de.lifeLines("1964-09-02", "2020-01-15", null, today = "2026-12-13"),
        )
        assertEquals(listOf("Died January 15, 2020"), en.lifeLines(null, "2020-01-15", null, today = "2026-12-13"))
        assertTrue(de.lifeLines(null, null, null, today = "2026-12-13").isEmpty())
        assertEquals("1964", de.longDate("1964"), "an unusable date stays as it is")
    }
}
