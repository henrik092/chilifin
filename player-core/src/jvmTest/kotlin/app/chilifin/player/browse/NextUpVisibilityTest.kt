package app.chilifin.player.browse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NextUpVisibilityTest {
    @Test
    fun onlyPlaybackAfterTheLatestRemovalRestoresTheSeries() {
        val series = "12345678-90ab-cdef-1234-567890abcdef"
        val alias = series.replace("-", "").uppercase()
        val rules = NextUpVisibility(mapOf(series to "2026-01-01T10:00:00.123400", alias to "2026-01-01T10:00"))

        assertEquals(series, NextUpVisibility.seriesKey(alias))
        assertTrue(rules.visible("other", null))
        assertFalse(rules.visible(alias, null))
        assertFalse(rules.visible(series, "2026-01-01T10:00:00.1234"))
        assertTrue(rules.visible(alias, "2026-01-01T10:00:00.123400001"))
        assertFalse(rules.visible(series, "unreadable"))
        assertTrue(NextUpVisibility(mapOf(series to "unreadable")).visible(alias, null))
    }
}
