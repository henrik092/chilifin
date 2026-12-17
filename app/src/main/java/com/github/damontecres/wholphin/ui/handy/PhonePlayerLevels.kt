package com.github.damontecres.wholphin.ui.handy

import android.media.AudioManager
import android.media.AudioManager.STREAM_MUSIC
import android.os.Build
import android.provider.Settings
import android.view.Window
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.github.damontecres.wholphin.R
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

internal data class PlayerLevel(val brightness: Boolean, val percent: Int)

// Half the player height covers the range. Measure from down so reversing is exact.
internal fun draggedLevel(start: Int, range: IntRange, dy: Float, height: Int): Int =
    (start - 2f * dy / height.coerceAtLeast(1) * (range.last - range.first)).roundToInt().coerceIn(range)

@Composable
internal fun rememberPlayerLevels(popOut: Boolean, volume: PhoneVolume): PlayerLevels? {
    val window = LocalActivity.current?.window?.takeUnless { popOut }
    val levels = remember(window, volume) { window?.let { PlayerLevels(it, volume) } }
    DisposableEffect(levels) {
        onDispose { levels?.restore() }
    }
    return levels
}

internal class PlayerLevels(private val window: Window, private val volume: PhoneVolume) {
    private val audio = requireNotNull(window.context.getSystemService(AudioManager::class.java))
    private var original: Float? = null

    fun restore() {
        original?.let { value -> window.attributes = window.attributes.apply { screenBrightness = value } }
        original = null
    }

    fun begin(brightness: Boolean, height: Int, touchSlop: Float): (Float) -> PlayerLevel {
        if (brightness) {
            val current = window.attributes.screenBrightness
            val start = if (current >= 0f) {
                (current * 100).roundToInt()
            } else {
                val system = Settings.System.getInt(window.context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
                (system * 100f / 255).roundToInt()
            }
            return { dy ->
                // Keep the picture visible even at the bottom of the gesture.
                val percent = draggedLevel(start, 1..100, dy, height)
                if (window.attributes.screenBrightness != percent / 100f) {
                    if (original == null) original = current
                    window.attributes = window.attributes.apply { screenBrightness = percent / 100f }
                }
                PlayerLevel(true, percent)
            }
        }

        val min = if (Build.VERSION.SDK_INT >= 28) audio.getStreamMinVolume(STREAM_MUSIC) else 0
        return volume.drag(audio, min, height, touchSlop)
    }
}

private const val VOLUME_STEPS = 20

internal class PhoneVolume(private val player: Player) {
    // MPV applies gain asynchronously, so reading it back immediately can return the old value.
    private data class Adjustment(val index: Int, val step: Int)
    private var adjustment: Adjustment? = null

    fun clearAdjustment() {
        if (adjustment == null) return
        adjustment = null
        player.volume = 1f
    }

    fun drag(
        audio: AudioManager,
        min: Int,
        height: Int,
        touchSlop: Float = 0f,
    ): (Float) -> PlayerLevel {
        val max = audio.getStreamMaxVolume(STREAM_MUSIC)
        fun currentStep(index: Int): Int {
            adjustment?.let { if (index == it.index) return it.step }
            // On fine-grained devices, rounding alone can make mute or full volume unreachable.
            return when {
                index <= 0 -> 0
                index >= max -> VOLUME_STEPS
                else -> (index.toFloat() * VOLUME_STEPS / max).roundToInt().coerceIn(1, VOLUME_STEPS - 1)
            }
        }

        // Keep a nonzero device minimum audible so hardware keys can still raise the volume.
        val minimum = if (min == 0) 0 else (min.toFloat() * VOLUME_STEPS / max).roundToInt().coerceIn(1, VOLUME_STEPS)
        val initialIndex = audio.getStreamVolume(STREAM_MUSIC)
        // An external control (e.g. the system slider) can bypass the player's key handler.
        if (initialIndex != adjustment?.index) clearAdjustment()
        val start = currentStep(initialIndex)
        // A short landscape player can fit multiple steps inside Android's touch slop.
        // Start the first step at the threshold and keep full travel at half the height.
        val deadZone = (touchSlop - height / (4f * VOLUME_STEPS)).coerceAtLeast(0f)
        val travelHeight = (height - 2 * deadZone).roundToInt()
        var requested = start
        var applied = start
        return { dy ->
            val distance = (abs(dy) - deadZone).coerceAtLeast(0f) * dy.sign
            val step = draggedLevel(start, minimum..VOLUME_STEPS, distance, travelHeight)
            if (step != requested && max > min && !audio.isVolumeFixed) {
                requested = step
                // Round up to the first Android index that can reach the target, then attenuate
                // only the player for the fraction between indices (e.g. 15 steps on Android).
                val target = step * max
                val index = ((target + VOLUME_STEPS - 1) / VOLUME_STEPS).coerceAtLeast(min)
                if (audio.getStreamVolume(STREAM_MUSIC) != index) {
                    try {
                        audio.setStreamVolume(STREAM_MUSIC, index, 0)
                    } catch (_: SecurityException) {
                        // Device policy may disallow a change. Check the actual index below.
                    }
                }
                val actual = audio.getStreamVolume(STREAM_MUSIC)
                if (actual == index) {
                    val gain = if (index == 0) 1f else target.toFloat() / (index * VOLUME_STEPS)
                    player.volume = gain
                    adjustment = if (gain < 1f) Adjustment(index, step) else null
                    applied = step
                } else {
                    applied = currentStep(actual)
                }
            }
            PlayerLevel(false, applied * (100 / VOLUME_STEPS))
        }
    }
}

@Composable
internal fun PlayerLevelPreview(level: PlayerLevel, modifier: Modifier = Modifier) {
    Row(
        modifier.background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(if (level.brightness) R.drawable.handy_sun else R.drawable.handy_volume),
            stringResource(if (level.brightness) R.string.brightness else R.string.handy_media_volume),
            tint = Color.White,
        )
        Text("${level.percent}%", color = Color.White, style = MaterialTheme.typography.titleLarge)
    }
}
