package app.chilifin.desktop.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.ui.AppState
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.DismissOnBack
import app.chilifin.desktop.ui.Load
import app.chilifin.desktop.ui.Loader
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.PlaylistNotice
import app.chilifin.desktop.ui.PlaylistPage
import app.chilifin.desktop.ui.PlaylistsPage
import app.chilifin.desktop.ui.collectionShuffle
import app.chilifin.desktop.ui.components.ArtImage
import app.chilifin.desktop.ui.components.Chip
import app.chilifin.desktop.ui.components.ErrorBox
import app.chilifin.desktop.ui.components.ImageFallback
import app.chilifin.desktop.ui.components.Loading
import app.chilifin.desktop.ui.components.PageHeader
import app.chilifin.desktop.ui.components.ProgressLine
import app.chilifin.desktop.ui.components.cardLines
import app.chilifin.desktop.ui.components.fallbackIcon
import app.chilifin.desktop.ui.components.progressOf
import app.chilifin.desktop.ui.openPlaylist
import app.chilifin.desktop.ui.playQueueIfCurrent
import app.chilifin.desktop.ui.playlistActions
import app.chilifin.player.usesVideoThumbnail
import app.chilifin.shared.browse.CollectionPlayback
import app.chilifin.shared.browse.PLAYLIST_NAME_MAX
import app.chilifin.shared.browse.LibraryQuery
import app.chilifin.shared.browse.PlayQueue
import app.chilifin.shared.browse.PlaylistEntry
import app.chilifin.shared.browse.PlaylistOrder
import app.chilifin.shared.browse.PlaylistService
import app.chilifin.shared.model.MediaItem
import kotlinx.coroutines.launch

/** Icons of the playlist pages, from Google's Material Icons (Apache License 2.0). */
internal object PlaylistIcons {
    private fun icon(name: String, path: String): ImageVector =
        ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(pathData = addPathNodes(path), fill = SolidColor(Color.White))
            .build()

    val PlaylistAdd = icon("PlaylistAdd", "M14,10H2v2h12v-2zM14,6H2v2h12V6zM18,14v-4h-2v4h-4v2h4v4h2v-4h4v-2h-4zM2,16h8v-2H2v2z")
    val Shuffle = icon(
        "Shuffle",
        "M10.59,9.17L5.41,4 4,5.41l5.17,5.17 1.42,-1.41zM14.5,4l2.04,2.04L4,18.59 5.41,20 17.96,7.46 20,9.5V4h-5.5zM14.83,13.41l-1.41,1.41 3.13,3.13L14.5,20H20v-5.5l-2.04,2.04 -3.13,-3.13z",
    )
    val List = icon("List", "M3,13h2v-2H3v2zM3,17h2v-2H3v2zM3,9h2V7H3v2zM7,13h14v-2H7v2zM7,17h14v-2H7v2zM7,7v2h14V7H7z")
    val Add = icon("Add", "M19,13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z")
}

/** The text of [notice], null for none. */
internal fun PlaylistStrings.text(notice: PlaylistNotice?): String? = when (notice) {
    null -> null
    is PlaylistNotice.Added -> added(notice.title, notice.playlist)
    is PlaylistNotice.Created -> created(notice.playlist)
    is PlaylistNotice.Removed -> removed(notice.title)
    is PlaylistNotice.Failed -> failed(notice.failure)
    PlaylistNotice.ReadOnly -> readOnlyRefused
    PlaylistNotice.NameInvalid -> nameInvalid
    PlaylistNotice.NothingToPlay -> nothingToPlay
}

private val PlaylistNotice?.isError: Boolean
    get() = this is PlaylistNotice.Failed || this == PlaylistNotice.ReadOnly || this == PlaylistNotice.NameInvalid ||
        this == PlaylistNotice.NothingToPlay

