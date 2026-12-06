package app.chillfin.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Colors of design B "Overview" (docs/images/handy-entwurf-b.jpg), the same as on the phone. */
object ChillColors {
    val accent = Color(0xFF2DD4BF)
    val accentDark = Color(0xFF14B8A6)
    val onAccent = Color(0xFF04201C)
    val background = Color(0xFF0D0F12)
    val surface = Color(0xFF171A1F)
    val surface2 = Color(0xFF20242B)
    val text = Color(0xFFEEF1F4)
    val text2 = Color(0xFF9AA3AD)
    val line = Color(0xFF2A2F37)
}

private val colors = darkColorScheme(
    primary = ChillColors.accent,
    onPrimary = ChillColors.onAccent,
    primaryContainer = ChillColors.accentDark,
    onPrimaryContainer = ChillColors.onAccent,
    secondary = ChillColors.accent,
    onSecondary = ChillColors.onAccent,
    secondaryContainer = ChillColors.surface2,
    onSecondaryContainer = ChillColors.text,
    background = ChillColors.background,
    onBackground = ChillColors.text,
    surface = ChillColors.background,
    onSurface = ChillColors.text,
    surfaceVariant = ChillColors.surface2,
    onSurfaceVariant = ChillColors.text2,
    surfaceContainerLowest = ChillColors.background,
    surfaceContainerLow = ChillColors.surface,
    surfaceContainer = ChillColors.surface,
    surfaceContainerHigh = ChillColors.surface2,
    surfaceContainerHighest = ChillColors.surface2,
    outline = ChillColors.line,
    outlineVariant = ChillColors.line,
)

@Composable
fun ChillTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, content = content)
}
