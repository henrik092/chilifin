package com.github.damontecres.wholphin.ui.playback

import android.media.AudioManager
import android.view.InputDevice
import android.view.KeyEvent
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import app.chilifin.player.PlayerPolicy
import app.chilifin.player.VideoClicks
import com.github.damontecres.wholphin.ui.chili.LocalPlaybackProfile
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keep MediaSession keys and the remote's D-pad, Back and Select on their Android paths. */
internal fun keyboardKeyName(code: Int, unicode: Int, arrows: Boolean): String? =
    when (code) {
        KeyEvent.KEYCODE_SPACE -> " "
        KeyEvent.KEYCODE_ESCAPE -> "Escape"
        KeyEvent.KEYCODE_DEL -> "Backspace"
        KeyEvent.KEYCODE_PAGE_UP -> "PageUp"
        KeyEvent.KEYCODE_PAGE_DOWN -> "PageDown"
        KeyEvent.KEYCODE_DPAD_LEFT -> if (arrows) "ArrowLeft" else null
        KeyEvent.KEYCODE_DPAD_RIGHT -> if (arrows) "ArrowRight" else null
        KeyEvent.KEYCODE_DPAD_UP -> if (arrows) "ArrowUp" else null
        KeyEvent.KEYCODE_DPAD_DOWN -> if (arrows) "ArrowDown" else null
        in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z ->
            unicode.toChar().lowercaseChar().takeIf { it in 'a'..'z' }?.toString()
                ?: ('a' + (code - KeyEvent.KEYCODE_A)).toString()
        else -> null
    }

/** Repeat and key-up of a handled key are consumed without firing another toggle. */
@Composable
internal fun Modifier.playerKeyboard(
    enabled: Boolean,
    television: Boolean,
    bindings: String? = null,
    onAction: (String) -> Unit,
): Modifier {
    val profile = LocalPlaybackProfile.current
    val shortcuts = bindings ?: profile.values["shortcuts"] ?: PlayerPolicy.DEFAULT_SHORTCUTS
    val context = LocalContext.current
    return onPreviewKeyEvent { key ->
        val event = key.nativeKeyEvent
        if (!enabled || event.isCanceled || event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) {
            return@onPreviewKeyEvent false
        }
        val arrows = !television && event.device?.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
        val name = keyboardKeyName(event.keyCode, event.unicodeChar, arrows) ?: return@onPreviewKeyEvent false
        if (event.isShiftPressed && (name == "PageDown" || name == "PageUp")) return@onPreviewKeyEvent false
        val action = PlayerPolicy.keyAction(name, shortcuts) ?: return@onPreviewKeyEvent false
        // TV playback already fills the entire display.
        if (television && action == "fullscreen") return@onPreviewKeyEvent false
        if (event.action == KeyEvent.ACTION_DOWN &&
            (event.repeatCount == 0 || PlayerPolicy.keyAction(name, shortcuts, repeat = true) != null)
        ) {
            val volume = when (action) {
                "mute" -> AudioManager.ADJUST_TOGGLE_MUTE
                "louder" -> AudioManager.ADJUST_RAISE
                "quieter" -> AudioManager.ADJUST_LOWER
                else -> null
            }
            if (volume != null) {
                val audio = context.getSystemService(AudioManager::class.java)
                // Use the media stream like the phone's swipe control. Some TVs have fixed volume.
                try {
                    if (audio != null && !audio.isVolumeFixed) {
                        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, volume, AudioManager.FLAG_SHOW_UI)
                    }
                } catch (_: SecurityException) {
                    // The system can reserve volume control for the connected hardware.
                }
            }
            onAction(action)
        }
        true
    }
}

/**
 * Touch stays with Compose, including its drag cancellation and tap timeout. A mouse uses the same
 * clock and cancellation rules as on desktop. Keep both pointer nodes in place when a drag starts:
 * removing a node would cancel the adjacent swipe detector and clear its preview before release.
 */
@Composable
internal fun Modifier.playerTaps(
    source: Any,
    enabled: Boolean,
    onClick: () -> Unit,
    onDoubleClick: (() -> Unit)? = null,
    onTap: (() -> Unit)? = null,
    onDoubleTap: ((Boolean) -> Unit)? = null,
): Modifier {
    val click by rememberUpdatedState(onClick)
    val doubleClick by rememberUpdatedState(onDoubleClick)
    val tap by rememberUpdatedState(onTap)
    val doubleTap by rememberUpdatedState(onDoubleTap)
    val clicks = remember(source, enabled) { VideoClicks() }
    DisposableEffect(clicks) { onDispose { clicks.cancel() } }
    val detectsDouble = onDoubleTap != null
    return this
        .onPreviewKeyEvent {
            clicks.cancel()
            false
        }.pointerInput(source, enabled, detectsDouble) {
            if (!enabled) return@pointerInput
            detectTapGestures(
                onTap = { tap?.invoke() },
                onDoubleTap = if (!detectsDouble) null else { point -> doubleTap?.invoke(point.x >= size.width / 2f) },
            )
        }.pointerInput(source, enabled, onDoubleClick != null) {
            if (!enabled) return@pointerInput
            coroutineScope {
                var job: Job? = null
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    job?.cancel()
                    if (down.type != PointerType.Mouse) {
                        clicks.cancel()
                        return@awaitEachGesture
                    }
                    val primary = currentEvent.buttons.isPrimaryPressed
                    // Let the buttons and the timeline handle the click first.
                    awaitPointerEvent(PointerEventPass.Main)
                    if (down.isConsumed) {
                        clicks.cancel()
                        return@awaitEachGesture
                    }
                    down.consume()
                    if (!primary) {
                        clicks.cancel()
                        return@awaitEachGesture
                    }
                    val up = waitForUpOrCancellation()
                    if (up == null) {
                        clicks.cancel()
                        return@awaitEachGesture
                    }
                    up.consume()
                    if (doubleClick == null) {
                        click()
                    } else {
                        val result = clicks.click(up.uptimeMillis, down.uptimeMillis)
                        if (result.previousDue) click()
                        when (result.action) {
                            "fullscreen" -> doubleClick?.invoke()
                            "wait" -> job = launch {
                                delay(clicks.windowMs)
                                if (clicks.due(result.token)) click()
                            }
                        }
                    }
                }
            }
        }
}
