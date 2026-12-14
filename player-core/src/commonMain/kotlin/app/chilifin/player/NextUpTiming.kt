package app.chilifin.player

/**
 * When a player offers the next title. Shared by Android (TV and phone), the PC and the browser,
 * so the account field [KEY] ("nextWhen") means the same everywhere. Wire values and their
 * Android counterpart (Wholphin's `ShowNextUpWhen`, Android's default is also the default here):
 *
 * - [END] "end" = END_OF_PLAYBACK: card and countdown when playback has ended.
 * - [CREDITS] "credits" = DURING_CREDITS: card and countdown from the start of the credits (the
 *   earliest Outro segment) to the end. The countdown runs during the credits and may start the
 *   next title before they are over. Without an Outro segment this is the same as [END].
 * - [NEVER] "never" = NEXT_UP_NEVER: no card. At the end the player stays with its controls when
 *   autoplay is on and closes when it is off (Wholphin's behavior; nothing starts on its own).
 *
 * Precedence, the same on every player:
 * - The countdown ([EpisodeTimer]) starts when the card appears; [PlayerPolicy.nextMode] decides
 *   between countdown, "Still watching?" and manual. A delay of 0 starts the next title at once.
 * - Seeking back before the credits hides the card and resets its countdown. An explicit cancel
 *   still applies to this title. A dismissed card (Back during the credits) returns at the end.
 * - The timing does not depend on the Outro skip mode. Auto-skipping the credits still jumps; the
 *   card stays, because the position is still after the credits start.
 * - While the card is visible, no segment skip button is shown; the card is the way out.
 * - Without a next title there is no card and the player closes at the end.
 */
object NextUpTiming {
    const val KEY = "nextWhen"
    const val END = "end"
    const val CREDITS = "credits"
    const val NEVER = "never"
    val choices = listOf(END, CREDITS, NEVER)

    /** [atEnd] results */
    const val CARD = "card"
    const val STAY = "stay"
    const val LEAVE = "leave"

    private fun normalized(nextWhen: String) = if (nextWhen in choices) nextWhen else END

    /** Start of the credits in seconds: the earliest Outro segment. [types] are Jellyfin names, any case. */
    fun creditsStart(types: List<String>, starts: List<Double>): Double? =
        types.indices
            .filter { types[it].equals("outro", ignoreCase = true) && it < starts.size && starts[it].isFinite() }
            .minOfOrNull { starts[it].coerceAtLeast(0.0) }

    /** Whether the card for the next title (and its countdown) is offered now. */
    fun visible(nextWhen: String, hasNext: Boolean, ended: Boolean, position: Double, creditsStart: Double?): Boolean {
        if (!hasNext) return false
        return when (normalized(nextWhen)) {
            NEVER -> false
            CREDITS -> ended || (creditsStart != null && position >= creditsStart)
            else -> ended
        }
    }

    /** What happens when playback has ended: [CARD], [STAY] (with controls) or [LEAVE]. */
    fun atEnd(nextWhen: String, autoplay: Boolean, hasNext: Boolean): String = when {
        !hasNext -> LEAVE
        normalized(nextWhen) != NEVER -> CARD
        autoplay -> STAY
        else -> LEAVE
    }

    /** A segment skip button may show only while the card is hidden. */
    fun skipButton(cardVisible: Boolean): Boolean = !cardVisible
}

/**
 * The next-title card of one title: [NextUpTiming] for when, [EpisodeTimer] for the countdown.
 * Create one per title. Call [update] on each player tick from the UI thread.
 */
class NextUpCard {
    private val timer = EpisodeTimer()
    private var dismissed = false
    private var heldAtEnd = false

    var visible = false
        private set
    val asking: Boolean get() = visible && timer.asking

    /** Explicit "cancel countdown": the card stays, nothing starts on its own for this title. */
    fun cancel() = timer.cancel()

    /** Hide the card during the credits (Back). It returns when playback ends. */
    fun dismiss() {
        dismissed = true
        hide()
    }

    private fun hide() {
        if (visible) timer.hide()
        visible = false
    }

    /**
     * Remaining seconds of the countdown, 0 to start the next title now, or null while the card is
     * hidden or waits for input. [mode] comes from [PlayerPolicy.nextMode], [delay] is the account delay.
     */
    fun update(
        nextWhen: String,
        hasNext: Boolean,
        ended: Boolean,
        position: Double,
        creditsStart: Double?,
        mode: String,
        delay: Int,
        nowMs: Long,
        paused: Boolean = false,
    ): Int? {
        // mpv keep-open and a paused HTML video can remain paused when seeking back from
        // the end. Hold the card until Play, preserving any explicit cancellation for the title.
        heldAtEnd = ended || (heldAtEnd && paused)
        if (!NextUpTiming.visible(nextWhen, hasNext, ended, position, creditsStart) || (dismissed && !ended)) {
            hide()
            return null
        }
        visible = true
        if (!ended && heldAtEnd) {
            timer.hide()
            return null
        }
        return timer.remaining(mode, delay, nowMs, pausedDuringCredits = paused && !ended)
    }
}
