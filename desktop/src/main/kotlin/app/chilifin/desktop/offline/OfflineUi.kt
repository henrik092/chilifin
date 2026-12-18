package app.chilifin.desktop.offline

import app.chilifin.desktop.ui.DismissOnBack
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.player.languageName
import app.chilifin.desktop.player.trackLabel
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.components.ProgressLine
import app.chilifin.player.usesVideoThumbnail
import app.chilifin.shared.auth.Session
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.offline.playableItem
import app.chilifin.shared.offline.EnqueueResult
import app.chilifin.shared.offline.OfflineChoice
import app.chilifin.shared.offline.OfflineDownloads
import app.chilifin.shared.offline.OfflineEntry
import app.chilifin.shared.offline.OfflineOffer
import app.chilifin.shared.offline.OfflineState
import app.chilifin.shared.offline.OfflineVariant
import app.chilifin.shared.offline.SeasonChoice
import app.chilifin.shared.offline.SeasonOffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import java.nio.file.Files
import java.nio.file.Path

/** Icons only the downloads use, from Google's Material Icons (Apache License 2.0). */
object OfflineIcons {
    private fun icon(name: String, path: String): ImageVector =
        ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(pathData = addPathNodes(path), fill = SolidColor(Color.White))
            .build()

    val Download = icon("Download", "M19,9h-4V3H9v6H5l7,7 7,-7zM5,18v2h14v-2H5z")
    val DownloadDone = icon("DownloadDone", "M5,18h14v2H5v-2zM9.6,15.6L4.2,10.2l1.4,-1.4 4,4L18.4,4l1.4,1.4 -10.2,10.2z")
    val Delete = icon("Delete", "M6,19c0,1.1 0.9,2 2,2h8c1.1,0 2,-0.9 2,-2V7H6v12zM19,4h-3.5l-1,-1h-5l-1,1H5v2h14V4z")
}

/** Short-lived feedback after a user action (e.g. "Download queued"); null when nothing to say. */
fun OfflineStrings.result(r: EnqueueResult): String = when (r) {
    is EnqueueResult.Queued -> queuedCount(r.count)
    EnqueueResult.AlreadyPresent -> alreadyPresent
    EnqueueResult.NotAllowed -> notAllowed
    EnqueueResult.AccountChanged -> accountChanged
    EnqueueResult.StorageFailed -> storageFailed
}

// ---- Detail page: one movie or episode ---------------------------------------------------------

/**
 * "Download" on the page of a movie or episode. Shows the state of an existing download instead;
 * a click on it opens the Downloads page ([onOpenDownloads]). Hidden if the account may not
 * download at all. Downloads only start from the dialog, i.e. on an explicit choice.
 */
