package com.github.damontecres.wholphin.ui.playback

import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.PlaybackPreferences
import org.junit.Assert
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class SegmentButtonTimeoutTest {
    private fun prefs(stored: Long) = PlaybackPreferences.newBuilder().setSkipSegmentButtonSeconds(stored).build()

    @Test
    fun `Not set yet uses 5 seconds`() {
        Assert.assertEquals(5.seconds, SegmentButtonTimeout.duration(PlaybackPreferences.getDefaultInstance()))
    }

    @Test
    fun `Stored values are used and kept in range`() {
        Assert.assertEquals(15.seconds, SegmentButtonTimeout.duration(prefs(15)))
        Assert.assertEquals(3.seconds, SegmentButtonTimeout.duration(prefs(3)))
        Assert.assertEquals(15.seconds, SegmentButtonTimeout.duration(prefs(60)))
        Assert.assertEquals(3.seconds, SegmentButtonTimeout.duration(prefs(1)))
    }

    @Test
    fun `Slider writes what it reads`() {
        val pref = SegmentButtonTimeout.Preference
        val start = AppPreferences.getDefaultInstance()
        Assert.assertEquals(5L, pref.getter(start))
        val changed = pref.setter(start, 13L)
        Assert.assertEquals(13L, pref.getter(changed))
        Assert.assertEquals(13L, changed.playbackPreferences.skipSegmentButtonSeconds)
    }
}
