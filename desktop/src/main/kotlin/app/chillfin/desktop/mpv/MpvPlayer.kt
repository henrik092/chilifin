package app.chillfin.desktop.mpv

import com.sun.jna.Platform
import com.sun.jna.Pointer
import com.sun.jna.ptr.DoubleByReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the UI shows about the running playback. */
data class PlaybackState(
    val timePos: Double = 0.0,
    val duration: Double = 0.0,
    val paused: Boolean = false,
    val videoWidth: Long = 0,
    val videoHeight: Long = 0,
    val hwdec: String = "",
    val ended: Boolean = false,
)

/**
 * One mpv instance. The video output is chosen by [vo]:
 * - `libmpv`: frames are pulled by a [VideoRenderer] through the render API (approaches a and c),
 * - `gpu` together with [wid]: mpv draws into a native window by itself (approach b).
 */
class MpvPlayer(
    vo: String = "libmpv",
    wid: Long? = null,
    hwdec: String = "auto-copy",
    extraOptions: Map<String, String> = emptyMap(),
) : AutoCloseable {
    private val lib = LibMpv.INSTANCE
    val handle: Pointer

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    @Volatile private var running = true
    private val eventThread: Thread

    init {
        if (Platform.isLinux()) LibC.INSTANCE.setlocale(LibC.LC_NUMERIC_GLIBC, "C")
        handle = lib.mpv_create() ?: error("mpv_create failed")
        val options = linkedMapOf(
            "vo" to vo,
            // Nobody should hear anything during tests; the real app will drop this.
            "ao" to "null",
            "hwdec" to hwdec,
            "keep-open" to "yes",
            "terminal" to "no",
            "input-default-bindings" to "no",
            "osc" to "no",
        )
        if (wid != null) options["wid"] = wid.toString()
        options.putAll(extraOptions)
        for ((k, v) in options) check("set option $k", lib.mpv_set_option_string(handle, k, v))
        check("initialize", lib.mpv_initialize(handle))
        lib.mpv_request_log_messages(handle, "warn")
        lib.mpv_observe_property(handle, ID_TIME_POS, "time-pos", LibMpv.FORMAT_DOUBLE)
        lib.mpv_observe_property(handle, ID_DURATION, "duration", LibMpv.FORMAT_DOUBLE)
        lib.mpv_observe_property(handle, ID_PAUSE, "pause", LibMpv.FORMAT_FLAG)
        lib.mpv_observe_property(handle, ID_WIDTH, "width", LibMpv.FORMAT_INT64)
        lib.mpv_observe_property(handle, ID_HEIGHT, "height", LibMpv.FORMAT_INT64)
        lib.mpv_observe_property(handle, ID_HWDEC, "hwdec-current", LibMpv.FORMAT_STRING)
        lib.mpv_observe_property(handle, ID_EOF, "eof-reached", LibMpv.FORMAT_FLAG)
        eventThread = Thread(::eventLoop, "mpv-events").apply { isDaemon = true; start() }
    }

    fun load(url: String) = command("loadfile", url)
    fun togglePause() = command("cycle", "pause")
    fun seekTo(seconds: Double) = command("seek", seconds.toString(), "absolute")

    fun command(vararg args: String) {
        val r = lib.mpv_command(handle, arrayOf(*args))
        if (r < 0) System.err.println("mpv command ${args.first()} failed: ${lib.mpv_error_string(r)}")
    }

    fun getDouble(name: String): Double? {
        val ref = DoubleByReference()
        return if (lib.mpv_get_property(handle, name, LibMpv.FORMAT_DOUBLE, ref) >= 0) ref.value else null
    }

    fun getString(name: String): String? {
        val p = lib.mpv_get_property_string(handle, name) ?: return null
        return try { p.getString(0) } finally { lib.mpv_free(p) }
    }

    private fun eventLoop() {
        while (running) {
            val ev = MpvEvent(lib.mpv_wait_event(handle, 0.5))
            when (ev.event_id) {
                LibMpv.EVENT_NONE -> Unit
                LibMpv.EVENT_SHUTDOWN -> return
                LibMpv.EVENT_LOG_MESSAGE -> ev.data?.let {
                    val m = MpvEventLogMessage(it)
                    System.err.print("mpv[${m.prefix}] ${m.level}: ${m.text}")
                }
                LibMpv.EVENT_PROPERTY_CHANGE -> ev.data?.let { onProperty(ev.reply_userdata, MpvEventProperty(it)) }
                LibMpv.EVENT_END_FILE -> println("mpv: end of file")
                LibMpv.EVENT_FILE_LOADED -> println("mpv: file loaded")
            }
        }
    }

    private fun onProperty(id: Long, p: MpvEventProperty) {
        val data = p.data
        val s = _state.value
        _state.value = when (id) {
            ID_TIME_POS -> s.copy(timePos = data?.getDouble(0) ?: 0.0)
            ID_DURATION -> s.copy(duration = data?.getDouble(0) ?: 0.0)
            ID_PAUSE -> s.copy(paused = (data?.getInt(0) ?: 0) != 0)
            ID_WIDTH -> s.copy(videoWidth = data?.getLong(0) ?: 0)
            ID_HEIGHT -> s.copy(videoHeight = data?.getLong(0) ?: 0)
            ID_HWDEC -> s.copy(hwdec = data?.getPointer(0)?.getString(0) ?: "")
            ID_EOF -> s.copy(ended = (data?.getInt(0) ?: 0) != 0)
            else -> s
        }
    }

    private fun check(what: String, r: Int) {
        if (r < 0) error("mpv $what failed: ${lib.mpv_error_string(r)}")
    }

    /** Call only after the render context of a [VideoRenderer] has been freed. */
    override fun close() {
        running = false
        lib.mpv_wakeup(handle)
        eventThread.join(2000)
        lib.mpv_terminate_destroy(handle)
    }

    private companion object {
        const val ID_TIME_POS = 1L
        const val ID_DURATION = 2L
        const val ID_PAUSE = 3L
        const val ID_WIDTH = 4L
        const val ID_HEIGHT = 5L
        const val ID_HWDEC = 6L
        const val ID_EOF = 7L
    }
}