@Composable
fun DownloadButton(
    downloads: OfflineDownloads,
    session: Session,
    itemId: String,
    sourceId: String? = null,
    versions: Map<String, String?> = emptyMap(),
    onOpenDownloads: () -> Unit,
) {
    val t = offlineStrings(LocalStrings.current)
    val language = LocalStrings.current.code
    val entries by downloads.entries.collectAsState()
    val bytes by downloads.bytes.collectAsState()
    val permissions by downloads.permissions.collectAsState()
    val entry = entries.firstOrNull { it.itemId.equals(itemId, ignoreCase = true) }
    var dialog by remember(itemId) { mutableStateOf(false) }
    var downloadSource by remember(itemId) { mutableStateOf<String?>(null) }
    if (entry == null || entry.state == OfflineState.FAILED) {
        if (permissions?.download == false) return
        OutlinedButton(
            onClick = {
                downloadSource = sourceId
                dialog = true
            },
            modifier = Modifier.height(48.dp).pointerHoverIcon(PointerIcon.Hand),
        ) {
            Icon(OfflineIcons.Download, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (entry == null) t.download else "${t.download} · ${t.error(entry.error)}", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    } else {
        OutlinedButton(onClick = onOpenDownloads, modifier = Modifier.height(48.dp).pointerHoverIcon(PointerIcon.Hand)) {
            Icon(if (entry.isDone) OfflineIcons.DownloadDone else OfflineIcons.Download, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                OfflineFormat.detailStatus(entry, bytes[entry.id], t, language, sourceId, versions),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (dialog) DownloadDialog(downloads, session, itemId, downloadSource, onDismiss = { dialog = false })
}

/** Choice of version, audio track and burnt-in subtitles for one movie or episode. */
@Composable
fun DownloadDialog(
    downloads: OfflineDownloads,
    session: Session,
    itemId: String,
    sourceId: String? = null,
    onDismiss: () -> Unit,
) {
    val s = LocalStrings.current
    val t = offlineStrings(s)
    val scope = rememberCoroutineScope()
    var offer by remember(session, itemId, sourceId) { mutableStateOf<OfflineOffer?>(null) }
    var failed by remember(session, itemId, sourceId) { mutableStateOf(false) }
    var message by remember(session, itemId, sourceId) { mutableStateOf<String?>(null) }
    LaunchedEffect(itemId, session, sourceId) {
        try {
            offer = downloads.offer(session, itemId, sourceId)
            if (offer == null) failed = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
        }
    }
    val o = offer
    var variant by remember(o) { mutableStateOf(if (o?.originalAllowed == true) OfflineVariant.ORIGINAL else OfflineVariant.SMALLER) }
    var audio by remember(o) { mutableStateOf(o?.defaultAudioIndex ?: o?.audio?.firstOrNull { it.isDefault }?.index ?: o?.audio?.firstOrNull()?.index) }
    var burn by remember(o) { mutableStateOf<Int?>(null) }
    DismissOnBack(onDismiss)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t.downloadTitle) },
        text = {
            Column(Modifier.widthIn(min = 360.dp, max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    failed -> Text(t.loadFailed, color = MaterialTheme.colorScheme.error)
                    o == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(t.loading)
                    }
                    !o.anyAllowed -> Text(t.notAllowed)
                    !o.canStart -> Text(t.alreadyPresent)
                    else -> {
                        Text(OfflineFormat.title(o.template), fontWeight = FontWeight.SemiBold)
                        VariantOption(
                            selected = variant == OfflineVariant.ORIGINAL,
                            enabled = o.originalAllowed,
                            title = t.original + (o.originalBytes?.let { " · " + OfflineFormat.bytes(it, s.code) } ?: ""),
                            hint = if (o.originalAllowed) t.originalHint else t.originalNotAllowed,
                        ) { variant = OfflineVariant.ORIGINAL }
                        VariantOption(
                            selected = variant == OfflineVariant.SMALLER,
                            enabled = o.smallerAllowed,
                            title = (if (o.smallerSaves) t.smaller else t.converted) + (o.smallerBytes?.let { " · ≈ " + OfflineFormat.bytes(it, s.code) } ?: ""),
                            hint = t.smallerHint,
                        ) { variant = OfflineVariant.SMALLER }
                        if (variant == OfflineVariant.SMALLER) {
                            if (o.audio.size > 1) {
                                Picker(
                                    label = t.audioTrack,
                                    current = audio,
                                    choices = o.audio.map { it.index },
                                    text = { i -> o.audio.firstOrNull { it.index == i }?.let { trackLabel(OfflineFormat.track(it), s) } ?: t.defaultTrack },
                                ) { audio = it }
                            }
                            if (o.subtitles.isNotEmpty()) {
                                Picker(
                                    label = t.burnInSubtitles,
                                    current = burn,
                                    choices = listOf<Int?>(null) + o.subtitles.map { it.index },
                                    text = { i -> if (i == null) t.off else o.subtitles.firstOrNull { it.index == i }?.let { trackLabel(OfflineFormat.track(it), s) } ?: "#$i" },
                                ) { burn = it }
                            }
                        }
                        if (!o.enoughSpaceFor(variant)) {
                            Text(t.notEnoughSpace(OfflineFormat.bytes(o.freeBytes, s.code)), color = MaterialTheme.colorScheme.error)
                        } else {
                            Text(t.freeSpace(OfflineFormat.bytes(o.freeBytes, s.code)), color = ChillColors.text2, fontSize = 13.sp)
                        }
                    }
                }
                message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            val ready = o != null && o.canStart && (if (variant == OfflineVariant.ORIGINAL) o.originalAllowed else o.smallerAllowed)
            Button(
                enabled = ready,
                onClick = {
                    val chosen = o ?: return@Button
                    val choice = if (variant == OfflineVariant.ORIGINAL) {
                        OfflineChoice(OfflineVariant.ORIGINAL)
                    } else {
                        OfflineChoice(OfflineVariant.SMALLER, audioIndex = audio, burnSubtitleIndex = burn)
                    }
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { downloads.enqueue(session, chosen, choice) }
                        if (r is EnqueueResult.Queued) onDismiss() else message = t.result(r)
                    }
                },
                modifier = Modifier.pointerHoverIcon(PointerIcon.Hand),
            ) { Text(t.start) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t.cancel) } },
    )
}

