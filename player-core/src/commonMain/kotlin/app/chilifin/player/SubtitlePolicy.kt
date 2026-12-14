package app.chilifin.player

/** Stream identity while a server adds an external subtitle and renumbers tracks. */
data class SourceTrack(
    val index: Int,
    val subtitle: Boolean,
    val external: Boolean,
    val path: String?,
    val language: String?,
    val codec: String?,
    val title: String?,
    val forced: Boolean,
    val hearingImpaired: Boolean,
)

/** Only the indices leave this operation. File paths and provider data stay in memory. */
data class SubtitleUpdate(val indexMap: Map<Int, Int>, val addedIndex: Int?)

object SubtitlePolicy {
    private data class Identity(
        val subtitle: Boolean,
        val external: Boolean,
        val path: String? = null,
        val language: String? = null,
        val codec: String? = null,
        val title: String? = null,
        val forced: Boolean = false,
        val hearingImpaired: Boolean = false,
    )

    /** Embedded tracks keep their order. A server may hide the file path of an external track. */
    private fun SourceTrack.identity(): Identity = when {
        !external -> Identity(subtitle, false)
        !path.isNullOrBlank() -> Identity(subtitle, true, path)
        else -> Identity(
            subtitle, true,
            language = language?.let(PlayerPolicy::language),
            codec = codec?.lowercase(),
            title = title,
            forced = forced,
            hearingImpaired = hearingImpaired,
        )
    }

    /** Pair duplicate descriptions in file order. Do not equate streams via their old number. */
    fun refresh(before: List<SourceTrack>, after: List<SourceTrack>, language: String?): SubtitleUpdate {
        val available = mutableMapOf<Identity, ArrayDeque<Int>>()
        for (track in after.sortedBy { it.index }) {
            available.getOrPut(track.identity()) { ArrayDeque() }.addLast(track.index)
        }
        val mapped = buildMap {
            for (track in before.sortedBy { it.index }) {
                val newIndex = available[track.identity()]?.removeFirstOrNull() ?: continue
                put(track.index, newIndex)
            }
        }
        val kept = mapped.values.toSet()
        val added = after.filter { it.external && it.subtitle && it.index !in kept }
        val wanted = PlayerPolicy.subtitleSearchCode(language)
        val selected = added.firstOrNull {
            wanted != null && wanted == PlayerPolicy.subtitleSearchCode(it.language)
        } ?: added.firstOrNull()
        return SubtitleUpdate(mapped, selected?.index)
    }

    /** The best file match wins, with a stable order for equal provider results. */
    fun <T> rank(
        results: List<T>,
        hashMatch: (T) -> Boolean,
        rating: (T) -> Number?,
        downloads: (T) -> Number?,
    ): List<T> = results.sortedWith(
        compareByDescending<T>(hashMatch)
            .thenByDescending { rating(it)?.toDouble()?.takeIf(Double::isFinite) }
            .thenByDescending { downloads(it)?.toDouble()?.takeIf(Double::isFinite) },
    )
}
