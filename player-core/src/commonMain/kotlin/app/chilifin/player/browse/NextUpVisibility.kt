package app.chilifin.player.browse

import kotlin.time.Instant
import kotlin.uuid.Uuid

/** Android stores local times and hyphenated UUIDs in the removeNextUp preference. */
class NextUpVisibility(removals: Map<String, String>) {
    private val hidden = buildMap<String, Instant> {
        for ((series, time) in removals) {
            val stamp = localTime(time) ?: continue
            val key = seriesKey(series)
            val previous = get(key)
            if (previous == null || stamp > previous) put(key, stamp)
        }
    }

    /** Check the next episode first, then the most recently played episode if still hidden. */
    fun visible(series: String, lastPlayed: String?): Boolean {
        val since = hidden[seriesKey(series)] ?: return true
        val played = lastPlayed?.let(::localTime) ?: return false
        return played > since
    }

    companion object {
        @OptIn(kotlin.uuid.ExperimentalUuidApi::class) // Android uses Kotlin language level 2.3.
        fun seriesKey(id: String): String = Uuid.parseOrNull(id.trim())?.toString() ?: id.trim()

        // Compare wall clocks on one fixed offset. The SDK adapters supply local times.
        // Java LocalDateTime omits zero seconds and can include up to nine fractional digits.
        private fun localTime(raw: String): Instant? {
            val time = raw.trim()
            val seconds = if (time.length == 16) "$time:00" else time
            return Instant.parseOrNull("${seconds}Z")
        }
    }
}
