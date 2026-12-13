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
import com.github.damontecres.wholphin.R
import kotlin.math.roundToInt

internal data class PlayerLevel(val brightness: Boolean, val percent: Int)

// Half the player height covers the range. Measure from down so reversing is exact.
internal fun draggedLevel(start: Int, range: IntRange, dy: Float, height: Int): Int =
    (start - 2f * dy / height.coerceAtLeast(1) * (range.last - range.first)).roundToInt().coerceIn(range)

@Composable
internal fun rememberPlayerLevels(popOut: Boolean): PlayerLevels? {
    val window = LocalActivity.current?.window?.takeUnless { popOut }
    val levels = remember(window) { window?.let(::PlayerLevels) }
    DisposableEffect(levels) {
        onDispose { levels?.restore() }
    }
    return levels
}

internal class PlayerLevels(private val window: Window) {
    private val audio = requireNotNull(window.context.getSystemService(AudioManager::class.java))
    private var original: Float? = null

    fun restore() {
        original?.let { value -> window.attributes = window.attributes.apply { screenBrightness = value } }
        original = null
    }

    fun begin(brightness: Boolean, height: Int): (Float) -> PlayerLevel {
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
        val max = audio.getStreamMaxVolume(STREAM_MUSIC)
        val start = audio.getStreamVolume(STREAM_MUSIC)
        var requested = start
        return { dy ->
            val target = draggedLevel(start, min..max, dy, height)
            if (target != requested && !audio.isVolumeFixed) {
                requested = target
                try {
                    audio.setStreamVolume(STREAM_MUSIC, target, 0)
                } catch (_: SecurityException) {
                    // Device policy may disallow a change. Show the effective level below.
                }
            }
            val actual = audio.getStreamVolume(STREAM_MUSIC)
            PlayerLevel(false, (actual * 100f / max.coerceAtLeast(1)).roundToInt())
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
