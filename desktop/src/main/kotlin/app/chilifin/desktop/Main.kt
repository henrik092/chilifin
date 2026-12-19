package app.chilifin.desktop

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.chilifin.desktop.mpv.MpvPlayer
import app.chilifin.desktop.player.PlayerOptions
import app.chilifin.desktop.player.RendererChoice
import app.chilifin.desktop.ui.App
import app.chilifin.desktop.remote.closeActiveRemote
import app.chilifin.desktop.ui.AppState
import app.chilifin.desktop.ui.HistoryMouseListener
import app.chilifin.desktop.ui.historyKey
import app.chilifin.desktop.ui.UiLanguage
import app.chilifin.shared.auth.SessionManager
import app.chilifin.shared.desktop.JsonFileSettingsStore
import app.chilifin.shared.desktop.DesktopPinCipher
import app.chilifin.shared.desktop.createDesktopJellyfin
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import kotlinx.coroutines.runBlocking
import javax.imageio.ImageIO
import okio.Path.Companion.toOkioPath
import org.jetbrains.skia.Surface
import java.awt.Dimension
import java.nio.file.Path
import java.util.Properties
import kotlin.system.exitProcess

internal object AppVersion {
    private val metadata = Properties().apply {
        checkNotNull(AppVersion::class.java.getResourceAsStream("/chilifin-version.properties")).use { load(it) }
    }
    val version: String = metadata.getProperty("version")
    private val buildNumber = metadata.getProperty("buildNumber").toInt()
    // The updater matches the exact English --check-runtime line.
    val label = "$version (Build $buildNumber)"
    fun displayLabel(lang: UiLanguage) = "$version (${lang.text("Build", "Build")} $buildNumber)"
}

private const val USAGE = """ChiliFin for the PC

usage: chilifin [--mute] [--renderer=auto|gl|egl|sw] [--hwdec=<mpv hwdec>] [--lang=<language tag>] [--size=<w>x<h>]
                [--stats] [--play=<file or URL>] [--mpv-<option>=<value>]
       chilifin --check-runtime

  --mute          no audio output at all (mpv ao=null), for tests on shared machines
  --check-runtime load the native graphics and player libraries, then exit without opening a profile
  --renderer      auto (default): OpenGL in a hidden window, software if OpenGL is missing or runs on the CPU
  --hwdec         passed to mpv, default auto-copy
  --lang          temporary UI language for this start (language tag such as en, de or fr); does not change the saved setting
  --size          initial window size in dp, default 1280x800
  --stats         renderer and decoder line in the player
  --play          play a local file or URL without a server (no progress reports)
  --mpv-<o>=<v>   any further mpv option

Settings and the sign-in are kept in ~/.config/chilifin (Windows: %APPDATA%\chilifin);
CHILIFIN_CONFIG_DIR overrides the folder.
"""

