@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.chilifin.desktop.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.skiaCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.mpv.PlaybackState
import app.chilifin.desktop.offline.offlineStrings
import app.chilifin.desktop.ui.AppState
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.Strings
import app.chilifin.desktop.ui.components.NetImage
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.playback.PlayerPrefs
import app.chilifin.shared.playback.Segment
import app.chilifin.shared.playback.StreamTrack
import app.chilifin.shared.playback.SubtitleLanguages
import app.chilifin.shared.playback.syncFallback
import app.chilifin.shared.runCatchingCancellable
import app.chilifin.player.NextUpTiming
import app.chilifin.player.PlayerPolicy
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jetbrains.skia.Rect
import java.awt.Point
import java.awt.Toolkit
import java.awt.image.BufferedImage
import kotlin.math.roundToInt

private val hiddenCursor: PointerIcon by lazy {
    PointerIcon(Toolkit.getDefaultToolkit().createCustomCursor(BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), Point(0, 0), "hidden"))
}

private const val HIDE_AFTER_MS = 3000L

private val CONTROLS_BOTTOM_HEIGHT = 100.dp

internal object PlayerControlKeys {
    const val REWIND = "rewind"
    const val PLAY_PAUSE = "play_pause"
    const val FORWARD = "forward"
    const val NEXT = "next"
    const val PREVIOUS = "previous"
    const val SPEED = "speed"
    const val TIME = "time"
    const val MUTE = "mute"
    const val VOLUME = "volume"
    const val FULLSCREEN = "fullscreen"
}

/**
 * Puts the viewer's letter into a hint such as "Mute (M)" or "Back 10 s (← / J)" in place of the
 * default letter [from], so labels stay right after a shortcut was changed.
 */
internal fun relabel(label: String, from: Char, to: Char?): String {
    if (to == null || to.equals(from, ignoreCase = true)) return label
    val f = from.uppercaseChar()
    val t = to.uppercaseChar()
    return label.replace("($f)", "($t)").replace("/ $f)", "/ $t)").replace("/$f", "/$t").replace(", $f/", ", $t/")
}

internal fun speedLabel(value: Double, s: Strings): String =
    value.toString().removeSuffix(".0").replace('.', playerOptionStrings(s.code).decimal) + "×"

fun formatTime(seconds: Double, locale: java.util.Locale = java.util.Locale.ROOT): String {
    val s = seconds.toLong().coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(locale, s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(locale, s / 60, s % 60)
}

internal fun Strings.queuedTitle(item: MediaItem): String =
    if (item.kind == ItemKind.EPISODE) listOfNotNull(item.seriesName, episodeLine(item)).joinToString(" · ") else item.name

private fun Strings.episodeLine(item: MediaItem): String? {
    if (item.kind != ItemKind.EPISODE) return item.productionYear?.toString()
    val se = if (item.parentIndexNumber != null && item.indexNumber != null) seasonEpisode(item.parentIndexNumber!!, item.indexNumber!!) else null
    return listOfNotNull(se, item.name).joinToString(" · ")
}

/**
 * The player page: the video (drawn by Compose from mpv's frames) with controls on top. Controls
 * appear on mouse movement or a key and hide after 3 s while playing; the cursor hides with them.
 */
@Composable
fun PlayerScreen(app: AppState, request: app.chilifin.desktop.ui.PlayRequest, initialVolume: Int, onVolumeChanged: (Int) -> Unit) {
    val s = LocalStrings.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // mpv fails to start when libmpv is missing or an --mpv- option is wrong: show that as an
    // error page instead of letting the exception end the app.
    val created = remember {
        runCatchingCancellable {
            val devicePlayback = app.sessions.settings.playback.normalized()
            val prefs = playerPrefsProvider(
                sessionPrefs = { app.playbackSettings?.current() },
                loadFallback = { PlayerPrefs.effective(emptyMap(), devicePlayback.syncFallback()) },
            )
            PlayerController(
                scope, app.session.takeIf { request.item != null }, app.playerOptions, initialVolume,
                onVolumeChanged, devicePlayback, prefs,
                downloads = app.downloads.takeIf { request.offline },
                journal = app.session?.let { app.downloads.journal(it) },
                afterStreaming = app.downloads::afterStreaming,
                missingDownload = offlineStrings(s).missingFile,
            ) { s.episodeLine(it) }
        }.onFailure { System.err.println("player failed to start: $it") }
    }
    val controller = created.getOrNull()
    if (controller == null) {
        PlayerStartFailed(app, created.exceptionOrNull()?.message ?: "mpv")
        return
    }
    PlayerContent(app, request, controller)
}

@Composable
private fun PlayerStartFailed(app: AppState, message: String) {
    val s = LocalStrings.current
    // Esc closes this page like the player itself.
    DisposableEffect(Unit) {
        app.playerKeys = { e ->
            if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) {
                app.closePlayer()
                true
            } else {
                false
            }
        }
        onDispose { app.playerKeys = null }
    }
    Box(Modifier.fillMaxSize().background(ChillColors.background)) {
        Surface(color = Color(0xE6171A1F), shape = RoundedCornerShape(16.dp), modifier = Modifier.align(Alignment.Center).widthIn(max = 520.dp)) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(s.playbackFailed, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleMedium)
                Text(message, color = ChillColors.text2, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(16.dp))
                Button(onClick = { app.closePlayer() }) { Text(s.back) }
            }
        }
    }
}

