package com.github.damontecres.wholphin.ui.playback

import androidx.media3.common.Player
import com.github.damontecres.wholphin.preferences.DpadSeekMode
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.time.Duration.Companion.seconds
import android.view.KeyEvent as NativeKeyEvent
import androidx.compose.ui.input.key.KeyEvent as ComposeKeyEvent

/** ChiliFin: left/right skips as soon as the key goes down */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [30])
class PlaybackKeyHandlerSeekTest {
    private val player = mockk<Player>(relaxed = true)
    private var position = 100_000L

    private lateinit var handler: PlaybackKeyHandler

    @Before
    fun setup() {
        every { player.currentPosition } answers { position }
        every { player.duration } returns 1_000_000L
        handler =
            PlaybackKeyHandler(
                player = player,
                controlsEnabled = true,
                skipWithLeftRight = true,
                seekBack = 10.seconds,
                seekForward = 30.seconds,
                getDurationMs = { 1_000_000L },
                controllerViewState = ControllerViewState(5_000L, true),
                updateSkipIndicator = {},
                clearSkipIndicator = {},
                skipBackOnResume = null,
                oneClickPause = false,
                onInteraction = {},
                onStop = {},
                onPlaybackDialogTypeClick = {},
                dpadSeekMode = DpadSeekMode.SEEKBAR_MINIMAL,
                onSeekToNext = {},
                onPSeekToPrevious = {},
            )
    }

    private fun event(
        action: Int,
        keyCode: Int,
        repeat: Int = 0,
    ) = ComposeKeyEvent(NativeKeyEvent(0L, 0L, action, keyCode, repeat))

    @Test
    fun `Single press seeks on key down and not again on key up`() {
        Assert.assertTrue(handler.onKeyEvent(event(NativeKeyEvent.ACTION_DOWN, NativeKeyEvent.KEYCODE_DPAD_RIGHT)))
        verify(exactly = 1) { player.seekTo(130_000L) }

        clearMocks(player, answers = false)
        Assert.assertTrue(handler.onKeyEvent(event(NativeKeyEvent.ACTION_UP, NativeKeyEvent.KEYCODE_DPAD_RIGHT)))
        verify(exactly = 0) { player.seekTo(any()) }
    }

    @Test
    fun `Back press seeks on key down`() {
        handler.onKeyEvent(event(NativeKeyEvent.ACTION_DOWN, NativeKeyEvent.KEYCODE_DPAD_LEFT))
        verify(exactly = 1) { player.seekTo(90_000L) }
    }

    @Test
    fun `Fast forward and rewind skip once on key down and consume both events`() {
        // Not consuming the key down lets Android hand it to the MediaSession, which skips again
        Assert.assertTrue(handler.onKeyEvent(event(NativeKeyEvent.ACTION_DOWN, NativeKeyEvent.KEYCODE_MEDIA_FAST_FORWARD)))
        verify(exactly = 1) { player.seekTo(130_000L) }
        Assert.assertTrue(handler.onKeyEvent(event(NativeKeyEvent.ACTION_UP, NativeKeyEvent.KEYCODE_MEDIA_FAST_FORWARD)))
        verify(exactly = 1) { player.seekTo(any()) }

        clearMocks(player, answers = false)
        Assert.assertTrue(handler.onKeyEvent(event(NativeKeyEvent.ACTION_DOWN, NativeKeyEvent.KEYCODE_MEDIA_REWIND)))
        verify(exactly = 1) { player.seekTo(90_000L) }
        Assert.assertTrue(handler.onKeyEvent(event(NativeKeyEvent.ACTION_UP, NativeKeyEvent.KEYCODE_MEDIA_REWIND)))
        verify(exactly = 1) { player.seekTo(any()) }
    }

    @Test
    fun `Held media skip keys skip once and consume the repeats`() {
        for ((keyCode, target) in listOf(
            NativeKeyEvent.KEYCODE_MEDIA_FAST_FORWARD to 130_000L,
            NativeKeyEvent.KEYCODE_MEDIA_SKIP_FORWARD to 130_000L,
            NativeKeyEvent.KEYCODE_MEDIA_REWIND to 90_000L,
            NativeKeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD to 90_000L,
        )) {
            clearMocks(player, answers = false)
            Assert.assertTrue(handler.onKeyEvent(event(NativeKeyEvent.ACTION_DOWN, keyCode)))
            verify(exactly = 1) { player.seekTo(target) }
            for (repeat in 1..5) {
                Assert.assertTrue(handler.onKeyEvent(event(NativeKeyEvent.ACTION_DOWN, keyCode, repeat)))
            }
            Assert.assertTrue(handler.onKeyEvent(event(NativeKeyEvent.ACTION_UP, keyCode)))
            verify(exactly = 1) { player.seekTo(any()) }
        }
    }

    @Test
    fun `Early repeats while holding do not seek, later ones do`() {
        handler.onKeyEvent(event(NativeKeyEvent.ACTION_DOWN, NativeKeyEvent.KEYCODE_DPAD_RIGHT))
        clearMocks(player, answers = false)
        for (repeat in 1 until HOLD_TO_SEEK_REPEAT_START_COUNT) {
            handler.onKeyEvent(event(NativeKeyEvent.ACTION_DOWN, NativeKeyEvent.KEYCODE_DPAD_RIGHT, repeat))
        }
        verify(exactly = 0) { player.seekTo(any()) }
        handler.onKeyEvent(
            event(NativeKeyEvent.ACTION_DOWN, NativeKeyEvent.KEYCODE_DPAD_RIGHT, HOLD_TO_SEEK_REPEAT_START_COUNT),
        )
        verify(exactly = 1) { player.seekTo(any()) }
    }
}
