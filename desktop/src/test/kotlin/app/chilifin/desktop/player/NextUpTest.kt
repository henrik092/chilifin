package app.chilifin.desktop.player

import app.chilifin.player.NextUpTiming
import app.chilifin.shared.playback.PlayerPrefs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NextUpTest {
    private fun prefs(vararg values: Pair<String, String>) = PlayerPrefs.effective(values.toMap())

    @Test
    fun `automatic playback asks after the chosen number of episodes and waits for explicit continuation`() {
        val next = NextUp { prefs("still" to "2") }
        next.startingEpisode(automatic = false)
        assertNull(next.countdown(false, 0))
        assertEquals(10, next.countdown(true, 1000))
        assertEquals(1, next.countdown(true, 10_750))
        assertEquals(0, next.countdown(true, 11_000))
        next.startingEpisode(automatic = true)
        assertNull(next.countdown(true, 20_000))
        assertTrue(next.asking)
        next.interaction()
        assertNull(next.countdown(true, 120_000))
        assertTrue(next.asking)
        next.startingEpisode(automatic = false)
        assertEquals(10, next.countdown(true, 130_000))
        assertFalse(next.asking)
    }

    @Test
    fun `a key during playback resets the counter but cancel blocks the countdown for this episode`() {
        val next = NextUp { prefs("still" to "2") }
        next.startingEpisode(automatic = true)
        next.interaction()
        assertEquals(10, next.countdown(true, 200))
        assertNull(next.countdown(false, 5_000))
        assertEquals(10, next.countdown(true, 8_000))
        next.cancel()
        assertNull(next.countdown(true, 100_000))
        // Seeking back and reaching the end again keeps the manual cancel.
        assertNull(next.countdown(false, 101_000))
        assertNull(next.countdown(true, 102_000))
        assertFalse(next.asking)
    }

    @Test
    fun `manual next and unlimited play are different choices`() {
        val manual = NextUp { prefs("autoplay" to "false") }
        val unlimited = NextUp { prefs("still" to "0") }
        repeat(10) {
            assertNull(manual.countdown(true, 0))
            assertFalse(manual.asking)
            assertEquals(10, unlimited.countdown(true, 0))
            unlimited.startingEpisode(automatic = true)
        }
    }

    @Test
    fun `the account delay sets the countdown and zero starts at once`() {
        var current = prefs("delay" to "25")
        val next = NextUp { current }
        assertEquals(25, next.countdown(true, 0))
        assertEquals(15, next.countdown(true, 10_000))
        next.startingEpisode(automatic = false)
        current = prefs("delay" to "0")
        assertEquals(0, next.countdown(true, 0))
    }

    // "nextWhen" (NextUpTiming): the same timing as Android's "Show next up". Credits start at 120 s.

    @Test
    fun `during the credits the card and its countdown start at the credits and hide again when seeking back`() {
        val next = NextUp { prefs("nextWhen" to "credits") }
        assertNull(next.update(false, 100.0, 120.0, hasNext = true, nowMs = 0))
        assertFalse(next.visible)
        assertEquals(10, next.update(false, 120.0, 120.0, hasNext = true, nowMs = 1_000))
        assertTrue(next.visible)
        assertEquals(5, next.update(false, 125.0, 120.0, hasNext = true, nowMs = 6_000))
        assertNull(next.update(false, 60.0, 120.0, hasNext = true, nowMs = 7_000))
        assertFalse(next.visible)
        assertEquals(10, next.update(false, 121.0, 120.0, hasNext = true, nowMs = 8_000))
        // The countdown may end while the credits still play
        assertEquals(0, next.update(false, 131.0, 120.0, hasNext = true, nowMs = 18_000))
    }

    @Test
    fun `at the end waits for the end, never shows no card and decides what the end does`() {
        val end = NextUp { prefs() }
        assertNull(end.update(false, 125.0, 120.0, hasNext = true, nowMs = 0))
        assertFalse(end.visible)
        assertEquals(10, end.update(true, 130.0, 120.0, hasNext = true, nowMs = 0))
        assertEquals(NextUpTiming.CARD, end.endAction(hasNext = true))
        assertEquals(NextUpTiming.LEAVE, end.endAction(hasNext = false))
        val never = NextUp { prefs("nextWhen" to "never") }
        assertNull(never.update(true, 130.0, 120.0, hasNext = true, nowMs = 0))
        assertFalse(never.visible)
        assertEquals(NextUpTiming.STAY, never.endAction(hasNext = true))
        assertEquals(NextUpTiming.LEAVE, NextUp { prefs("nextWhen" to "never", "autoplay" to "false") }.endAction(hasNext = true))
        // Without credits segments "credits" is "end"; without a next title there is no card
        val credits = NextUp { prefs("nextWhen" to "credits") }
        assertNull(credits.update(false, 130.0, null, hasNext = true, nowMs = 0))
        assertNull(credits.update(true, 130.0, 120.0, hasNext = false, nowMs = 0))
        assertFalse(credits.visible)
    }

    @Test
    fun `a cancel in the credits lasts for the episode and a dismissed card returns at the end`() {
        val next = NextUp { prefs("nextWhen" to "credits") }
        assertEquals(10, next.update(false, 120.0, 120.0, hasNext = true, nowMs = 0))
        next.cancel()
        assertNull(next.update(false, 121.0, 120.0, hasNext = true, nowMs = 1_000))
        assertTrue(next.visible)
        assertNull(next.update(false, 50.0, 120.0, hasNext = true, nowMs = 2_000))
        assertNull(next.update(true, 130.0, 120.0, hasNext = true, nowMs = 3_000))
        assertTrue(next.visible)

        val other = NextUp { prefs("nextWhen" to "credits") }
        assertEquals(10, other.update(false, 120.0, 120.0, hasNext = true, nowMs = 0))
        other.dismiss()
        assertFalse(other.visible)
        assertNull(other.update(false, 125.0, 120.0, hasNext = true, nowMs = 5_000))
        assertFalse(other.visible)
        assertEquals(10, other.update(true, 130.0, 120.0, hasNext = true, nowMs = 9_000))
        assertTrue(other.visible)
    }

    @Test
    fun `still watching asks during the credits and a new setting applies at once`() {
        var current = prefs("nextWhen" to "credits", "still" to "2")
        val next = NextUp { current }
        next.startingEpisode(automatic = true)
        assertNull(next.update(false, 120.0, 120.0, hasNext = true, nowMs = 0))
        assertTrue(next.asking)
        next.update(false, 10.0, 120.0, hasNext = true, nowMs = 1_000)
        assertFalse(next.asking)
        current = prefs("nextWhen" to "end", "still" to "2")
        assertNull(next.update(false, 125.0, 120.0, hasNext = true, nowMs = 2_000))
        assertFalse(next.visible)
    }

    @Test
    fun `idle and no-next ticks do not read settings while still resetting an active countdown`() {
        var reads = 0
        val next = NextUp {
            reads++
            prefs("nextWhen" to "credits", "delay" to "10")
        }

        repeat(120) { tick ->
            assertNull(next.update(tick >= 110, tick * 0.5, null, hasNext = false, nowMs = tick * 500L))
            assertFalse(next.visible)
            assertFalse(next.asking)
        }
        assertEquals(NextUpTiming.LEAVE, next.endAction(hasNext = false))
        assertEquals(0, reads)

        fun at(ms: Long, position: Double, countdown: Int?, expectedReads: Int, hasNext: Boolean = true) {
            assertEquals(countdown, next.update(false, position, 120.0, hasNext, ms), "position $position")
            assertEquals(countdown != null, next.visible)
            assertFalse(next.asking)
            assertEquals(expectedReads, reads)
        }
        at(500, 60.0, null, 0)
        at(1_000, 120.0, 10, 1)
        at(5_000, 124.0, 6, 2)
        at(6_000, 125.0, null, 2, hasNext = false)
        at(7_000, 126.0, 10, 3)
        at(8_000, 50.0, null, 3)
        at(9_000, 121.0, 10, 4)
    }

    @Test
    fun `local preferences load once per player and follow live session changes`() {
        var fallbackLoads = 0
        var live: PlayerPrefs? = null
        fun openPlayer() = playerPrefsProvider({ live }) {
            fallbackLoads++
            prefs("back" to "15", "forward" to "45")
        }

        val local = openPlayer()
        repeat(120) {
            val current = local()
            assertEquals(15, current.back)
            assertEquals(45, current.forward)
        }
        assertEquals(1, fallbackLoads)
        live = prefs("back" to "20", "forward" to "30")
        assertEquals(20, local().back)
        assertEquals(30, local().forward)
        live = prefs("back" to "25", "delay" to "5")
        assertEquals(25, local().back)
        assertEquals(5, local().delay)
        live = null
        assertEquals(15, local().back)
        assertEquals(1, fallbackLoads)

        live = prefs("back" to "20")
        val signedIn = openPlayer()
        assertEquals(20, signedIn().back)
        live = prefs("back" to "35")
        assertEquals(35, signedIn().back)
        assertEquals(1, fallbackLoads)
        live = null
        repeat(2) { assertEquals(15, signedIn().back) }
        assertEquals(2, fallbackLoads)
    }
}
