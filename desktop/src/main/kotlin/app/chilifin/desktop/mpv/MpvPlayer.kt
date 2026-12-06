package app.chilifin.desktop.mpv

import com.sun.jna.Platform
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.ptr.DoubleByReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What the UI shows about the running playback. */
data class PlaybackState(
    val timePos: Double = 0.0,
    val duration: Double = 0.0,
    val paused: Boolean = false,
    val videoWidth: Long = 0,
    val videoHeight: Long = 0,
    val hwdec: String = "",
    /** Reached the end; with `keep-open` the last frame stays visible. */
    val ended: Boolean = false,
    val volume: Double = 100.0,
    val muted: Boolean = false,
    /** mpv's current audio and subtitle track numbers, null = none. */
    val aid: Long? = null,
    val sid: Long? = null,
    /** Waiting for the network. */
    val buffering: Boolean = false,
    /** A file is loaded and its first frame is about to come. */
    val loaded: Boolean = false,
    /** Loading failed (mpv's error text). */
    val error: String? = null,
)

/**
 * One mpv instance. Frames are pulled by a [VideoRenderer] through the render API (`vo=libmpv`).
 * [audio] false sets `ao=null`: nothing is heard (tests on shared machines).
 */
class MpvPlayer(
    hwdec: String = "auto-copy",
    audio: Boolean = false,
    extraOptions: Map<String, String> = emptyMap(),
) : AutoCloseable {
    private val lib = LibMpv.INSTANCE
    val handle: Pointer

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    @Volatile private var running = true
    private val eventThread: Thread

    /**
     * Guards [handle]: every mpv call runs under it and becomes a no-op once [close] has destroyed
     * the handle. A late call from a cancelled job (e.g. a load that finished after the page was
     * closed) must never reach freed native memory.
     */
    private val lock = Any()
    private var closed = false

    init {
        if (Platform.isLinux()) LibC.INSTANCE.setlocale(LibC.LC_NUMERIC_GLIBC, "C")
        handle = lib.mpv_create() ?: error("mpv_create failed")
        val options = linkedMapOf(
            "vo" to "libmpv",
            "hwdec" to hwdec,
            "keep-open" to "yes",
            "terminal" to "no",
            "input-default-bindings" to "no",
            "input-vo-keyboard" to "no",
            "osc" to "no",
            "osd-level" to "0",
            "idle" to "yes",
            // Enough read-ahead for a Jellyfin stream over Wi-Fi; mpv's default is about 1 s.
            "cache" to "yes",
            "demuxer-max-bytes" to "150MiB",
            "demuxer-readahead-secs" to "20",
            "sub-auto" to "no",
        )
        if (!audio) options["ao"] = "null"
        options.putAll(extraOptions)
        try {
            for ((k, v) in options) check("set option $k", lib.mpv_set_option_string(handle, k, v))
            check("initialize", lib.mpv_initialize(handle))
        } catch (e: IllegalStateException) {
            // A wrong option (e.g. from --mpv-...) must not leak the instance.
            lib.mpv_terminate_destroy(handle)
            throw e
        }
        lib.mpv_request_log_messages(handle, "warn")
        observe(ID_TIME_POS, "time-pos", LibMpv.FORMAT_DOUBLE)
        observe(ID_DURATION, "duration", LibMpv.FORMAT_DOUBLE)
        observe(ID_PAUSE, "pause", LibMpv.FORMAT_FLAG)
        observe(ID_WIDTH, "width", LibMpv.FORMAT_INT64)
        observe(ID_HEIGHT, "height", LibMpv.FORMAT_INT64)
        observe(ID_HWDEC, "hwdec-current", LibMpv.FORMAT_STRING)
        observe(ID_EOF, "eof-reached", LibMpv.FORMAT_FLAG)
        observe(ID_VOLUME, "volume", LibMpv.FORMAT_DOUBLE)
        observe(ID_MUTE, "mute", LibMpv.FORMAT_FLAG)
        observe(ID_AID, "aid", LibMpv.FORMAT_INT64)
        observe(ID_SID, "sid", LibMpv.FORMAT_INT64)
        observe(ID_BUFFERING, "paused-for-cache", LibMpv.FORMAT_FLAG)
        eventThread = Thread(::eventLoop, "mpv-events").apply { isDaemon = true; start() }
    }

    private fun observe(id: Long, name: String, format: Int) = lib.mpv_observe_property(handle, id, name, format)

    /**
     * Loads [url]. [headers] go with every HTTP request (also for subtitles added later),
     * [startSeconds] is where playback starts, [aid]/[sid] the tracks ("auto", "no" or a number).
     */
    fun load(
        url: String,
        startSeconds: Double = 0.0,
        headers: Map<String, String> = emptyMap(),
        aid: String = "auto",
        sid: String = "auto",
    ) {
        command("change-list", "http-header-fields", "clr", "")
        // "append" adds one entry without splitting at commas (the header contains commas).
        headers.forEach { (k, v) -> command("change-list", "http-header-fields", "append", "$k: $v") }
        setProperty("start", if (startSeconds > 0) "%.3f".format(java.util.Locale.ROOT, startSeconds) else "none")
        setProperty("aid", aid)
        setProperty("sid", sid)
        // With keep-open mpv pauses at the end of a file, and the pause would carry over.
        setProperty("pause", "no")
        _state.update { it.copy(ended = false, loaded = false, error = null, timePos = startSeconds) }
        command("loadfile", url, "replace")
    }

    fun stop() = command("stop")
    fun setPaused(paused: Boolean) = setProperty("pause", if (paused) "yes" else "no")
    fun togglePause() = command("cycle", "pause")
    fun seekTo(seconds: Double) = command("seek", "%.3f".format(java.util.Locale.ROOT, seconds.coerceAtLeast(0.0)), "absolute")
    fun seekBy(seconds: Double) = command("seek", "%.3f".format(java.util.Locale.ROOT, seconds), "relative")
    fun setVolume(volume: Double) = setProperty("volume", "%.1f".format(java.util.Locale.ROOT, volume.coerceIn(0.0, 130.0)))
    fun setMuted(muted: Boolean) = setProperty("mute", if (muted) "yes" else "no")
    fun setAudioTrack(id: Int?) = setProperty("aid", id?.toString() ?: "no")
    fun setSubtitleTrack(id: Int?) = setProperty("sid", id?.toString() ?: "no")

    /** Adds a subtitle file (URL) and selects it. Returns mpv's track number or null. */
    fun addSubtitle(url: String, title: String?, language: String?): Int? {
        val r = withHandle(CLOSED) { lib.mpv_command(it, arrayOf("sub-add", url, "select", title ?: "", language ?: "")) }
        if (r == CLOSED) return null
        if (r < 0) {
            System.err.println("mpv sub-add failed: ${lib.mpv_error_string(r)}")
            return null
        }
        return getString("sid")?.toIntOrNull()
    }

    fun setProperty(name: String, value: String) {
        val r = withHandle(CLOSED) { lib.mpv_set_property_string(it, name, value) }
        if (r < 0 && r != CLOSED) System.err.println("mpv set $name failed: ${lib.mpv_error_string(r)}")
    }

    fun command(vararg args: String) {
        val r = withHandle(CLOSED) { lib.mpv_command(it, arrayOf(*args)) }
        if (r < 0 && r != CLOSED) System.err.println("mpv command ${args.first()} failed: ${lib.mpv_error_string(r)}")
    }

    fun getDouble(name: String): Double? {
        val ref = DoubleByReference()
        return if (withHandle(CLOSED) { lib.mpv_get_property(it, name, LibMpv.FORMAT_DOUBLE, ref) } >= 0) ref.value else null
    }

    fun getString(name: String): String? = withHandle(null) { h ->
        val p = lib.mpv_get_property_string(h, name) ?: return@withHandle null
        try { p.getString(0) } finally { lib.mpv_free(p) }
    }

    /** Runs [block] with the live handle, or returns [ifClosed] after [close]. */
    private inline fun <T> withHandle(ifClosed: T, block: (Pointer) -> T): T =
        synchronized(lock) { if (closed) ifClosed else block(handle) }

    private fun eventLoop() {
        while (running) {
            val ev = MpvEvent(lib.mpv_wait_event(handle, 0.5))
            when (ev.event_id) {
                LibMpv.EVENT_NONE -> Unit
                LibMpv.EVENT_SHUTDOWN -> return
                LibMpv.EVENT_LOG_MESSAGE -> ev.data?.let {
                    val m = MpvEventLogMessage(it)
                    System.err.print("mpv[${m.prefix}] ${m.level}: ${redact(m.text.orEmpty())}")
                }
                LibMpv.EVENT_PROPERTY_CHANGE -> ev.data?.let { onProperty(ev.reply_userdata, MpvEventProperty(it)) }
                LibMpv.EVENT_FILE_LOADED -> _state.update { it.copy(loaded = true, error = null) }
                LibMpv.EVENT_END_FILE -> ev.data?.let {
                    val end = MpvEventEndFile(it)
                    if (end.reason == END_FILE_REASON_ERROR) {
                        val message = lib.mpv_error_string(end.error)
                        _state.update { s -> s.copy(error = message, loaded = false) }
                    }
                }
            }
        }
    }

    private fun onProperty(id: Long, p: MpvEventProperty) {
        val data = p.data
        val none = p.format == LibMpv.FORMAT_NONE || data == null
        // Read the native value now, on the event thread; update{} may run its lambda again.
        val double = if (!none && (id == ID_TIME_POS || id == ID_DURATION || id == ID_VOLUME)) data!!.getDouble(0) else 0.0
        val flag = !none && (id == ID_PAUSE || id == ID_EOF || id == ID_MUTE || id == ID_BUFFERING) && data!!.getInt(0) != 0
        val long = if (!none && (id == ID_WIDTH || id == ID_HEIGHT || id == ID_AID || id == ID_SID)) data!!.getLong(0) else null
        val text = if (!none && id == ID_HWDEC) data!!.getPointer(0)?.getString(0).orEmpty() else ""
        _state.update { s ->
            when (id) {
                // Until the new file is loaded, mpv may still report the old file's position.
                ID_TIME_POS -> if (none || !s.loaded) s else s.copy(timePos = double)
                ID_DURATION -> s.copy(duration = double)
                ID_PAUSE -> s.copy(paused = flag)
                ID_WIDTH -> s.copy(videoWidth = long ?: 0)
                ID_HEIGHT -> s.copy(videoHeight = long ?: 0)
                ID_HWDEC -> s.copy(hwdec = text)
                ID_EOF -> s.copy(ended = flag)
                ID_VOLUME -> if (none) s else s.copy(volume = double)
                ID_MUTE -> s.copy(muted = flag)
                ID_AID -> s.copy(aid = long)
                ID_SID -> s.copy(sid = long)
                ID_BUFFERING -> s.copy(buffering = flag)
                else -> s
            }
        }
    }
    private fun check(what: String, r: Int) {
        if (r < 0) error("mpv $what failed: ${lib.mpv_error_string(r)}")
    }

    /**
     * Call only after the render context of a [VideoRenderer] has been freed. Safe to call twice
     * and from any thread; waits for a running call on the handle to return.
     */
    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
        }
        running = false
        lib.mpv_wakeup(handle)
        eventThread.join(2000)
        lib.mpv_terminate_destroy(handle)
    }

    companion object {
        private const val ID_TIME_POS = 1L
        private const val ID_DURATION = 2L
        private const val ID_PAUSE = 3L
        private const val ID_WIDTH = 4L
        private const val ID_HEIGHT = 5L
        private const val ID_HWDEC = 6L
        private const val ID_EOF = 7L
        private const val ID_VOLUME = 8L
        private const val ID_MUTE = 9L
        private const val ID_AID = 10L
        private const val ID_SID = 11L
        private const val ID_BUFFERING = 12L
        private const val END_FILE_REASON_ERROR = 4

        /** Result of a call after [close]; not one of mpv's error codes. */
        private const val CLOSED = Int.MIN_VALUE

        private val TOKEN_PATTERN = Regex("(?i)(api_key|apikey|token)=(\"[^\"]*\"|[^&\\s\",]+)")

        /** mpv may print URLs; access tokens must never end up in a log. */
        fun redact(text: String): String = text.replace(TOKEN_PATTERN, "$1=***")
    }
}

/** `struct mpv_event_end_file` (first two fields). */
@Structure.FieldOrder("reason", "error")
class MpvEventEndFile(p: Pointer) : Structure(p) {
    @JvmField var reason: Int = 0
    @JvmField var error: Int = 0

    init {
        read()
    }
}
