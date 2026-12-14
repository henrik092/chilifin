package app.chilifin.player.browse

/** The server can add, remove or temporarily omit a library between two visits. */
object HomeRows {
    fun order(available: List<String>, saved: List<String>): List<String> {
        val remaining = available.filter { it.isNotBlank() }.toMutableSet()
        return saved.filter { remaining.remove(it) } + remaining
    }

    /** Move one row at a time. A stale selection or a disabled arrow does nothing. */
    fun move(ordered: List<String>, id: String, delta: Int): List<String> {
        val i = ordered.indexOf(id)
        if (delta !in listOf(-1, 1) || i < 0 || i + delta !in ordered.indices) return ordered
        return ordered.toMutableList().apply {
            this[i] = this[i + delta]
            this[i + delta] = id
        }
    }

    fun toggle(hidden: List<String>, id: String): List<String> =
        if (id in hidden) hidden.filterNot { it == id } else hidden + id
}
