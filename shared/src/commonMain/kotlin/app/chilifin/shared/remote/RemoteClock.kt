package app.chilifin.shared.remote

import kotlin.jvm.Synchronized
import kotlin.math.abs
import kotlin.time.TimeSource

/**
 * Estimates the position of a remote playback between two status reads. Port of the phone's
 * `FernUhr` (app/.../ui/handy/HandyFernsteuerung.kt).
 *
 * The target reports its position to the server every few seconds; this device reads the server
 * every 2 s and lets the position run on with its own clock in between. Times ([now]) are
 * milliseconds of a monotonic clock, positions milliseconds.
 *
 * After an own command (seek, pause) the expected state shows at once. For [LOCK_MS] a report that
 * contradicts it is ignored, because it may still be the target's report from before the command.
 */
class RemoteClock {
    private var itemId: String? = null
    private var rawPosition: Long? = null
    private var rawPaused: Boolean? = null
    private var anchorPosition = 0L
    private var anchorTime = 0L
    private var paused = true
    private var duration: Long? = null
    private var lockedUntil = Long.MIN_VALUE
    private var commandOpen = false

    /** A new state read from the server. */
    @Synchronized
    fun report(item: String?, position: Long, isPaused: Boolean, runtime: Long?, now: Long) {
        duration = runtime
        if (item != itemId) {
            itemId = item
            set(position, isPaused, now)
            rawPosition = position
            rawPaused = isPaused
            lockedUntil = Long.MIN_VALUE
            commandOpen = false
            return
        }
        val changed = position != rawPosition || isPaused != rawPaused
        rawPosition = position
        rawPaused = isPaused
        // A failed command can leave the report unchanged, even after the lock expired.
        if (!changed && !(commandOpen && now >= lockedUntil)) return
        val expected = position(now)
        if (now < lockedUntil && (isPaused != paused || abs(position - expected) > LOCK_TOLERANCE_MS)) return
        commandOpen = false
        // Small difference while playing: keep running smoothly instead of jumping back.
        if (isPaused == paused && !isPaused && abs(position - expected) < SMOOTHING_MS) return
        set(position, isPaused, now)
    }

    /** Own seek to [target]. */
    @Synchronized
    fun seeked(target: Long, now: Long) {
        set(clamp(target), paused, now)
        commandOpen = true
        lockedUntil = now + LOCK_MS
    }

    /** Own pause or resume. */
    @Synchronized
    fun pausedSet(p: Boolean, now: Long) {
        set(position(now), p, now)
        commandOpen = true
        lockedUntil = now + LOCK_MS
    }

    @Synchronized
    fun position(now: Long): Long =
        clamp(if (paused) anchorPosition else anchorPosition + (now - anchorTime).coerceAtLeast(0))

    @Synchronized
    fun isPaused(): Boolean = paused

    private fun set(position: Long, p: Boolean, now: Long) {
        anchorPosition = position
        anchorTime = now
        paused = p
    }

    private fun clamp(position: Long): Long {
        val d = duration
        return if (d != null && d > 0) position.coerceIn(0, d) else position.coerceAtLeast(0)
    }

    companion object {
        const val LOCK_MS = 6_000L
        const val LOCK_TOLERANCE_MS = 15_000L
        const val SMOOTHING_MS = 3_000L
    }
}

/** Milliseconds of a monotonic clock, counted from the call. */
fun monotonicMillis(): () -> Long {
    val start = TimeSource.Monotonic.markNow()
    return { start.elapsedNow().inWholeMilliseconds }
}
