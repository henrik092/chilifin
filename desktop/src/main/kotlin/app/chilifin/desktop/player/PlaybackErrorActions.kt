package app.chilifin.desktop.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import app.chilifin.desktop.ui.Strings

/**
 * The buttons under a playback error: "Try again" for a server title (the only way to retry,
 * nothing reopens by itself) and back to the previous page.
 */
@Composable
internal fun PlaybackErrorActions(controller: PlayerController, ui: PlayerUi, s: Strings, onBack: () -> Unit) {
    val o = playerOptionStrings(s.code)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (controller.canRetry(ui)) {
            Button(onClick = controller::retry) { Text(o.retry) }
            OutlinedButton(onClick = onBack) { Text(s.back) }
        } else {
            Button(onClick = onBack) { Text(s.back) }
        }
    }
}
