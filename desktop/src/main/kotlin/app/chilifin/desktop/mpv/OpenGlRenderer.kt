package app.chilifin.desktop.mpv

import com.sun.jna.Memory
import com.sun.jna.Pointer
import com.sun.jna.Structure
import org.lwjgl.glfw.GLFW
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL30

/** `struct mpv_opengl_init_params` (client API 2.x: no `extra_exts` any more). */
@Structure.FieldOrder("get_proc_address", "get_proc_address_ctx")
class MpvOpenGlInitParams(
    @JvmField var get_proc_address: LibMpv.GetProcAddress?,
    @JvmField var get_proc_address_ctx: Pointer? = null,
) : Structure()

/**
 * GLFW is process-wide: `glfwTerminate` would destroy every GLFW window, including the hidden one
 * of a player that was opened while the previous one was still closing. So GLFW is initialised
 * once and never terminated; each player only creates and destroys its own window. The lock keeps
 * window creation and destruction from different render threads apart.
 */
private object GlfwRuntime {
    val lock = Any()
    private var initialised = false

    fun ensureInit() = synchronized(lock) {
        if (!initialised) {
            check(GLFW.glfwInit()) { "glfwInit failed" }
            initialised = true
        }
    }
}

/** Where the OpenGL context for mpv comes from. */
enum class GlContextKind {
    /** Hidden GLFW window: GLX on Linux/X11, WGL on Windows. The portable choice. */
    GLFW,

    /** Linux only: EGL without any window (Mesa surfaceless), always on the real GPU. */
    EGL_SURFACELESS,
}

/**
 * Approach (a): mpv's OpenGL render API. mpv converts and scales the frame on the GPU into an
 * own framebuffer object in an own offscreen context; the result is read back into a
 * [VideoFrame] with glReadPixels and drawn by Compose like in the software path. Skia's own
 * context is not touched: Compose has no public API for it, and on Windows Skia draws with
 * Direct3D, not OpenGL.
 */
