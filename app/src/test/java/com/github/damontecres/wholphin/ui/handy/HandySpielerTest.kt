package com.github.damontecres.wholphin.ui.handy

// chillfin: own test for the phone player (fixes after the review of step 2.6), not from Wholphin.

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandySpielerTest {
    @Test
    fun `upright and upside down count as portrait`() {
        listOf(0, 10, 30, 330, 359, 150, 180, 210).forEach { assertTrue("$it", gehaltenWie(it, quer = false)) }
        listOf(0, 180).forEach { assertFalse("$it", gehaltenWie(it, quer = true)) }
    }

    @Test
    fun `on its side counts as landscape`() {
        listOf(60, 90, 120, 240, 270, 300).forEach { assertTrue("$it", gehaltenWie(it, quer = true)) }
        listOf(90, 270).forEach { assertFalse("$it", gehaltenWie(it, quer = false)) }
    }

    @Test
    fun `slanted or unknown counts as neither`() {
        listOf(45, 135, 225, 315).forEach {
            assertFalse("$it", gehaltenWie(it, quer = true))
            assertFalse("$it", gehaltenWie(it, quer = false))
        }
        // OrientationEventListener.ORIENTATION_UNKNOWN (flat on the table)
        assertFalse(gehaltenWie(-1, quer = true))
        assertFalse(gehaltenWie(-1, quer = false))
    }

    @Test
    fun `resume position comes from the server's ticks`() {
        assertEquals(754_000L, fortsetzPosition(7_540_000_000L))
        assertEquals(0L, fortsetzPosition(0L))
        assertEquals(0L, fortsetzPosition(-5L))
    }
}