@Composable
private fun VariantOption(selected: Boolean, enabled: Boolean, title: String, hint: String, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled, modifier = Modifier.padding(top = 2.dp, end = 8.dp))
        Column {
            Text(title, fontWeight = FontWeight.SemiBold, color = if (enabled) ChillColors.text else ChillColors.text2)
            Text(hint, fontSize = 13.sp, color = ChillColors.text2)
        }
    }
}

@Composable
private fun <T> Picker(label: String, current: T, choices: List<T>, text: (T) -> String, change: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Box {
            TextButton(onClick = { open = true }) {
                Text(text(current), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp))
                Icon(ChillIcons.ChevronRight, null)
            }
            if (open) DismissOnBack { open = false }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                choices.forEach { c ->
                    DropdownMenuItem(
                        text = { Text(text(c)) },
                        trailingIcon = { if (c == current) Icon(ChillIcons.Check, null) },
                        onClick = { open = false; change(c) },
                    )
                }
            }
        }
    }
}

// ---- Detail page: season ----------------------------------------------------------------------

/**
 * "Download season" next to the season chips. While episodes of the season are still loading it
 * shows "x / y" and offers to cancel the rest; finished episodes stay.
 */
@Composable
fun SeasonDownloadButton(downloads: OfflineDownloads, session: Session, seriesId: String, seasonId: String) {
    val t = offlineStrings(LocalStrings.current)
    val entries by downloads.entries.collectAsState()
    val permissions by downloads.permissions.collectAsState()
    if (permissions?.download == false) return
    val scope = rememberCoroutineScope()
    var dialog by remember(seasonId) { mutableStateOf(false) }
    val run = OfflineFormat.seasonRun(entries, seasonId)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { dialog = true }, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)) {
            Icon(OfflineIcons.Download, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (run == null) t.downloadSeason else "${t.downloadSeason} · ${run.first} / ${run.second}")
        }
        if (run != null) {
            TextButton(
                onClick = { scope.launch { withContext(Dispatchers.IO) { downloads.cancelSeason(session, seasonId) } } },
                modifier = Modifier.pointerHoverIcon(PointerIcon.Hand),
            ) { Text(t.cancel) }
        }
    }
    if (dialog) SeasonDownloadDialog(downloads, session, seriesId, seasonId, onDismiss = { dialog = false })
}

