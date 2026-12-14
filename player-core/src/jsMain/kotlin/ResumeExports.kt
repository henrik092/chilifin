@file:OptIn(ExperimentalJsExport::class)

import app.chilifin.player.ResumePolicy
import app.chilifin.player.ResumeTracker

// JavaScript numbers cross as Double. A Kotlin Long would not be exportable, and a fractional or
// non-finite number must not be truncated into a valid value.

/** Whole, finite and within Int range, otherwise -1 (invalid for every resume parameter). */
private fun whole(value: Double): Int =
    if (value.isFinite() && value == kotlin.math.floor(value) && value >= Int.MIN_VALUE && value <= Int.MAX_VALUE) {
        value.toInt()
    } else {
        -1
    }

/** Milliseconds as Long; NaN and infinities become -1 (no pause, invalid position). */
private fun millis(value: Double): Long = if (value.isFinite()) kotlin.math.floor(value).toLong() else -1L

/** [ResumePolicy.rewindMs] for the browser. */
@JsExport fun resumeRewindMs(amountSeconds: Double, minimumSeconds: Double, pausedMs: Double): Double =
    ResumePolicy.rewindMs(whole(amountSeconds), whole(minimumSeconds), millis(pausedMs)).toDouble()

/** [ResumePolicy.targetMs] for the browser. */
@JsExport fun resumeTargetMs(positionMs: Double, rewindMs: Double): Double =
    ResumePolicy.targetMs(millis(positionMs).coerceAtLeast(0), millis(rewindMs)).toDouble()

/** Browser bridge to [ResumeTracker]. Times and positions are JavaScript milliseconds. */
@JsExport
class ResumeRewind {
    private val tracker = ResumeTracker()

    val pending: Boolean get() = tracker.pending

    fun paused(nowMs: Double, positionMs: Double, media: String) = tracker.paused(millis(nowMs), millis(positionMs), media)

    fun cancel() = tracker.cancel()

    fun resumed(nowMs: Double, positionMs: Double, media: String, amountSeconds: Double, minimumSeconds: Double): Double =
        tracker.resumed(millis(nowMs), millis(positionMs), media, whole(amountSeconds), whole(minimumSeconds)).toDouble()
}
