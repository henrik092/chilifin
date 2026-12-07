package com.github.damontecres.wholphin.services

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class VerlaufGruppierenTest {
    @Test
    fun `groups by day, newest day first, keeps the order inside a day, drops items without a time`() {
        val eintraege =
            listOf(
                "a" to LocalDateTime.of(2026, 12, 7, 21, 10),
                "b" to LocalDateTime.of(2026, 12, 7, 8, 0),
                "nie" to null,
                "c" to LocalDateTime.of(2026, 12, 5, 23, 59),
            )
        val tage = nachTagGruppieren(eintraege) { it.second }
        assertEquals(listOf(LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 5)), tage.map { it.tag })
        assertEquals(listOf("a", "b"), tage[0].eintraege.map { it.first })
        assertEquals(listOf("c"), tage[1].eintraege.map { it.first })
    }
}
