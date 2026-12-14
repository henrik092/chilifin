package app.chilifin.player

/** A list index always refers to the original host list. Times are seconds. */
data class SegmentWindow(val type: String, val start: Double, val end: Double)

/**
 * The same timeline is used by automatic seeks, the button and the keyboard shortcut.
 * Keep one [SegmentHistory] per title, even if a quality change rebuilt the list of segments.
 * The UI can evaluate a frame repeatedly. Only [SegmentHistory.claim] commits a seek.
 */
class SegmentTimeline(windows: List<SegmentWindow>, private val history: SegmentHistory = SegmentHistory()) {
    private val source = windows
    private val sorted = windows.indices.mapNotNull { i ->
        val w = windows[i]
        val key = PlayerPolicy.segmentKey(w.type) ?: return@mapNotNull null
        if (!w.start.isFinite() || !w.end.isFinite() || w.start < 0 || w.end <= w.start) return@mapNotNull null
        Candidate(i, key, w)
    }.sortedBy { it.window.start }

    private data class Candidate(val index: Int, val key: String, val window: SegmentWindow)

    data class Decision(
        val offer: Int = -1,
        val auto: Int = -1,
        val handled: Int = -1,
        val inOutro: Boolean = false,
    )

    fun at(position: Double, mode: (String) -> String?): Decision {
        if (!position.isFinite()) return Decision()
        var offer = -1
        var auto = -1
        var handled = -1
        var inOutro = false
        for ((index, key, window) in sorted) {
            if (window.start > position) break
            // A seek in the last half second can cost more time than it saves.
            if (position >= window.end - 0.5) continue
            when (mode(key)) {
                "auto" -> if (history.contains(window)) {
                    if (handled < 0) handled = index
                } else if (auto < 0) {
                    auto = index
                }
                "ask" -> if (offer < 0) offer = index
                else -> continue
            }
            if (key == "outro") inOutro = true
        }
        // An automatic jump takes priority over an overlapping prompt. A disabled or
        // previously skipped segment must never hide a different, actionable segment.
        return if (auto >= 0) Decision(auto = auto, inOutro = inOutro)
        else Decision(offer = offer, handled = handled, inOutro = inOutro)
    }

    fun claim(index: Int): Boolean = source.getOrNull(index)?.let { history.claim(it) } == true
}

class SegmentHistory {
    private val skipped = mutableSetOf<SegmentWindow>()
    internal fun contains(window: SegmentWindow) = window in skipped
    internal fun claim(window: SegmentWindow) = skipped.add(window)
}
