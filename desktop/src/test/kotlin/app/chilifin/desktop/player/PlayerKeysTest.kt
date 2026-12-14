package app.chilifin.desktop.player

import app.chilifin.player.VideoClicks
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerKeysTest {
    private val events = mutableListOf<String>()
    private val actions = PlayerKeyActions(onActivity = {}, onAction = { events += it }, onMinimize = { events += "minimize" })
    private val router = PlayerKeyRouter()

    private fun down(key: Key, shortcuts: String = "kjlmfsnp", ctrl: Boolean = false, alt: Boolean = false, menuOpen: Boolean = false) =
        router.handle(KeyEventType.KeyDown, key, actions, shortcuts, ctrl = ctrl, alt = alt, menuOpen = menuOpen)

    private fun up(key: Key) = router.handle(KeyEventType.KeyUp, key, actions, "kjlmfsnp")

    @Test
    fun `a held toggle acts once and is swallowed while seeking repeats`() {
        assertTrue(down(Key.K))
        assertTrue(down(Key.K))
        assertTrue(down(Key.K))
        up(Key.K)
        assertTrue(down(Key.DirectionRight))
        assertTrue(down(Key.DirectionRight))
        up(Key.DirectionRight)
        assertTrue(down(Key.Spacebar))
        assertTrue(down(Key.Spacebar))
        assertEquals(listOf("toggle", "forward", "forward", "toggle"), events)
    }

    @Test
    fun `changed letters replace the defaults and swapped keys follow`() {
        val swapped = "jklmfsnp" // toggle on J, back on K
        assertTrue(down(Key.J, swapped)); up(Key.J)
        assertTrue(down(Key.K, swapped)); up(Key.K)
        assertTrue(down(Key.DirectionLeft, swapped)); up(Key.DirectionLeft)
        assertEquals(listOf("toggle", "back", "back"), events)
    }

    @Test
    fun `letters with modifiers are not shortcuts but Ctrl+M still minimizes once`() {
        assertFalse(down(Key.K, ctrl = true)); up(Key.K)
        assertFalse(down(Key.F, alt = true)); up(Key.F)
        assertTrue(down(Key.M, ctrl = true))
        assertTrue(down(Key.M, ctrl = true))
        assertEquals(listOf("minimize"), events)
    }

    @Test
    fun `an open menu keeps its navigation keys`() {
        assertFalse(down(Key.DirectionDown, menuOpen = true)); up(Key.DirectionDown)
        assertFalse(down(Key.Escape, menuOpen = true)); up(Key.Escape)
        assertFalse(down(Key.Spacebar, menuOpen = true)); up(Key.Spacebar)
        assertTrue(down(Key.Escape)); up(Key.Escape)
        assertEquals(listOf("exit"), events)
    }

    @Test
    fun `after a focus loss the next press is not taken for a repeat`() {
        assertTrue(down(Key.F))
        router.reset() // release happened in another window
        assertTrue(down(Key.F))
        assertEquals(listOf("fullscreen", "fullscreen"), events)
    }

    @Test
    fun `a single click waits, a double click only toggles fullscreen, a cancelled click never fires`() {
        val clicks = VideoClicks(windowMs = 500)
        val first = clicks.click(1_000)
        assertEquals("wait", first.action)
        val second = clicks.click(1_400)
        assertEquals("fullscreen", second.action)
        assertFalse(clicks.due(first.token), "the first click of a double click must not toggle later")

        val single = clicks.click(3_000)
        assertEquals("wait", single.action)
        assertTrue(clicks.due(single.token))
        assertFalse(clicks.due(single.token), "a click toggles once")

        // Too slow for a double click: two single clicks.
        val a = clicks.click(5_000)
        val b = clicks.click(5_600)
        assertEquals("wait", b.action)
        assertTrue(b.previousDue, "a late timer must not cost the first single click")
        assertFalse(clicks.due(a.token))
        assertTrue(clicks.due(b.token))

        // Next episode or a key in between: the waiting click is dropped.
        val late = clicks.click(7_000)
        clicks.cancel()
        assertFalse(clicks.due(late.token))
        assertEquals("wait", clicks.click(7_100).action)
    }

    @Test
    fun `a held second click counts by press time and a third cannot pause fullscreen`() {
        val clicks = VideoClicks(500)
        val first = clicks.click(1_000)
        val second = clicks.click(nowMs = 2_500, downMs = 1_400)
        assertEquals("fullscreen", second.action)
        assertFalse(second.previousDue)
        assertFalse(clicks.due(first.token))
        val third = clicks.click(2_600)
        assertNull(third.action)
        assertFalse(clicks.due(third.token))
        assertEquals("wait", clicks.click(3_200).action)
    }
}
