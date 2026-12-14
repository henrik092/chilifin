@file:OptIn(ExperimentalJsExport::class)

import app.chilifin.player.SegmentTimeline
import app.chilifin.player.SegmentWindow

/** Rendering a frame never counts as taking its seek. The player claims it in an effect. */
@JsExport
class SegmentSchedule(types: Array<String>, starts: Array<Double>, ends: Array<Double>) {
    private val timeline = SegmentTimeline(
        types.indices.map { i ->
            SegmentWindow(types[i], starts.getOrNull(i) ?: Double.NaN, ends.getOrNull(i) ?: Double.NaN)
        },
    )

    fun active(
        position: Double,
        intro: String,
        outro: String,
        recap: String,
        preview: String,
        commercial: String,
    ): Int {
        val decision = timeline.at(position) { key ->
            when (key) {
                "skip" -> intro
                "outro" -> outro
                "recap" -> recap
                "preview" -> preview
                "commercial" -> commercial
                else -> null
            }
        }
        return maxOf(decision.offer, decision.auto)
    }

    fun claim(index: Int): Boolean = timeline.claim(index)
}
