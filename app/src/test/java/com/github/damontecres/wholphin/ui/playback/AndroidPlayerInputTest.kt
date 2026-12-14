package com.github.damontecres.wholphin.ui.playback

import android.app.Application
import android.view.KeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.withKeyDown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class AndroidPlayerInputTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `media keys and remote directions stay with Android, keyboard letters respect the keyboard layout`() {
        assertNull(keyboardKeyName(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0, true))
        assertNull(keyboardKeyName(KeyEvent.KEYCODE_DPAD_CENTER, 0, true))
        assertNull(keyboardKeyName(KeyEvent.KEYCODE_DPAD_LEFT, 0, false))
        assertEquals("ArrowLeft", keyboardKeyName(KeyEvent.KEYCODE_DPAD_LEFT, 0, true))
        assertEquals("z", keyboardKeyName(KeyEvent.KEYCODE_Y, 'z'.code, false))
        assertEquals("a", keyboardKeyName(KeyEvent.KEYCODE_A, 0, false))
        assertEquals("k", keyboardKeyName(KeyEvent.KEYCODE_K, 'л'.code, false))
    }

    @Volatile private var appliedSource: String? = null
    private val source = mutableStateOf("episode 1")
    private val active = mutableStateOf(true)
    private val shortcuts = mutableStateOf("jklmfsnp")
    private val events = mutableListOf<String>()

    private fun player() = compose.onNodeWithTag("test player")

    private fun switchInput(expected: String?, change: () -> Unit) {
        // With the Compose clock paused, dispatch the snapshot before advancing animation time.
        compose.runOnUiThread { Snapshot.withMutableSnapshot(change) }
        compose.mainClock.advanceTimeUntil(250) { appliedSource == expected }
        assertEquals(expected, appliedSource)
    }

    private fun showPlayer(tv: Boolean = false) {
        compose.setContent {
            val focus = remember { FocusRequester() }
            val acceptsInput = source.value.takeIf { active.value }
            androidx.compose.runtime.SideEffect { appliedSource = acceptsInput }
            Box(
                Modifier.fillMaxSize()
                    .testTag("test player")
                    .playerTaps(
                        source = source.value,
                        enabled = active.value,
                        onClick = { events.add("click") },
                        onDoubleClick = { events.add("fullscreen") },
                        onTap = { events.add("tap") },
                        onDoubleTap = { events.add(if (it) "right" else "left") },
                    )
                    .playerKeyboard(active.value, tv, shortcuts.value) { events.add(it) }
                    .focusRequester(focus)
                    .focusable(),
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        }
        compose.waitForIdle()
    }

    @Test
    fun `updated bindings work on the same player and modifiers or blocked inputs never toggle it`() {
        showPlayer()
        player().performKeyInput {
            pressKey(Key.J)
            pressKey(Key.K)
            withKeyDown(Key.CtrlLeft) { pressKey(Key.J) }
            pressKey(Key.F)
        }
        compose.runOnIdle { shortcuts.value = "aklmfsnp" }
        player().performKeyInput {
            pressKey(Key.J)
            pressKey(Key.A)
            pressKey(Key.Escape)
        }
        compose.runOnIdle { active.value = false }
        player().performKeyInput { pressKey(Key.Spacebar) }
        assertEquals(listOf("toggle", "back", "fullscreen", "toggle", "exit"), events)
    }

    @Test
    fun `TV keeps its directional navigation and fullscreen behavior`() {
        showPlayer(tv = true)
        player().performKeyInput {
            pressKey(Key.DirectionLeft)
            pressKey(Key.F)
            pressKey(Key.Spacebar)
        }
        assertEquals(listOf("toggle"), events)
    }

    @Test
    fun `TV keeps letter shortcuts when the next episode card has focus but leaves select to the card`() {
        compose.setContent {
            val card = remember { FocusRequester() }
            Box(Modifier.fillMaxSize().playerKeyboard(true, television = true, bindings = "cklmfsnp") { events.add(it) }) {
                Box(Modifier.testTag("card").focusRequester(card).focusable())
            }
            LaunchedEffect(Unit) { card.requestFocus() }
        }
        compose.onNodeWithTag("card").performKeyInput {
            pressKey(Key.DirectionCenter)
            pressKey(Key.K)
            pressKey(Key.C)
            pressKey(Key.PageUp)
            pressKey(Key.Escape)
        }
        assertEquals(listOf("back", "toggle", "previousChapter", "exit"), events)
    }

    @Test
    fun `mouse double clicks, single clicks and touch gestures perform distinct actions`() {
        showPlayer()
        player().performMouseInput { click(center) }
        compose.mainClock.advanceTimeBy(800)
        assertEquals(listOf("click"), events)
        player().performMouseInput { doubleClick(center) }
        compose.mainClock.advanceTimeBy(800)
        player().performMouseInput { rightClick(center) }
        compose.mainClock.advanceTimeBy(800)
        player().performTouchInput { doubleClick(centerLeft) }
        compose.mainClock.advanceTimeBy(800)
        player().performTouchInput { click(center) }
        compose.mainClock.advanceTimeBy(800)
        assertEquals(listOf("click", "fullscreen", "left", "tap"), events)
    }

    @Test
    fun `keyboard input and changing episodes discard a pending mouse click`() {
        showPlayer()
        compose.mainClock.autoAdvance = false
        player().performMouseInput { click(center) }
        player().performKeyInput { pressKey(Key.Spacebar) }
        compose.mainClock.advanceTimeBy(800)
        player().performMouseInput { click(center) }
        assertEquals(listOf("toggle"), events)
        switchInput("episode 2") { source.value = "episode 2" }
        compose.mainClock.advanceTimeBy(800)
        compose.mainClock.autoAdvance = true
        assertEquals(listOf("toggle"), events)
    }

    @Test
    fun `opening an overlay cancels a single click that is waiting for a possible double click`() {
        showPlayer()
        // Keep the test clock inside the double-click window until the overlay is visible.
        compose.mainClock.autoAdvance = false
        player().performMouseInput { click(center) }
        assertEquals("Click should still be pending", emptyList<String>(), events)
        switchInput(null) { active.value = false }
        compose.mainClock.advanceTimeBy(800)
        compose.mainClock.autoAdvance = true
        assertEquals(emptyList<String>(), events)
    }
}
