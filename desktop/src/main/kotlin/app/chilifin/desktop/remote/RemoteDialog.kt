package app.chilifin.desktop.remote

import app.chilifin.desktop.ui.DismissOnBack
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.model.TICKS_PER_SECOND
import app.chilifin.shared.remote.ReceiverState
import app.chilifin.shared.remote.RemoteStatus
import app.chilifin.shared.remote.RemoteTarget
import kotlinx.coroutines.delay

/** Icons of the remote control (Material Icons paths, Apache License 2.0, as in ChillIcons). */
object RemoteIcons {
    private fun icon(name: String, path: String): ImageVector =
        ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(pathData = addPathNodes(path), fill = SolidColor(Color.White))
            .build()

    val Cast = icon(
        "Cast",
        "M21,3H3c-1.1,0 -2,0.9 -2,2v3h2V5h18v14h-7v2h7c1.1,0 2,-0.9 2,-2V5c0,-1.1 -0.9,-2 -2,-2zM1,18v3h3c0,-1.66 -1.34,-3 -3,-3z" +
            "M1,14v2c2.76,0 5,2.24 5,5h2c0,-3.87 -3.13,-7 -7,-7zM1,10v2c4.97,0 9,4.03 9,9h2c0,-6.08 -4.93,-11 -11,-11z",
    )
    val Stop = icon("Stop", "M6,6h12v12H6z")
    val Refresh = icon(
        "Refresh",
        "M17.65,6.35C16.2,4.9 14.21,4 12,4c-4.42,0 -7.99,3.58 -7.99,8s3.57,8 7.99,8c3.73,0 6.84,-2.55 7.73,-6h-2.08" +
            "c-0.82,2.33 -3.04,4 -5.65,4 -3.31,0 -6,-2.69 -6,-6s2.69,-6 6,-6c1.66,0 3.14,0.69 4.22,1.78L13,11h7V4l-2.35,2.35z",
    )
}

/**
 * Button that opens the remote dialog; highlighted while a target is chosen or receiving is on.
 * [backSeconds] and [forwardSeconds] are the account's jump steps (PlayerPrefs.back/forward).
 */
@Composable
fun RemoteButton(remote: DesktopRemote, backSeconds: Int, forwardSeconds: Int, modifier: Modifier = Modifier) {
    val rs = remoteStrings(LocalStrings.current)
    var open by remember(remote) { mutableStateOf(false) }
    val selected by remote.sender.selected.collectAsState()
    val receiving by remote.receiving.collectAsState()
    val active = selected != null || receiving != ReceiverState.OFF
    IconButton(onClick = { open = true }, modifier = modifier.pointerHoverIcon(PointerIcon.Hand)) {
        Icon(RemoteIcons.Cast, rs.title, tint = if (active) ChillColors.accent else ChillColors.text2)
    }
    if (open) RemoteDialog(remote, backSeconds, forwardSeconds) { open = false }
}

/** Where a remote start of [item] begins: its resume point, or the start. */
fun MediaItem.remoteStartSeconds(): Double = if (isResumable) positionTicks.toDouble() / TICKS_PER_SECOND else 0.0

/**
 * "Play on <device>" next to the normal play buttons; only visible while a target is chosen in
 * the remote dialog. Sends [item] with [startSeconds] (0 = from the start, default its resume point).
 */
