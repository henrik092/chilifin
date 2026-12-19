package app.chilifin.desktop.player

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import app.chilifin.desktop.mpv.PlaybackState
import app.chilifin.desktop.ui.ChillTheme
import app.chilifin.desktop.ui.EnglishStrings
import app.chilifin.desktop.ui.GermanStrings
import app.chilifin.desktop.ui.Strings
import app.chilifin.shared.playback.PlayerPrefs
import app.chilifin.shared.theme.PlayerTheme
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerControlsTest {
    @Test
    fun `arrow keys and the default letters trigger the shared actions and ignore key up`() {
        val events = mutableListOf<String>()
        val actions = PlayerKeyActions(
            onActivity = { events += "activity" },
            onAction = { events += it },
            onMinimize = { events += "minimize" },
        )
        val router = PlayerKeyRouter()
        fun down(key: Key, ctrl: Boolean = false) = router.handle(KeyEventType.KeyDown, key, actions, "kjlmfsnp", ctrl = ctrl).also {
            router.handle(KeyEventType.KeyUp, key, actions, "kjlmfsnp")
        }

        assertTrue(down(Key.DirectionLeft))
        assertTrue(down(Key.J))
        assertTrue(down(Key.DirectionRight))
        assertTrue(down(Key.L))
        assertTrue(down(Key.N))
        assertTrue(down(Key.P))
        assertTrue(down(Key.M))
        assertTrue(down(Key.M, ctrl = true))
        assertFalse(router.handle(KeyEventType.KeyUp, Key.M, actions, "kjlmfsnp", ctrl = true))
        assertFalse(down(Key.A))

        assertEquals(
            listOf(
                "activity", "back",
                "activity", "back",
                "activity", "forward",
                "activity", "forward",
                "activity", "next",
                "activity", "previous",
                "activity", "mute",
                "activity", "minimize",
                "activity",
            ),
            events,
        )
    }

    @Test
    fun `english and german player labels and hints stay consistent`() {
        assertEquals("Skip back", EnglishStrings.skipBack)
        assertEquals("Skip forward", EnglishStrings.skipForward)
        assertEquals("Next video (N)", EnglishStrings.nextVideo)
        assertEquals("Back 15 s (← / J)", EnglishStrings.rewind(15))
        assertEquals("Forward 45 s (→ / L)", EnglishStrings.forward(45))
        assertEquals("Position (←/→, J/L)", EnglishStrings.position)
        assertTrue(EnglishStrings.keyboardHelp(15, 45).contains("←/J −15 s"))
        assertTrue(EnglishStrings.keyboardHelp(15, 45).contains("→/L +45 s"))
        assertTrue(EnglishStrings.keyboardHelp(15, 45).contains("N next video"))
        assertTrue(EnglishStrings.keyboardHelp(15, 45).contains("P previous video"))
        val custom = EnglishStrings.keyboardHelp(15, 45, "ahlmfsnp")
        assertTrue(custom.contains("Space/A play/pause") && custom.contains("←/H −15 s"), custom)
        assertEquals("1×", speedLabel(1.0, EnglishStrings))
        assertEquals("1.25×", speedLabel(1.25, EnglishStrings))
        assertEquals("1,25×", speedLabel(1.25, app.chilifin.desktop.ui.stringsFor("fr")))

        assertEquals("Zurückspringen", GermanStrings.skipBack)
        assertEquals("Vorspringen", GermanStrings.skipForward)
        assertEquals("Nächstes Video (N)", GermanStrings.nextVideo)
        assertEquals("15 s zurück (← / J)", GermanStrings.rewind(15))
        assertEquals("45 s vor (→ / L)", GermanStrings.forward(45))
        assertEquals("Position (←/→, J/L)", GermanStrings.position)
        assertTrue(GermanStrings.keyboardHelp(15, 45).contains("←/J −15 s"))
        assertTrue(GermanStrings.keyboardHelp(15, 45).contains("→/L +45 s"))
        assertTrue(GermanStrings.keyboardHelp(15, 45).contains("N nächstes Video"))
        assertTrue(GermanStrings.keyboardHelp(15, 45).contains("P vorheriges Video"))
        assertEquals("1×", speedLabel(1.0, GermanStrings))
        assertEquals("1,25×", speedLabel(1.25, GermanStrings))
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun `next sits before speed when available and omitting it never shifts controls across window widths`() {
        for (width in listOf(1280, 800, 640)) {
            for (strings in listOf(EnglishStrings, GermanStrings)) {
                val withNext = measureBottomBar(width, hasNext = true, strings = strings)
                val withoutNext = measureBottomBar(width, hasNext = false, strings = strings)

                val rewind = withNext.getValue(PlayerControlKeys.REWIND)
                val playPause = withNext.getValue(PlayerControlKeys.PLAY_PAUSE)
                val forward = withNext.getValue(PlayerControlKeys.FORWARD)
                val next = withNext.getValue(PlayerControlKeys.NEXT)
                val speed = withNext.getValue(PlayerControlKeys.SPEED)
                val time = withNext.getValue(PlayerControlKeys.TIME)
                val mute = withNext.getValue(PlayerControlKeys.MUTE)
                val volume = withNext.getValue(PlayerControlKeys.VOLUME)
                val fullscreen = withNext.getValue(PlayerControlKeys.FULLSCREEN)

                assertTrue(rewind.left >= 0f && fullscreen.right <= width.toFloat(), "Controls clipped at width=$width")
                assertTrue(rewind.right <= playPause.left, "Rewind/Play overlap at width=$width")
                assertTrue(playPause.right <= forward.left, "Play/Forward overlap at width=$width")
                assertTrue(forward.right <= next.left, "Forward/Next overlap at width=$width")
                assertTrue(next.right <= speed.left, "Next/Speed overlap at width=$width")
                assertTrue(speed.right <= time.left, "Speed/Time overlap at width=$width")
                assertTrue(time.right <= mute.left, "Time/Mute overlap at width=$width")
                assertTrue(mute.right <= volume.left, "Mute/Volume overlap at width=$width")
                assertTrue(volume.right <= fullscreen.left, "Volume/Fullscreen overlap at width=$width")
                assertTrue(next.width >= 40f && next.height >= 40f, "Next button too small: $next")
                assertTrue(speed.width >= 44f && speed.height >= 40f, "Speed button too small: $speed")
                assertTrue(time.width >= 80f, "Time label squeezed at width=$width: $time")
                assertSameRow(playPause, rewind, forward, next, speed, mute, fullscreen)

                assertNull(withoutNext[PlayerControlKeys.NEXT], "Next must not appear without a next episode")
                val rewindNoNext = withoutNext.getValue(PlayerControlKeys.REWIND)
                val playNoNext = withoutNext.getValue(PlayerControlKeys.PLAY_PAUSE)
                val forwardNoNext = withoutNext.getValue(PlayerControlKeys.FORWARD)
                val speedNoNext = withoutNext.getValue(PlayerControlKeys.SPEED)
                val timeNoNext = withoutNext.getValue(PlayerControlKeys.TIME)
                val muteNoNext = withoutNext.getValue(PlayerControlKeys.MUTE)
                val volumeNoNext = withoutNext.getValue(PlayerControlKeys.VOLUME)
                val fullscreenNoNext = withoutNext.getValue(PlayerControlKeys.FULLSCREEN)

                // Left transport buttons before Next and right-hand controls stay pinned in place.
                assertEquals(rewind, rewindNoNext, "Rewind shifted without Next at width=$width")
                assertEquals(playPause, playNoNext, "Play/Pause shifted without Next at width=$width")
                assertEquals(forward, forwardNoNext, "Forward shifted without Next at width=$width")
                assertEquals(mute, muteNoNext, "Mute shifted without Next at width=$width")
                assertEquals(volume, volumeNoNext, "Volume shifted without Next at width=$width")
                assertEquals(fullscreen, fullscreenNoNext, "Fullscreen shifted without Next at width=$width")

                // Speed closes the slot cleanly directly after Forward without leaving an empty gap.
                assertEquals(next.left, speedNoNext.left, "Speed left an unexpected gap without Next at width=$width")
                assertTrue(forwardNoNext.right <= speedNoNext.left, "Forward/Speed overlap without Next at width=$width")
                assertTrue(speedNoNext.right <= timeNoNext.left, "Speed/Time overlap without Next at width=$width")
                assertTrue(timeNoNext.right <= muteNoNext.left, "Time/Mute overlap without Next at width=$width")
                assertSameRow(playNoNext, rewindNoNext, forwardNoNext, speedNoNext, muteNoNext, fullscreenNoNext)
            }
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun `previous shares the optional slot so transport buttons never move`() {
        for (width in listOf(1280, 640)) {
            val both = measureBottomBar(width, hasNext = true, strings = GermanStrings, hasPrevious = true)
            val none = measureBottomBar(width, hasNext = false, strings = GermanStrings)
            for (key in listOf(PlayerControlKeys.REWIND, PlayerControlKeys.PLAY_PAUSE, PlayerControlKeys.FORWARD, PlayerControlKeys.MUTE, PlayerControlKeys.FULLSCREEN)) {
                assertEquals(none.getValue(key), both.getValue(key), "$key moved at width=$width")
            }
            val previous = both.getValue(PlayerControlKeys.PREVIOUS)
            assertTrue(both.getValue(PlayerControlKeys.FORWARD).right <= previous.left)
            assertTrue(previous.right <= both.getValue(PlayerControlKeys.NEXT).left)
            assertTrue(both.getValue(PlayerControlKeys.TIME).width >= 80f, "Time label squeezed at width=$width")
        }
    }

    @Test
    fun `labels follow changed shortcut letters`() {
        assertEquals("Mute (X)", relabel(EnglishStrings.mute, 'M', 'x'))
        assertEquals("Back 10 s (← / H)", relabel(EnglishStrings.rewind(10), 'J', 'h'))
        assertEquals("Position (←/→, H/L)", relabel(EnglishStrings.position, 'J', 'h'))
        assertEquals("Position (←/→, J/Q)", relabel(EnglishStrings.position, 'L', 'q'))
        assertEquals("Fullscreen (F)", relabel(EnglishStrings.fullscreen, 'F', 'f'))
        assertEquals("Vorheriges Video (O)", relabel(GermanStrings.previousVideo, 'P', 'o'))
    }

    private fun assertSameRow(anchor: Rect, vararg others: Rect) {
        val anchorCenterY = (anchor.top + anchor.bottom) / 2f
        for (other in others) {
            val centerY = (other.top + other.bottom) / 2f
            assertTrue(abs(anchorCenterY - centerY) <= 1.5f, "Control misaligned vertically: anchor=$anchor other=$other")
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun measureBottomBar(width: Int, hasNext: Boolean, strings: Strings, hasPrevious: Boolean = false): Map<String, Rect> {
        val bounds = linkedMapOf<String, Rect>()
        val scene = ImageComposeScene(width = width, height = 120) {
            ChillTheme(PlayerTheme.TURQUOISE) {
                PlayerBottomBar(
                    state = PlaybackState(timePos = 3723.0, duration = 7384.0, paused = false, volume = 80.0, speed = 1.25),
                    isFullscreen = false,
                    prefs = PlayerPrefs.effective(mapOf("back" to "60", "forward" to "60")),
                    hasNext = hasNext,
                    s = strings,
                    onSeekTo = {},
                    onSeekBack = {},
                    onPlayPause = {},
                    onSeekForward = {},
                    onNext = {},
                    onSpeedSelected = {},
                    onToggleMute = {},
                    onVolumeChange = {},
                    onToggleFullscreen = {},
                    onDrag = {},
                    onMenuOpen = {},
                    onControlBounds = { key, rect -> bounds[key] = rect },
                    hasPrevious = hasPrevious,
                )
            }
        }
        try {
            scene.render().use { }
        } finally {
            scene.close()
        }
        return bounds
    }
}
