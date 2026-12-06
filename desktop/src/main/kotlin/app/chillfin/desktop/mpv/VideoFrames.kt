package app.chillfin.desktop.mpv

import com.sun.jna.Memory
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

/**
 * One video frame in native memory, in the pixel layout Skia draws directly (BGRA, opaque).
 * mpv writes into [address]: the software renderer directly, the OpenGL renderer via
 * glReadPixels. Pointer and stride are aligned to 64 bytes, as mpv's software renderer asks.
 * The first try rendered into a Skia bitmap's own memory and corrupted the heap with libmpv
 * 0.37 (cause not proven, most likely the missing 64-byte alignment).
 */
class VideoFrame(val width: Int, val height: Int) : AutoCloseable {
    val stride: Int = (width * 4 + 63) / 64 * 64
    private val byteSize = stride.toLong() * height
    private val memory = Memory(byteSize + 64)
    val address: Long = com.sun.jna.Pointer.nativeValue(memory.align(64))
    private val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)

    // Skia wants an owner object for memory it does not manage; the memory is ours anyway.
    private val owner = org.jetbrains.skia.Bitmap()

    /**
     * A Skia image that reads the pixels in place (no copy). Valid as long as nobody writes
     * into the frame; [FrameExchange] guarantees that for the frame the UI is drawing.
     */
    fun makeImage(): Pair<Data, Image> {
        val data = Data.makeWithoutCopy(address, byteSize.toInt(), owner)
        return data to Image.makeRaster(info, data, stride)
    }

    override fun close() {
        owner.close()
        memory.close()
    }
}

/**
 * Triple buffering between the render thread (writes) and the UI thread (draws).
 * The render thread never writes into the frame the UI currently draws or the newest one.
 */
class FrameExchange : AutoCloseable {
    private val lock = Any()
    private val pool = ArrayList<VideoFrame>(3)
    private var latest: VideoFrame? = null
    private var displayed: VideoFrame? = null

    /** Render thread: a frame of the given size that nobody reads at the moment. */
    fun acquire(width: Int, height: Int): VideoFrame = synchronized(lock) {
        pool.removeAll { f ->
            val stale = (f.width != width || f.height != height) && f !== latest && f !== displayed
            if (stale) f.close()
            stale
        }
        pool.firstOrNull { it !== latest && it !== displayed && it.width == width && it.height == height }
            ?: VideoFrame(width, height).also { pool += it }
    }

    /** Render thread: [frame] is complete and becomes the newest one. */
    fun publish(frame: VideoFrame) = synchronized(lock) {
        latest = frame
    }

    /** UI thread: the newest complete frame; it stays protected until the next call. */
    fun current(): VideoFrame? = synchronized(lock) {
        displayed = latest
        latest
    }

    /** For the stats line only; does not protect anything. */
    fun latestSize(): String = synchronized(lock) { latest?.let { "${it.width}x${it.height}" } ?: "-" }

    override fun close() = synchronized(lock) {
        pool.forEach { it.close() }
        pool.clear()
        latest = null
        displayed = null
    }
}
