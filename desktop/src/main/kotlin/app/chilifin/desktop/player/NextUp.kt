package app.chilifin.desktop.player

import app.chilifin.shared.store.PlaybackSettings

/** Counts consecutive episodes without keyboard or button input, including the first one.
 * The question stays put until the viewer explicitly chooses the next episode. */
internal class NextUp(private val settings: PlaybackSettings) {
    private var automaticStarts = 0
    private var cancelled = false
    private var countdownStart: Long? = null
    var asking = false
        private set

    fun interaction() {
        automaticStarts = 0
    }

    fun startingEpisode(automatic: Boolean) {
        if (automatic) automaticStarts++ else interaction()
        cancelled = false
        asking = false
        countdownStart = null
    }

    fun cancel() {
        cancelled = true
        countdownStart = null
    }

    /** Returns the visible countdown, zero to start now, or null when waiting for input. */
    fun countdown(ended: Boolean, nowMs: Long): Int? {
        if (!ended) {
            countdownStart = null
            asking = false
            return null
        }
        if (cancelled || !settings.autoPlayNext) return null
        val limit = settings.stillWatchingEpisodes
        if (asking || (limit > 0 && automaticStarts + 1 >= limit)) {
            asking = true
            return null
        }
        val start = countdownStart ?: nowMs.also { countdownStart = it }
        return (PlayerController.AUTO_NEXT_SECONDS - (nowMs - start) / 1000).coerceAtLeast(0).toInt()
    }
}