/** One status line, read out by screen readers when it changes. */
@Composable
private fun NoticeLine(t: PlaylistStrings, notice: PlaylistNotice?, modifier: Modifier = Modifier) {
    val text = t.text(notice) ?: return
    Text(
        text,
        color = if (notice.isError) MaterialTheme.colorScheme.error else ChillColors.accent,
        fontSize = 13.sp,
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** Name field with Enter to submit; [onSubmit] gets the typed text. */
@Composable
private fun NameField(
    t: PlaylistStrings,
    value: String,
    onChange: (String) -> Unit,
    enabled: Boolean,
    action: String,
    onSubmit: () -> Unit,
    focus: FocusRequester? = null,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = value,
            onValueChange = { onChange(it.take(PLAYLIST_NAME_MAX)) },
            label = { Text(t.playlistName) },
            singleLine = true,
            enabled = enabled,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.widthIn(min = 200.dp, max = 360.dp)
                .let { if (focus != null) it.focusRequester(focus) else it }
                .onEnter { if (enabled) onSubmit() },
        )
        Button(
            onClick = onSubmit,
            enabled = enabled && value.isNotBlank(),
            modifier = Modifier.align(Alignment.CenterVertically).pointerHoverIcon(PointerIcon.Hand),
        ) { Text(action) }
    }
}

/**
 * The user's video playlists. A click opens one; "New playlist" creates an empty private one.
 * [onBack] is null on a tab root.
 */