@Composable
private fun PlayerContent(app: AppState, request: app.chilifin.desktop.ui.PlayRequest, controller: PlayerController) {
    val s = LocalStrings.current
    DisposableEffect(Unit) {
        app.player = controller
        val session = app.session
        val item = request.item
        if (item != null) controller.play(item, request.startSeconds, choice = request.choice, queue = request.queue) else request.localUrl?.let { controller.playLocal(it) }
        onDispose {
            app.player = null
            app.playerKeys = null
            // Free mpv and report the stop outside the UI; the app scope outlives this page. The
            // pages reload afterwards, so they show the position the server has just saved.
            app.playerShutdown = app.background {
                controller.shutdown()
                app.playbackReported(session)
            }
        }
    }
    val ui by controller.ui.collectAsState()
    // mpv reports a new position with every video frame (30 or 60 times a second). Only the
    // bottom bar shows it, so this page reads the few fields it needs through derived states and
    // is not recomposed for every frame; the bar reads [playback] itself.
    val playback = controller.mpv.state.collectAsState()
    val paused by remember(playback) { derivedStateOf { playback.value.paused } }
    val ended by remember(playback) { derivedStateOf { playback.value.ended } }
    val loaded by remember(playback) { derivedStateOf { playback.value.loaded } }
    val buffering by remember(playback) { derivedStateOf { playback.value.buffering } }
    val frame by controller.frames.collectAsState()
    // Recompose when synced settings arrive (seek seconds, shortcuts in labels).
    app.playbackSettings?.values?.collectAsState()?.value
    val prefs: PlayerPrefs = controller.prefs()
    // A very short episode can end before the server answers the next-episode request.
    val leaveAtEnd = ended && loaded && !ui.loading && ui.error == null && ui.nextResolved &&
        NextUpTiming.atEnd(prefs.nextWhen, prefs.autoplay, ui.nextEpisode != null) == NextUpTiming.LEAVE
    LaunchedEffect(leaveAtEnd) {
        if (leaveAtEnd && app.playRequest === request) app.closePlayer()
    }

    var lastActivity by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var dropdownOpen by remember { mutableStateOf(false) }
    val searchUi by controller.subtitleSearch.ui.collectAsState()
    val menuOpen = dropdownOpen || searchUi.open
    fun clickTime() = System.nanoTime() / 1_000_000L
    fun menuChanged(open: Boolean) {
        dropdownOpen = open
        // A popup can consume the first press of a double click. Its second press must not
        // become a delayed play/pause on the picture behind the popup.
        if (open) controller.clicks.cancel() else controller.clicks.handled(clickTime())
    }
    LaunchedEffect(searchUi.open) {
        if (searchUi.open) controller.clicks.cancel()
    }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(250)
            now = System.currentTimeMillis()
        }
    }
    val busy = ui.loading || buffering
    // Derived: the clock above ticks four times a second, but the page only changes when the
    // controls appear or hide.
    val controlsVisible by remember(playback, menuOpen) {
        derivedStateOf { paused || ended || menuOpen || dragging || ui.error != null || now - lastActivity < HIDE_AFTER_MS }
    }
    fun activity() { lastActivity = System.currentTimeMillis(); now = lastActivity }
    // Compose also sends move events when the layout under a resting pointer changes (the time
    // text every second); only a real change of position counts as activity.
    var lastPointer by remember { mutableStateOf(Offset.Unspecified) }

    // libass does not move explicitly positioned subtitles with sub-pos. Optionally fit the
    // whole video above the controls for these tracks so signs stay aligned with the picture.
    val selectedCodec = ui.plan?.subtitleTracks?.firstOrNull { it.index == ui.subtitleIndex }?.codec
    val reserveSpace = controller.device.reserveAssSpace &&
        (selectedCodec.equals("ass", true) || selectedCodec.equals("ssa", true))
    var overlayHeight by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    val bottomInset = when {
        !reserveSpace -> 0.dp
        overlayHeight > 0.dp -> 120.dp + overlayHeight + 8.dp
        controlsVisible -> CONTROLS_BOTTOM_HEIGHT
        else -> 0.dp
    }
    var videoHeightPx by remember { mutableStateOf(0) }
    val barPx = with(LocalDensity.current) { CONTROLS_BOTTOM_HEIGHT.toPx() }
    LaunchedEffect(controlsVisible, reserveSpace, videoHeightPx) {
        val pos = if (controlsVisible && !reserveSpace && videoHeightPx > 0) (100 - barPx / videoHeightPx * 100).toInt().coerceIn(50, 100) else 100
        controller.mpv.setProperty("sub-pos", pos.toString())
    }

    // Viewer play/pause with the account's skip back on resume (all inputs share it).
    val playPause = remember(controller) { ViewerPlayPause.of(controller) }
    fun perform(action: String) {
        when (action) {
            PlayerAction.TOGGLE -> playPause.toggle()
            PlayerAction.BACK -> controller.seekBack()
            PlayerAction.NEXT_CHAPTER -> controller.nextChapter()
            PlayerAction.PREVIOUS_CHAPTER -> controller.previousChapter()
            PlayerAction.FORWARD -> controller.seekForward()
            PlayerAction.MUTE -> controller.mpv.setMuted(!controller.mpv.state.value.muted)
            PlayerAction.FULLSCREEN -> app.isFullscreen = !app.isFullscreen
            PlayerAction.SKIP -> controller.skipSegment()
            PlayerAction.NEXT -> controller.playNext()
            PlayerAction.PREVIOUS -> controller.playPrevious()
            PlayerAction.LOUDER -> controller.mpv.setVolume(controller.mpv.state.value.volume + 5.0)
            PlayerAction.QUIETER -> controller.mpv.setVolume(controller.mpv.state.value.volume - 5.0)
            PlayerAction.EXIT -> when (PlayerPolicy.exitTarget(menuOpen || (ui.showNext && !ended), app.isFullscreen)) {
                "panel" -> if (!menuOpen) controller.dismissCredits() // menus handle Esc themselves
                "fullscreen" -> app.isFullscreen = false
                else -> app.closePlayer()
            }
        }
    }
    val router = remember { PlayerKeyRouter() }
    // Pending single clicks die with the page, so nothing toggles after the player closed.
    val clickScope = androidx.compose.runtime.rememberCoroutineScope()
    val keyActions = PlayerKeyActions(
        onActivity = { activity(); controller.interaction() },
        onAction = { action ->
            // A click still waiting for a double click must not toggle after a key acted.
            controller.clicks.cancel()
            if (!searchUi.open) perform(action)
        },
        onMinimize = { app.windowState.isMinimized = true },
    )
    app.playerKeys = { e: KeyEvent ->
        router.handle(
            e.type, e.key, keyActions, controller.prefs().shortcuts,
            ctrl = e.isCtrlPressed, alt = e.isAltPressed, meta = e.isMetaPressed, shift = e.isShiftPressed, menuOpen = menuOpen,
        )
    }
    // A key held while the window loses the focus never reports its release.
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(windowFocused) { router.reset() }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .onPointerEvent(PointerEventType.Press, pass = PointerEventPass.Initial) {
                controller.interaction()
                activity()
            }
            .onPointerEvent(PointerEventType.Press, pass = PointerEventPass.Main) { e ->
                // Buttons and sliders consume their press before the event bubbles up to us.
                if (e.changes.any { it.isConsumed }) controller.clicks.cancel()
            }
            .onPointerEvent(PointerEventType.Move) { e ->
                val p = e.changes.firstOrNull()?.position ?: return@onPointerEvent
                if (p != lastPointer) {
                    lastPointer = p
                    activity()
                }
            }
            .pointerHoverIcon(if (controlsVisible) PointerIcon.Default else hiddenCursor),
    ) {
        // Video
        Canvas(
            Modifier.fillMaxSize().padding(bottom = bottomInset)
                .onSizeChanged {
                    controller.renderer.setTargetSize(it.width, it.height)
                    videoHeightPx = it.height
                }
                .onPointerEvent(PointerEventType.Press) { e ->
                    // Only the primary button; right and middle clicks do nothing on the picture.
                    if (!e.buttons.isPrimaryPressed) return@onPointerEvent
                    val time = clickTime()
                    if (menuOpen) {
                        controller.clicks.handled(time)
                        return@onPointerEvent
                    }
                    activity()
                    val click = controller.clicks.click(time)
                    if (click.previousDue) playPause.toggle()
                    when (click.action) {
                        "fullscreen" -> app.isFullscreen = !app.isFullscreen
                        "wait" -> clickScope.launch {
                            delay(controller.clicks.windowMs)
                            if (controller.clicks.due(click.token)) playPause.toggle()
                        }
                    }
                },
        ) {
            @Suppress("UNUSED_EXPRESSION") frame // redraw on every new frame
            val f = controller.renderer.frames.current() ?: return@Canvas
            drawIntoCanvas { canvas ->
                val (data, image) = f.makeImage()
                // Never stretch: a frame from before a resize keeps its shape until the next one.
                val r = fitFrame(f.width, f.height, size.width, size.height)
                canvas.skiaCanvas.drawImageRect(image, Rect.makeXYWH(r.left, r.top, r.width, r.height))
                image.close()
                data.close()
            }
        }

        if (busy && ui.error == null) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(56.dp), color = ChillColors.accent)
        }

        AnimatedVisibility(controlsVisible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                // Top: back, title, tracks
                Row(
                    Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(0.8f to ChillColors.background.copy(alpha = 0.82f), 1f to Color.Transparent))
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { app.closePlayer() }) { Icon(ChillIcons.Back, s.back, tint = Color.White) }
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(ui.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        ui.subtitle?.let { Text(it, color = Color(0xFFCFD5DB), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    val plan = ui.plan
                    if (plan != null && plan.audioTracks.size > 1) {
                        TrackMenu(ChillIcons.Audiotrack, s.audio, plan.audioTracks, ui.audioIndex, allowOff = false, s, onOpen = ::menuChanged) { t ->
                            t?.let(controller::selectAudio)
                        }
                    }
                    val search = controller.subtitleSearch
                    if (plan != null && (plan.subtitleTracks.isNotEmpty() || search.available(plan))) {
                        TrackMenu(
                            ChillIcons.Subtitles, s.subtitles, plan.subtitleTracks, ui.subtitleIndex, allowOff = true, s,
                            onOpen = { open ->
                                menuChanged(open)
                                if (open && search.available(plan)) search.checkPermission()
                            },
                            burned = plan.burnedSubtitle,
                            searchPermission = searchUi.permission.takeIf { search.available(plan) },
                            onSearch = {
                                search.open(plan, SubtitleLanguages.initial(prefs.subtitle, prefs.profileLanguages.subtitle, s.code))
                            },
                            onSelect = controller::selectSubtitle,
                        )
                    }
                    if (plan != null) {
                        PlayerOptionsMenu(controller, ui, playback, s, onOpen = { menuChanged(it); activity() })
                    }
                    if (app.isFullscreen) {
                        BarButton(ChillIcons.Minimize, s.minimize) { app.windowState.isMinimized = true }
                    }
                }
                // Bottom: time bar; below it on the left skip back, play/pause, skip forward,
                // optional next video, playback speed and the time; on the right volume and
                // fullscreen. Nothing sits in the middle of the picture.
                BottomBar(
                    app = app,
                    controller = controller,
                    playback = playback,
                    prefs = prefs,
                    hasNext = ui.nextEpisode != null,
                    hasPrevious = ui.previousEpisode != null,
                    s = s,
                    onPlayPause = { controller.clicks.cancel(); activity(); playPause.toggle() },
                    onNext = { activity(); controller.playNext() },
                    onPrevious = { activity(); controller.playPrevious() },
                    onDrag = { dragging = it; activity() },
                    onMenuOpen = { menuChanged(it); activity() },
                    ui = ui,
                )
                if (app.playerOptions.showStats) {
                    StatsLine(
                        controller.renderer.name,
                        playback,
                        ui.plan?.playMethod?.serialName ?: "local",
                        Modifier.align(Alignment.TopCenter).padding(top = 80.dp).background(Color(0x99000000)).padding(6.dp),
                    )
                }
            }
        }

        // Skip intro and next episode stay visible without the controls. Their place does not
        // change with the controls: moving the mouse to the button shows the controls, and a
        // button that moved away then would leave the click to the seek bar.
        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = 28.dp, bottom = 120.dp)
                .onSizeChanged { overlayHeight = with(density) { it.height.toDp() } },
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val segment = ui.skippable
            var showSkip by remember(segment, ui.item?.id) { mutableStateOf(true) }
            LaunchedEffect(segment, ui.item?.id) {
                if (segment != null) {
                    // The account's button lifetime; afterwards the button only shows with the controls.
                    delay(controller.prefs().intro * 1_000L)
                    showSkip = false
                }
            }
            if (segment != null && (showSkip || controlsVisible)) {
                Button(onClick = { activity(); controller.skipSegment() }, modifier = Modifier.height(48.dp).pointerHoverIcon(PointerIcon.Hand)) {
                    Text(skipLabel(segment, s), fontWeight = FontWeight.SemiBold)
                }
            }
            val next = ui.nextEpisode
            if (ui.showNext && next != null) {
                NextEpisodeCard(app, next, ui.nextCountdown, ui.stillWatching, s, onPlay = { controller.playNext() }, onCancel = controller::cancelAutoNext)
            }
        }

        ui.error?.let { err ->
            Surface(color = Color(0xE6171A1F), shape = RoundedCornerShape(16.dp), modifier = Modifier.align(Alignment.Center).widthIn(max = 520.dp)) {
                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(s.playbackFailed, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleMedium)
                    Text(err, color = ChillColors.text2, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                    Spacer(Modifier.height(16.dp))
                    PlaybackErrorActions(controller, ui, s) { app.closePlayer() }
                }
            }
        }
        SubtitleSearchPanel(controller.subtitleSearch, s)
    }
}

