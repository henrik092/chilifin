@file:OptIn(ExperimentalJsExport::class)

import app.chilifin.player.NextUpCard
import app.chilifin.player.NextUpTiming

// When the browser offers the next title. Same rules as Android and the PC, see NextUpTiming.
@JsExport fun nextWhenChoices(): Array<String> = NextUpTiming.choices.toTypedArray()
@JsExport fun creditsStart(types: Array<String>, starts: Array<Double>): Double? =
    NextUpTiming.creditsStart(types.asList(), starts.asList())
@JsExport fun nextUpVisible(nextWhen: String, hasNext: Boolean, ended: Boolean, position: Double, creditsStart: Double?): Boolean =
    NextUpTiming.visible(nextWhen, hasNext, ended, position, creditsStart)
@JsExport fun nextUpAtEnd(nextWhen: String, autoplay: Boolean, hasNext: Boolean): String =
    NextUpTiming.atEnd(nextWhen, autoplay, hasNext)
@JsExport fun nextUpSkipButton(cardVisible: Boolean): Boolean = NextUpTiming.skipButton(cardVisible)

/** One per title, like [NextUpCard]. The clock is performance.now() in milliseconds. */
@JsExport
class NextUpOffer {
    private val card = NextUpCard()
    val visible: Boolean get() = card.visible
    val asking: Boolean get() = card.asking
    fun cancel() = card.cancel()
    fun dismiss() = card.dismiss()
    fun update(
        nextWhen: String,
        hasNext: Boolean,
        ended: Boolean,
        position: Double,
        creditsStart: Double?,
        mode: String,
        delay: Int,
        nowMs: Double,
        paused: Boolean = false,
    ): Int? = card.update(nextWhen, hasNext, ended, position, creditsStart, mode, delay, nowMs.toLong(), paused)
}
