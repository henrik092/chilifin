package app.chilifin.desktop.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.Strings
import app.chilifin.shared.playback.RemoteSubtitle
import app.chilifin.shared.playback.SubtitleLanguages
import app.chilifin.shared.runCatchingCancellable

/** Keys of the panel's parts for layout tests ([SubtitleSearchCard]'s `onEntryBounds`). */
internal object SubtitleSearchKeys {
    const val CARD = "card"
    const val SEARCH = "search"
    const val DOWNLOAD = "download"
    fun result(i: Int) = "result-$i"
}

/** What the panel can ask the search to do; separate so the panel can be laid out in tests. */
internal data class SubtitleSearchActions(
    val onClose: () -> Unit,
    val onRetryPermission: () -> Unit,
    val onLanguage: (String) -> Unit,
    val onSearch: () -> Unit,
    val onSelect: (String) -> Unit,
    val onDownload: () -> Unit,
) {
    companion object {
        fun of(search: SubtitleSearch) = SubtitleSearchActions(
            onClose = search::close,
            onRetryPermission = search::checkPermission,
            onLanguage = search::setLanguage,
            onSearch = search::search,
            onSelect = search::select,
            onDownload = search::download,
        )
    }
}

/**
 * The subtitle search over the player while [SubtitleSearch.ui] is open. Place it last in the
 * player's full-size Box, so it lies above the video and the controls. Esc or Backspace closes
 * it (an open language list closes first), a click beside the card too. The player must treat
 * the panel as an open menu, so Esc, arrows, Space and Enter reach the panel instead of the player.
 */
@Composable
internal fun SubtitleSearchPanel(search: SubtitleSearch, s: Strings) {
    val ui by search.ui.collectAsState()
    if (!ui.open) return
    SubtitleSearchCard(ui, s, remember(search) { SubtitleSearchActions.of(search) })
}

@Composable
internal fun SubtitleSearchCard(
    ui: SubtitleSearchUi,
    s: Strings,
    actions: SubtitleSearchActions,
    onEntryBounds: ((String, Rect) -> Unit)? = null,
) {
    val t = subtitleSearchStrings(s.code)
    fun Modifier.report(key: String): Modifier =
        if (onEntryBounds == null) this else onGloballyPositioned { onEntryBounds(key, it.boundsInRoot()) }
    val focus = LocalFocusManager.current
    val searchButton = remember { FocusRequester() }
    val firstResult = remember { FocusRequester() }
    val closeButton = remember { FocusRequester() }
    val scroll = rememberScrollState()
    val allowed = ui.permission == SubtitlePermission.ALLOWED
    val hasResults = ui.phase == SubtitleSearchPhase.RESULTS && ui.results.isNotEmpty()
    val chosenResult = remember { FocusRequester() }
    val hasChosen = hasResults && ui.results.any { it.id == ui.selectedId }
    // Something in the panel always has the focus, so Esc and the arrows keep working. It follows
    // the step: Search, then the chosen or first result, Close while busy or once it is done.
    // Buttons that turn disabled lose the focus, which is why busy phases move it to Close.
    LaunchedEffect(allowed, ui.phase, hasResults, ui.language) {
        withFrameNanos { }
        val target = when {
            !allowed || ui.phase == SubtitleSearchPhase.DONE || ui.phase == SubtitleSearchPhase.DOWNLOADING ||
                ui.phase == SubtitleSearchPhase.SEARCHING -> closeButton
            hasResults && hasChosen -> chosenResult
            hasResults -> firstResult
            else -> searchButton
        }
        runCatchingCancellable { target.requestFocus() }
    }
    Box(
        Modifier.fillMaxSize()
            .background(Color(0x99000000))
            .pointerInput(Unit) { detectTapGestures(onTap = { actions.onClose() }) }
            .onPreviewKeyEvent { e ->
                val back = e.key == Key.Escape || e.key == Key.Backspace
                if (back && e.type == KeyEventType.KeyDown) actions.onClose()
                back
            }
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionDown -> focus.moveFocus(FocusDirection.Down)
                    Key.DirectionUp -> focus.moveFocus(FocusDirection.Up)
                    Key.DirectionLeft -> focus.moveFocus(FocusDirection.Left)
                    Key.DirectionRight -> focus.moveFocus(FocusDirection.Right)
                    else -> false
                }
            },
    ) {
        // A plain Box (not BoxWithConstraints): its content is composed at once, so the first focus
        // request finds its target. The window bounds the card's height; the body scrolls.
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            Surface(
                color = ChillColors.surface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().report(SubtitleSearchKeys.CARD)
                    // Clicks on the card must not reach the scrim, which closes the panel.
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
                Column {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(ChillIcons.Subtitles, null, tint = ChillColors.text2, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(t.findSubtitles, color = ChillColors.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        IconButton(
                            onClick = actions.onClose,
                            modifier = Modifier.focusRequester(closeButton).pointerHoverIcon(PointerIcon.Hand),
                        ) { Icon(ChillIcons.Close, t.close, tint = Color.White) }
                    }
                    HorizontalDivider(color = ChillColors.line)
                    Column(
                        Modifier.weight(1f, fill = false).verticalScroll(scroll).padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        when (ui.permission) {
                            SubtitlePermission.UNKNOWN, SubtitlePermission.CHECKING -> Busy(t.checkingPermission)
                            SubtitlePermission.DENIED -> Note(t.noPermission)
                            SubtitlePermission.FAILED -> {
                                Note(t.permissionFailed, error = true)
                                OutlinedButton(onClick = actions.onRetryPermission) { Text(t.retry) }
                            }
                            SubtitlePermission.ALLOWED -> {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    LanguagePicker(ui, s, t, actions.onLanguage, Modifier.weight(1f))
                                    Button(
                                        onClick = actions.onSearch,
                                        enabled = ui.canSearch,
                                        modifier = Modifier.focusRequester(searchButton).pointerHoverIcon(PointerIcon.Hand).report(SubtitleSearchKeys.SEARCH),
                                    ) {
                                        Icon(ChillIcons.Search, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(t.search)
                                    }
                                }
                                when (ui.phase) {
                                    SubtitleSearchPhase.SEARCHING -> Busy(t.searching)
                                    SubtitleSearchPhase.RESULTS, SubtitleSearchPhase.DOWNLOADING ->
                                        if (ui.results.isEmpty()) Note(t.noResults)
                                    SubtitleSearchPhase.DONE -> ui.added?.let { Note(t.added(trackLabel(it, s))) }
                                    SubtitleSearchPhase.IDLE -> Unit
                                }
                                problemText(ui.problem, t)?.let { Note(it, error = true) }
                                ui.results.forEachIndexed { i, r ->
                                    ResultRow(
                                        r, selected = r.id == ui.selectedId, enabled = ui.phase == SubtitleSearchPhase.RESULTS, t = t,
                                        modifier = Modifier
                                            .then(if (i == 0) Modifier.focusRequester(firstResult) else Modifier)
                                            .then(if (r.id == ui.selectedId) Modifier.focusRequester(chosenResult) else Modifier)
                                            .report(SubtitleSearchKeys.result(i)),
                                        onSelect = { actions.onSelect(r.id) },
                                    )
                                }
                            }
                        }
                    }
                    if (allowed && (ui.results.isNotEmpty() || ui.phase == SubtitleSearchPhase.DOWNLOADING)) {
                        HorizontalDivider(color = ChillColors.line)
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                if (ui.phase == SubtitleSearchPhase.DOWNLOADING) Busy(t.downloading) else if (ui.selectedId == null) Note(t.chooseHint)
                            }
                            Spacer(Modifier.width(10.dp))
                            Button(
                                onClick = actions.onDownload,
                                enabled = ui.canDownload,
                                modifier = Modifier.pointerHoverIcon(PointerIcon.Hand).report(SubtitleSearchKeys.DOWNLOAD),
                            ) { Text(t.download) }
                        }
                    }
                }
            }
        }
    }
}

