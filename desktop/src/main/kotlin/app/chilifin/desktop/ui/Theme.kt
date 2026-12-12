package app.chilifin.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import app.chilifin.shared.theme.PlayerTheme

internal val DefaultPlayerTheme = PlayerTheme.TURQUOISE
private val LocalPlayerTheme = staticCompositionLocalOf { DefaultPlayerTheme }

object ChillColors {
    val accent: Color
        @Composable get() = Color(LocalPlayerTheme.current.accent)
    val onAccent: Color
        @Composable get() = Color(LocalPlayerTheme.current.onAccent)
    val background: Color
        @Composable get() = Color(LocalPlayerTheme.current.background)
    val surface = Color(0xFF171A1F)
    val surface2 = Color(0xFF20242B)
    val text = Color(0xFFEEF1F4)
    val text2 = Color(0xFF9AA3AD)
    val line = Color(0xFF2A2F37)
}

private fun colorScheme(theme: PlayerTheme) = darkColorScheme(
    primary = Color(theme.accent),
    onPrimary = Color(theme.onAccent),
    primaryContainer = Color(theme.accentDark),
    onPrimaryContainer = Color(theme.onAccent),
    inversePrimary = Color(theme.accentDark),
    secondary = Color(theme.accent),
    onSecondary = Color(theme.onAccent),
    secondaryContainer = ChillColors.surface2,
    onSecondaryContainer = ChillColors.text,
    background = Color(theme.background),
    onBackground = ChillColors.text,
    surface = Color(theme.background),
    onSurface = ChillColors.text,
    surfaceVariant = ChillColors.surface2,
    onSurfaceVariant = ChillColors.text2,
    surfaceContainerLowest = Color(theme.background),
    surfaceContainerLow = ChillColors.surface,
    surfaceContainer = ChillColors.surface,
    surfaceContainerHigh = ChillColors.surface2,
    surfaceContainerHighest = ChillColors.surface2,
    outline = ChillColors.line,
    outlineVariant = ChillColors.line,
    surfaceTint = Color(theme.accent),
)

@Composable
fun ChillTheme(theme: PlayerTheme, content: @Composable () -> Unit) {
    val colors = remember(theme) { colorScheme(theme) }
    CompositionLocalProvider(LocalPlayerTheme provides theme) {
        MaterialTheme(colorScheme = colors, content = content)
    }
}
