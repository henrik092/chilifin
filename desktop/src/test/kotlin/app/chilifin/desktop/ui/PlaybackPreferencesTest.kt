package app.chilifin.desktop.ui

import androidx.compose.ui.input.key.Key
import app.chilifin.desktop.ui.screens.languageOptions
import app.chilifin.desktop.ui.screens.shortcutCapture
import app.chilifin.player.PlayerPolicy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackPreferencesTest {
    @Test
    fun `a new shortcut letter swaps with the action that had it, Esc cancels, other keys wait`() {
        // "back" (J) gets K, so "toggle" takes J.
        assertEquals("jklmfsnp", shortcutCapture("kjlmfsnp", "back", Key.K, modified = false))
        assertEquals("kjlmfsnq", shortcutCapture("kjlmfsnp", "previous", Key.Q, modified = false))
        assertEquals("", shortcutCapture("kjlmfsnp", "back", Key.Escape, modified = false))
        assertNull(shortcutCapture("kjlmfsnp", "back", Key.DirectionLeft, modified = false))
        assertNull(shortcutCapture("kjlmfsnp", "back", Key.Q, modified = true))
        assertNull(shortcutCapture("kjlmfsnp", "back", Key.One, modified = false))
    }

    @Test
    fun `language lists keep special values first and show a synced unknown code`() {
        val audio = languageOptions("audio", "")
        assertEquals(listOf("", "any", "original"), audio.take(3))
        assertTrue("de" in audio)
        val subtitle = languageOptions("subtitle", "")
        assertFalse("original" in subtitle)
        assertTrue("is" in languageOptions("subtitle", "is"))
        assertTrue("fil" in languageOptions("subtitle", "fil"))
        assertEquals(PlayerPolicy.languageCodes, subtitle.drop(2).toSet())
        assertEquals(PlayerPolicy.languageCodes, audio.drop(3).toSet())
        // The second audio language offers "none" and languages, no keywords.
        val second = languageOptions("audioFallback", "")
        assertEquals("", second.first())
        assertEquals(PlayerPolicy.languageCodes, second.drop(1).toSet())
        val choices = app.chilifin.desktop.ui.screens.languageRows("audio", "", GermanStrings)
        assertEquals(listOf("ja"), choices.filter { it.matches("jpn") }.map { it.code })
        assertEquals(listOf("fr"), choices.filter { it.matches("Französisch") }.map { it.code })
        assertEquals(listOf("de"), choices.filter { it.matches("GER") }.map { it.code })
    }

    @Test
    fun `language and mode names are translated`() {
        assertEquals("Deutsch", GermanStrings.languageChoice("de"))
        assertEquals("German", EnglishStrings.languageChoice("de"))
        assertEquals("Wie im Jellyfin-Profil", GermanStrings.languageChoice(""))
        assertEquals("Keine", GermanStrings.languageChoice("", "audioFallback"))
        assertEquals("Original language or file default", EnglishStrings.languageChoice("original"))
        assertEquals("Automatisch überspringen", GermanStrings.segmentMode("auto"))
        assertEquals("Only forced", EnglishStrings.subtitleModeName("forced"))
        assertEquals("Sofort", GermanStrings.delayValue(0))
        assertEquals("Previous episode", EnglishStrings.shortcutAction("previous"))
    }
}
