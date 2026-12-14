package app.chilifin.shared

import app.chilifin.player.CaptionEdge
import app.chilifin.player.CaptionStyle
import app.chilifin.shared.desktop.JsonFileSettingsStore
import app.chilifin.shared.store.AppSettings
import app.chilifin.shared.store.CaptionSettings
import app.chilifin.shared.store.PlaybackSettings
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The PC keeps its subtitle look in settings.json, next to the other device-only choices. */
class CaptionSettingsTest {
    @Test
    fun `settings from before the subtitle look start with the player's own look`() {
        val dir = Files.createTempDirectory("captions")
        try {
            Files.writeString(dir.resolve("settings.json"), """{"deviceId":"d","playback":{"bitrateMbps":8}}""")
            val settings = requireNotNull(JsonFileSettingsStore(dir).loadSettings())
            assertEquals(8, settings.playback.bitrateMbps)
            assertEquals(CaptionSettings(), settings.playback.captions)
            assertTrue(settings.playback.captions.style().isDefault)
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `a chosen look survives saving and loading`() {
        val dir = Files.createTempDirectory("captions")
        try {
            val store = JsonFileSettingsStore(dir)
            val chosen = CaptionSettings.from(CaptionStyle(size = 150, color = "#ffff00", bold = true, edge = CaptionEdge.SHADOW, background = 75))
            store.saveSettings(AppSettings("d", playback = PlaybackSettings(captions = chosen)))
            assertEquals(chosen, requireNotNull(store.loadSettings()).playback.captions)
            assertEquals(chosen, store.loadSettings()!!.playback.normalized().captions)
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `hand-edited values are cleaned, not trusted`() {
        val broken = CaptionSettings(size = 900, color = "yellow", edge = "glow", background = 300)
        assertEquals(CaptionStyle(size = CaptionStyle.MAX_SIZE, background = 100), broken.style())
        assertEquals(CaptionSettings(size = 250, background = 100), PlaybackSettings(captions = broken).normalized().captions)
        assertEquals(CaptionSettings(), CaptionSettings(size = 0, background = -7).normalized())
    }
}
