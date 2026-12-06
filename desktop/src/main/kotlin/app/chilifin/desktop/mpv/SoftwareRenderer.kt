package app.chilifin.desktop.mpv

import com.sun.jna.Memory
import com.sun.jna.Pointer

/**
 * Approach (c): mpv's software render API (`MPV_RENDER_API_TYPE_SW`). mpv scales and converts
 * the frame on the CPU straight into the frame memory Compose draws. No OpenGL anywhere, so the same on
 * Linux and Windows and independent of Skia's backend (OpenGL on Linux, Direct3D on Windows).
 */
class SoftwareRenderer(player: MpvPlayer, onNewFrame: () -> Unit) : VideoRenderer(player, onNewFrame) {
    override val name = "sw"

    private val size = Memory(8)
    private val stride = Memory(8)
    private val format = cString("bgr0") // byte order B, G, R, X = Skia's BGRA_8888 on little endian

    override fun createContext(): Pointer {
        val apiType = cString("sw")
        return createRenderContext(RenderParams(LibMpv.RENDER_PARAM_API_TYPE to apiType))
    }

    override fun renderInto(frame: VideoFrame) {
        size.setInt(0, frame.width)
        size.setInt(4, frame.height)
        stride.setLong(0, frame.stride.toLong())
        val params = RenderParams(
            LibMpv.RENDER_PARAM_SW_SIZE to size,
            LibMpv.RENDER_PARAM_SW_FORMAT to format,
            LibMpv.RENDER_PARAM_SW_STRIDE to stride,
            LibMpv.RENDER_PARAM_SW_POINTER to Pointer(frame.address),
        )
        val r = lib.mpv_render_context_render(renderContext!!, params.memory)
        if (r < 0) System.err.println("sw render failed: ${lib.mpv_error_string(r)}")
    }
}
