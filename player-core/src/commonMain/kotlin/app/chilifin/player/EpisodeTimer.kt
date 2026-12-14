package app.chilifin.player

/**
 * One timer per episode, driven by the host's monotonic clock. Settings can change while a
 * countdown is visible. Changing its length keeps elapsed time. Disabling autoplay or reaching
 * the unattended limit stops the countdown until explicit input. No periodic writes or network.
 */
class EpisodeTimer {
    private var start: Long? = null
    private var cancelled = false
    var asking = false
        private set

    fun cancel() {
        cancelled = true
        start = null
    }

    /** Seeking back hides the card. A previous explicit cancellation still applies to this title. */
    fun hide() {
        start = null
        asking = false
    }

    /** Null means wait for input, zero means start now. [mode] comes from [PlayerPolicy.nextMode]. */
    fun remaining(mode: String, seconds: Int, nowMs: Long, pausedDuringCredits: Boolean = false): Int? {
        // Pausing to read the credits or stepping away cancels automatic playback for this title.
        // An ended player is also paused on some backends. Its end card must still count down.
        if (pausedDuringCredits && mode == "auto") cancel()
        if (cancelled || asking) return null
        if (mode == "ask") {
            asking = true
            return null
        }
        if (mode != "auto") {
            if (start != null) cancel()
            return null
        }
        val from = start ?: nowMs.also { start = it }
        val elapsed = (nowMs - from).coerceAtLeast(0) / 1000
        return (seconds - elapsed).coerceAtLeast(0).toInt()
    }
}
