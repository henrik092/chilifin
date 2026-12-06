package app.chillfin.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.skiaCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chillfin.desktop.mpv.GlContextKind
import app.chillfin.desktop.mpv.MpvPlayer
import app.chillfin.desktop.mpv.OpenGlRenderer
import app.chillfin.desktop.mpv.SoftwareRenderer
import app.chillfin.desktop.mpv.VideoRenderer
import com.sun.jna.Native
import kotlinx.coroutines.delay
import org.jetbrains.skia.Rect
import java.util.concurrent.atomic.AtomicLong

enum class RendererKind { SW, GL, EGL, WID }

class Options(
    val source: String,
    val renderer: RendererKind,
    val hwdec: String,
    val showStats: Boolean,
    val loop: Boolean = false,
    val extraMpvOptions: Map<String, String> = emptyMap(),
) {
    val mpvOptions: Map<String, String>
        get() = (if (loop) mapOf("loop-file" to "inf") else emptyMap()) + extraMpvOptions
}


/**
 * Approaches (a) and (c): mpv renders through the render API into CPU memory; Compose draws the
 * frame in an ordinary Canvas, so any Compose UI can sit on top of it.
 */
@Composable
fun RenderApiPlayer(options: Options, skiaApi: () -> String) {
    var frameTick by remember { mutableLongStateOf(0L) }
    val draws = remember { AtomicLong() }
    val player = remember { MpvPlayer(hwdec = options.hwdec, extraOptions = options.mpvOptions) }
    val renderer: VideoRenderer = remember {
        val onFrame: () -> Unit = { frameTick += 1 }
        when (options.renderer) {
            RendererKind.SW -> SoftwareRenderer(player, onFrame)
            RendererKind.GL -> OpenGlRenderer(player, onFrame, GlContextKind.GLFW)
            RendererKind.EGL -> OpenGlRenderer(player, onFrame, GlContextKind.EGL_SURFACELESS)
            RendererKind.WID -> error("not a render API renderer")
        }
    }
    DisposableEffect(Unit) {
        renderer.start()
        player.load(options.source)
        onDispose {
            renderer.close()
            player.close()
        }
    }
    val state by player.state.collectAsState()
    var statsLine by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        var lastFrames = 0L
        var lastNanos = 0L
        var lastDraws = 0L
        var lastTime = System.nanoTime()
        while (true) {
            delay(1000)
            val now = System.nanoTime()
            val secs = (now - lastTime) / 1e9
            val f = renderer.stats.framesRendered.get()
            val n = renderer.stats.renderNanosTotal.get()
            val d = draws.get()
            val avgMs = if (f > lastFrames) (n - lastNanos) / 1e6 / (f - lastFrames) else 0.0
            val s = player.state.value
            statsLine = "renderer=${renderer.name} skia=${skiaApi()} hwdec=${s.hwdec.ifEmpty { "no" }} " +
                "video=${s.videoWidth}x${s.videoHeight} target=${renderer.frames.latestSize()} " +
                "renderFps=%.1f drawFps=%.1f renderCallMs=%.2f pos=%.1f".format(
                    (f - lastFrames) / secs, (d - lastDraws) / secs, avgMs, s.timePos,
                )
            println("stats $statsLine")
            lastFrames = f; lastNanos = n; lastDraws = d; lastTime = now
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Canvas(Modifier.fillMaxSize().onSizeChanged { renderer.setTargetSize(it.width, it.height) }) {
            @Suppress("UNUSED_EXPRESSION") frameTick // redraw on every new frame
            val frame = renderer.frames.current() ?: return@Canvas
            drawIntoCanvas { canvas ->
                val (data, image) = frame.makeImage()
                canvas.skiaCanvas.drawImageRect(image, Rect.makeWH(size.width, size.height))
                image.close()
                data.close()
            }
            draws.incrementAndGet()
        }
        Overlay(options, state, statsLine, player)
    }
}

/**
 * Approach (b): mpv draws into a heavyweight AWT Canvas by itself (`wid`). Compose UI is placed
 * on top in the same way as above, which is exactly what does not work with heavyweights.
 */
@Composable
fun EmbeddedPlayer(options: Options) {
    var player by remember { mutableStateOf<MpvPlayer?>(null) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        SwingPanel(
            modifier = Modifier.fillMaxSize(),
            factory = {
                object : java.awt.Canvas() {
                    override fun addNotify() {
                        super.addNotify()
                        if (player == null) {
                            val wid = Native.getComponentID(this)
                            player = MpvPlayer(vo = "gpu", wid = wid, hwdec = options.hwdec, extraOptions = options.mpvOptions).also { it.load(options.source) }
                        }
                    }
                }.apply { background = java.awt.Color.BLACK }
            },
        )
        player?.let { p ->
            val state by p.state.collectAsState()
            Overlay(options, state, "renderer=wid (mpv draws into an AWT Canvas)", p)
        }
    }
    DisposableEffect(Unit) { onDispose { player?.close() } }
}

@Composable
private fun Overlay(options: Options, state: app.chillfin.desktop.mpv.PlaybackState, statsLine: String, player: MpvPlayer) {
    Box(Modifier.fillMaxSize()) {
        if (options.showStats) {
            Text(
                statsLine,
                color = Color.White,
                fontSize = 13.sp,
                modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
                    .background(Color(0x99000000)).padding(6.dp),
            )
        }
        PlayerControls(
            state = state,
            onTogglePause = player::togglePause,
            onSeek = player::seekTo,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}
