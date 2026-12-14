@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.chilifin.desktop.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.mpv.PlaybackState
import app.chilifin.desktop.ui.AppState
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.ChillIcons
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.desktop.ui.Strings
import app.chilifin.desktop.ui.components.NetImage
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.playback.StreamTrack
import app.chilifin.shared.runCatchingCancellable
import kotlinx.coroutines.delay
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jetbrains.skia.Rect
import java.awt.Point
import java.awt.Toolkit
import java.awt.image.BufferedImage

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
    const val SPEED = "speed"
    const val TIME = "time"
    const val MUTE = "mute"
    const val VOLUME = "volume"
    const val FULLSCREEN = "fullscreen"
}

internal data class PlayerKeyActions(
    val onActivity: () -> Unit,
    val onTogglePause: () -> Unit,
    val onSeekBack: () -> Unit,
    val onSeekForward: () -> Unit,
    val onVolumeDelta: (Double) -> Unit,
    val onToggleMute: () -> Unit,
    val onMinimize: () -> Unit,
    val onToggleFullscreen: () -> Unit,
    val onPlayNext: () -> Unit,
    val onSkipSegment: () -> Unit,
    val onBack: () -> Unit,
)

internal fun handlePlayerKey(
    type: KeyEventType,
    key: Key,
    actions: PlayerKeyActions,
    ctrlPressed: Boolean = false,
): Boolean {
    if (type != KeyEventType.KeyDown) return false
    actions.onActivity()
    return when (key) {
        Key.Spacebar, Key.K, Key.MediaPlayPause -> { actions.onTogglePause(); true }
        Key.DirectionLeft, Key.J -> { actions.onSeekBack(); true }
        Key.DirectionRight, Key.L -> { actions.onSeekForward(); true }
        Key.DirectionUp -> { actions.onVolumeDelta(5.0); true }
        Key.DirectionDown -> { actions.onVolumeDelta(-5.0); true }
        Key.M -> {
            if (ctrlPressed) actions.onMinimize() else actions.onToggleMute()
            true
        }
        Key.F -> { actions.onToggleFullscreen(); true }
        Key.N -> { actions.onPlayNext(); true }
        Key.S -> { actions.onSkipSegment(); true }
        Key.Escape, Key.Backspace -> { actions.onBack(); true }
        else -> false
    }
}

internal fun speedLabel(value: Double, s: Strings): String =
    value.toString().removeSuffix(".0").let { if (s.code == "de") it.replace('.', ',') else it } + "×"

