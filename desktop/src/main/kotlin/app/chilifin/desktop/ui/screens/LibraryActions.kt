package app.chilifin.desktop.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.chilifin.desktop.ui.AppState
import app.chilifin.desktop.ui.browse
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.WatchedSave
import app.chilifin.shared.browse.canMarkPlayed
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.playback.StreamTrack

@Composable
internal fun GroupWatchedButton(app: AppState, item: MediaItem) {
    val s = LocalStrings.current
    val scope = if (item.kind == ItemKind.SERIES) s.wholeSeries else s.wholeSeason
    val label = if (item.played) s.browse.markUnwatched else s.browse.markWatched
    ConfirmAction(app, item, label, scope, { app.markGroup(item) }) { enabled, ask ->
        OutlinedButton(onClick = ask, enabled = enabled, modifier = Modifier.semantics { contentDescription = "$label · $scope" }) {
            Text(label)
        }
    }
}

@Composable
internal fun HomeRemovalError(app: AppState) {
    val item = app.failedHomeRemoval ?: return
    val dismiss = { app.dismissRemovalError(item) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(item.seriesName ?: item.name) },
        text = { Text(LocalStrings.current.removalFailed) },
        confirmButton = { TextButton(onClick = dismiss) { Text(LocalStrings.current.lang.text("OK", "OK")) } },
    )
}

@Composable
internal fun HomeRemoveButton(app: AppState, item: MediaItem, next: Boolean, modifier: Modifier = Modifier) {
    if (!item.canMarkPlayed || item.played || (if (next) item.seriesId == null else !item.isResumable)) return
    val s = LocalStrings.current
    val label = if (next) s.hideNext else s.clearResume
    ConfirmAction(app, item, label, if (item.isResumable) s.resetPosition else "", { app.removeFromHome(item, next) }) { enabled, ask ->
        FilledIconButton(onClick = ask, enabled = enabled, modifier = modifier.size(36.dp).semantics { contentDescription = label }) {
            Text("×", style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun ConfirmAction(
    app: AppState,
    item: MediaItem,
    label: String,
    detail: String,
    send: () -> Unit,
    button: @Composable (Boolean, () -> Unit) -> Unit,
) {
    val s = LocalStrings.current
    var asking by remember(app.session, item.id, label) { mutableStateOf(false) }
    val state = app.watchedSave(item.id, item.kind == ItemKind.SERIES || item.kind == ItemKind.SEASON)
    button(state != WatchedSave.SAVING) { asking = true }
    if (state == WatchedSave.FAILED && (item.kind == ItemKind.SERIES || item.kind == ItemKind.SEASON)) Text(s.browse.errorWatched, color = MaterialTheme.colorScheme.error)
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(label) },
        text = { Text(listOfNotNull(item.seriesName, item.name, detail.takeIf { it.isNotEmpty() }).joinToString("\n")) },
        confirmButton = { TextButton(enabled = state != WatchedSave.SAVING, onClick = { asking = false; send() }) { Text(label) } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text(s.cancel) } },
    )
}

@Composable
internal fun MediaInfoButton(version: VersionOption, audio: String, subtitles: String, label: (StreamTrack) -> String?) {
    val s = LocalStrings.current
    var open by remember(version) { mutableStateOf(false) }
    val details = version.details ?: return
    val summary = listOfNotNull(
        details.container?.uppercase(),
        version.sizeBytes?.let { "%.1f MiB".format(s.lang.locale, it / 1048576.0) },
        details.bitrate?.let { "%.2f Mbit/s".format(s.lang.locale, it / 1e6) },
    )
    if (summary.isEmpty() && details.video == null && version.audio.isEmpty() && version.subtitles.isEmpty()) return
    TextButton(onClick = { open = !open }) { Text(s.fileInfo) }
    if (open) Column {
        version.name?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
        if (summary.isNotEmpty()) Text(summary.joinToString(" · "))
        details.video?.let { v ->
            Text(listOfNotNull(
                v.codec?.uppercase(), v.profile,
                if (v.width != null && v.height != null) "${v.width} × ${v.height}" else null,
                v.frameRate?.let { java.text.NumberFormat.getInstance(s.lang.locale).format(it) + " fps" }, v.bitDepth?.let { "$it bit" },
            ).joinToString(" · "))
        }
        version.audio.mapNotNull(label).forEach { Text("$audio · $it") }
        version.subtitles.mapNotNull(label).forEach { Text("$subtitles · $it") }
    }
}