internal fun problemText(problem: SubtitleSearchProblem?, t: SubtitleSearchStrings): String? = when (problem) {
    null -> null
    SubtitleSearchProblem.PERMISSION_FAILED -> null // shown with its retry button
    SubtitleSearchProblem.SEARCH_FAILED -> t.searchFailed
    SubtitleSearchProblem.DOWNLOAD_FAILED -> t.downloadFailed
    SubtitleSearchProblem.NOT_VISIBLE -> t.notVisible
    SubtitleSearchProblem.TITLE_CHANGED -> t.titleChanged
}

@Composable
private fun LanguagePicker(ui: SubtitleSearchUi, s: Strings, t: SubtitleSearchStrings, onLanguage: (String) -> Unit, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    val current = remember { FocusRequester() }
    val enabled = ui.phase != SubtitleSearchPhase.DOWNLOADING
    LaunchedEffect(open) {
        if (open) {
            withFrameNanos { }
            runCatchingCancellable { current.requestFocus() }
        }
    }
    Box(modifier) {
        OutlinedButton(
            onClick = { open = true },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand).semantics { contentDescription = t.language },
        ) {
            Text(
                "${t.language}: ${languageName(ui.language, s.code) ?: ui.language}",
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            Icon(ChillIcons.ChevronRight, null, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SubtitleLanguages.choices(ui.language).forEach { code ->
                DropdownMenuItem(
                    text = { Text(languageName(code, s.code) ?: code) },
                    leadingIcon = {
                        Box(Modifier.size(20.dp)) { if (code == ui.language) Icon(ChillIcons.Check, null, tint = ChillColors.accent) }
                    },
                    onClick = { open = false; onLanguage(code) },
                    modifier = if (code == ui.language) Modifier.focusRequester(current) else Modifier,
                )
            }
        }
    }
}

@Composable
private fun ResultRow(
    r: RemoteSubtitle,
    selected: Boolean,
    enabled: Boolean,
    t: SubtitleSearchStrings,
    modifier: Modifier,
    onSelect: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier.fillMaxWidth().clip(shape)
            .background(if (selected) ChillColors.accent.copy(alpha = 0.18f) else ChillColors.surface2)
            .border(2.dp, if (focused) ChillColors.accent else Color.Transparent, shape)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, interactionSource = interaction, indication = null, onClick = onSelect)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(r.name ?: r.id, color = ChillColors.text, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val details = resultDetails(r, t)
            if (details.isNotEmpty()) Text(details, color = ChillColors.text2, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val badges = resultBadges(r, t)
            if (badges.isNotEmpty()) Text(badges.joinToString(" · "), color = ChillColors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Busy(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(18.dp), color = ChillColors.accent, strokeWidth = 2.dp)
        Spacer(Modifier.width(10.dp))
        Text(text, color = ChillColors.text2, fontSize = 13.sp)
    }
}

@Composable
private fun Note(text: String, error: Boolean = false) {
    Text(text, color = if (error) MaterialTheme.colorScheme.error else ChillColors.text2, fontSize = 13.sp)
}