/** Small round icon button of the bottom bar; [overlay] is the seconds inside the arrow. */
@Composable
private fun BarButton(
    icon: ImageVector,
    label: String,
    size: androidx.compose.ui.unit.Dp = 40.dp,
    overlay: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, modifier = modifier.size(size).pointerHoverIcon(PointerIcon.Hand)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = Color.White, modifier = Modifier.size(size * 0.65f))
            if (overlay != null) {
                Text(
                    overlay,
                    color = Color.White,
                    fontSize = 7.sp,
                    lineHeight = 8.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(top = 4.dp).clearAndSetSemantics {},
                )
            }
        }
    }
}

internal fun skipLabel(segment: Segment, s: Strings): String = when (segment.type) {
    MediaSegmentType.RECAP -> s.skipRecap
    MediaSegmentType.OUTRO -> s.skipOutro
    MediaSegmentType.PREVIEW -> s.skipPreview
    MediaSegmentType.COMMERCIAL -> s.skipCommercial
    else -> s.skipIntro
}

/** The `--stats` line; reads [playback] in its own scope, like [BottomBar]. */
@Composable
private fun StatsLine(renderer: String, playback: State<PlaybackState>, method: String, modifier: Modifier) {
    val state = playback.value
    Text(
        "renderer=$renderer hwdec=${state.hwdec.ifEmpty { "no" }} video=${state.videoWidth}x${state.videoHeight} method=$method",
        color = Color.White, fontSize = 12.sp,
        modifier = modifier,
    )
}

