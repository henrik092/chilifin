package com.github.damontecres.wholphin.ui.handy

// chillfin: own file for the phone UI (phase 2), not from Wholphin.

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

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

/** Colors from draft B, "overview" (docs/images/handy-entwurf-b.jpg). */
object HandyFarben {
    val akzent = Color(0xFF2DD4BF)
    val akzentDunkel = Color(0xFF14B8A6)
    val aufAkzent = Color(0xFF04201C)
    val hintergrund = Color(0xFF0D0F12)
    val flaeche = Color(0xFF171A1F)
    val flaeche2 = Color(0xFF20242B)
    val text = Color(0xFFEEF1F4)
    val text2 = Color(0xFF9AA3AD)
    val linie = Color(0xFF2A2F37)
}

private val handyFarbschema =
    darkColorScheme(
        primary = HandyFarben.akzent,
        onPrimary = HandyFarben.aufAkzent,
        primaryContainer = HandyFarben.akzentDunkel,
        onPrimaryContainer = HandyFarben.aufAkzent,
        secondary = HandyFarben.akzent,
        onSecondary = HandyFarben.aufAkzent,
        background = HandyFarben.hintergrund,
        onBackground = HandyFarben.text,
        surface = HandyFarben.hintergrund,
        onSurface = HandyFarben.text,
        surfaceVariant = HandyFarben.flaeche2,
        onSurfaceVariant = HandyFarben.text2,
        surfaceContainerLowest = HandyFarben.hintergrund,
        surfaceContainerLow = HandyFarben.flaeche,
        surfaceContainer = HandyFarben.flaeche,
        surfaceContainerHigh = HandyFarben.flaeche2,
        surfaceContainerHighest = HandyFarben.flaeche2,
        outline = HandyFarben.linie,
        outlineVariant = HandyFarben.linie,
    )

@Composable
fun HandyThema(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = handyFarbschema, content = content)
}
