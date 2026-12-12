package app.chilifin.desktop.player

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.chilifin.desktop.ui.ChillTheme
import app.chilifin.shared.theme.PlayerTheme
import org.jetbrains.skia.Bitmap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlayerThemeTest {
    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun `visible slider repaints without remounting playback`() {
        val theme = mutableStateOf(PlayerTheme.TURQUOISE)
        var starts = 0
        val scene = ImageComposeScene(width = 200, height = 20) {
            ChillTheme(theme.value) {
                remember { ++starts }
                SlimSlider(0.5f, { error("Unexpected seek") }, Modifier.fillMaxWidth())
            }
        }
        try {
            for (choice in PlayerTheme.entries) {
                theme.value = choice
                Snapshot.sendApplyNotifications()
                scene.render().use { image ->
                    Bitmap.makeFromImage(image).use { bitmap ->
                        assertEquals(choice.accent.toInt(), bitmap.getColor(50, 10), choice.name)
                        assertEquals(PlayerTheme.TRACK.toInt(), bitmap.getColor(150, 10), choice.name)
                    }
                }
            }
            assertEquals(1, starts)
        } finally {
            scene.close()
        }
    }

    @Test
    fun `all player accents contrast with the track and their icons`() {
        fun ratio(light: Long, dark: Long) = (Color(light).luminance() + 0.05f) / (Color(dark).luminance() + 0.05f)
        for (choice in PlayerTheme.entries) {
            assertTrue(ratio(choice.accent, PlayerTheme.TRACK) >= 3, choice.name)
            assertTrue(ratio(choice.accent, choice.onAccent) >= 4.5, choice.name)
            assertTrue(ratio(choice.accent, choice.background) >= 4.5, choice.name)
        }
    }
}
