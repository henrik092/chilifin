package app.chilifin.desktop.player

import app.chilifin.shared.store.PlaybackSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NextUpTest {
    @Test
    fun `automatic playback asks after the chosen number of episodes and waits for explicit continuation`() {
        val next = NextUp(PlaybackSettings(stillWatchingEpisodes = 2))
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
        val next = NextUp(PlaybackSettings(stillWatchingEpisodes = 2))
        next.startingEpisode(automatic = true)
        next.interaction()
        assertEquals(10, next.countdown(true, 200))
        assertNull(next.countdown(false, 5_000))
        assertEquals(10, next.countdown(true, 8_000))
        next.cancel()
        assertNull(next.countdown(true, 100_000))
        assertFalse(next.asking)
    }

    @Test
    fun `manual next and unlimited play are different choices`() {
        val manual = NextUp(PlaybackSettings(autoPlayNext = false))
        val unlimited = NextUp(PlaybackSettings(stillWatchingEpisodes = 0))
        repeat(10) {
            assertNull(manual.countdown(true, 0))
            assertFalse(manual.asking)
            assertEquals(10, unlimited.countdown(true, 0))
            unlimited.startingEpisode(automatic = true)
        }
    }
}