@Composable
fun PlaylistsScreen(app: AppState, page: PlaylistsPage, onBack: (() -> Unit)? = { app.back() }) {
    val t = playlistStrings(LocalStrings.current)
    val scope = rememberCoroutineScope()
    val actions = page.actions
    LaunchedEffect(app.refreshTick, page.reloads) { page.playlists.refresh() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val m = metricsFor(maxWidth)
        LazyColumn(state = page.list, modifier = Modifier.fillMaxSize()) {
            item {
                PageHeader(t.playlists, onBack = onBack, horizontalPadding = m.margin) {
                    if (!page.creating) {
                        OutlinedButton(onClick = { page.creating = true }, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)) {
                            Icon(PlaylistIcons.Add, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(t.newPlaylist)
                        }
                    }
                }
            }
            if (page.creating) {
                item {
                    val focus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { focus.requestFocus() }
                    Column(Modifier.padding(horizontal = m.margin, vertical = 8.dp)) {
                        NameField(
                            t, page.newName, { page.newName = it }, enabled = !actions.busy, action = t.create, focus = focus,
                            onSubmit = {
                                actions.create(page.newName) { _, _ ->
                                    page.newName = ""
                                    page.creating = false
                                    page.reloads++
                                }
                            },
                        )
                        TextButton(onClick = { page.creating = false; page.newName = "" }) { Text(t.cancel) }
                    }
                }
            }
            item { NoticeLine(t, actions.notice, Modifier.padding(horizontal = m.margin, vertical = 4.dp)) }
            when (val state = page.playlists.state) {
                Load.Loading -> item { Box(Modifier.fillMaxWidth().height(200.dp)) { Loading() } }
                is Load.Failed -> item {
                    Box(Modifier.fillMaxWidth().height(260.dp)) {
                        ErrorBox(t.loadFailed, state.error, onRetry = { scope.launch { page.playlists.reload() } })
                    }
                }
                is Load.Ready -> {
                    if (state.value.isEmpty()) {
                        item {
                            Column(Modifier.padding(horizontal = m.margin, vertical = 24.dp)) {
                                Text(t.noPlaylists, fontWeight = FontWeight.SemiBold)
                                Text(t.noPlaylistsHint, color = ChillColors.text2, fontSize = 13.sp)
                            }
                        }
                    }
                    items(state.value, key = { it.id }) { playlist ->
                        Box(Modifier.padding(horizontal = m.margin, vertical = 4.dp)) {
                            PlaylistRow(app, playlist, t) { app.openPlaylist(playlist) }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }
}

@Composable
private fun PlaylistRow(app: AppState, playlist: MediaItem, t: PlaylistStrings, onOpen: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val focused by hover.collectIsFocusedAsState()
    Row(
        Modifier.widthIn(max = 1100.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (hovered || focused) ChillColors.surface2 else ChillColors.surface)
            .hoverable(hover).clickable(interactionSource = hover, indication = null, onClick = onOpen)
            .pointerHoverIcon(PointerIcon.Hand).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val image = app.images?.card(playlist, 200)
        Box(Modifier.width(56.dp).aspectRatio(1f).clip(RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
            ArtImage(image?.url, fit = image?.wide == true, modifier = Modifier.fillMaxSize())
            if (image == null) Icon(PlaylistIcons.List, null, tint = ChillColors.text2)
        }
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(playlist.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            playlist.childCount?.let { Text(t.videos(it), color = ChillColors.text2, fontSize = 13.sp) }
        }
        FavoriteButton(app, playlist)
    }
}

/**
 * One playlist. "Play" and "Shuffle" use the shown entries (filter and order applied); the play
 * button of an entry starts there and continues with the shown entries after it. Removing an
 * entry asks first and removes only that entry. [playQueue] hands a queue to the player.
 */
@Composable
fun PlaylistScreen(app: AppState, page: PlaylistPage, playQueue: (PlayQueue) -> Unit) {
    val t = playlistStrings(LocalStrings.current)
    val scope = rememberCoroutineScope()
    val actions = page.actions
    LaunchedEffect(app.refreshTick, page.reloads) { page.entries.refresh() }
    LaunchedEffect(page) { page.access.refresh() }
    var shuffleNotice by remember { mutableStateOf<PlaylistNotice?>(null) }
    fun start(queue: PlayQueue?) {
        shuffleNotice = if (app.playQueueIfCurrent(queue, playQueue)) null else PlaylistNotice.NothingToPlay
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val m = metricsFor(maxWidth)
        val all = page.entries.value
        val visible = page.visible()
        val positions = page.positions()
        LazyColumn(state = page.list, modifier = Modifier.fillMaxSize()) {
            item { PageHeader(page.name, onBack = { app.back() }, horizontalPadding = m.margin) }
            item {
                Column(Modifier.padding(horizontal = m.margin, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val playable = visible.count { it.item.isPlayable }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { start(page.queueAll()) }, enabled = playable > 0,
                            modifier = Modifier.pointerHoverIcon(PointerIcon.Hand),
                        ) {
                            Icon(ChillIcons.Play, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(t.play)
                        }
                        OutlinedButton(
                            onClick = { start(page.queueShuffled()) }, enabled = playable > 1,
                            modifier = Modifier.pointerHoverIcon(PointerIcon.Hand),
                        ) {
                            Icon(PlaylistIcons.Shuffle, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(t.shuffle)
                        }
                        if (all != null) {
                            Text(t.videos(all.size), color = ChillColors.text2, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterVertically))
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = page.filter,
                            onValueChange = { page.filter = it },
                            placeholder = { Text(t.filter) },
                            leadingIcon = { Icon(ChillIcons.Search, null) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.widthIn(min = 200.dp, max = 320.dp).semantics { contentDescription = t.filter },
                        )
                        Text(t.sortedBy, color = ChillColors.text2, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterVertically))
                        PlaylistOrder.entries.forEach { o ->
                            Box(Modifier.align(Alignment.CenterVertically)) { Chip(t.order(o), selected = page.order == o) { page.order = o } }
                        }
                    }
                    if (!page.mayChange) Text(t.readOnly, color = ChillColors.text2, fontSize = 13.sp)
                    NoticeLine(t, actions.notice ?: shuffleNotice)
                    if (actions.busy) Text(t.working, color = ChillColors.text2, fontSize = 13.sp)
                }
            }
            when (val state = page.entries.state) {
                Load.Loading -> item { Box(Modifier.fillMaxWidth().height(200.dp)) { Loading() } }
                is Load.Failed -> item {
                    Box(Modifier.fillMaxWidth().height(260.dp)) {
                        ErrorBox(t.loadFailed, state.error, onRetry = { scope.launch { page.entries.reload() } })
                    }
                }
                is Load.Ready -> {
                    if (state.value.isEmpty() || visible.isEmpty()) {
                        item {
                            Text(
                                if (state.value.isEmpty()) t.emptyPlaylist else t.noMatches, color = ChillColors.text2,
                                modifier = Modifier.padding(horizontal = m.margin, vertical = 24.dp),
                            )
                        }
                    }
                    items(visible, key = { it.key }) { entry ->
                        Box(Modifier.padding(horizontal = m.margin, vertical = 4.dp)) {
                            EntryRow(
                                app, entry, position = positions[entry.key] ?: 0, t = t,
                                canRemove = page.mayChange && entry.canRemove, busy = actions.busy,
                                onPlay = { start(page.queueFrom(entry)) },
                                onRemove = { page.confirmRemove = entry },
                                onMove = { delta -> actions.move(page, entry, delta) },
                                up = page.destination(entry, -1) != null,
                                down = page.destination(entry, 1) != null,
                            )
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }
    page.confirmRemove?.let { entry -> ConfirmRemove(page, entry, t) }
}

@Composable
private fun EntryRow(
    app: AppState,
    entry: PlaylistEntry,
    position: Int,
    t: PlaylistStrings,
    canRemove: Boolean,
    busy: Boolean,
    onPlay: () -> Unit,
    onRemove: () -> Unit,
    onMove: (Int) -> Unit,
    up: Boolean,
    down: Boolean,
) {
    val s = LocalStrings.current
    val item = entry.item
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val focused by hover.collectIsFocusedAsState()
    Row(
        Modifier.widthIn(max = 1100.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (hovered || focused) ChillColors.surface2 else ChillColors.surface)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            position.toString(), color = ChillColors.text2, fontSize = 13.sp,
            modifier = Modifier.width(32.dp),
        )
        // The row opens the title's page; play and remove are separate buttons for the keyboard.
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).hoverable(hover)
                .clickable(interactionSource = hover, indication = null) { app.open(item) }.pointerHoverIcon(PointerIcon.Hand),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val videoThumb = usesVideoThumbnail(item.kind.name)
            val image = app.images?.card(item, if (videoThumb) 320 else 200)
            val thumbModifier = if (videoThumb) {
                Modifier.width(96.dp).aspectRatio(16f / 9f)
            } else {
                Modifier.width(48.dp).aspectRatio(2f / 3f)
            }
            Box(thumbModifier.clip(RoundedCornerShape(6.dp))) {
                ArtImage(
                    image?.url,
                    fit = if (videoThumb) image != null && !image.wide else image?.wide == true,
                    modifier = Modifier.fillMaxSize(),
                    fallback = { ImageFallback(fallbackIcon(item.kind), Modifier.fillMaxSize(), iconSize = 20.dp) },
                )
                progressOf(item)?.let { ProgressLine(it, Modifier.align(Alignment.BottomCenter).padding(3.dp)) }
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                val (title, second) = s.cardLines(item)
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!second.isNullOrBlank()) Text(second, color = ChillColors.text2, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.played) Text(s.watched, color = ChillColors.text2, fontSize = 12.sp)
            }
        }
        if (item.isPlayable) {
            IconButton(onClick = onPlay, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)) {
                Icon(ChillIcons.Play, t.playFrom(item.name))
            }
        }
        if (up || down) {
            IconButton(onClick = { onMove(-1) }, enabled = up && !busy, modifier = Modifier.semantics { contentDescription = s.moveUp }) {
                Text("↑", fontSize = 21.sp)
            }
            IconButton(onClick = { onMove(1) }, enabled = down && !busy, modifier = Modifier.semantics { contentDescription = s.moveDown }) {
                Text("↓", fontSize = 21.sp)
            }
        }
        if (canRemove) {
            IconButton(onClick = onRemove, enabled = !busy, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)) {
                Icon(ChillIcons.Close, t.removeEntry(item.name))
            }
        }
    }
}

/** Asks before one entry is removed. Cancel has the focus, so Enter alone removes nothing. */
@Composable
private fun ConfirmRemove(page: PlaylistPage, entry: PlaylistEntry, t: PlaylistStrings) {
    val close = { page.confirmRemove = null }
    DismissOnBack(close)
    val total = page.entries.value?.size ?: 0
    val position = page.positions()[entry.key] ?: 0
    val copies = page.copiesOf(entry)
    val cancel = remember { FocusRequester() }
    LaunchedEffect(entry.key) { cancel.requestFocus() }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(t.removeQuestion) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t.removeDetail(entry.item.name, position, total, page.name))
                if (copies > 1) Text(t.duplicateNote(copies), fontWeight = FontWeight.SemiBold)
                Text(t.removeKeeps, color = ChillColors.text2, fontSize = 13.sp)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    close()
                    page.actions.remove(page, entry)
                },
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.pointerHoverIcon(PointerIcon.Hand),
            ) { Text(t.removeConfirm) }
        },
        dismissButton = {
            TextButton(onClick = close, modifier = Modifier.focusRequester(cancel)) { Text(t.cancel) }
        },
    )
}

