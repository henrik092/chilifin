package app.chilifin.desktop.mpv

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer

/** The few EGL 1.5 calls for a window-less OpenGL context (Linux, libglvnd's libEGL.so.1). */
@Suppress("FunctionName")
internal interface LibEgl : Library {
    fun eglGetPlatformDisplay(platform: Int, nativeDisplay: Pointer?, attribs: LongArray): Pointer?
    fun eglInitialize(display: Pointer, major: IntArray, minor: IntArray): Int
    fun eglBindAPI(api: Int): Int
    fun eglCreateContext(display: Pointer, config: Pointer?, share: Pointer?, attribs: IntArray): Pointer?
    fun eglMakeCurrent(display: Pointer, draw: Pointer?, read: Pointer?, context: Pointer?): Int
    fun eglDestroyContext(display: Pointer, context: Pointer): Int
    fun eglTerminate(display: Pointer): Int
    fun eglGetError(): Int
    fun eglGetProcAddress(name: String): Pointer?
    fun eglQueryString(display: Pointer?, name: Int): String?

    companion object {
        const val EGL_NONE = 0x3038
        const val EGL_OPENGL_API = 0x30A2
        const val EGL_EXTENSIONS = 0x3055
        const val EGL_PLATFORM_SURFACELESS_MESA = 0x31DD
        val INSTANCE: LibEgl by lazy { Native.load("EGL", LibEgl::class.java) }
    }
}