/** Version and languages for the missing episodes of a season. */
@Composable
fun SeasonDownloadDialog(downloads: OfflineDownloads, session: Session, seriesId: String, seasonId: String, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    val t = offlineStrings(s)
    val scope = rememberCoroutineScope()
    var offer by remember(seasonId) { mutableStateOf<SeasonOffer?>(null) }
    var failed by remember(seasonId) { mutableStateOf(false) }
    var message by remember(seasonId) { mutableStateOf<String?>(null) }
    LaunchedEffect(seriesId, seasonId, session) {
        try {
            offer = downloads.seasonOffer(session, seriesId, seasonId)
            if (offer == null) failed = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
        }
    }
    val o = offer
    var variant by remember(o) { mutableStateOf(if (o?.originalAllowed == true) OfflineVariant.ORIGINAL else OfflineVariant.SMALLER) }
    var audio by remember(o) { mutableStateOf<String?>(null) }
    var burn by remember(o) { mutableStateOf<String?>(null) }
    DismissOnBack(onDismiss)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t.downloadSeason) },
        text = {
            Column(Modifier.widthIn(min = 360.dp, max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    failed -> Text(t.loadFailed, color = MaterialTheme.colorScheme.error)
                    o == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(t.loading)
                    }
                    o.missing.isEmpty() -> Text(t.allEpisodesPresent)
                    !o.originalAllowed && !o.smallerAllowed -> Text(t.notAllowed)
                    else -> {
                        Text(t.episodesMissing(o.missing.size), fontWeight = FontWeight.SemiBold)
                        VariantOption(
                            selected = variant == OfflineVariant.ORIGINAL,
                            enabled = o.originalAllowed,
                            title = t.original + (o.originalBytes.takeIf { it > 0 }?.let { " · " + OfflineFormat.bytes(it, s.code) } ?: ""),
                            hint = if (o.originalAllowed) t.originalHint else t.originalNotAllowed,
                        ) { variant = OfflineVariant.ORIGINAL }
                        VariantOption(
                            selected = variant == OfflineVariant.SMALLER,
                            enabled = o.smallerAllowed,
                            title = (if (o.smallerSaves) t.smaller else t.converted) + (o.smallerBytes.takeIf { it > 0 }?.let { " · ≈ " + OfflineFormat.bytes(it, s.code) } ?: ""),
                            hint = t.smallerHint,
                        ) { variant = OfflineVariant.SMALLER }
                        if (variant == OfflineVariant.SMALLER) {
                            if (o.audioLanguages.size > 1) {
                                Picker(
                                    label = t.audioTrack,
                                    current = audio,
                                    choices = listOf<String?>(null) + o.audioLanguages,
                                    text = { l -> if (l == null) t.defaultTrack else languageName(l, s.code) ?: l },
                                ) { audio = it }
                            }
                            if (o.subtitleLanguages.isNotEmpty()) {
                                Picker(
                                    label = t.burnInSubtitles,
                                    current = burn,
                                    choices = listOf<String?>(null) + o.subtitleLanguages,
                                    text = { l -> if (l == null) t.off else languageName(l, s.code) ?: l },
                                ) { burn = it }
                            }
                        }
                        Text(t.oneByOne, fontSize = 13.sp, color = ChillColors.text2)
                        if (!o.enoughSpaceFor(variant)) {
                            Text(t.notEnoughSpace(OfflineFormat.bytes(o.freeBytes, s.code)), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            val ready = o != null && o.missing.isNotEmpty() && (if (variant == OfflineVariant.ORIGINAL) o.originalAllowed else o.smallerAllowed)
            Button(
                enabled = ready,
                onClick = {
                    val chosen = o ?: return@Button
                    val choice = if (variant == OfflineVariant.ORIGINAL) {
                        SeasonChoice(OfflineVariant.ORIGINAL)
                    } else {
                        SeasonChoice(OfflineVariant.SMALLER, audioLanguage = audio, burnSubtitleLanguage = burn)
                    }
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { downloads.enqueueSeason(session, chosen, choice) }
                        if (r is EnqueueResult.Queued) onDismiss() else message = t.result(r)
                    }
                },
                modifier = Modifier.pointerHoverIcon(PointerIcon.Hand),
            ) { Text(t.start) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t.cancel) } },
    )
}

// ---- Downloads page ---------------------------------------------------------------------------

/**
 * The Downloads page: unfinished downloads with pause, resume, retry and cancel; finished movies
 * and episodes with play and remove (after asking); disk use and unsynced playback states.
 * [onPlay] gets a finished download as an item built from its saved data (works offline); the
 * caller hands it to the normal player, which picks the local file.
 */
