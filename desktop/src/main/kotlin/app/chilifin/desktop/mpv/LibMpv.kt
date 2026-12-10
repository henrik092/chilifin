package app.chilifin.desktop.mpv

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Platform
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.ptr.DoubleByReference
import com.sun.jna.ptr.PointerByReference

/**
 * JNA binding for the parts of libmpv's C API (client.h, render.h, render_gl.h) the prototype
 * needs. Written from mpv's public headers (ISC license), no code from other projects.
 * Tested against libmpv 0.37 (client API 2.2).
 */
@Suppress("FunctionName", "unused")
interface LibMpv : Library {
    fun mpv_client_api_version(): Long
    fun mpv_error_string(error: Int): String

    fun mpv_create(): Pointer?
    fun mpv_initialize(ctx: Pointer): Int
    fun mpv_terminate_destroy(ctx: Pointer)

    fun mpv_set_option_string(ctx: Pointer, name: String, data: String): Int
    fun mpv_set_property_string(ctx: Pointer, name: String, data: String): Int
    fun mpv_get_property(ctx: Pointer, name: String, format: Int, data: DoubleByReference): Int
    fun mpv_get_property_string(ctx: Pointer, name: String): Pointer?
    fun mpv_free(data: Pointer)

    /** `args` is turned into a NULL-terminated `const char **` by JNA. */
    fun mpv_command(ctx: Pointer, args: Array<String>): Int
    fun mpv_command_async(ctx: Pointer, replyUserdata: Long, args: Array<String>): Int
    fun mpv_abort_async_command(ctx: Pointer, replyUserdata: Long)
    fun mpv_observe_property(ctx: Pointer, replyUserdata: Long, name: String, format: Int): Int
    fun mpv_request_log_messages(ctx: Pointer, minLevel: String): Int
    fun mpv_wait_event(ctx: Pointer, timeout: Double): Pointer
    fun mpv_wakeup(ctx: Pointer)

    // render.h
    fun mpv_render_context_create(res: PointerByReference, mpv: Pointer, params: Pointer): Int
    fun mpv_render_context_set_update_callback(ctx: Pointer, callback: UpdateCallback?, callbackCtx: Pointer?)
    fun mpv_render_context_update(ctx: Pointer): Long
    fun mpv_render_context_render(ctx: Pointer, params: Pointer): Int
    fun mpv_render_context_report_swap(ctx: Pointer)
    fun mpv_render_context_free(ctx: Pointer)

    /** Called by mpv from any thread when a new frame should be rendered. Must not call mpv. */
    fun interface UpdateCallback : Callback {
        fun invoke(ctx: Pointer?)
    }

    /** `void *(*get_proc_address)(void *ctx, const char *name)` from render_gl.h. */
    fun interface GetProcAddress : Callback {
        fun invoke(ctx: Pointer?, name: String): Pointer?
    }

    companion object {
        // mpv_format
        const val FORMAT_NONE = 0
        const val FORMAT_STRING = 1
        const val FORMAT_FLAG = 3
        const val FORMAT_INT64 = 4
        const val FORMAT_DOUBLE = 5

        // mpv_event_id
        const val EVENT_NONE = 0
        const val EVENT_SHUTDOWN = 1
        const val EVENT_LOG_MESSAGE = 2
        const val EVENT_COMMAND_REPLY = 5
        const val EVENT_START_FILE = 6
        const val EVENT_END_FILE = 7
        const val EVENT_FILE_LOADED = 8
        const val EVENT_VIDEO_RECONFIG = 17
        const val EVENT_PLAYBACK_RESTART = 21
        const val EVENT_PROPERTY_CHANGE = 22

        // mpv_render_param_type
        const val RENDER_PARAM_INVALID = 0
        const val RENDER_PARAM_API_TYPE = 1
        const val RENDER_PARAM_OPENGL_INIT_PARAMS = 2
        const val RENDER_PARAM_OPENGL_FBO = 3
        const val RENDER_PARAM_FLIP_Y = 4
        const val RENDER_PARAM_ADVANCED_CONTROL = 10
        const val RENDER_PARAM_SW_SIZE = 17
        const val RENDER_PARAM_SW_FORMAT = 18
        const val RENDER_PARAM_SW_STRIDE = 19
        const val RENDER_PARAM_SW_POINTER = 20

        const val RENDER_UPDATE_FRAME = 1L

        val INSTANCE: LibMpv by lazy { load() }

        private fun load(): LibMpv {
            // Linux: libmpv.so (dev package) or libmpv.so.2 (runtime package only).
            // Windows: libmpv-2.dll next to the program or on PATH.
            val names = if (Platform.isWindows()) {
                listOf("libmpv-2", "mpv-2", "mpv-1", "mpv")
            } else {
                listOf("mpv", "libmpv.so.2", "libmpv.so.1")
            }
            var last: Throwable? = null
            for (name in names) {
                try {
                    return Native.load(name, LibMpv::class.java)
                } catch (e: UnsatisfiedLinkError) {
                    last = e
                }
            }
            throw IllegalStateException("libmpv not found (tried $names)", last)
        }
    }
}

/** `struct mpv_event` */
@Structure.FieldOrder("event_id", "error", "reply_userdata", "data")
class MpvEvent(p: Pointer) : Structure(p) {
    @JvmField var event_id: Int = 0
    @JvmField var error: Int = 0
    @JvmField var reply_userdata: Long = 0
    @JvmField var data: Pointer? = null

    init {
        read()
    }
}

/** `struct mpv_event_property` */
@Structure.FieldOrder("name", "format", "data")
class MpvEventProperty(p: Pointer) : Structure(p) {
    @JvmField var name: String? = null
    @JvmField var format: Int = 0
    @JvmField var data: Pointer? = null

    init {
        read()
    }
}

/** `struct mpv_event_log_message` */
@Structure.FieldOrder("prefix", "level", "text", "log_level")
class MpvEventLogMessage(p: Pointer) : Structure(p) {
    @JvmField var prefix: String? = null
    @JvmField var level: String? = null
    @JvmField var text: String? = null
    @JvmField var log_level: Int = 0

    init {
        read()
    }
}

/** glibc: mpv refuses to start unless LC_NUMERIC is "C". */
internal interface LibC : Library {
    fun setlocale(category: Int, locale: String?): String?

    companion object {
        const val LC_NUMERIC_GLIBC = 1
        val INSTANCE: LibC by lazy { Native.load("c", LibC::class.java) }
    }
}
