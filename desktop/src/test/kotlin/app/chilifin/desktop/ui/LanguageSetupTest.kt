@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package app.chilifin.desktop.ui

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import app.chilifin.shared.desktop.JsonFileSettingsStore
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LanguageSetupTest {
    @Test
    fun `every available language persists through a fresh preferences instance and temporary override`() {
        val dir = Files.createTempDirectory("chilifin-language-restart")
        try {
            val store = JsonFileSettingsStore(dir)
            val fresh = store.loadOrCreateSettings()
            val state = DesktopUiLanguage(store)
            for (choice in UiLanguage.languages) {
                assertTrue(state.select(choice))
                val temporary = DesktopUiLanguage(JsonFileSettingsStore(dir), initialOverride = UiLanguage.GERMAN)
                assertEquals(UiLanguage.GERMAN, temporary.active)
                val reopened = DesktopUiLanguage(JsonFileSettingsStore(dir), systemLanguage = { "en" })
                assertFalse(reopened.needsSetup)
                assertEquals(choice, reopened.active)
                assertEquals(choice.storedCode, reopened.strings.code)
                assertEquals(fresh.copy(uiLanguage = choice.storedCode, languageSetupPending = false), store.loadSettings())
            }
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `keyboard selection is previewed then confirmed before server setup and survives restart`() {
        val dir = Files.createTempDirectory("chilifin-first-language")
        try {
            val store = JsonFileSettingsStore(dir)
            val fresh = store.loadOrCreateSettings()
            val state = DesktopUiLanguage(store, systemLanguage = { "fr-CA" })
            assertTrue(state.needsSetup)
            val choices = UiLanguage.languages
            val start = choices.indexOf(UiLanguage.fromStored("fr"))
            val scene = ImageComposeScene(width = 800, height = 600) {
                ChillTheme(DefaultPlayerTheme) { if (state.needsSetup) LanguageSetup(state) }
            }
            try {
                fun press(key: Key) {
                    scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
                    scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
                    repeat(2) { scene.render().use { } }
                }
                repeat(3) { scene.render().use { } }
                press(Key.DirectionDown)
                assertEquals(fresh, store.loadSettings())
                press(Key.Enter)
                assertFalse(state.needsSetup)
                assertEquals(choices[start + 1], state.saved)
            } finally {
                scene.close()
            }
            val restarted = DesktopUiLanguage(JsonFileSettingsStore(dir), systemLanguage = { "en" })
            assertFalse(restarted.needsSetup)
            assertEquals(state.saved, restarted.active)
            assertTrue(restarted.select(UiLanguage.SYSTEM))
            assertFalse(DesktopUiLanguage(store).needsSetup)
            assertEquals("en", restarted.strings.code)
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
