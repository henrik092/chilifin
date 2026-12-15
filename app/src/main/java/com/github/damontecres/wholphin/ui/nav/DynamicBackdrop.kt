package com.github.damontecres.wholphin.ui.nav

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.github.damontecres.wholphin.services.BackdropResult
import kotlin.math.roundToInt

/**
 * Wholphin v1.1.2's four soft gradients cover the entire screen, even during scrolling.
 * Rasterize just the colors at low resolution, then let the GPU scale one opaque texture.
 * Artwork, scrims and text are still drawn at the original resolution.
 */
@Composable
internal fun DynamicBackdrop(
    backdrop: BackdropResult,
    background: Color,
    modifier: Modifier,
) {
    val primary by animateColorAsState(backdrop.primaryColor, tween(1250), label = "dynamic_backdrop_primary")
    val secondary by animateColorAsState(backdrop.secondaryColor, tween(1250), label = "dynamic_backdrop_secondary")
    val tertiary by animateColorAsState(backdrop.tertiaryColor, tween(1250), label = "dynamic_backdrop_tertiary")
    Box(
        modifier
            .fillMaxSize()
            .drawWithCache {
                val target = IntSize(size.width.roundToInt(), size.height.roundToInt())
                val scale = 128f / size.maxDimension.coerceAtLeast(1f)
                val width = (size.width * scale).roundToInt().coerceAtLeast(1)
                val height = (size.height * scale).roundToInt().coerceAtLeast(1)
                val image = ImageBitmap(width, height)
                val canvas = Canvas(image)
                val scope = CanvasDrawScope()
                val start = if (layoutDirection == LayoutDirection.Rtl) width.toFloat() else 0f
                val end = width - start
                val source = Size(width.toFloat(), height.toFloat())
                var lastPrimary = Color.Unspecified
                var lastSecondary = Color.Unspecified
                var lastTertiary = Color.Unspecified
                onDrawBehind {
                    // Reuse the bitmap across animation frames and its pixels while scrolling.
                    if (primary != lastPrimary || secondary != lastSecondary || tertiary != lastTertiary) {
                        scope.draw(this, layoutDirection, canvas, source) {
                            fun corner(color: Color, x: Float, y: Float) {
                                drawRect(Brush.radialGradient(listOf(color, Color.Transparent), Offset(x, y), width * .8f))
                            }
                            drawRect(background)
                            corner(secondary, start, 0f)
                            corner(primary, end, size.height)
                            corner(background, start, size.height)
                            corner(tertiary, end, 0f)
                        }
                        lastPrimary = primary
                        lastSecondary = secondary
                        lastTertiary = tertiary
                    }
                    drawImage(image, dstSize = target)
                }
            },
    )
}
