package app.chilifin.player.browse

/** Jellyfin expects the zero-based destination in the server order. A filtered or sorted
 * position is not a server position. Only move entries that can be identified unambiguously. */
object PlaylistMoves {
    fun destination(index: Int, delta: Int, count: Int, original: Boolean, filter: String): Int? {
        if (!original || filter.isNotEmpty() || index !in 0 until count || (delta != -1 && delta != 1)) return null
        return (index + delta).takeIf { it in 0 until count }
    }

    fun uniqueIds(ids: List<String?>): Set<String> =
        ids.filterNotNull().filter { it.isNotBlank() }.groupingBy { it.lowercase() }.eachCount().filterValues { it == 1 }.keys
}
