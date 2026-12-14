package app.chilifin.player

/**
 * "Skip back on resume", optionally only after a minimum pause. Shared by Android, the desktop
 * player and the web bundle. Times are milliseconds from a monotonic clock of the host.
 */
object ResumePolicy {
    /** Largest supported skip. Larger values are invalid, not clamped. */
    const val MAX_AMOUNT_SECONDS = 10

    /**
     * A resume further than this from the paused position means the viewer or the app moved
     * playback while paused (explicit seek, chapter, segment skip, new title). The viewer
     * chose that position, so it is not shifted.
     */
    const val MOVED_TOLERANCE_MS = 1_000L

    /**
     * How far to skip back when the viewer resumes after a pause of [pausedMs].
     * Returns 0 for an invalid or disabled [amountSeconds], a negative [minimumSeconds] and a
     * negative [pausedMs] (no pause recorded, or a clock that went backwards). With
     * [minimumSeconds] 0 every recorded pause counts, even one of 0 ms.
     */
    fun rewindMs(amountSeconds: Int, minimumSeconds: Int, pausedMs: Long): Long {
        if (amountSeconds <= 0 || amountSeconds > MAX_AMOUNT_SECONDS) return 0
        if (minimumSeconds < 0 || pausedMs < 0) return 0
        return if (pausedMs >= minimumSeconds * 1_000L) amountSeconds * 1_000L else 0
    }

    /** The position to resume at; never before the start. */
    fun targetMs(positionMs: Long, rewindMs: Long): Long =
        (positionMs - rewindMs.coerceAtLeast(0)).coerceAtLeast(0)
}

/**
 * One viewer pause at a time. Hosts call [paused] when the viewer pauses running playback and
 * [resumed] when the viewer resumes it, both before changing the player. Everything else
 * (start, buffering, a stream reload, automatic play, the end of a title) never calls them, so it
 * can never trigger a skip. [media] identifies the loaded title; a different title or a position
 * moved by more than [ResumePolicy.MOVED_TOLERANCE_MS] drops the pause. Each pause is used at
 * most once. Not thread-safe: use it from the thread that handles input.
 */
class ResumeTracker {
    private var pausedAtMs = NONE
    private var pausedPositionMs = 0L
    private var pausedMedia: String? = null

    /** True while a viewer pause waits for its resume. */
    val pending: Boolean get() = pausedAtMs != NONE

    /**
     * The viewer paused running playback at [positionMs]. A newer pause replaces an older one.
     * An invalid time or position records nothing.
     */
    fun paused(nowMs: Long, positionMs: Long, media: String) {
        if (nowMs < 0 || positionMs < 0) {
            cancel()
            return
        }
        pausedAtMs = nowMs
        pausedPositionMs = positionMs
        pausedMedia = media
    }

    /** Forget the pending pause, e.g. when the title ends or another one starts. */
    fun cancel() {
        pausedAtMs = NONE
        pausedPositionMs = 0L
        pausedMedia = null
    }

    /**
     * The viewer resumes at [positionMs]. Returns how far to skip back (0 for none) and always
     * consumes the pending pause.
     */
    fun resumed(nowMs: Long, positionMs: Long, media: String, amountSeconds: Int, minimumSeconds: Int): Long {
        val at = pausedAtMs
        val position = pausedPositionMs
        val sameMedia = pausedMedia == media
        cancel()
        if (at == NONE || !sameMedia || positionMs < 0) return 0
        if (positionMs - position > ResumePolicy.MOVED_TOLERANCE_MS ||
            position - positionMs > ResumePolicy.MOVED_TOLERANCE_MS
        ) {
            return 0
        }
        return ResumePolicy.rewindMs(amountSeconds, minimumSeconds, nowMs - at)
    }

    private companion object {
        const val NONE = Long.MIN_VALUE
    }
}
