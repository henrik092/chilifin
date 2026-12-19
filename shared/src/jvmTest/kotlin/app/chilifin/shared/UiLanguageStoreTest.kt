package app.chilifin.shared

import app.chilifin.shared.desktop.JsonFileSettingsStore
import app.chilifin.shared.store.PlaybackSettings
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UiLanguageStoreTest {
    private fun tempConfigDir(): Path = Files.createTempDirectory("chilifin-ui-lang-test").resolve("config/chilifin")

    @Test
    fun `legacy settings without uiLanguage load as system default without rewriting the file`() {
        val dir = tempConfigDir()
        try {
            Files.createDirectories(dir)
            val file = dir.resolve("settings.json")
            val original = """{"deviceId":"legacy-device","volume":64}"""
            Files.writeString(file, original)

            val store = JsonFileSettingsStore(dir)
            val loaded = store.loadOrCreateSettings()
            assertEquals("legacy-device", loaded.deviceId)
            assertEquals(64, loaded.volume)
            assertNull(loaded.uiLanguage)
            assertFalse(loaded.languageSetupPending)
            assertEquals(original, Files.readString(file), "initial read must not rewrite settings.json")
        } finally {
            dir.parent?.parent?.toFile()?.deleteRecursively()
        }
    }

    @Test
    fun `uiLanguage persists locally across restarts without affecting other settings or secret files`() {
        val dir = tempConfigDir()
        try {
            val store = JsonFileSettingsStore(dir)
            val initial = store.loadOrCreateSettings()
            assertTrue(initial.languageSetupPending)
            assertTrue(JsonFileSettingsStore(dir).loadOrCreateSettings().languageSetupPending)
            val playback = PlaybackSettings(bitrateMbps = 8, autoPlayNext = false)
            store.saveSettings(initial.copy(volume = 77, playback = playback))

            store.updateSettings { it.copy(uiLanguage = "de", languageSetupPending = false) }
            val german = JsonFileSettingsStore(dir).loadSettings()!!
            assertEquals("de", german.uiLanguage)
            assertFalse(german.languageSetupPending)
            assertEquals(77, german.volume)
            assertEquals(playback, german.playback)
            assertFalse(Files.exists(dir.resolve("accounts.json")))
            assertFalse(Files.exists(dir.resolve("session.json")))

            JsonFileSettingsStore(dir).updateSettings { it.copy(uiLanguage = "en") }
            assertEquals("en", JsonFileSettingsStore(dir).loadSettings()?.uiLanguage)

            JsonFileSettingsStore(dir).updateSettings { it.copy(uiLanguage = null) }
            val system = JsonFileSettingsStore(dir).loadSettings()!!
            assertNull(system.uiLanguage)
            assertEquals(77, system.volume)
            assertEquals(playback, system.playback)
        } finally {
            dir.parent?.parent?.toFile()?.deleteRecursively()
        }
    }
}
