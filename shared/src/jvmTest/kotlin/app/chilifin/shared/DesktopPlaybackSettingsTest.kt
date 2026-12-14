package app.chilifin.shared

import app.chilifin.shared.auth.Session
import app.chilifin.shared.desktop.DesktopPlaybackSettings
import app.chilifin.shared.store.AppSettings
import app.chilifin.shared.store.MemorySettingsStore
import app.chilifin.shared.store.PlaybackSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DesktopPlaybackSettingsTest {
    @Test
    fun `account choices stay with their user and server, the device fallback is shared but never changed`() {
        val a = testSession(FakeApiClient())
        val otherUser = Session(a.server, a.user.copy(id = Ids.MOVIE), FakeApiClient())
        val otherServer = Session(a.server.copy(id = "server-2"), a.user, FakeApiClient())
        val device = PlaybackSettings(skipBackSeconds = 15, stillWatchingEpisodes = 5)
        val store = MemorySettingsStore(AppSettings("device", server = a.server, user = a.user, playback = device))

        val first = DesktopPlaybackSettings(a, store)
        assertEquals(15, first.current().back)
        // No upload of defaults or fallbacks: nothing is explicit before a choice.
        assertTrue(first.values.value.isEmpty())
        first.select(mapOf("back" to "25", "unknown" to "1", "forward" to "7"))
        assertEquals(mapOf("back" to "25"), first.values.value)
        assertEquals(25, first.current().back)

        val saved = store.loadSettings()!!
        assertEquals(setOf(DesktopPlaybackSettings.profileKey(a.server.id, a.user.id)), saved.playbackProfiles.keys)
        assertEquals(device, saved.playback, "the device's own settings are not touched by account choices")

        for (other in listOf(otherUser, otherServer)) {
            val settings = DesktopPlaybackSettings(other, store)
            assertTrue(settings.values.value.isEmpty(), "no values of another account")
            assertEquals(15, settings.current().back)
            assertEquals(5, settings.current().still)
        }

        // The same account on the next start reads its own cached choice.
        assertEquals(25, DesktopPlaybackSettings(a, store).current().back)
    }
}
