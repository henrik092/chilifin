package app.chilifin.desktop.ui

import app.chilifin.desktop.ui.components.cardLines
import app.chilifin.desktop.ui.screens.prefersWideTiles
import app.chilifin.shared.model.ItemImages
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CardTest {
    private val seriesId = "44444444-4444-4444-4444-444444444400"

    private fun episode(name: String, series: String? = "Test Show", season: Int? = 1, number: Int? = 3) = MediaItem(
        id = "55555555-5555-5555-5555-555555555501", name = name, kind = ItemKind.EPISODE,
        seriesId = seriesId, seriesName = series, parentIndexNumber = season, indexNumber = number,
        images = ItemImages(primaryTag = "ep", seriesPrimaryTag = "sp"),
    )

    @Test
    fun `episode cards name the series, then season, episode and title once`() {
        assertEquals("Test Show" to "S1 · E3 · Pilot", EnglishStrings.cardLines(episode("Pilot")))
        assertEquals("Test Show" to "S1 · F3 · Pilot", GermanStrings.cardLines(episode("Pilot")))
        // An episode without a title of its own does not repeat the series name.
        assertEquals("Test Show" to "S1 · E3", EnglishStrings.cardLines(episode("Test Show")))
        assertEquals("Test Show" to "E3", EnglishStrings.cardLines(episode("", season = null)))
        assertEquals("Pilot" to "S1 · E3", EnglishStrings.cardLines(episode("Pilot", series = null)))
        val movie = MediaItem("m", "Apollo 11", ItemKind.MOVIE, productionYear = 2019)
        assertEquals("Apollo 11" to "2019", EnglishStrings.cardLines(movie))
    }

    @Test
    fun `only grids of landscape pictures get wide tiles`() {
        fun folder(id: String, ratio: Double?) =
            MediaItem(id, id, ItemKind.FOLDER, primaryAspectRatio = ratio, images = ItemImages(primaryTag = "p"))
        val poster = MediaItem("m", "m", ItemKind.MOVIE, primaryAspectRatio = 0.67, images = ItemImages(primaryTag = "p"))
        assertTrue(prefersWideTiles(listOf(folder("a", 1.78), folder("b", null), MediaItem("c", "c", ItemKind.FOLDER))))
        assertFalse(prefersWideTiles(listOf(folder("a", 1.78), poster)))
        // Episodes show their series poster, so an episode grid stays a poster grid.
        assertFalse(prefersWideTiles(listOf(episode("Pilot"))))
        assertFalse(prefersWideTiles(emptyList()))
    }
}
