package com.github.damontecres.wholphin.preferences

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class DpadSeekModeTest {
    private val serializer = AppPreferencesSerializer()

    @Test
    fun `new and legacy installs default to previews without changing other settings`() = runTest {
        val fresh = serializer.defaultValue
        assertEquals(DpadSeekMode.SEEKBAR_TRICKPLAY, fresh.playbackPreferences.dpadSeekMode)

        val legacy = fresh.updatePlaybackPreferences {
            clearDpadSeekMode()
            skipBackMs = 15_000
        }
        val loaded = serializer.readFrom(legacy.toByteArray().inputStream())
        assertEquals(legacy.updatePlaybackPreferences { dpadSeekMode = DpadSeekMode.SEEKBAR_TRICKPLAY }, loaded)
    }

    @Test
    fun `saved choices including explicit minimal survive reload`() = runTest {
        for (mode in listOf(DpadSeekMode.SEEKBAR_MINIMAL, DpadSeekMode.SEEKBAR_TRICKPLAY, DpadSeekMode.SEEKBAR_NONE)) {
            val prefs = serializer.defaultValue.updatePlaybackPreferences { dpadSeekMode = mode }
            assertEquals(prefs, serializer.readFrom(prefs.toByteArray().inputStream()))
        }
    }
}
