package com.github.damontecres.wholphin.preferences

import app.chilifin.player.QualityLimits
import org.junit.Assert.assertEquals
import org.junit.Test

class ChiliResolutionTest {
    @Test
    fun `all shared bitrates appear alongside saved Android levels`() {
        val choices = AppPreference.bitrateValues
        assertEquals(choices.distinct().sorted(), choices)
        for (rate in QualityLimits.bitrateMbps + listOf(3, 5, 10, 15, 100, 200)) {
            assertEquals(true, rate * AppPreference.MEGA_BIT in choices)
        }
    }

    @Test
    fun `phone and TV offer every height the desktop and browser can apply`() {
        assertEquals(QualityLimits.resolutions, MaxResolution.entries.map { it.value }.sorted())
        for (limit in MaxResolution.entries) {
            assertEquals(limit, MaxResolution.fromValue(limit.value))
        }
        assertEquals(MaxResolution.NO_LIMIT, MaxResolution.fromValue(-1))
        assertEquals(MaxResolution.NO_LIMIT, MaxResolution.fromValue(240))
    }
}