/** Reads [playback] here, so a new position recomposes only the bar, not the whole page. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.BottomBar(
    app: AppState,
    controller: PlayerController,
    playback: State<PlaybackState>,
    prefs: PlayerPrefs,
    hasNext: Boolean,
    hasPrevious: Boolean,
    s: Strings,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onDrag: (Boolean) -> Unit,
    onMenuOpen: (Boolean) -> Unit,
    ui: PlayerUi,
) {
    val state = playback.value
    PlayerBottomBar(
        state = state,
        isFullscreen = app.isFullscreen,
        prefs = prefs,
        hasNext = hasNext,
        s = s,
        onSeekTo = controller.mpv::seekTo,
        onSeekBack = controller::seekBack,
        onPlayPause = onPlayPause,
        onSeekForward = controller::seekForward,
        onNext = onNext,
        hasPrevious = hasPrevious,
        onPrevious = onPrevious,
        onSpeedSelected = { controller.mpv.setProperty("speed", it.toString()) },
        onToggleMute = { controller.mpv.setMuted(!state.muted) },
        onVolumeChange = { volume ->
            controller.mpv.setVolume(volume)
            if (state.muted) controller.mpv.setMuted(false)
        },
        onToggleFullscreen = { app.isFullscreen = !app.isFullscreen },
        onDrag = onDrag,
        onMenuOpen = onMenuOpen,
        modifier = Modifier.align(Alignment.BottomCenter),
        chapterMarks = chapterMarks(ui.chapters, state.duration),
        seekPreview = { seconds -> SeekPreview(controller, ui, seconds, s) },
    )
}

@Composable
internal fun PlayerBottomBar(
    state: PlaybackState,
    isFullscreen: Boolean,
    prefs: PlayerPrefs,
    hasNext: Boolean,
    s: Strings,
    onSeekTo: (Double) -> Unit,
    onSeekBack: () -> Unit,
    onPlayPause: () -> Unit,
    onSeekForward: () -> Unit,
    onNext: () -> Unit,
    onSpeedSelected: (Double) -> Unit,
    onToggleMute: () -> Unit,
    onVolumeChange: (Double) -> Unit,
    onToggleFullscreen: () -> Unit,
    onDrag: (Boolean) -> Unit,
    onMenuOpen: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onControlBounds: ((String, androidx.compose.ui.geometry.Rect) -> Unit)? = null,
    hasPrevious: Boolean = false,
    onPrevious: () -> Unit = {},
    /** Chapter starts as fractions of the duration (see [chapterMarks]). */
    chapterMarks: List<Float> = emptyList(),
    /** Bubble over the time bar for a position in seconds while hovering or dragging; null = none. */
    seekPreview: (@Composable (Double) -> Unit)? = null,
) {
    var dragValue by remember { mutableStateOf<Float?>(null) }
    var hoverX by remember { mutableStateOf<Float?>(null) }
    var barWidth by remember { mutableStateOf(0) }
    val duration = state.duration
    val position = state.timePos
    val fraction = if (duration > 0) (position / duration).toFloat().coerceIn(0f, 1f) else 0f
    fun Modifier.track(key: String): Modifier =
        if (onControlBounds == null) this else onGloballyPositioned { onControlBounds(key, it.boundsInRoot()) }

    Column(
        modifier.fillMaxWidth()
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.25f to ChillColors.background.copy(alpha = 0.85f)))
            .padding(start = 16.dp, end = 16.dp, top = 32.dp, bottom = 10.dp),
    ) {
        // The slider itself is unchanged; marks and the preview only sit on top of it and take no input.
        Box(
            Modifier.fillMaxWidth()
                .onSizeChanged { barWidth = it.width }
                .onPointerEvent(PointerEventType.Enter) { e -> hoverX = e.changes.firstOrNull()?.position?.x }
                .onPointerEvent(PointerEventType.Move) { e -> hoverX = e.changes.firstOrNull()?.position?.x }
                .onPointerEvent(PointerEventType.Exit) { hoverX = null },
        ) {
            SlimSlider(
                value = dragValue ?: fraction,
                onValueChange = { dragValue = it; onDrag(true) },
                onValueChangeFinished = {
                    dragValue?.let { if (duration > 0) onSeekTo(it * duration) }
                    dragValue = null
                    onDrag(false)
                },
                label = relabel(relabel(s.position, 'J', prefs.letterFor(PlayerAction.BACK)), 'L', prefs.letterFor(PlayerAction.FORWARD)),
                modifier = Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand),
            )
            ChapterMarks(chapterMarks, Modifier.matchParentSize())
            val padPx = with(LocalDensity.current) { SLIDER_PAD.toPx() }
            val previewFraction = dragValue ?: hoverX?.let { sliderFraction(it, barWidth, padPx) }
            if (seekPreview != null && previewFraction != null && duration > 0) {
                val centerPx = padPx + (barWidth - 2 * padPx).coerceAtLeast(0f) * previewFraction
                val gapPx = with(LocalDensity.current) { 6.dp.roundToPx() }
                // Zero-size anchor: the bubble never changes the bar's layout and stays inside its width.
                Box(
                    Modifier.align(Alignment.TopStart).layout { measurable, _ ->
                        val p = measurable.measure(androidx.compose.ui.unit.Constraints())
                        layout(0, 0) {
                            val x = (centerPx - p.width / 2f).roundToInt().coerceIn(0, (barWidth - p.width).coerceAtLeast(0))
                            p.place(x, -p.height - gapPx)
                        }
                    },
                ) { seekPreview(previewFraction * duration) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            BarButton(
                ChillIcons.Replay,
                relabel(s.rewind(prefs.back), 'J', prefs.letterFor(PlayerAction.BACK)),
                overlay = prefs.back.toString(),
                modifier = Modifier.track(PlayerControlKeys.REWIND),
                onClick = onSeekBack,
            )
            BarButton(
                if (state.paused) ChillIcons.Play else ChillIcons.Pause,
                relabel(if (state.paused) s.play else s.pause, 'K', prefs.letterFor(PlayerAction.TOGGLE)),
                size = 44.dp,
                modifier = Modifier.track(PlayerControlKeys.PLAY_PAUSE),
                onClick = onPlayPause,
            )
            BarButton(
                ChillIcons.Forward,
                relabel(s.forward(prefs.forward), 'L', prefs.letterFor(PlayerAction.FORWARD)),
                overlay = prefs.forward.toString(),
                modifier = Modifier.track(PlayerControlKeys.FORWARD),
                onClick = onSeekForward,
            )
            // Previous and next share the optional slot after Forward, so the transport buttons
            // never move between the first, a middle and the last episode.
            if (hasPrevious) {
                BarButton(
                    ChillIcons.SkipPrevious,
                    relabel(s.previousVideo, 'P', prefs.letterFor(PlayerAction.PREVIOUS)),
                    modifier = Modifier.track(PlayerControlKeys.PREVIOUS),
                    onClick = onPrevious,
                )
            }
            if (hasNext) {
                BarButton(
                    ChillIcons.SkipNext,
                    relabel(s.nextVideo, 'N', prefs.letterFor(PlayerAction.NEXT)),
                    modifier = Modifier.track(PlayerControlKeys.NEXT),
                    onClick = onNext,
                )
            }
            SpeedMenu(
                speed = state.speed,
                s = s,
                onOpen = onMenuOpen,
                onSelect = onSpeedSelected,
                modifier = Modifier.track(PlayerControlKeys.SPEED),
            )
            Spacer(Modifier.width(8.dp))
            val shown = dragValue?.let { it * duration } ?: position
            Text(
                "${formatTime(shown, s.lang.locale)} / ${formatTime(duration, s.lang.locale)}",
                color = Color.White,
                fontSize = 14.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp).track(PlayerControlKeys.TIME),
            )
            BarButton(
                if (state.muted || state.volume <= 0.5) ChillIcons.VolumeOff else ChillIcons.VolumeUp,
                relabel(if (state.muted) s.unmute else s.mute, 'M', prefs.letterFor(PlayerAction.MUTE)),
                modifier = Modifier.track(PlayerControlKeys.MUTE),
                onClick = onToggleMute,
            )
            SlimSlider(
                value = if (state.muted) 0f else (state.volume / 100.0).toFloat().coerceIn(0f, 1f),
                onValueChange = { onVolumeChange(it * 100.0) },
                label = s.volume,
                modifier = Modifier.width(96.dp).pointerHoverIcon(PointerIcon.Hand).track(PlayerControlKeys.VOLUME),
            )
            Spacer(Modifier.width(8.dp))
            BarButton(
                if (isFullscreen) ChillIcons.FullscreenExit else ChillIcons.Fullscreen,
                if (isFullscreen) s.exitFullscreen else relabel(s.fullscreen, 'F', prefs.letterFor(PlayerAction.FULLSCREEN)),
                modifier = Modifier.track(PlayerControlKeys.FULLSCREEN),
                onClick = onToggleFullscreen,
            )
        }
    }
}