/**
 * "Add to playlist" for the page of a playable title: picks an existing video playlist or
 * creates a new one with the title. The result stays as a line next to the button.
 */
@Composable
fun AddToPlaylistButton(app: AppState, item: MediaItem, modifier: Modifier = Modifier) {
    if (!item.isPlayable) return
    val session = app.session ?: return
    val t = playlistStrings(LocalStrings.current)
    val service = remember(session) { PlaylistService(session) }
    val actions = remember(service) { app.playlistActions(service) }
    var open by remember(service) { mutableStateOf(false) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { open = true }, enabled = !actions.busy, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)) {
            Icon(PlaylistIcons.PlaylistAdd, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(t.addToPlaylist)
        }
        if (!open) {
            Spacer(Modifier.width(10.dp))
            NoticeLine(t, actions.notice)
        }
    }
    if (open) AddToPlaylistDialog(service, actions, item, t) { open = false }
}

@Composable
private fun AddToPlaylistDialog(
    service: PlaylistService,
    actions: app.chilifin.desktop.ui.PlaylistActions,
    item: MediaItem,
    t: PlaylistStrings,
    onDismiss: () -> Unit,
) {
    DismissOnBack(onDismiss)
    val scope = rememberCoroutineScope()
    val lists = remember(service) { Loader { service.videoPlaylists() } }
    LaunchedEffect(lists) { lists.refresh() }
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t.addToPlaylist) },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(item.name, color = ChillColors.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t.chooseExisting, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                when (val state = lists.state) {
                    Load.Loading -> Text(t.loading, color = ChillColors.text2)
                    is Load.Failed -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t.loadFailed, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                        TextButton(onClick = { scope.launch { lists.reload() } }) { Text(LocalStrings.current.tryAgain) }
                    }
                    is Load.Ready -> {
                        if (state.value.isEmpty()) Text(t.noPlaylists, color = ChillColors.text2)
                        state.value.forEach { playlist ->
                            TextButton(
                                onClick = { actions.add(playlist, item, onAdded = onDismiss) },
                                enabled = !actions.busy,
                                modifier = Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand),
                            ) {
                                Icon(PlaylistIcons.List, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text(t.newPlaylist, fontWeight = FontWeight.SemiBold)
                NameField(
                    t, name, { name = it }, enabled = !actions.busy, action = t.createAndAdd,
                    onSubmit = { actions.create(name, item) { _, _ -> onDismiss() } },
                )
                NoticeLine(t, actions.notice)
                if (actions.busy) Text(t.working, color = ChillColors.text2, fontSize = 13.sp)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(t.close) } },
    )
}

/**
 * "Shuffle" for a collection page, as on the web: plays its movies and videos in random order.
 * [playQueue] hands the queue to the player.
 */
@Composable
fun CollectionShuffleButton(
    app: AppState,
    collectionId: String,
    query: LibraryQuery,
    playQueue: (PlayQueue) -> Unit,
    modifier: Modifier = Modifier,
) {
    val session = app.session ?: return
    val t = playlistStrings(LocalStrings.current)
    val shuffle = remember(session) { app.collectionShuffle(CollectionPlayback(session)) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(
            onClick = { shuffle.start(collectionId, query) { queue -> app.playQueueIfCurrent(queue, playQueue) } },
            enabled = !shuffle.busy,
            modifier = Modifier.pointerHoverIcon(PointerIcon.Hand),
        ) {
            Icon(PlaylistIcons.Shuffle, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(t.shuffleCollection)
        }
        Spacer(Modifier.width(10.dp))
        NoticeLine(t, shuffle.notice)
    }
}
