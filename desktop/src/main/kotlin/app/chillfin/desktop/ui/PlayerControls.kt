package app.chillfin.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.chillfin.desktop.mpv.PlaybackState

/**
 * Compose controls drawn over the video: play/pause and a time bar that seeks. The background
 * is translucent on purpose, so a screenshot shows whether the video really is underneath.
 */
@Composable
fun PlayerControls(
    state: PlaybackState,
    onTogglePause: () -> Unit,
    onSeek: (Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val duration = state.duration
    val fraction = if (duration > 0) (state.timePos / duration).toFloat().coerceIn(0f, 1f) else 0f
    Row(
        modifier
            .fillMaxWidth()
            .padding(16.dp)
            .background(Color(0x99000000), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Button(onClick = onTogglePause, modifier = Modifier.width(110.dp)) {
            Text(if (state.paused) "Play" else "Pause")
        }
        Slider(
            value = dragFraction ?: fraction,
            onValueChange = { dragFraction = it },
            onValueChangeFinished = {
                dragFraction?.let { if (duration > 0) onSeek(it * duration) }
                dragFraction = null
            },
            modifier = Modifier.weight(1f),
        )
        val shown = dragFraction?.let { it * duration } ?: state.timePos
        Text("${formatTime(shown)} / ${formatTime(duration)}", color = Color.White)
    }
}

fun formatTime(seconds: Double): String {
    val s = seconds.toLong().coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