@Composable
private fun TrackMenu(
    icon: ImageVector,
    label: String,
    tracks: List<StreamTrack>,
    selected: Int?,
    allowOff: Boolean,
    s: Strings,
    onOpen: (Boolean) -> Unit,
    burned: StreamTrack? = null,
    searchPermission: SubtitlePermission? = null,
    onSearch: () -> Unit = {},
    onSelect: (StreamTrack?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true; onOpen(true) }, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, color = Color.White)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false; onOpen(false) }) {
            val options = playerOptionStrings(s.code)
            if (burned != null) {
                DropdownMenuItem(
                    text = { Text("${options.burnedIn} · ${trackLabel(burned, s)}") },
                    enabled = false,
                    onClick = {},
                )
            }
            if (allowOff) {
                DropdownMenuItem(
                    text = { Text(if (burned != null) options.noExtraSubtitles else s.subtitlesOff) },
                    leadingIcon = { CheckMark(selected == null) },
                    onClick = { open = false; onOpen(false); onSelect(null) },
                )
            }
            tracks.forEach { t ->
                DropdownMenuItem(
                    text = { Text(trackLabel(t, s)) },
                    leadingIcon = { CheckMark(selected == t.index) },
                    onClick = { open = false; onOpen(false); onSelect(t) },
                )
            }
            if (searchPermission != null) {
                val strings = subtitleSearchStrings(s.code)
                val denied = searchPermission == SubtitlePermission.DENIED
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(strings.findSubtitles)
                            if (denied) Text(strings.noPermission, style = MaterialTheme.typography.bodySmall)
                        }
                    },
                    enabled = !denied,
                    onClick = { open = false; onOpen(false); onSearch() },
                )
            }
        }
    }
}

