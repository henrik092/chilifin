package app.chilifin.desktop

import app.chilifin.shared.store.AppSettings
import app.chilifin.shared.store.MemorySettingsStore
import app.chilifin.shared.store.SettingsStore
import app.chilifin.shared.store.StoredUser
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class VolumePreferenceTest {
    @Test
    fun `volume updates immediately in memory, coalesces writes and preserves sign-out`() = runTest {
        val memory = MemorySettingsStore(AppSettings("device", user = StoredUser("u", "test")))
        var writes = 0
        val store = object : SettingsStore by memory {
            override fun updateSettings(update: (AppSettings) -> AppSettings) {
                writes++
                memory.updateSettings(update)
            }
        }
        val volume = VolumePreference(store, backgroundScope, StandardTestDispatcher(testScheduler))
        runCurrent()
        volume.set(80)
        volume.set(60)
        assertEquals(60, volume.value)
        assertEquals(100, memory.loadSettings()?.volume, "no disk work in the caller")
        runCurrent()
        advanceTimeBy(200)
        volume.set(40)
        memory.updateSettings { it.copy(user = null) }
        advanceTimeBy(100)
        runCurrent()
        assertEquals(40, memory.loadSettings()?.volume)
        assertNull(memory.loadSettings()?.user, "saving volume must not restore a signed-out user")
        advanceTimeBy(1000)
        runCurrent()
        assertEquals(1, writes)
    }

    @Test
    fun `closing flushes the last adjustment before its delayed write`() = runTest {
        val store = MemorySettingsStore(AppSettings("device", volume = 70))
        val volume = VolumePreference(store, backgroundScope, StandardTestDispatcher(testScheduler))
        assertEquals(70, volume.value)
        volume.set(25)
        volume.flush()
        assertEquals(25, store.loadSettings()?.volume)
    }
}