fun formatTime(seconds: Double): String {
    val s = seconds.toLong().coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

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
            PlayerController(
                scope, app.session.takeIf { request.item != null }, app.playerOptions, initialVolume,
                onVolumeChanged, app.sessions.settings.playback.normalized(),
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
        val item = request.item
        if (item != null) controller.play(item, request.startSeconds) else request.localUrl?.let { controller.playLocal(it) }
        onDispose {
            app.player = null
            app.playerKeys = null
            // Free mpv and report the stop outside the UI; the app scope outlives this page. The
            // pages reload afterwards, so they show the position the server has just saved.
            app.playerShutdown = app.background {
                controller.shutdown()
                app.playbackReported()
            }
        }
    }
    val ui by controller.ui.collectAsState()
    // mpv reports a new position with every video frame (30 or 60 times a second). Only the
    // bottom bar shows it, so this page reads the few fields it needs through derived states and
    // is not recomposed for every frame; the bar reads [playback] itself.
    val playback = controller.mpv.state.collectAsState()
    val paused by remember(playback) { derivedStateOf { playback.value.paused } }
    val buffering by remember(playback) { derivedStateOf { playback.value.buffering } }
    val frame by controller.frames.collectAsState()

    var lastActivity by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var menuOpen by remember { mutableStateOf(false) }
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
    val controlsVisible by remember {
        derivedStateOf { paused || menuOpen || dragging || ui.error != null || now - lastActivity < HIDE_AFTER_MS }
    }
    fun activity() { lastActivity = System.currentTimeMillis(); now = lastActivity }
    // Compose also sends move events when the layout under a resting pointer changes (the time
    // text every second); only a real change of position counts as activity.
    var lastPointer by remember { mutableStateOf(Offset.Unspecified) }

    // libass does not move explicitly positioned subtitles with sub-pos. Optionally fit the
    // whole video above the controls for these tracks so signs stay aligned with the picture.
    val selectedCodec = ui.plan?.subtitleTracks?.firstOrNull { it.index == ui.subtitleIndex }?.codec
    val reserveSpace = controller.settings.reserveAssSpace &&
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

    val keyActions = PlayerKeyActions(
        onActivity = { activity(); controller.interaction() },
        onTogglePause = controller.mpv::togglePause,
        onSeekBack = controller::seekBack,
        onSeekForward = controller::seekForward,
        onVolumeDelta = { delta -> controller.mpv.setVolume(controller.mpv.state.value.volume + delta) },
        onToggleMute = { controller.mpv.setMuted(!controller.mpv.state.value.muted) },
        onMinimize = { app.windowState.isMinimized = true },
        onToggleFullscreen = { app.isFullscreen = !app.isFullscreen },
        onPlayNext = { controller.playNext() },
        onSkipSegment = controller::skipSegment,
        onBack = { if (app.isFullscreen) app.isFullscreen = false else app.closePlayer() },
    )
    app.playerKeys = { e: KeyEvent -> handlePlayerKey(e.type, e.key, keyActions, e.isCtrlPressed) }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .onPointerEvent(PointerEventType.Press, pass = PointerEventPass.Initial) {
                controller.interaction()
                activity()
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
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { activity(); controller.mpv.togglePause() },
                        onDoubleTap = { app.isFullscreen = !app.isFullscreen },
                    )
                },
        ) {
            @Suppress("UNUSED_EXPRESSION") frame // redraw on every new frame
            val f = controller.renderer.frames.current() ?: return@Canvas
            drawIntoCanvas { canvas ->
                val (data, image) = f.makeImage()
                canvas.nativeCanvas.drawImageRect(image, Rect.makeWH(size.width, size.height))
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
                        TrackMenu(ChillIcons.Audiotrack, s.audio, plan.audioTracks, ui.audioIndex, allowOff = false, s, onOpen = { menuOpen = it }) { t ->
                            t?.let(controller::selectAudio)
                        }
                    }
                    if (plan != null && plan.subtitleTracks.isNotEmpty()) {
                        TrackMenu(ChillIcons.Subtitles, s.subtitles, plan.subtitleTracks, ui.subtitleIndex, allowOff = true, s, onOpen = { menuOpen = it }) { t ->
                            controller.selectSubtitle(t)
                        }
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
                    hasNext = ui.nextEpisode != null,
                    s = s,
                    onPlayPause = { activity(); controller.mpv.togglePause() },
                    onNext = { activity(); controller.playNext() },
                    onDrag = { dragging = it; activity() },
                    onMenuOpen = { menuOpen = it; activity() },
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
                    delay(controller.settings.skipButtonSeconds * 1_000L)
                    showSkip = false
                }
            }
            if (segment != null && (showSkip || controlsVisible)) {
                Button(onClick = { controller.skipSegment() }, modifier = Modifier.height(48.dp).pointerHoverIcon(PointerIcon.Hand)) {
                    Text(if (segment.type == MediaSegmentType.RECAP) s.skipRecap else s.skipIntro, fontWeight = FontWeight.SemiBold)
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
                    Button(onClick = { app.closePlayer() }) { Text(s.back) }
                }
            }
        }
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
    hasNext: Boolean,
    s: Strings,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onDrag: (Boolean) -> Unit,
    onMenuOpen: (Boolean) -> Unit,
) {
    val state = playback.value
    PlayerBottomBar(
        state = state,
        isFullscreen = app.isFullscreen,
        skipBackSeconds = controller.settings.skipBackSeconds,
        skipForwardSeconds = controller.settings.skipForwardSeconds,
        hasNext = hasNext,
        s = s,
        onSeekTo = controller.mpv::seekTo,
        onSeekBack = controller::seekBack,
        onPlayPause = onPlayPause,
        onSeekForward = controller::seekForward,
        onNext = onNext,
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
    )
}

@Composable
internal fun PlayerBottomBar(
    state: PlaybackState,
    isFullscreen: Boolean,
    skipBackSeconds: Int,
    skipForwardSeconds: Int,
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
) {
    var dragValue by remember { mutableStateOf<Float?>(null) }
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
        SlimSlider(
            value = dragValue ?: fraction,
            onValueChange = { dragValue = it; onDrag(true) },
            onValueChangeFinished = {
                dragValue?.let { if (duration > 0) onSeekTo(it * duration) }
                dragValue = null
                onDrag(false)
            },
            label = s.position,
            modifier = Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            BarButton(
                ChillIcons.Replay,
                s.rewind(skipBackSeconds),
                overlay = skipBackSeconds.toString(),
                modifier = Modifier.track(PlayerControlKeys.REWIND),
                onClick = onSeekBack,
            )
            BarButton(
                if (state.paused) ChillIcons.Play else ChillIcons.Pause,
                if (state.paused) s.play else s.pause,
                size = 44.dp,
                modifier = Modifier.track(PlayerControlKeys.PLAY_PAUSE),
                onClick = onPlayPause,
            )
            BarButton(
                ChillIcons.Forward,
                s.forward(skipForwardSeconds),
                overlay = skipForwardSeconds.toString(),
                modifier = Modifier.track(PlayerControlKeys.FORWARD),
                onClick = onSeekForward,
            )
            if (hasNext) {
                BarButton(
                    ChillIcons.SkipNext,
                    s.nextVideo,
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
                "${formatTime(shown)} / ${formatTime(duration)}",
                color = Color.White,
                fontSize = 14.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp).track(PlayerControlKeys.TIME),
            )
            BarButton(
                if (state.muted || state.volume <= 0.5) ChillIcons.VolumeOff else ChillIcons.VolumeUp,
                if (state.muted) s.unmute else s.mute,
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
                if (isFullscreen) s.exitFullscreen else s.fullscreen,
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
            if (allowOff) {
                DropdownMenuItem(
                    text = { Text(s.subtitlesOff) },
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
                    countdown != null -> s.nextEpisodeIn(countdown)
                    else -> s.nextEpisode
                }
                Text(heading, color = ChillColors.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text(s.episodeLine(next).orEmpty(), color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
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
