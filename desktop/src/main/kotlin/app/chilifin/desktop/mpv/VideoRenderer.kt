package app.chilifin.desktop.mpv

import com.sun.jna.CallbackThreadInitializer
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.PointerByReference
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Running numbers for the stats line and the measurements in docs/plan.md. */
class RenderStats {
    val framesRendered = AtomicLong()
    val renderNanosTotal = AtomicLong()
    @Volatile var lastRenderMs = 0.0
}

/**
 * Pulls frames from mpv's render API on an own thread and hands them to the UI through
 * [frames]. Subclasses only differ in how a frame gets into CPU memory.
 */
abstract class VideoRenderer(
    protected val player: MpvPlayer,
    private val onNewFrame: () -> Unit,
) : AutoCloseable {
    val frames = FrameExchange()
    val stats = RenderStats()
    abstract val name: String

    protected val lib = LibMpv.INSTANCE
    protected var renderContext: Pointer? = null

    private val lock = ReentrantLock()
    private val wake = lock.newCondition()
    private var pendingUpdate = false
    @Volatile private var running = true
    @Volatile private var targetWidth = 0
    @Volatile private var targetHeight = 0
    private var renderedWidth = 0
    private var renderedHeight = 0

    // Kept in a field so the JVM does not collect the callback while mpv holds it. mpv calls it
    // from its own threads: attach them once as daemons instead of per call, so they never hold
    // up the JVM's exit.
    private val updateCallback = LibMpv.UpdateCallback { signal() }.also {
        Native.setCallbackThreadInitializer(it, CallbackThreadInitializer(true, false, "mpv-update"))
    }
    private val thread = Thread(::loop, "mpv-render").apply { isDaemon = true }

    private val contextReady = java.util.concurrent.CountDownLatch(1)
    @Volatile private var startError: Throwable? = null

    /**
     * Starts the render thread and waits until the render context exists. Only then may the
     * player load a file; otherwise mpv's `vo=libmpv` finds no context and gives up.
     */
    fun start() {
        thread.start()
        contextReady.await()
        startError?.let { throw IllegalStateException("$name renderer failed to start", it) }
    }

    /** Size of the video area in pixels; mpv scales and letterboxes into it. */
    fun setTargetSize(width: Int, height: Int) {
        if (width == targetWidth && height == targetHeight) return
        targetWidth = width
        targetHeight = height
        signal()
    }

    private fun signal() = lock.withLock {
        pendingUpdate = true
        wake.signal()
    }

    /** Runs on the render thread. Creates the context (and whatever it needs, e.g. OpenGL). */
    protected abstract fun createContext(): Pointer

    /** Runs on the render thread: let mpv render the current frame into [frame]. */
    protected abstract fun renderInto(frame: VideoFrame)

    /** Runs on the render thread after the render context has been freed. */
    protected open fun releaseResources() {}

    private fun loop() {
        try {
            val ctx = try {
                createContext().also {
                    renderContext = it
                    lib.mpv_render_context_set_update_callback(it, updateCallback, null)
                }
            } catch (t: Throwable) { // not a coroutine: render thread
                startError = t
                return
            } finally {
                contextReady.countDown()
            }
            while (running) {
                lock.withLock {
                    while (!pendingUpdate && running) wake.await()
                    pendingUpdate = false
                }
                if (!running) break
                val flags = lib.mpv_render_context_update(ctx)
                val w = targetWidth
                val h = targetHeight
                val resized = w != renderedWidth || h != renderedHeight
                if (w <= 0 || h <= 0) continue
                // A resize must redraw even without a new video frame (e.g. while paused).
                if (flags and LibMpv.RENDER_UPDATE_FRAME == 0L && !resized) continue
                val frame = frames.acquire(w, h)
                val t0 = System.nanoTime()
                renderInto(frame)
                val dt = System.nanoTime() - t0
                stats.renderNanosTotal.addAndGet(dt)
                stats.framesRendered.incrementAndGet()
                stats.lastRenderMs = dt / 1e6
                renderedWidth = w
                renderedHeight = h
                frames.publish(frame)
                lib.mpv_render_context_report_swap(ctx)
                if (stats.framesRendered.get() == 1L) {
                    val sinceStart = System.currentTimeMillis() -
                        java.lang.management.ManagementFactory.getRuntimeMXBean().startTime
                    println("first video frame $sinceStart ms after JVM start")
                }
                onNewFrame()
            }
        } catch (t: Throwable) { // not a coroutine: render thread
            System.err.println("render thread failed: $t")
            t.printStackTrace()
        } finally {
            renderContext?.let {
                lib.mpv_render_context_set_update_callback(it, null, null)
                lib.mpv_render_context_free(it)
            }
            renderContext = null
            releaseResources()
        }
    }

    /** Stops the render thread and frees the render context. Close the [player] afterwards. */
    override fun close() {
        running = false
        signal()
        thread.join(3000)
        frames.close()
    }

    /**
     * Native `mpv_render_param[]`: pairs of (int type, void *data), 16 bytes each on 64-bit,
     * terminated by type 0. Values must stay reachable until the call has returned.
     */
    protected class RenderParams(vararg params: Pair<Int, Pointer?>) {
        val memory = Memory(16L * (params.size + 1)).apply { clear() }

        init {
            params.forEachIndexed { i, (type, data) ->
                memory.setInt(16L * i, type)
                memory.setPointer(16L * i + 8, data)
            }
        }
    }

    protected fun cString(s: String): Memory = Memory(s.length + 1L).apply { setString(0, s, "UTF-8") }

    protected fun intPtr(v: Int): Memory = Memory(4).apply { setInt(0, v) }

    protected fun createRenderContext(params: RenderParams): Pointer {
        val ref = PointerByReference()
        val r = lib.mpv_render_context_create(ref, player.handle, params.memory)
        if (r < 0) error("mpv_render_context_create ($name) failed: ${lib.mpv_error_string(r)}")
        return ref.value
    }

    companion object {
        init {
            check(Native.POINTER_SIZE == 8) { "64-bit JVM required" }
        }
    }
}
