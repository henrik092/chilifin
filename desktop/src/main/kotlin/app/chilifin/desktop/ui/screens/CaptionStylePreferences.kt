package app.chilifin.desktop.ui.screens

import app.chilifin.desktop.ui.DismissOnBack
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.player.CaptionEdge
import app.chilifin.player.CaptionPlayer
import app.chilifin.player.CaptionStyle
import app.chilifin.shared.store.CaptionSettings

/**
 * Subtitle look on this PC, with a live preview. Only plain text subtitles follow it; the hint
 * says which ones keep their own look. [change] saves the new value (device settings only).
 */
@Composable
internal fun CaptionStylePreferences(settings: CaptionSettings, change: (CaptionSettings) -> Unit) {
    val t = captionStrings(LocalStrings.current.code)
    val style = settings.style()
    fun set(updated: CaptionStyle) = change(CaptionSettings.from(updated))

    Text(t.heading, color = ChillColors.text2, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
    CaptionPreview(style, t.sample)
    CaptionChoice(t.size, style.size, CaptionStyle.sizes.withCurrent(style.size), { "$it %" }) { set(style.copy(size = it)) }
    CaptionChoice(t.color, style.color, CaptionStyle.colors.withCurrent(style.color), t::colorName, swatch = true) { set(style.copy(color = it)) }
    CaptionToggle(t.bold, style.bold) { set(style.copy(bold = it)) }
    CaptionToggle(t.italic, style.italic) { set(style.copy(italic = it)) }
    CaptionChoice(t.edge, style.edge, CaptionEdge.entries, t::edgeName) { set(style.copy(edge = it)) }
    CaptionChoice(t.background, style.background, CaptionStyle.backgrounds.withCurrent(style.background), t::backgroundName) {
        set(style.copy(background = it))
    }
    Text(t.scope, color = ChillColors.text2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
    if (!style.isDefault) {
        OutlinedButton(onClick = { set(CaptionStyle()) }, modifier = Modifier.padding(top = 8.dp)) { Text(t.reset) }
    }
}

/** A sample line on a video-like background, drawn the way mpv will draw it. */
@Composable
private fun CaptionPreview(style: CaptionStyle, sample: String) {
    val look = style.resolved(CaptionPlayer.MPV)
    val color = Color(0xFF000000 or CaptionStyle.rgb(look.color).toLong())
    val base = TextStyle(
        fontSize = (22 * look.size / 100f).sp,
        fontWeight = if (look.bold) FontWeight.Bold else FontWeight.Normal,
        fontStyle = if (look.italic) FontStyle.Italic else FontStyle.Normal,
        textAlign = TextAlign.Center,
    )
    Box(
        Modifier.fillMaxWidth().padding(vertical = 8.dp).heightIn(min = 120.dp).clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF6B7F99), Color(0xFF2E3A46), Color(0xFFB7A58A))))
            .semantics { contentDescription = sample },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            Modifier.padding(bottom = 16.dp, start = 16.dp, end = 16.dp)
                .background(Color.Black.copy(alpha = look.background / 100f), RoundedCornerShape(2.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            if (look.edge == CaptionEdge.OUTLINE) {
                Text(sample, style = base.copy(color = Color.Black, drawStyle = Stroke(width = 3f * look.size / 100f)))
            }
            val shadow = if (look.edge == CaptionEdge.SHADOW) Shadow(Color.Black.copy(alpha = 0.75f), Offset(2f, 3f), 4f) else null
            Text(sample, style = base.copy(color = color, shadow = shadow))
        }
    }
}

@Composable
private fun CaptionToggle(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = change), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 16.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun <T> CaptionChoice(
    label: String,
    current: T,
    choices: List<T>,
    text: (T) -> String,
    swatch: Boolean = false,
    change: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Box {
            TextButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = label }) {
                if (swatch) Swatch(current as String)
                Text(text(current))
                Icon(ChillIcons.ChevronRight, null)
            }
            if (open) DismissOnBack { open = false }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                choices.forEach { choice ->
                    DropdownMenuItem(
                        text = { Text(text(choice)) },
                        leadingIcon = if (swatch) ({ Swatch(choice as String) }) else null,
                        trailingIcon = { if (choice == current) Icon(ChillIcons.Check, null) },
                        onClick = { open = false; change(choice) },
                    )
                }
            }
        }
    }
}

@Composable
private fun Swatch(color: String) {
    Box(
        Modifier.padding(end = 8.dp).size(14.dp).clip(CircleShape)
            .background(Color(0xFF000000 or CaptionStyle.rgb(color).toLong())),
    )
}

/** A stored value that is not one of the offered choices stays visible and selectable. */
internal fun <T> List<T>.withCurrent(current: T): List<T> = if (current in this) this else this + current
