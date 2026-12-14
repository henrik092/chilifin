package app.chilifin.player

/** Chapter navigation in seconds. A small tolerance bridges rounding differences between players. */
object ChapterPolicy {
    fun target(starts: List<Double>, position: Double, next: Boolean, restartWindow: Double = 3.0): Double? {
        if (position < 0 || !position.isFinite()) return null
        val chapters = starts.filter { it.isFinite() && it >= 0 }.sorted().fold(mutableListOf<Double>()) { list, start ->
            if (list.isEmpty() || start - list.last() >= 0.5) list.add(start)
            list
        }
        if (chapters.size < 2) return null
        if (next) return chapters.firstOrNull { it > position + 0.5 }
        val index = chapters.indexOfLast { it <= position + 0.25 }
        val current = chapters.getOrNull(index) ?: return null
        // Previous restarts the current chapter, or steps back if it just started.
        if (position - current > restartWindow) return current
        return chapters.getOrNull(index - 1) ?: current.takeIf { position > it + 0.5 }
    }
}
