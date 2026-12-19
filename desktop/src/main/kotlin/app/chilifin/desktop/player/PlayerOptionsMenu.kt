package app.chilifin.desktop.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.mpv.PlaybackState
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.Strings
import app.chilifin.player.QualityLimits
import app.chilifin.shared.browse.PlayQueue
import app.chilifin.shared.playback.Chapter
import app.chilifin.shared.playback.TrickplayTiles
import app.chilifin.shared.playback.indexAt
import app.chilifin.shared.runCatchingCancellable
import kotlin.math.roundToInt

/** Room SlimSlider keeps at both ends for its thumb; marks and the preview use the same. */
internal val SLIDER_PAD = 7.dp

internal enum class OptionsPage { MAIN, QUEUE, CHAPTERS, QUALITY, RESOLUTION, INFO }

/** Keys of the menu entries for layout tests ([OptionsPanel]'s `onEntryBounds`). */
internal object OptionEntryKeys {
    const val QUEUE = "queue"
    const val CHAPTERS = "chapters"
    const val FIT = "fit"
    const val FILL = "fill"
    const val OFFSET = "offset"
    const val EARLIER_SECOND = "earlier-1"
    const val EARLIER = "earlier-0.1"
    const val LATER = "later-0.1"
    const val LATER_SECOND = "later-1"
    const val RESET = "reset"
    const val INFO = "info"
    const val BACK = "back"
    const val PREVIOUS_CHAPTER = "previous-chapter"
    const val NEXT_CHAPTER = "next-chapter"
    const val QUALITY = "quality"
    const val RESOLUTION = "resolution"
    fun chapter(i: Int) = "chapter-$i"
    fun quality(i: Int) = "quality-$i"
    fun resolution(i: Int) = "resolution-$i"
    fun info(i: Int) = "info-$i"
}

/**
 * The options button of the player's top bar and its menu: chapters with jumps, fit or fill,
 * subtitle offset and the media info, each only when it works for this playback. The menu is a
 * focusable popup: the first entry gets the focus, arrows and Tab move, Esc closes it, and on a
 * sub page Esc or Backspace goes back to the main page first.
 */
@Composable
internal fun PlayerOptionsMenu(
    controller: PlayerController,
    ui: PlayerUi,
    playback: State<PlaybackState>,
    s: Strings,
    onOpen: (Boolean) -> Unit,
) {
    val o = playerOptionStrings(s.code)
    val available by remember(ui, playback) { derivedStateOf { optionsAvailability(ui, playback.value) } }
    var open by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf(OptionsPage.MAIN) }
    val fill by controller.fill.collectAsState()
    val maxBitrate by controller.maxBitrate.collectAsState()
    val maxHeight by controller.maxHeight.collectAsState()
    val first = remember { FocusRequester() }
    val openNow by rememberUpdatedState(open)
    val report by rememberUpdatedState(onOpen)
    // The button can disappear while the menu is open (playback error, page closing); the player
    // must not think a menu is still open then, or Esc would stop closing the player.
    DisposableEffect(Unit) { onDispose { if (openNow) report(false) } }
    var lastTitle by remember { mutableStateOf(ui.item?.id) }
    var lastQueueIndex by remember { mutableStateOf(ui.queue?.index) }
    LaunchedEffect(ui.item?.id, ui.queue?.index) {
        val moved = ui.item?.id != lastTitle || (lastQueueIndex != null && ui.queue?.index != lastQueueIndex)
        lastTitle = ui.item?.id
        lastQueueIndex = ui.queue?.index
        if (moved) page = OptionsPage.MAIN
    }
    LaunchedEffect(open, page) {
        if (open) {
            withFrameNanos { }
            runCatchingCancellable { first.requestFocus() }
        }
    }
    if (!available.any && !open) return
    fun close() {
        open = false
        page = OptionsPage.MAIN
        onOpen(false)
    }
    Box {
        IconButton(
            onClick = { open = true; page = OptionsPage.MAIN; onOpen(true) },
            modifier = Modifier.size(40.dp).pointerHoverIcon(PointerIcon.Hand),
        ) {
            Icon(ChillIcons.Tune, o.options, tint = Color.White, modifier = Modifier.size(24.dp))
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = ::close,
            modifier = Modifier.widthIn(min = 260.dp, max = 380.dp).onPreviewKeyEvent { e ->
                val back = e.key == Key.Escape || e.key == Key.Backspace
                if (page != OptionsPage.MAIN && back && e.type == KeyEventType.KeyDown) {
                    page = OptionsPage.MAIN
                    true
                } else {
                    false
                }
            },
        ) {
            val state = playback.value
            OptionsPanel(
                page = page,
                available = available,
                chapters = ui.chapters,
                currentChapter = ui.chapters.indexAt(state.timePos),
                fill = fill,
                subtitleDelay = ui.subtitleDelay,
                infoLines = { ui.plan?.let { mediaInfoLines(it, state, ui.audioIndex, ui.subtitleIndex, s, o, maxBitrate, maxHeight) }.orEmpty() },
                s = s,
                o = o,
                firstFocus = first,
                onPage = { page = it },
                onChapter = { controller.seekToChapter(it); close() },
                onPreviousChapter = { controller.previousChapter() },
                onNextChapter = { controller.nextChapter() },
                onFill = controller::setFill,
                onShift = controller::shiftSubtitles,
                onResetOffset = { controller.setSubtitleDelay(0.0) },
                maxBitrate = maxBitrate,
                onQuality = { controller.setMaxBitrate(it); close() },
                maxHeight = maxHeight,
                onResolution = { controller.setMaxHeight(it); close() },
                queue = ui.queue,
                onQueueEntry = { shown, index -> controller.pickFromQueue(shown, index); close() },
            )
        }
    }
}

