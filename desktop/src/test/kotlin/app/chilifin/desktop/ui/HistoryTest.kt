package app.chilifin.desktop.ui

import app.chilifin.desktop.ui.screens.dayHeading
import app.chilifin.desktop.ui.screens.groupHistoryByDay
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class HistoryTest {
    private fun item(id: String, at: String?) = MediaItem(id, id, ItemKind.MOVIE, lastPlayed = at)

    @Test
    fun `history is grouped by local day, newest day first, order inside a day kept`() {
        val days = groupHistoryByDay(
            listOf(
                item("a", "2026-12-07T21:10:00"),
                item("b", "2026-12-07T08:00:00.123"),
                item("c", "2026-12-05T23:59:59"),
                item("never", null),
                item("broken", "yesterday"),
            ),
        )
        assertEquals(listOf(LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 5)), days.map { it.date })
        assertEquals(listOf("a", "b"), days[0].items.map { it.id })
        assertEquals(listOf("c"), days[1].items.map { it.id })
    }

    @Test
    fun `day headings`() {
        val today = LocalDate.of(2026, 12, 7)
        assertEquals("Heute", GermanStrings.dayHeading(today, today))
        assertEquals("Gestern", GermanStrings.dayHeading(today.minusDays(1), today))
        assertEquals("Samstag, 5. Dezember", GermanStrings.dayHeading(LocalDate.of(2026, 12, 5), today))
        assertEquals("Wednesday, December 31, 2025", EnglishStrings.dayHeading(LocalDate.of(2025, 12, 31), today))
    }
}
