package app.chillfin.desktop

import app.chillfin.desktop.mpv.GlContextKind
import app.chillfin.desktop.mpv.MpvPlayer
import app.chillfin.desktop.mpv.OpenGlRenderer
import app.chillfin.desktop.mpv.SoftwareRenderer
import java.lang.management.ManagementFactory
import kotlin.system.exitProcess

/**
 * Headless measurement without any window: plays a file through one renderer for some seconds
 * and prints frames per second and CPU use of the whole process (mpv threads included).
 *
 *   java -cp <all jars of build/stage/lib> app.chillfin.desktop.BenchKt <file> <sw|gl|egl> <width>x<height> <seconds> [hwdec]
 */
fun main(args: Array<String>) {
    if (args.size < 4) {
        System.err.println("usage: BenchKt <file> <sw|gl|egl> <width>x<height> <seconds> [hwdec]")
        exitProcess(2)
    }
    val (w, h) = args[2].split("x").map { it.toInt() }
    val seconds = args[3].toDouble()
    val player = MpvPlayer(hwdec = args.getOrElse(4) { "auto-copy" }, audio = false, extraOptions = mapOf("loop-file" to "inf"))
    val renderer = when (args[1]) {
        "sw" -> SoftwareRenderer(player) {}
        "gl" -> OpenGlRenderer(player, {}, GlContextKind.GLFW)
        "egl" -> OpenGlRenderer(player, {}, GlContextKind.EGL_SURFACELESS)
        else -> error("unknown renderer ${args[1]}")
    }
    renderer.setTargetSize(w, h)
    renderer.start()
    player.load(args[0])
    Thread.sleep(2000) // start-up is not measured
    val os = ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean
    val cpu0 = os.processCpuTime
    val f0 = renderer.stats.framesRendered.get()
    val n0 = renderer.stats.renderNanosTotal.get()
    val t0 = System.nanoTime()
    Thread.sleep((seconds * 1000).toLong())
    val wall = (System.nanoTime() - t0) / 1e9
    val frames = renderer.stats.framesRendered.get() - f0
    val cpu = (os.processCpuTime - cpu0) / 1e9
    val avgMs = if (frames > 0) (renderer.stats.renderNanosTotal.get() - n0) / 1e6 / frames else 0.0
    val s = player.state.value
    println(
        "bench renderer=${renderer.name} target=${w}x$h video=${s.videoWidth}x${s.videoHeight} hwdec=${s.hwdec.ifEmpty { "no" }} " +
            "fps=%.1f cpu=%.0f%% (of one core) renderCallMs=%.2f".format(frames / wall, cpu / wall * 100, avgMs) +
            ((renderer as? OpenGlRenderer)?.let { " gl=\"${it.glRenderer}\"" } ?: ""),
    )
    renderer.close()
    player.close()
    exitProcess(0)
}
