package app.chilifin.desktop.player

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.shared.theme.PlayerTheme

/**
 * A thin slider for the player (time bar and volume): a 4 dp line with a small round thumb. Both
 * grow a little while the pointer is over it or drags it, so it is easy to hit without covering
 * the picture. The same proportions are used on the phone (HandySchmalerRegler) and, as far as the
 * D-pad allows, on the TV (SeekBar.kt). Click or drag anywhere on it sets the value. [label] and
 * the value (0..1) are exposed to screen readers, which can also set it.
 */
@Composable
fun SlimSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onValueChangeFinished: () -> Unit = {},
    color: Color = ChillColors.accent,
    trackColor: Color = Color(PlayerTheme.TRACK),
    thumbColor: Color = color,
    height: Dp = 20.dp,
    label: String? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var dragging by remember { mutableStateOf(false) }
    val active = hovered || dragging
    val track by animateDpAsState(if (active) 6.dp else 4.dp)
    val thumb by animateDpAsState(if (active) 14.dp else 10.dp)
    val change by rememberUpdatedState(onValueChange)
    val finished by rememberUpdatedState(onValueChangeFinished)
    Canvas(
        modifier.height(height).hoverable(interaction).semantics {
            label?.let { contentDescription = it }
            progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(0f, 1f), 0f..1f)
            setProgress { v -> change(v.coerceIn(0f, 1f)); finished(); true }
        }.pointerInput(Unit) {
            // Room for the largest thumb at both ends, so it is never cut off.
            val pad = 7.dp.toPx()
            fun fraction(x: Float) = ((x - pad) / (size.width - 2 * pad)).coerceIn(0f, 1f)
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                dragging = true
                change(fraction(down.position.x))
                drag(down.id) { c ->
                    c.consume()
                    change(fraction(c.position.x))
                }
                dragging = false
                finished()
            }
        },
    ) {
        val pad = 7.dp.toPx()
        val y = size.height / 2
        val w = size.width - 2 * pad
        val x = pad + w * value.coerceIn(0f, 1f)
        val stroke = track.toPx()
        drawLine(trackColor, Offset(pad, y), Offset(pad + w, y), strokeWidth = stroke, cap = StrokeCap.Round)
        if (value > 0f) drawLine(color, Offset(pad, y), Offset(x, y), strokeWidth = stroke, cap = StrokeCap.Round)
        drawCircle(thumbColor, radius = thumb.toPx() / 2, center = Offset(x, y))
    }
}
