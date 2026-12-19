package app.chilifin.desktop.discover

import app.chilifin.desktop.ui.stringsFor
import app.chilifin.shared.discover.SeerrAvailability
import app.chilifin.shared.discover.SeerrMediaType
import app.chilifin.shared.discover.SeerrProblem
import app.chilifin.shared.discover.SeerrRequestOffer
import app.chilifin.shared.discover.SeerrRequestResult
import app.chilifin.shared.discover.SeerrRow
import app.chilifin.shared.discover.SeerrTitle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DiscoverStringsTest {
    @Test
    fun `German and English follow the app language`() {
        assertSame(GermanDiscoverStrings, discoverStrings(stringsFor("de")))
        assertSame(EnglishDiscoverStrings, discoverStrings(stringsFor("en")))
        assertSame(EnglishDiscoverStrings, discoverStrings(stringsFor("xx")))
        assertEquals("Découvrir", discoverStrings(stringsFor("fr")).discover)
    }

    @Test
    fun `every state has a text in both languages`() {
        listOf(GermanDiscoverStrings, EnglishDiscoverStrings).forEach { t ->
            SeerrRow.entries.forEach { assertTrue(t.row(it).isNotBlank()) }
            SeerrProblem.entries.forEach { assertTrue(t.problem(it).isNotBlank()) }
            SeerrRequestOffer.entries.forEach { assertTrue(t.offer(it).isNotBlank()) }
            SeerrRequestResult.entries.forEach { assertTrue(t.result(it).isNotBlank()) }
            assertEquals(null, t.availability(SeerrAvailability.UNKNOWN))
            assertTrue(t.availability(SeerrAvailability.AVAILABLE)!!.isNotBlank())
        }
    }

    @Test
    fun `the confirmation names title, seasons, 4K and the Seerr account`() {
        val de = GermanDiscoverStrings.confirmText("Dark", "Henrik", listOf(2, 3), fourK = true)
        assertTrue("„Dark“" in de && "Staffeln 2, 3" in de && "4K" in de && "Henrik" in de, de)
        val en = EnglishDiscoverStrings.confirmText("Dune", "Tester", emptyList(), fourK = false)
        assertTrue("“Dune”" in en && "season" !in en && "4K" !in en, en)
    }

    @Test
    fun `fully available titles are left out of the search results`() {
        fun title(id: Int, a: SeerrAvailability) = SeerrTitle(id, SeerrMediaType.MOVIE, "T$id", null, null, a, null, null, null)
        val hits = seerrSearchHits(listOf(title(1, SeerrAvailability.AVAILABLE), title(2, SeerrAvailability.PARTIALLY_AVAILABLE), title(3, SeerrAvailability.UNKNOWN)))
        assertEquals(listOf(2, 3), hits.map { it.id })
    }
}