@Composable
fun DownloadsScreen(
    downloads: OfflineDownloads,
    session: Session,
    onPlay: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    val t = offlineStrings(s)
    val entries by downloads.entries.collectAsState()
    val bytes by downloads.bytes.collectAsState()
    val pending by downloads.pendingProgress.collectAsState()
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf<OfflineEntry?>(null) }
    var syncing by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var storage by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    val doneCount = entries.count { it.isDone }
    LaunchedEffect(session, doneCount) {
        storage = withContext(Dispatchers.IO) { downloads.storage(session) }
    }
    val overview = remember(entries) { OfflineFormat.overview(entries) }
    fun io(action: () -> Unit) {
        scope.launch { withContext(Dispatchers.IO) { action() } }
    }

    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(t.downloads, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        storage?.let { (used, free) ->
            Text(
                t.storedFor(session.user.name, OfflineFormat.bytes(used, s.code)) + " · " + t.freeSpace(OfflineFormat.bytes(free, s.code)),
                color = ChillColors.text2,
                fontSize = 13.sp,
            )
        }
        if (pending > 0) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(t.pendingProgress(pending), color = ChillColors.text2)
                TextButton(
                    enabled = !syncing,
                    onClick = {
                        syncing = true
                        scope.launch {
                            try {
                                downloads.sync(session)
                            } finally {
                                syncing = false
                            }
                        }
                    },
                    modifier = Modifier.pointerHoverIcon(PointerIcon.Hand),
                ) { Text(if (syncing) t.syncing else t.syncNow) }
            }
        }
        notice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (overview.isEmpty) {
            Text(t.nothingDownloaded, color = ChillColors.text2, modifier = Modifier.padding(top = 24.dp))
        }
        if (overview.active.isNotEmpty()) {
            Section(t.inProgress)
            overview.active.forEach { e ->
                ActiveRow(
                    entry = e,
                    live = bytes[e.id],
                    cover = { Cover(downloads, session, e) },
                    t = t,
                    language = s.code,
                    onPause = { io { downloads.pause(session, e.id) } },
                    onResume = { io { downloads.resume(session, e.id) } },
                    onRetry = { io { downloads.retry(session, e.id) } },
                    onRetryNow = { io { downloads.retryNow(session) } },
                    onCancel = { io { downloads.cancel(session, e.id) } },
                )
            }
        }
        if (overview.movies.isNotEmpty()) {
            Section(t.movies)
            overview.movies.forEach { e -> DoneRow(e, { Cover(downloads, session, e) }, t, s.code, onPlay = { downloads.playableItem(session, e.id)?.let(onPlay) }, onRemove = { confirm = e }) }
        }
        if (overview.shows.isNotEmpty()) {
            Section(t.shows)
            overview.shows.forEach { (series, eps) ->
                Text(series, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                eps.forEach { e -> DoneRow(e, { Cover(downloads, session, e) }, t, s.code, onPlay = { downloads.playableItem(session, e.id)?.let(onPlay) }, onRemove = { confirm = e }) }
            }
        }
        Spacer(Modifier.height(32.dp))
    }

    confirm?.let { e ->
        DismissOnBack { confirm = null }
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(t.removeQuestion(OfflineFormat.title(e))) },
            text = { Text(t.removeHint) },
            confirmButton = {
                Button(
                    onClick = {
                        confirm = null
                        scope.launch {
                            val ok = downloads.remove(session, e.id)
                            notice = if (ok) null else t.removeFailed
                            storage = withContext(Dispatchers.IO) { downloads.storage(session) }
                        }
                    },
                    modifier = Modifier.pointerHoverIcon(PointerIcon.Hand),
                ) { Text(t.remove) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(t.cancel) } },
        )
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
}

