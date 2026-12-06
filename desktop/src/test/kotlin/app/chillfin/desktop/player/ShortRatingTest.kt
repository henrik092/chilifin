package app.chillfin.desktop.player

import app.chillfin.desktop.ui.screens.shortRating
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ShortRatingTest {
    @Test
    fun `first variant without country prefix`() {
        assertEquals("FSK 0", shortRating("DE:FSK 0 / DE:FSK-0 / DE:FSK0 / DE:0 / DE:0+"))
        assertEquals("PG-13", shortRating("PG-13"))
        assertEquals("16", shortRating("DE:16"))
        assertNull(shortRating(" "))
        assertNull(shortRating(null))
    }
}
