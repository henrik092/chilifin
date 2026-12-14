package app.chilifin.desktop.player

import app.chilifin.player.SegmentHistory
import app.chilifin.player.SegmentTimeline
import app.chilifin.player.SegmentWindow
import app.chilifin.shared.playback.PlayerPrefs
import app.chilifin.shared.playback.Segment

/**
 * The account's choice per segment type: "ask" shows a skip button, "auto" skips once per
 * segment of the current title, "off" ignores the segment. A segment the player already skipped
 * by itself is left alone afterwards, also when the viewer goes back into it. One instance per
 * player; [reset] when a new title starts.
 */
internal class SegmentRules {
    data class Decision(
        /** Segment the skip button offers now. */
        val skippable: Segment? = null,
        /** Segment to skip right now (seek to its end). */
        val autoSkip: Segment? = null,
        /** An outro that is not ignored is running (the next episode card may show). */
        val inOutro: Boolean = false,
    )

    private var history = SegmentHistory()
    private var previous: List<Segment> = emptyList()
    private var timeline = SegmentTimeline(emptyList(), history)

    fun reset() {
        history = SegmentHistory()
        previous = emptyList()
        timeline = SegmentTimeline(emptyList(), history)
    }

    fun evaluate(segments: List<Segment>, position: Double, prefs: PlayerPrefs): Decision {
        if (segments !== previous) {
            previous = segments
            timeline = SegmentTimeline(segments.map { SegmentWindow(it.type.serialName, it.start, it.end) }, history)
        }
        val step = timeline.at(position, prefs.segmentModes::get)
        return Decision(
            skippable = segments.getOrNull(step.offer),
            autoSkip = segments.getOrNull(step.auto)?.takeIf { timeline.claim(step.auto) },
            inOutro = step.inOutro,
        )
    }
}