@Composable
fun PlayOnTargetButton(
    remote: DesktopRemote?,
    item: MediaItem,
    startSeconds: Double = item.remoteStartSeconds(),
    modifier: Modifier = Modifier,
) {
    remote ?: return
    val rs = remoteStrings(LocalStrings.current)
    val target by remote.sender.selected.collectAsState()
    val error by remote.sender.error.collectAsState()
    val t = target ?: return
    Column(modifier) {
        OutlinedButton(onClick = { remote.sender.play(item.id, startSeconds) }, modifier = Modifier.height(48.dp).pointerHoverIcon(PointerIcon.Hand)) {
            Icon(RemoteIcons.Cast, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(rs.playOn(t.name), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        error?.let { Text(rs.error(it, t.name), color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
    }
}

/** Choose and control another device of the account, and allow or forbid control of this PC. */
@Composable
fun RemoteDialog(remote: DesktopRemote, backSeconds: Int, forwardSeconds: Int, onDismiss: () -> Unit) {
    val rs = remoteStrings(LocalStrings.current)
    LaunchedEffect(remote) { remote.sender.refreshTargets() }
    // The target's state is only read while the dialog is open.
    LaunchedEffect(remote) { remote.sender.follow() }
    DismissOnBack(onDismiss)
    Dialog(onDismissRequest = onDismiss) {
        Surface(color = ChillColors.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.widthIn(min = 360.dp, max = 560.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(rs.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) { Icon(ChillIcons.Close, rs.close, tint = ChillColors.text2) }
                }
                SendSection(remote, rs, backSeconds, forwardSeconds)
                HorizontalDivider(color = ChillColors.line)
                ReceiveSection(remote, rs)
            }
        }
    }
}

@Composable
private fun SendSection(remote: DesktopRemote, rs: RemoteStrings, backSeconds: Int, forwardSeconds: Int) {
    val list by remote.sender.targets.collectAsState()
    val selected by remote.sender.selected.collectAsState()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(rs.sendSection, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (list.loading) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            IconButton(onClick = { remote.sender.refreshTargets() }) { Icon(RemoteIcons.Refresh, rs.refresh, tint = ChillColors.text2) }
        }
    }
    TargetRow(rs.thisPc, selected == null) { remote.sender.select(null) }
    list.targets.forEach { target -> TargetRow(target.name, selected?.sessionId == target.sessionId) { remote.sender.select(target) } }
    // A chosen session that dropped out of the list stays chosen (commands to it fail visibly)
    // until another one is chosen; it is never swapped for another session of the device.
    selected?.takeIf { s -> list.targets.none { it.sessionId == s.sessionId } }?.let { TargetRow(it.name, true) {} }
    when {
        list.error != null -> Hint(rs.error(list.error!!, ""), error = true)
        list.loading && list.targets.isEmpty() -> Hint(rs.searching)
        list.targets.isEmpty() -> Hint(rs.noTargets)
    }
    selected?.let { TargetPanel(remote, it, rs, backSeconds, forwardSeconds) }
}

@Composable
private fun TargetRow(name: String, chosen: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).pointerHoverIcon(PointerIcon.Hand).heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = chosen, onClick = onClick)
        Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TargetPanel(remote: DesktopRemote, target: RemoteTarget, rs: RemoteStrings, backSeconds: Int, forwardSeconds: Int) {
    val s = LocalStrings.current
    val status by remote.sender.status.collectAsState()
    val error by remote.sender.error.collectAsState()
    val pending by remote.sender.pending.collectAsState()
    // The position runs on locally between two reads; recompose twice a second.
    var position by remember(target) { mutableDoubleStateOf(remote.sender.positionSeconds()) }
    LaunchedEffect(target) {
        while (true) {
            position = remote.sender.positionSeconds()
            delay(500)
        }
    }
    Surface(color = ChillColors.surface2, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val st: RemoteStatus? = status
            val title = st?.title
            when {
                st == null -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                !st.reachable -> Hint(rs.unreachable(target.name), error = true)
                title == null -> Hint(rs.nothingPlaying)
                else -> {
                    Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val season = st.season
                    val number = st.episodeNumber
                    val episode = listOfNotNull(
                        if (season != null && number != null) s.seasonEpisode(season, number) else null,
                        st.episode,
                    ).joinToString(" · ")
                    if (episode.isNotEmpty()) Hint(episode)
                    Seekbar(position, st.durationSeconds) { remote.sender.seekTo(it) }
                }
            }
            if (st != null && st.reachable && title != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { remote.sender.previous() }) { Icon(ChillIcons.SkipPrevious, rs.previous) }
                    IconButton(onClick = { remote.sender.seekBy(-backSeconds.toDouble()) }) { Icon(ChillIcons.Replay, rs.back(backSeconds)) }
                    IconButton(onClick = { remote.sender.togglePause() }) {
                        Icon(if (st.paused) ChillIcons.Play else ChillIcons.Pause, if (st.paused) rs.play else rs.pause)
                    }
                    IconButton(onClick = { remote.sender.seekBy(forwardSeconds.toDouble()) }) { Icon(ChillIcons.Forward, rs.forward(forwardSeconds)) }
                    IconButton(onClick = { remote.sender.next() }) { Icon(ChillIcons.SkipNext, rs.next) }
                    IconButton(onClick = { remote.sender.stop() }) { Icon(RemoteIcons.Stop, rs.stop) }
                    if (pending > 0) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                }
            }
            error?.let { Hint(rs.error(it, target.name), error = true) }
        }
    }
}

/** Position and duration; dragging shows the target position, releasing sends one seek. */
@Composable
private fun Seekbar(position: Double, duration: Double?, onSeek: (Double) -> Unit) {
    var dragging by remember { mutableStateOf<Double?>(null) }
    val shown = dragging ?: position
    Column {
        if (duration != null && duration > 0) {
            Slider(
                value = (shown / duration).toFloat().coerceIn(0f, 1f),
                onValueChange = { dragging = it * duration },
                onValueChangeFinished = { dragging?.let(onSeek); dragging = null },
                colors = SliderDefaults.colors(inactiveTrackColor = ChillColors.line),
            )
        }
        Text(
            listOfNotNull(clock(shown), duration?.let(::clock)).joinToString(" / "),
            color = ChillColors.text2, fontSize = 12.sp,
        )
    }
}

@Composable
private fun ReceiveSection(remote: DesktopRemote, rs: RemoteStrings) {
    val state by remote.receiving.collectAsState()
    val incoming by remote.incoming.collectAsState()
    Text(rs.receiveSection, fontWeight = FontWeight.SemiBold)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(rs.receiveSwitch, modifier = Modifier.weight(1f))
        Switch(checked = state != ReceiverState.OFF, onCheckedChange = remote::setReceiving)
    }
    Hint(rs.receiveHint(remote.session.user.name))
    if (state != ReceiverState.OFF) {
        Hint(rs.receiverState(state), error = state == ReceiverState.RETRYING)
        incoming?.let { Hint(rs.incoming(it), error = it !is IncomingResult.Done) }
    }
}

@Composable
private fun Hint(text: String, error: Boolean = false) {
    Text(text, color = if (error) MaterialTheme.colorScheme.error else ChillColors.text2, fontSize = 13.sp)
}

/** 1:02:03 or 2:03. */
internal fun clock(seconds: Double): String {
    val total = seconds.coerceAtLeast(0.0).toLong()
    val h = total / 3600
    val m = total % 3600 / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
