package com.github.damontecres.wholphin.ui.handy

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.VideoSize
import com.github.damontecres.wholphin.preferences.PlayerBackend
import com.github.damontecres.wholphin.ui.playback.PlayerInstance
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The position tick and drag gestures change values on every frame. They must recompose only the
 * time line and the gesture preview, not the whole player surface and controls.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "en-w900dp-h500dp-land-mdpi")
class HandyPlayerRecompositionTest {
    @get:Rule
    val compose = createComposeRule()

    // The controls body asks the player once whether the time bar can seek (HandySpielerSteuerung.kt,
    // `zeitleiste`). Counting only those calls shows how often the controls recompose; the swipe
    // detector's own check (PhonePlayerDrags.kt) is not counted.
    private var steuerungLaeufe = 0

    @Test
    fun `position tick updates the time without recomposing the controls`() {
        val player = showPlayer()
        compose.onNodeWithText("1:00").assertIsDisplayed()
        val vorher = compose.runOnIdle { steuerungLaeufe }
        every { player.currentPosition } returns 65_000L
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("1:05").assertIsDisplayed()
        every { player.currentPosition } returns 70_000L
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("1:10").assertIsDisplayed()
        compose.runOnIdle { assertEquals(vorher, steuerungLaeufe) }
    }

    @Test
    fun `dragging the time bar moves the time without recomposing the controls per event`() {
        val player = showPlayer()
        val bar = compose.onNodeWithContentDescription("Playback position")
        bar.performTouchInput {
            down(centerLeft + Offset(4f, 0f))
            moveBy(Offset(20f, 0f))
        }
        val vorher = compose.runOnIdle { steuerungLaeufe }
        repeat(5) { bar.performTouchInput { moveBy(Offset(20f, 0f)) } }
        compose.runOnIdle { assertEquals(vorher, steuerungLaeufe) }
        bar.performTouchInput { up() }
        verify(exactly = 1) { player.seekTo(any<Long>()) }
    }

    @Test
    fun `swiping the picture previews the target without recomposing the controls per event`() {
        val player = showPlayer()
        val picture = compose.onNodeWithTag("picture")
        picture.performTouchInput {
            down(center)
            moveBy(Offset(64f, 0f))
        }
        compose.onNodeWithText("+10 s").assertIsDisplayed()
        val vorher = compose.runOnIdle { steuerungLaeufe }
        repeat(4) { picture.performTouchInput { moveBy(Offset(16f, 0f)) } }
        compose.onNodeWithText("+20 s").assertIsDisplayed()
        compose.onAllNodesWithText("1:20")[0].assertIsDisplayed()
        compose.runOnIdle { assertEquals(vorher, steuerungLaeufe) }
        picture.performTouchInput { up() }
        verify(exactly = 1) { player.seekTo(80_000L) }
    }

    @Test
    fun `the time bar follows a change of the available commands between ticks`() {
        val player = showPlayer()
        every { player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) } returns false
        compose.runOnIdle { listeners.forEach { it.onAvailableCommandsChanged(Player.Commands.EMPTY) } }
        compose.onNodeWithContentDescription("Playback position").performTouchInput {
            down(centerLeft + Offset(4f, 0f))
            moveBy(Offset(60f, 0f))
            up()
        }
        compose.runOnIdle { verify(exactly = 0) { player.seekTo(any<Long>()) } }
    }

    private val listeners = mutableListOf<Player.Listener>()

    private fun showPlayer(): Player {
        val player = mockk<Player>(relaxed = true)
        every { player.addListener(capture(listeners)) } returns Unit
        every { player.playbackState } returns Player.STATE_READY
        every { player.applicationLooper } returns android.os.Looper.getMainLooper()
        every { player.currentTimeline } returns Timeline.EMPTY
        every { player.currentMediaItem } returns MediaItem.EMPTY
        every { player.videoSize } returns VideoSize(1280, 720)
        every { player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) } answers {
            if (Thread.currentThread().stackTrace.any { it.className.contains("HandySpielerSteuerungKt") }) {
                steuerungLaeufe++
            }
            true
        }
        every { player.currentPosition } returns 60_000L
        every { player.duration } returns 120_000L
        compose.setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(760.dp, 360.dp).testTag("picture")) {
                    SpielerFlaeche(
                        instanz = PlayerInstance(player, PlayerBackend.EXO_PLAYER, null),
                        tempo = rememberSpielerTempo(player, true),
                        anzeige = SpielerAnzeige("Test", null, emptyList(), null, emptyList(), null, false),
                        onTon = {},
                        onUntertitel = {},
                        onNaechste = {},
                        onZurueck = {},
                        onInteraktion = {},
                        untertitel = { _, _ -> },
                    )
                }
            }
        }
        return player
    }

}
