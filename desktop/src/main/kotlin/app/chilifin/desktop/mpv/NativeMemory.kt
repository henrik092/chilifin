package app.chilifin.desktop.mpv

import com.sun.jna.Library
import com.sun.jna.Native

/**
 * Hands memory that mpv and the video frames freed back to the operating system.
 *
 * glibc keeps freed blocks in its per-thread arenas. On the T3 Box the process kept 142 MB more
 * after closing the player once and 223 MB after three times; a `malloc_trim(0)` issued from
 * outside brought it back to the level before the player, so this is not a leak, only memory
 * glibc does not return on its own. The call at teardown gives back about half of that growth
 * (measured). Only glibc on Linux has `malloc_trim`; elsewhere (Windows, macOS, musl) this does
 * nothing.
 */
internal object NativeMemory {
    private interface LibC : Library {
        fun malloc_trim(pad: Long): Int
    }

    private val libc: LibC? by lazy {
        if (!System.getProperty("os.name").lowercase().contains("linux")) return@lazy null
        try {
            Native.load("c", LibC::class.java).also { it.malloc_trim(0) }
        } catch (e: Throwable) { // not a coroutine: plain call on a teardown thread; without glibc there is nothing to trim
            null
        }
    }

    /** Returns free heap memory to the system; call after mpv and the renderer are freed. */
    fun trim() {
        val c = libc ?: return
        try {
            c.malloc_trim(0)
        } catch (e: Throwable) { // not a coroutine: plain native call, failure only means memory stays reserved
            System.err.println("malloc_trim failed: $e")
        }
    }
}
