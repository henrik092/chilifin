package app.chilifin.player

/**
 * Clicks on the picture with the shared rule ([PlayerPolicy.mouseAction]): a first click waits
 * [PlayerPolicy.DOUBLE_CLICK_MS]; a second one in that time toggles fullscreen instead, otherwise
 * the first one toggles play/pause when the wait ends. [cancel] drops a waiting click, e.g. when a
 * new title starts or a key acts, so no click lands late on something else.
 */
class VideoClicks(val windowMs: Long = PlayerPolicy.DOUBLE_CLICK_MS.toLong()) {
    /** [action] is "wait" (then call [due] with [token] after [windowMs]), "fullscreen" or null. */
    data class Result(val action: String?, val token: Long, val previousDue: Boolean)

    private var generation = 0L
    private var waitingSince: Long? = null
    private var completedAt: Long? = null

    /** A menu dismissal also consumes further clicks in the same gesture. */
    fun handled(nowMs: Long) {
        cancel()
        completedAt = nowMs
    }

    /**
     * Native desktop acts on press. Release-based adapters pass the time of both edges, so a
     * second press within the window counts even when the mouse is held down for longer.
     * Browsers can tell us that a click starts a fresh gesture after a fullscreen change.
     */
    fun click(nowMs: Long, downMs: Long = nowMs, continuing: Boolean = true): Result {
        val since = waitingSince
        val start = downMs.coerceAtMost(nowMs)
        val completed = completedAt
        if (since == null && continuing && completed != null && start - completed in 0..windowMs) {
            handled(nowMs)
            return Result(null, generation, false)
        }
        val waiting = since != null && start - since in 0..windowMs
        val action = PlayerPolicy.mouseAction(if (waiting) 2 else 1, waiting)
        generation++
        waitingSince = if (action == "wait") nowMs else null
        completedAt = nowMs.takeIf { action == "fullscreen" }
        // The second press may arrive after the deadline on a slow event loop.
        return Result(action, generation, previousDue = since != null && start - since > windowMs)
    }

    /** True once: the waiting click [token] was neither followed by a second click nor cancelled. */
    fun due(token: Long): Boolean {
        if (token != generation || waitingSince == null) return false
        waitingSince = null
        return true
    }

    fun cancel() {
        generation++
        waitingSince = null
    }
}