fun main(args: Array<String>) {
    // mpv takes UTF-8 strings; JNA's default is the platform encoding (the ANSI code page on
    // Windows). Set before the first JNA class loads.
    if (System.getProperty("jna.encoding") == null) System.setProperty("jna.encoding", "UTF-8")
    val flags = args.filter { it.startsWith("--") }.associate {
        val kv = it.removePrefix("--").split("=", limit = 2)
        kv[0] to (kv.getOrNull(1) ?: "")
    }
    if ("help" in flags || args.any { !it.startsWith("--") }) {
        System.err.println(USAGE)
        exitProcess(if ("help" in flags) 0 else 2)
    }
    if ("check-runtime" in flags) {
        Surface.makeRasterN32Premul(1, 1).use { it.canvas.clear(0) }
        MpvPlayer(audio = false).use { }
        println("ChiliFin ${AppVersion.label} ready")
        return
    }
    val options = PlayerOptions(
        renderer = RendererChoice.valueOf((flags["renderer"]?.ifBlank { null } ?: "auto").uppercase()),
        hwdec = flags["hwdec"]?.ifBlank { null } ?: "auto-copy",
        audio = "mute" !in flags && System.getenv("CHILIFIN_MUTE") != "1",
        showStats = "stats" in flags,
        extraMpvOptions = flags.filterKeys { it.startsWith("mpv-") }.mapKeys { it.key.removePrefix("mpv-") },
    )
    val cliLanguage = UiLanguage.fromCliFlag(flags["lang"])
    val (w, h) = (flags["size"] ?: "1280x800").split("x").map { it.toInt() }

    val store = JsonFileSettingsStore(JsonFileSettingsStore.defaultDir())
    val settings = store.loadOrCreateSettings()
    val jellyfin = createDesktopJellyfin(settings.deviceId, AppVersion.version)
    val sessions = SessionManager(jellyfin, store, DesktopPinCipher())
    sessions.restore()

    application {
        setSingletonImageLoaderFactory { context ->
            ImageLoader.Builder(context)
                .components { add(OkHttpNetworkFetcherFactory()) }
                .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.2).build() }
                .diskCache { DiskCache.Builder().directory(cacheDir().resolve("images").toOkioPath()).maxSizeBytes(300L * 1024 * 1024).build() }
                .crossfade(true)
                .build()
        }
        val windowState = rememberWindowState(size = DpSize(w.dp, h.dp), position = WindowPosition.Aligned(androidx.compose.ui.Alignment.Center))
        val app = remember { AppState(sessions, store, options, windowState, cliLanguage) }
        flags["play"]?.takeIf { it.isNotBlank() }?.let { url -> remember { app.playLocal(url) } }
        Window(
            onCloseRequest = {
                // Ends the process in any case, also if the native teardown below hangs. Before the
                // teardown was reordered the JVM's exit hung in 4 of 8 runs (docs/plan.md).
                Thread({ Thread.sleep(10_000); Runtime.getRuntime().halt(0) }, "exit-watchdog").apply { isDaemon = true }.start()
                runBlocking {
                    closeActiveRemote(1_000)
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.browseSettings.flush() }
                    // A running player: stop and free mpv here (nothing native may run while the
                    // JVM exits), then report the stop (bounded inside shutdown).
                    app.player?.shutdown(reportTimeoutMs = 3000)
                    // A player page closed just before: its teardown runs on a daemon thread.
                    app.awaitPlayerShutdown(5000)
                    kotlinx.coroutines.withTimeoutOrNull(1_000) { app.downloads.shutdown() }
                }
                exitApplication()
            },
            state = windowState,
            title = "ChiliFin",
            // Window and taskbar icon: the Android launcher icon (xxxhdpi), copied as PNG.
            icon = remember { appIcon() },
            onPreviewKeyEvent = { e ->
                app.keyCapture?.invoke(e)
                    ?: (if (e.type == KeyEventType.KeyDown) historyKey(e.key, e.isAltPressed)?.let(app::navigate) else null)
                    ?: app.playerKeys?.invoke(e)
                    ?: if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) app.back() else false
            },
        ) {
            window.minimumSize = Dimension(800, 600)
            DisposableEffect(window, app) {
                val listener = HistoryMouseListener(app::navigate)
                window.addMouseListener(listener)
                onDispose { window.removeMouseListener(listener) }
            }
            App(app)
        }
    }
}

/** The app icon from the resources, or null if it is missing. */
private fun appIcon(): BitmapPainter? =
    Thread.currentThread().contextClassLoader.getResourceAsStream("chilifin-icon.png")?.use {
        BitmapPainter(ImageIO.read(it).toComposeImageBitmap())
    }

/** Cache folder: %LOCALAPPDATA%\chilifin\cache on Windows, $XDG_CACHE_HOME/chilifin or ~/.cache/chilifin elsewhere. */
private fun cacheDir(): Path {
    val home = Path.of(System.getProperty("user.home"))
    val os = System.getProperty("os.name").lowercase()
    return when {
        os.contains("windows") -> Path.of(System.getenv("LOCALAPPDATA") ?: home.resolve("AppData/Local").toString(), "chilifin", "cache")
        else -> Path.of(System.getenv("XDG_CACHE_HOME")?.ifBlank { null } ?: home.resolve(".cache").toString(), "chilifin")
    }
}