/**
 * The menu's content, separate from the popup so it can be laid out in tests. [infoLines] is only
 * evaluated on the info page.
 */
@Composable
internal fun ColumnScope.OptionsPanel(
    page: OptionsPage,
    available: OptionsAvailability,
    chapters: List<Chapter>,
    currentChapter: Int,
    fill: Boolean,
    subtitleDelay: Double,
    infoLines: () -> List<InfoLine>,
    s: Strings,
    o: PlayerOptionStrings,
    firstFocus: FocusRequester,
    onPage: (OptionsPage) -> Unit,
    onChapter: (Chapter) -> Unit,
    onPreviousChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onFill: (Boolean) -> Unit,
    onShift: (Double) -> Unit,
    onResetOffset: () -> Unit,
    maxBitrate: Int? = null,
    onQuality: (Int?) -> Unit = {},
    maxHeight: Int = QualityLimits.NO_LIMIT,
    onResolution: (Int) -> Unit = {},
    queue: PlayQueue? = null,
    onQueueEntry: (PlayQueue, Int) -> Unit = { _, _ -> },
    onEntryBounds: ((String, Rect) -> Unit)? = null,
) {
    var focusGiven = false
    fun Modifier.entry(key: String, focusable: Boolean = true): Modifier {
        var m = this
        if (focusable && !focusGiven) {
            focusGiven = true
            m = m.focusRequester(firstFocus)
        }
        return if (onEntryBounds == null) m else m.onGloballyPositioned { onEntryBounds(key, it.boundsInRoot()) }
    }
    val visibleQueue = queue?.takeIf { it.isSelectable() }
    when (page) {
        OptionsPage.QUEUE -> {
            val heading = visibleQueue?.let { queueTitle(it, s, o) } ?: s.queue
            BackEntry(heading, s, Modifier.entry(OptionEntryKeys.BACK)) { onPage(OptionsPage.MAIN) }
            // Give the lazy list a finite viewport inside the menu, even for thousands of items.
            if (visibleQueue != null) {
                val rows = rememberLazyListState((visibleQueue.index - 2).coerceAtLeast(0))
                LazyColumn(
                    modifier = Modifier.width(352.dp).height((minOf(visibleQueue.size, 5) * 52).dp),
                    state = rows,
                ) {
                    items(visibleQueue.size) { i ->
                        DropdownMenuItem(
                            text = {
                                Text(queueEntryLabel(visibleQueue, i, s), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            },
                            trailingIcon = { Check(i == visibleQueue.index) },
                            onClick = { onQueueEntry(visibleQueue, i) },
                            modifier = Modifier.height(52.dp).entry("queue-$i", focusable = false),
                        )
                    }
                }
            }
        }
        OptionsPage.MAIN -> {
            if (visibleQueue != null) {
                DropdownMenuItem(
                    text = { Text(queueTitle(visibleQueue, s, o)) },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${visibleQueue.index + 1} / ${visibleQueue.size}", color = ChillColors.text2, fontSize = 13.sp)
                            Icon(ChillIcons.ChevronRight, null, tint = ChillColors.text2)
                        }
                    },
                    onClick = { onPage(OptionsPage.QUEUE) },
                    modifier = Modifier.entry(OptionEntryKeys.QUEUE),
                )
            }
            if (available.chapters) {
                DropdownMenuItem(
                    text = { Text(o.chapters) },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(chapters.size.toString(), color = ChillColors.text2, fontSize = 13.sp)
                            Icon(ChillIcons.ChevronRight, null, tint = ChillColors.text2)
                        }
                    },
                    onClick = { onPage(OptionsPage.CHAPTERS) },
                    modifier = Modifier.entry(OptionEntryKeys.CHAPTERS),
                )
            }
            if (available.quality) {
                DropdownMenuItem(
                    text = { Text(o.quality) },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(qualityLabel(maxBitrate, o), color = ChillColors.text2, fontSize = 13.sp)
                            Icon(ChillIcons.ChevronRight, null, tint = ChillColors.text2)
                        }
                    },
                    onClick = { onPage(OptionsPage.QUALITY) },
                    modifier = Modifier.entry(OptionEntryKeys.QUALITY),
                )
                DropdownMenuItem(
                    text = { Text(o.resolution) },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(resolutionLabel(maxHeight, o), color = ChillColors.text2, fontSize = 13.sp)
                            Icon(ChillIcons.ChevronRight, null, tint = ChillColors.text2)
                        }
                    },
                    onClick = { onPage(OptionsPage.RESOLUTION) },
                    modifier = Modifier.entry(OptionEntryKeys.RESOLUTION),
                )
            }
            if (available.picture) {
                SectionLabel(o.picture)
                DropdownMenuItem(
                    text = { Text(o.fit) },
                    leadingIcon = { Check(!fill) },
                    onClick = { onFill(false) },
                    modifier = Modifier.entry(OptionEntryKeys.FIT),
                )
                DropdownMenuItem(
                    text = { Text(o.fill) },
                    leadingIcon = { Check(fill) },
                    onClick = { onFill(true) },
                    modifier = Modifier.entry(OptionEntryKeys.FILL),
                )
            }
            if (available.subtitleOffset) {
                SectionLabel(o.subtitleOffset, offsetLabel(subtitleDelay, o.decimal), Modifier.entry(OptionEntryKeys.OFFSET, focusable = false))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for ((key, step) in listOf(
                        OptionEntryKeys.EARLIER_SECOND to -1.0,
                        OptionEntryKeys.EARLIER to -0.1,
                        OptionEntryKeys.LATER to 0.1,
                        OptionEntryKeys.LATER_SECOND to 1.0,
                    )) {
                        val amount = stepLabel(kotlin.math.abs(step), o.decimal)
                        val description = if (step < 0) o.offsetEarlier(amount) else o.offsetLater(amount)
                        TextButton(
                            onClick = { onShift(step) },
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.weight(1f).height(48.dp).entry(key).semantics { contentDescription = description },
                        ) {
                            Text((if (step < 0) "−" else "+") + amount, color = Color.White, fontSize = 13.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }
                DropdownMenuItem(
                    text = { Text(o.resetOffset) },
                    enabled = subtitleDelay != 0.0,
                    onClick = onResetOffset,
                    modifier = Modifier.entry(OptionEntryKeys.RESET, focusable = subtitleDelay != 0.0),
                )
            }
            if (available.mediaInfo) {
                if (visibleQueue != null || available.chapters || available.quality || available.picture || available.subtitleOffset) HorizontalDivider(color = ChillColors.line)
                DropdownMenuItem(
                    text = { Text(o.mediaInfo) },
                    trailingIcon = { Icon(ChillIcons.ChevronRight, null, tint = ChillColors.text2) },
                    onClick = { onPage(OptionsPage.INFO) },
                    modifier = Modifier.entry(OptionEntryKeys.INFO),
                )
            }
        }
        OptionsPage.CHAPTERS -> {
            BackEntry(o.chapters, s, Modifier.entry(OptionEntryKeys.BACK)) { onPage(OptionsPage.MAIN) }
            DropdownMenuItem(
                text = { Text(o.previousChapter) },
                leadingIcon = { Icon(ChillIcons.SkipPrevious, null, tint = Color.White, modifier = Modifier.size(20.dp)) },
                onClick = onPreviousChapter,
                modifier = Modifier.entry(OptionEntryKeys.PREVIOUS_CHAPTER),
            )
            DropdownMenuItem(
                text = { Text(o.nextChapter) },
                leadingIcon = { Icon(ChillIcons.SkipNext, null, tint = Color.White, modifier = Modifier.size(20.dp)) },
                onClick = onNextChapter,
                enabled = currentChapter < chapters.lastIndex,
                modifier = Modifier.entry(OptionEntryKeys.NEXT_CHAPTER, focusable = currentChapter < chapters.lastIndex),
            )
            HorizontalDivider(color = ChillColors.line)
            chapters.forEachIndexed { i, chapter ->
                DropdownMenuItem(
                    text = { Text(chapterTitle(chapters, i, o), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Check(i == currentChapter) },
                    trailingIcon = { Text(formatTime(chapter.startSeconds, s.lang.locale), color = ChillColors.text2, fontSize = 13.sp) },
                    onClick = { onChapter(chapter) },
                    modifier = Modifier.entry(OptionEntryKeys.chapter(i)),
                )
            }
        }
        OptionsPage.QUALITY -> {
            BackEntry(o.quality, s, Modifier.entry(OptionEntryKeys.BACK)) { onPage(OptionsPage.MAIN) }
            qualityChoices.forEachIndexed { i, limit ->
                DropdownMenuItem(
                    text = { Text(qualityLabel(limit, o)) },
                    leadingIcon = { Check(limit == maxBitrate) },
                    onClick = { onQuality(limit) },
                    modifier = Modifier.entry(OptionEntryKeys.quality(i)),
                )
            }
        }
        OptionsPage.RESOLUTION -> {
            BackEntry(o.resolution, s, Modifier.entry(OptionEntryKeys.BACK)) { onPage(OptionsPage.MAIN) }
            QualityLimits.resolutions.forEachIndexed { i, limit ->
                DropdownMenuItem(
                    text = { Text(resolutionLabel(limit, o)) },
                    leadingIcon = { Check(limit == maxHeight) },
                    onClick = { onResolution(limit) },
                    modifier = Modifier.entry(OptionEntryKeys.resolution(i)),
                )
            }
        }
        OptionsPage.INFO -> {
            BackEntry(o.mediaInfo, s, Modifier.entry(OptionEntryKeys.BACK)) { onPage(OptionsPage.MAIN) }
            infoLines().forEachIndexed { i, line ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).entry(OptionEntryKeys.info(i), focusable = false)) {
                    Text(line.label, color = ChillColors.text2, fontSize = 12.sp)
                    Text(line.value, color = Color.White, fontSize = 14.sp)
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun BackEntry(title: String, s: Strings, modifier: Modifier, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(title, fontWeight = FontWeight.SemiBold) },
        leadingIcon = { Icon(ChillIcons.ChevronLeft, s.back, tint = Color.White) },
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
private fun SectionLabel(text: String, value: String? = null, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = ChillColors.text2, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (value != null) Text(value, color = Color.White, fontSize = 13.sp)
    }
}

@Composable
private fun Check(on: Boolean) {
    Box(Modifier.size(20.dp)) { if (on) Icon(ChillIcons.Check, null, tint = ChillColors.accent) }
}

/** Short ticks on the time bar where chapters start; drawn over the slider, never taking clicks. */
@Composable
internal fun ChapterMarks(marks: List<Float>, modifier: Modifier = Modifier) {
    if (marks.isEmpty()) return
    Canvas(modifier) {
        val pad = SLIDER_PAD.toPx()
        val w = size.width - 2 * pad
        if (w <= 0f) return@Canvas
        val y = size.height / 2
        val half = 4.dp.toPx()
        val stroke = 2.dp.toPx()
        for (f in marks) {
            val x = pad + w * f
            drawLine(Color.White.copy(alpha = 0.75f), Offset(x, y - half), Offset(x, y + half), strokeWidth = stroke)
        }
    }
}

/**
 * The bubble over the time bar while the pointer is over it or drags it: the trickplay thumbnail
 * if the server has one, the time and the chapter there.
 */
@Composable
internal fun SeekPreview(controller: PlayerController, ui: PlayerUi, seconds: Double, s: Strings) {
    val o = playerOptionStrings(s.code)
    val tiles = ui.trickplay
    val chapter = chapterAt(ui.chapters, seconds, o)
    if (tiles == null && chapter == null) return
    Surface(color = Color(0xE6171A1F), shape = RoundedCornerShape(8.dp)) {
        Column(Modifier.padding(6.dp).widthIn(max = 220.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (tiles != null) TrickplayThumb(controller, ui.item?.id, tiles, seconds)
            Text(formatTime(seconds, s.lang.locale), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
            if (chapter != null) {
                Text(chapter, color = ChillColors.text2, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * One trickplay thumbnail cut out of its sheet, at its own aspect ratio. A sheet that is still
 * loading shows an empty box instead of a thumbnail of another position.
 */
@Composable
private fun TrickplayThumb(controller: PlayerController, itemId: String?, tiles: TrickplayTiles, seconds: Double) {
    val tile = tiles.tileAt(seconds) ?: return
    var loaded by remember(itemId, tiles) { mutableStateOf<Pair<Int, ImageBitmap>?>(null) }
    LaunchedEffect(itemId, tiles, tile.sheet) {
        if (loaded?.first == tile.sheet) return@LaunchedEffect
        controller.trickplaySheet(tiles, tile.sheet)?.let { loaded = tile.sheet to it }
    }
    Canvas(
        Modifier.width(200.dp).aspectRatio(tiles.width.toFloat() / tiles.height)
            .background(ChillColors.surface2, RoundedCornerShape(4.dp)),
    ) {
        val (sheet, image) = loaded ?: return@Canvas
        if (sheet != tile.sheet || tile.x + tiles.width > image.width || tile.y + tiles.height > image.height) return@Canvas
        drawImage(
            image,
            srcOffset = IntOffset(tile.x, tile.y),
            srcSize = IntSize(tiles.width, tiles.height),
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
        )
    }
}
