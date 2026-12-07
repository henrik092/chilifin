package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI, not from Wholphin.
// Thin time bar of the player, with the same proportions as the PC app's SlimSlider
// (desktop/.../player/SlimSlider.kt) and the TV's seek bar: a 4 dp line with a small round thumb
// that grow while the finger drags.

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.unit.dp

/**
 * Thin slider: tap or drag anywhere on it. [marken] are chapter starts (0..1), drawn as small
 * gaps in the line. The touch area is 32 dp high although the line is only 4 dp. [beschriftung]
 * and the value (0..1) are exposed to TalkBack, which can also set it.
 */
@Composable
fun HandySchmalerRegler(
    anteil: Float,
    onZiehen: (Float) -> Unit,
    onZiehenFertig: () -> Unit,
    farbe: Color,
    modifier: Modifier = Modifier,
    aktiv: Boolean = true,
    marken: List<Float> = emptyList(),
    spurFarbe: Color = Color.White.copy(alpha = 0.3f),
    beschriftung: String? = null,
) {
    var zieht by remember { mutableStateOf(false) }
    val linie by animateDpAsState(if (zieht) 6.dp else 4.dp)
    val knopf by animateDpAsState(if (zieht) 18.dp else 12.dp)
    val ziehen by rememberUpdatedState(onZiehen)
    val fertig by rememberUpdatedState(onZiehenFertig)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(32.dp)
            .semantics {
                beschriftung?.let { contentDescription = it }
                progressBarRangeInfo = ProgressBarRangeInfo(anteil.coerceIn(0f, 1f), 0f..1f)
                if (aktiv) setProgress { v -> ziehen(v.coerceIn(0f, 1f)); fertig(); true }
            }.pointerInput(aktiv) {
                if (!aktiv) return@pointerInput
                // Room for the largest thumb at both ends.
                val rand = 9.dp.toPx()

                fun anteilBei(x: Float) = ((x - rand) / (size.width - 2 * rand)).coerceIn(0f, 1f)
                awaitEachGesture {
                    val runter = awaitFirstDown()
                    runter.consume()
                    zieht = true
                    ziehen(anteilBei(runter.position.x))
                    horizontalDrag(runter.id) { c ->
                        c.consume()
                        ziehen(anteilBei(c.position.x))
                    }
                    zieht = false
                    fertig()
                }
            },
    ) {
        val rand = 9.dp.toPx()
        val y = size.height / 2
        val breite = size.width - 2 * rand
        val x = rand + breite * anteil.coerceIn(0f, 1f)
        val staerke = linie.toPx()
        drawLine(spurFarbe, Offset(rand, y), Offset(rand + breite, y), strokeWidth = staerke, cap = StrokeCap.Round)
        if (anteil > 0f) drawLine(farbe, Offset(rand, y), Offset(x, y), strokeWidth = staerke, cap = StrokeCap.Round)
        val luecke = 2.dp.toPx()
        marken.forEach { m ->
            val mx = rand + breite * m
            drawLine(Color.Black.copy(alpha = 0.7f), Offset(mx, y - staerke), Offset(mx, y + staerke), strokeWidth = luecke)
        }
        if (aktiv) drawCircle(farbe, radius = knopf.toPx() / 2, center = Offset(x, y))
    }
}