@Composable
private fun SpeedMenu(
    speed: Double,
    s: Strings,
    onOpen: (Boolean) -> Unit,
    onSelect: (Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        TextButton(
            onClick = { open = true; onOpen(true) },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            modifier = Modifier.height(40.dp).widthIn(min = 44.dp).pointerHoverIcon(PointerIcon.Hand).semantics {
                contentDescription = s.playbackSpeed
            },
        ) {
            Text(speedLabel(speed, s), color = Color.White, maxLines = 1, softWrap = false)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false; onOpen(false) }) {
            listOf(0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0).forEach { value ->
                DropdownMenuItem(
                    text = { Text(speedLabel(value, s)) },
                    leadingIcon = { CheckMark(speed == value) },
                    onClick = {
                        open = false
                        onOpen(false)
                        onSelect(value)
                    },
                )
            }
        }
    }
}

@Composable
private fun CheckMark(on: Boolean) {
    Box(Modifier.size(20.dp)) { if (on) Icon(ChillIcons.Check, null, tint = ChillColors.accent) }
}

@Composable
private fun NextEpisodeCard(app: AppState, next: MediaItem, countdown: Int?, asking: Boolean, s: Strings, onPlay: () -> Unit, onCancel: () -> Unit) {
    Surface(color = Color(0xE6171A1F), shape = RoundedCornerShape(14.dp), modifier = Modifier.width(360.dp)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            NetImage(
                app.images?.landscape(next, 320),
                Modifier.width(120.dp).height(68.dp).background(ChillColors.surface2, RoundedCornerShape(8.dp)),
            )
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                val heading = when {
                    asking -> s.stillWatching
                    next.kind != ItemKind.EPISODE -> s.upcomingVideo(countdown)
                    countdown != null -> s.nextEpisodeIn(countdown)
                    else -> s.nextEpisode
                }
                Text(heading, color = ChillColors.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text(s.queuedTitle(next), color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                FilledIconButton(
                    onClick = onPlay, modifier = Modifier.size(44.dp).pointerHoverIcon(PointerIcon.Hand),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = ChillColors.accent, contentColor = ChillColors.onAccent),
                ) { Icon(ChillIcons.SkipNext, s.nextEpisode) }
                if (countdown != null) {
                    IconButton(onClick = onCancel, modifier = Modifier.size(32.dp)) { Icon(ChillIcons.Close, s.cancel, tint = ChillColors.text2, modifier = Modifier.size(18.dp)) }
                }
            }
        }
    }
}