@Composable
private fun ActiveRow(
    entry: OfflineEntry,
    live: Long?,
    cover: @Composable () -> Unit,
    t: OfflineStrings,
    language: String,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onRetryNow: () -> Unit,
    onCancel: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(ChillColors.surface).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        cover()
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            entry.seriesName?.let { Text(it, color = ChillColors.text2, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(OfflineFormat.title(entry), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val variant = if (entry.variant == OfflineVariant.ORIGINAL) t.original else t.converted
            Text("$variant · " + OfflineFormat.status(entry, live, t, language), color = ChillColors.text2, fontSize = 13.sp)
            OfflineFormat.percent(entry, live)?.let { ProgressLine(it / 100f, Modifier.widthIn(max = 360.dp)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            when (entry.state) {
                OfflineState.RUNNING -> SmallAction(t.pause, onPause)
                OfflineState.QUEUED -> {
                    if (entry.attempts > 0) SmallAction(t.retryNow, onRetryNow)
                    SmallAction(t.pause, onPause)
                }
                OfflineState.PAUSED -> SmallAction(t.resume, onResume)
                OfflineState.FAILED -> SmallAction(t.retry, onRetry)
                OfflineState.DONE -> Unit
            }
            SmallAction(t.cancel, onCancel)
        }
    }
}

@Composable
private fun DoneRow(entry: OfflineEntry, cover: @Composable () -> Unit, t: OfflineStrings, language: String, onPlay: () -> Unit, onRemove: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(ChillColors.surface).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        cover()
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(OfflineFormat.title(entry), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val variant = if (entry.variant == OfflineVariant.ORIGINAL) t.original else t.converted
            val size = (entry.totalBytes ?: entry.loadedBytes).takeIf { it > 0 }?.let { " · " + OfflineFormat.bytes(it, language) } ?: ""
            Text(variant + size, color = ChillColors.text2, fontSize = 13.sp)
        }
        Button(onClick = onPlay, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)) {
            Icon(ChillIcons.Play, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(t.play)
        }
        Spacer(Modifier.width(8.dp))
        androidx.compose.material3.IconButton(onClick = onRemove, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)) {
            Icon(OfflineIcons.Delete, t.remove, tint = ChillColors.text2)
        }
    }
}

@Composable
private fun SmallAction(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)) { Text(text) }
}

/** The saved cover from disk (works offline), read off the UI thread; a dark box without one. */
@Composable
private fun Cover(downloads: OfflineDownloads, session: Session, entry: OfflineEntry) {
    val painter by produceState<BitmapPainter?>(null, entry.id, entry.image, session) {
        value = withContext(Dispatchers.IO) { downloads.imageFile(session, entry)?.let(::decodeCover) }
    }
    val size = if (usesVideoThumbnail(entry.kind.name)) {
        Modifier.size(width = 112.dp, height = 63.dp)
    } else {
        Modifier.size(width = 64.dp, height = 96.dp)
    }
    Box(size.clip(RoundedCornerShape(6.dp)).background(ChillColors.surface2)) {
        painter?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize()) }
    }
}

private fun decodeCover(p: Path): BitmapPainter? = try {
    BitmapPainter(SkiaImage.makeFromEncoded(Files.readAllBytes(p)).toComposeImageBitmap())
} catch (e: Exception) { // not a coroutine: decoding a local file; a broken cover is just not shown
    null
}

/**
 * Compact download control for an episode row: download icon, a ring while it loads, a check
 * when done. Opens the same dialog as [DownloadButton]; an existing download opens the Downloads
 * page instead. Hidden if the account may not download.
 */
@Composable
fun DownloadIconButton(downloads: OfflineDownloads, session: Session, itemId: String, onOpenDownloads: () -> Unit) {
    val t = offlineStrings(LocalStrings.current)
    val language = LocalStrings.current.code
    val entries by downloads.entries.collectAsState()
    val bytes by downloads.bytes.collectAsState()
    val permissions by downloads.permissions.collectAsState()
    val entry = entries.firstOrNull { it.itemId.equals(itemId, ignoreCase = true) }
    var dialog by remember(itemId) { mutableStateOf(false) }
    if ((entry == null || entry.state == OfflineState.FAILED) && permissions?.download == false) return
    val label = entry?.let { OfflineFormat.status(it, bytes[it.id], t, language) } ?: t.download
    androidx.compose.material3.IconButton(
        onClick = { if (entry == null || entry.state == OfflineState.FAILED) dialog = true else onOpenDownloads() },
        modifier = Modifier.pointerHoverIcon(PointerIcon.Hand),
    ) {
        val percent = entry?.takeIf { it.state == OfflineState.RUNNING }?.let { OfflineFormat.percent(it, bytes[it.id]) }
        when {
            entry?.isDone == true -> Icon(OfflineIcons.DownloadDone, label, tint = ChillColors.accent)
            percent != null -> CircularProgressIndicator(progress = { percent / 100f }, modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
            entry != null && entry.state != OfflineState.FAILED -> Icon(OfflineIcons.Download, label, tint = ChillColors.accent)
            else -> Icon(OfflineIcons.Download, label, tint = ChillColors.text2)
        }
    }
    if (dialog) DownloadDialog(downloads, session, itemId, onDismiss = { dialog = false })
}
