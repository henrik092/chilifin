package app.chillfin.desktop

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.chillfin.desktop.ui.EmbeddedPlayer
import app.chillfin.desktop.ui.Options
import app.chillfin.desktop.ui.RenderApiPlayer
import app.chillfin.desktop.ui.RendererKind
import kotlin.system.exitProcess

private const val USAGE = """chillfin desktop prototype (plan step 3.1)

usage: chillfin-desktop <file or URL> [--renderer=sw|gl|egl|wid] [--hwdec=<mpv hwdec>] [--no-stats] [--loop] [--mpv-<option>=<value>]
                        [--size=<width>x<height>]

  --renderer=sw   mpv software render API, Compose draws the frame (default)
  --renderer=gl   mpv OpenGL render API in a hidden GLFW window, read back, Compose draws it
  --renderer=egl  like gl, but EGL without a window (Linux, Mesa only)
  --renderer=wid  mpv draws into an AWT Canvas by itself (overlay does not work, for comparison)
  --hwdec         passed to mpv, default auto-copy
  --loop          repeat the file endlessly (for measurements)
  --mpv-<o>=<v>   any further mpv option, e.g. --mpv-gpu-sw=yes
"""

fun main(args: Array<String>) {
    val positional = args.filterNot { it.startsWith("--") }
    val flags = args.filter { it.startsWith("--") }.associate {
        val kv = it.removePrefix("--").split("=", limit = 2)
        kv[0] to (kv.getOrNull(1) ?: "")
    }
    if (positional.size != 1 || "help" in flags) {
        System.err.println(USAGE)
        exitProcess(2)
    }
    val options = Options(
        source = positional.single(),
        renderer = RendererKind.valueOf((flags["renderer"] ?: "sw").uppercase()),
        hwdec = flags["hwdec"] ?: "auto-copy",
        showStats = "no-stats" !in flags,
        loop = "loop" in flags,
        extraMpvOptions = flags.filterKeys { it.startsWith("mpv-") }.mapKeys { it.key.removePrefix("mpv-") },
    )
    val (w, h) = (flags["size"] ?: "1280x720").split("x").map { it.toInt() }

    application {
        val state = rememberWindowState(size = DpSize(w.dp, h.dp))
        Window(
            onCloseRequest = ::exitApplication,
            state = state,
            title = "chillfin desktop prototype (${options.renderer.name.lowercase()})",
        ) {
            when (options.renderer) {
                RendererKind.WID -> EmbeddedPlayer(options)
                else -> RenderApiPlayer(options) { window.renderApi.name }
            }
        }
    }
}
