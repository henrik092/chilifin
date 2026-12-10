package com.github.damontecres.wholphin.ui.playback

import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.ui.playback.StillWatching.NextUpStart
import org.junit.Assert
import org.junit.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class StillWatchingTest {
    private val twoHours = 2.hours.inWholeMilliseconds

    private fun start(
        autoStarted: Int,
        sinceInteraction: Long = 10.minutes.inWholeMilliseconds,
        limit: Int = 2,
        passOut: Long = twoHours,
        autoPlay: Boolean = true,
    ) = StillWatching.nextUpStart(autoPlay, passOut, sinceInteraction, limit, autoStarted)

    @Test
    fun `Episodes in a row, time limit, whichever comes first, off`() {
        // Limit 2: episode 1 (started by a key press) ends -> episode 2 starts on its own,
        // episode 2 ends -> ask. A key press resets the count to 0.
        Assert.assertEquals(NextUpStart.AUTO_PLAY, start(autoStarted = 0))
        Assert.assertEquals(NextUpStart.ASK, start(autoStarted = 1))
        Assert.assertEquals(NextUpStart.AUTO_PLAY, start(autoStarted = 1, limit = 3))
        Assert.assertEquals(NextUpStart.ASK, start(autoStarted = 2, limit = 3))
        // Time limit first: still the first episode, but no key press for 2 hours
        Assert.assertEquals(NextUpStart.ASK, start(autoStarted = 0, sinceInteraction = twoHours))
        // Episode limit off: only the time limit applies
        Assert.assertEquals(NextUpStart.AUTO_PLAY, start(autoStarted = 10, limit = 0))
        Assert.assertEquals(NextUpStart.ASK, start(autoStarted = 10, limit = 0, sinceInteraction = twoHours))
        // Both off
        Assert.assertEquals(NextUpStart.AUTO_PLAY, start(autoStarted = 10, limit = 0, passOut = 0, sinceInteraction = 10 * twoHours))
        // Auto play off: Wholphin's manual next up, never ask
        Assert.assertEquals(NextUpStart.MANUAL, start(autoStarted = 5, autoPlay = false))
    }

    @Test
    fun `Setting defaults to 3 and stores off`() {
        val pref = StillWatching.Preference
        val start = AppPreferences.getDefaultInstance()
        Assert.assertEquals(3, pref.getter(start))
        val off = pref.setter(start, 0)
        Assert.assertEquals(0, pref.getter(off))
        Assert.assertEquals(5, pref.getter(pref.setter(off, 5)))
    }
}