class OpenGlRenderer(
    player: MpvPlayer,
    onNewFrame: () -> Unit,
    private val contextKind: GlContextKind = GlContextKind.GLFW,
) : VideoRenderer(player, onNewFrame) {
    override val name = "gl-" + contextKind.name.lowercase()

    private var glfwWindow = 0L
    private var eglDisplay: Pointer? = null
    private var eglContext: Pointer? = null
    private var fbo = 0
    private var texture = 0
    private var fboWidth = 0
    private var fboHeight = 0
    var glRenderer: String = ""
        private set

    /** Mesa's CPU rasterizers: OpenGL works, but costs more CPU than the software path. */
    val isSoftwareGl: Boolean
        get() = listOf("llvmpipe", "softpipe", "swrast", "software rasterizer").any { glRenderer.lowercase().contains(it) }

    private lateinit var procAddress: (String) -> Long
    // Kept in fields: mpv holds the function pointer for the lifetime of the render context.
    private val getProcAddress = LibMpv.GetProcAddress { _, name ->
        val address = procAddress(name)
        if (address == 0L) null else Pointer(address)
    }
    private val initParams = MpvOpenGlInitParams(getProcAddress)
    private val fboParam = Memory(16)
    private val flipY = intPtr(0)
    // Kept in a field: a temporary could be collected before mpv has read it.
    private val apiType = cString("opengl")

    override fun createContext(): Pointer {
        when (contextKind) {
            GlContextKind.GLFW -> createGlfwContext()
            GlContextKind.EGL_SURFACELESS -> createEglContext()
        }
        glRenderer = "${GL11.glGetString(GL11.GL_RENDERER)} / ${GL11.glGetString(GL11.GL_VERSION)}"
        println("OpenGL for mpv ($name): $glRenderer")
        initParams.write()
        return createRenderContext(
            RenderParams(
                LibMpv.RENDER_PARAM_API_TYPE to apiType,
                LibMpv.RENDER_PARAM_OPENGL_INIT_PARAMS to initParams.pointer,
            )
        )
    }

    private fun createGlfwContext() {
        GlfwRuntime.ensureInit()
        synchronized(GlfwRuntime.lock) {
            GLFW.glfwDefaultWindowHints()
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE)
            glfwWindow = GLFW.glfwCreateWindow(16, 16, "ChiliFin mpv", 0L, 0L)
        }
        check(glfwWindow != 0L) { "glfwCreateWindow failed" }
        GLFW.glfwMakeContextCurrent(glfwWindow)
        procAddress = { GLFW.glfwGetProcAddress(it) }
        GL.createCapabilities()
    }

    private fun createEglContext() {
        val egl = LibEgl.INSTANCE
        val display = egl.eglGetPlatformDisplay(LibEgl.EGL_PLATFORM_SURFACELESS_MESA, null, longArrayOf(LibEgl.EGL_NONE.toLong()))
            ?: error("no EGL surfaceless display: 0x${egl.eglGetError().toString(16)}")
        eglDisplay = display
        check(egl.eglInitialize(display, IntArray(1), IntArray(1)) != 0) { "eglInitialize failed" }
        check(egl.eglBindAPI(LibEgl.EGL_OPENGL_API) != 0) { "eglBindAPI failed" }
        // No config and no surface: EGL_KHR_no_config_context and EGL_KHR_surfaceless_context.
        val context = egl.eglCreateContext(display, null, null, intArrayOf(LibEgl.EGL_NONE))
            ?: error("eglCreateContext failed: 0x${egl.eglGetError().toString(16)}")
        eglContext = context
        check(egl.eglMakeCurrent(display, null, null, context) != 0) { "eglMakeCurrent failed" }
        procAddress = { egl.eglGetProcAddress(it)?.let(Pointer::nativeValue) ?: 0L }
        // LWJGL resolves its GL functions through libGL; with libglvnd those dispatch to whatever
        // context is current, EGL ones included.
        GL.createCapabilities()
    }

    private fun ensureFbo(width: Int, height: Int) {
        if (fbo != 0 && width == fboWidth && height == fboHeight) return
        if (fbo != 0) {
            GL30.glDeleteFramebuffers(fbo)
            GL11.glDeleteTextures(texture)
        }
        texture = GL11.glGenTextures()
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture)
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L)
        fbo = GL30.glGenFramebuffers()
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo)
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texture, 0)
        val status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER)
        check(status == GL30.GL_FRAMEBUFFER_COMPLETE) { "FBO incomplete: 0x${status.toString(16)}" }
        fboWidth = width
        fboHeight = height
    }

    override fun renderInto(frame: VideoFrame) {
        ensureFbo(frame.width, frame.height)
        fboParam.setInt(0, fbo)
        fboParam.setInt(4, frame.width)
        fboParam.setInt(8, frame.height)
        fboParam.setInt(12, 0) // internal_format: unknown
        val params = RenderParams(
            LibMpv.RENDER_PARAM_OPENGL_FBO to fboParam,
            LibMpv.RENDER_PARAM_FLIP_Y to flipY,
        )
        val r = lib.mpv_render_context_render(renderContext!!, params.memory)
        if (r < 0) {
            System.err.println("gl render failed: ${lib.mpv_error_string(r)}")
            return
        }
        // Synchronous read-back into the bitmap. A PBO ring would hide the wait, see docs/plan.md.
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo)
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 4)
        GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, frame.stride / 4)
        GL11.glReadPixels(0, 0, frame.width, frame.height, GL12.GL_BGRA, GL11.GL_UNSIGNED_BYTE, frame.address)
    }

    override fun releaseResources() {
        if (fbo != 0) {
            GL30.glDeleteFramebuffers(fbo)
            GL11.glDeleteTextures(texture)
        }
        GL.setCapabilities(null)
        if (glfwWindow != 0L) {
            GLFW.glfwMakeContextCurrent(0L)
            synchronized(GlfwRuntime.lock) { GLFW.glfwDestroyWindow(glfwWindow) }
            glfwWindow = 0L
        }
        val display = eglDisplay
        val context = eglContext
        if (display != null && context != null) {
            val egl = LibEgl.INSTANCE
            egl.eglMakeCurrent(display, null, null, null)
            egl.eglDestroyContext(display, context)
            // No eglTerminate: the surfaceless display is the same handle for the whole process,
            // terminating it would break the context of a player opened in the meantime.
        }
    }
}
