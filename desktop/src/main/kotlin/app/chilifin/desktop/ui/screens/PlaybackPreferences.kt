package app.chilifin.desktop.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.chilifin.desktop.ui.AppState
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.shared.runCatchingCancellable
import app.chilifin.shared.store.PlaybackSettings

@Composable
internal fun PlaybackPreferences(
    app: AppState,
    modifier: Modifier,
    onChanged: (PlaybackSettings) -> Unit = {},
) {
    val s = LocalStrings.current
    var settings by remember(app) { mutableStateOf(app.sessions.settings.playback.normalized()) }
    var failed by remember { mutableStateOf(false) }
    fun change(updated: PlaybackSettings) {
        val normalized = updated.normalized()
        failed = runCatchingCancellable {
            app.store.saveSettings(app.sessions.settings.copy(playback = normalized))
            settings = normalized
            onChanged(normalized)
        }.isFailure
    }

    Surface(modifier = modifier, color = ChillColors.surface, shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
            Text(s.playbackSettings, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
            ToggleRow(s.autoPlayNext, settings.autoPlayNext) { change(settings.copy(autoPlayNext = it)) }
            if (settings.autoPlayNext) {
                ChoiceRow(s.askAfter, settings.stillWatchingEpisodes, PlaybackSettings.episodeLimits, s::episodeLimit) {
                    change(settings.copy(stillWatchingEpisodes = it))
                }
            }
            ChoiceRow(s.skipBack, settings.skipBackSeconds, PlaybackSettings.manualSkipSeconds, { "$it s" }) {
                change(settings.copy(skipBackSeconds = it))
            }
            ChoiceRow(s.skipForward, settings.skipForwardSeconds, PlaybackSettings.manualSkipSeconds, { "$it s" }) {
                change(settings.copy(skipForwardSeconds = it))
            }
            ChoiceRow(s.skipDuration, settings.skipButtonSeconds, (3..15).toList(), { "$it s" }) {
                change(settings.copy(skipButtonSeconds = it))
            }
            ChoiceRow(s.qualityLimit, settings.bitrateMbps, PlaybackSettings.bitrateLimits, {
                if (it == 0) s.originalQuality else "$it Mbit/s"
            }) { change(settings.copy(bitrateMbps = it)) }
            ToggleRow(s.reserveAssSpace, settings.reserveAssSpace) { change(settings.copy(reserveAssSpace = it)) }
            if (failed) Text(s.cannotSave, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = change), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 16.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun ChoiceRow(label: String, current: Int, choices: List<Int>, text: (Int) -> String, change: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Box {
            TextButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = label }) {
                Text(text(current))
                Icon(ChillIcons.ChevronRight, null)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                choices.forEach { choice ->
                    DropdownMenuItem(
                        text = { Text(text(choice)) },
                        trailingIcon = { if (choice == current) Icon(ChillIcons.Check, null) },
                        onClick = { open = false; change(choice) },
                    )
                }
            }
        }
    }
}
