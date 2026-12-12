package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (phase 2), not from Wholphin.

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import app.chilifin.shared.theme.PlayerTheme
import com.github.damontecres.wholphin.ui.theme.LocalChiliTheme

/**
 * true on phones and tablets, false on TVs (Fire TV, Google TV, TV emulator).
 *
 * Fire TV and Google TV report `android.software.leanback` and the UI mode
 * television. Either one is enough for "TV".
 */
fun istHandy(context: Context): Boolean {
    val pm = context.packageManager
    if (pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) return false
    val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    return uiMode?.currentModeType != Configuration.UI_MODE_TYPE_TELEVISION
}

private fun handyFarbschema(thema: PlayerTheme) = with(thema) {
    val hintergrund = Color(background)
    val flaeche = Color(0xFF171A1F)
    val flaeche2 = Color(0xFF20242B)
    val text = Color(0xFFEEF1F4)
    val text2 = Color(0xFF9AA3AD)
    val linie = Color(0xFF2A2F37)
    darkColorScheme(
        primary = Color(accent),
        onPrimary = Color(onAccent),
        primaryContainer = Color(accentDark),
        onPrimaryContainer = Color(onAccent),
        inversePrimary = Color(accentDark),
        secondary = Color(accent),
        onSecondary = Color(onAccent),
        secondaryContainer = flaeche2,
        onSecondaryContainer = text,
        background = hintergrund,
        onBackground = text,
        surface = hintergrund,
        onSurface = text,
        surfaceVariant = flaeche2,
        onSurfaceVariant = text2,
        surfaceContainerLowest = hintergrund,
        surfaceContainerLow = flaeche,
        surfaceContainer = flaeche,
        surfaceContainerHigh = flaeche2,
        surfaceContainerHighest = flaeche2,
        outline = linie,
        outlineVariant = linie,
        surfaceTint = Color(accent),
    )
}

@Composable
fun HandyThema(content: @Composable () -> Unit) {
    val thema = LocalChiliTheme.current.theme ?: PlayerTheme.TURQUOISE
    val farbschema = remember(thema) { handyFarbschema(thema) }
    MaterialTheme(colorScheme = farbschema, content = content)
}
