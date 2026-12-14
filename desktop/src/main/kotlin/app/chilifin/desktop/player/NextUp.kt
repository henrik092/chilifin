package app.chilifin.desktop.player

import app.chilifin.player.NextUpCard
import app.chilifin.player.NextUpTiming
import app.chilifin.player.PlayerPolicy
import app.chilifin.shared.playback.PlayerPrefs

/**
 * Counts consecutive episodes without keyboard or button input, including the current one, and
 * decides with [PlayerPolicy.nextMode] what happens at the end: nothing ("manual"), the
 * "Still watching?" question ("ask") or a countdown of the account's delay ("auto"). The question
 * stays until the viewer explicitly chooses the next episode; a cancelled countdown stays
 * cancelled for this episode. Settings are read whenever a card or end action can apply, so a
 * synced change applies at once without reading settings on idle ticks.
 * When the card appears follows the account's "nextWhen" ([NextUpTiming], the same as Android).
 */
internal class NextUp(private val prefs: () -> PlayerPrefs) {
    private var automaticStarts = 0
    private var card = NextUpCard()
    val asking get() = card.asking

    /** Whether the next episode card is shown, as of the last [update] or [countdown]. */
    val visible get() = card.visible

    fun interaction() {
        automaticStarts = 0
    }

    fun startingEpisode(automatic: Boolean) {
        if (automatic) automaticStarts++ else interaction()
        card = NextUpCard()
    }

    fun cancel() = card.cancel()

    /** Hides the card during the credits; it returns at the end of the episode. */
    fun dismiss() = card.dismiss()

    /** What happens when the episode has ended: [NextUpTiming.CARD], [NextUpTiming.STAY] or [NextUpTiming.LEAVE]. */
    fun endAction(hasNext: Boolean): String =
        if (!hasNext) NextUpTiming.LEAVE else prefs().let { NextUpTiming.atEnd(it.nextWhen, it.autoplay, true) }

    /**
     * Returns the visible countdown, zero to start now, or null when hidden or waiting for input.
     * [position] and [creditsStart] are seconds ([NextUpTiming.creditsStart] of the plan's segments).
     */
    fun update(
        ended: Boolean, position: Double, creditsStart: Double?, hasNext: Boolean,
        nowMs: Long, paused: Boolean = false, episodeChain: Boolean = true,
    ): Int? {
        val canOffer = NextUpTiming.visible(NextUpTiming.CREDITS, hasNext, ended, position, creditsStart)
        if (!canOffer) {
            return card.update(NextUpTiming.NEVER, hasNext, ended, position, creditsStart, "manual", 0, nowMs, paused)
        }
        val p = prefs()
        val mode = PlayerPolicy.nextMode(p.autoplay, if (episodeChain) p.still else 0, automaticStarts + 1)
        return card.update(p.nextWhen, hasNext, ended, position, creditsStart, mode, p.delay, nowMs, paused)
    }

    /** [update] for a title without known credits. */
    fun countdown(ended: Boolean, nowMs: Long): Int? = update(ended, 0.0, null, hasNext = true, nowMs = nowMs)
}
