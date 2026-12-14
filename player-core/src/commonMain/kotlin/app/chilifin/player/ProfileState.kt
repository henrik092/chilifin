package app.chilifin.player

/**
 * Sparse account overrides shared by all clients. Read and write on the UI thread.
 *
 * Jellyfin stores the whole display preferences document. Another device can POST an old
 * snapshot even after we have confirmed a write by reading it back. Keep the latest version
 * of each field locally (including confirmed fields) so a future refresh can repair that loss.
 * An absent field has no version. An explicit reset is a newer, versioned [RESET] marker.
 * A new account has neither overrides nor versions, so merely signing in never writes defaults.
 */
class ProfileState private constructor() {
    private data class Field(val value: String, val time: Long, val pending: Boolean = false) {
        // Two independent devices can edit in the same millisecond. Both must pick the same winner.
        fun newerThan(other: Field) = time > other.time || (time == other.time && value > other.value)
    }

    private val fields = mutableMapOf<String, Field>()
    private var seen = 0L

    fun values() = fields.filterValues { it.value != RESET }.mapValues { it.value.value }
    val hasPending: Boolean get() = fields.values.any { it.pending }
    fun pendingKeys(): Set<String> = fields.filterValues { it.pending }.keys

    /** Only explicit choices create versions. The next edit also wins after a clock rollback. */
    fun select(changes: Map<String, String>, now: Long): Boolean {
        var changed = false
        for ((key, value) in changes) {
            if (!PlayerPolicy.valid(key, value)) continue
            // Re-selecting a pending value offline is a new choice, too.
            seen = maxOf(now.takeIf { it in 1..MAX_TIME } ?: 0L, seen + 1).coerceAtMost(MAX_TIME)
            fields[key] = Field(value, seen, pending = true)
            changed = true
        }
        return changed
    }

    /** Returns only the keys to overlay on the original response. Leave unrelated fields intact. */
    fun merge(remote: Map<String, String?>?): Map<String, String>? {
        val updates = mutableMapOf<String, String>()
        for (key in PlayerPolicy.defaults.keys) {
            val raw = remote?.get(key)
            val time = parseTime(remote?.get(key + STAMP))
            seen = maxOf(seen, time)
            val incoming = raw?.let { Field(it, time) }
            val local = fields[key]
            when {
                local != null && local.time > 0 && (incoming == null || local.newerThan(incoming)) -> {
                    // A missing or older version is an unconfirmed edit or a concurrent overwrite.
                    fields[key] = local.copy(pending = true)
                    updates[key] = local.value
                    updates[key + STAMP] = local.time.toString()
                }
                incoming == null -> fields.remove(key)
                valid(key, incoming) -> fields[key] = incoming
                // Future clients may introduce new options. Retain the last usable value for
                // this device, without re-uploading it over an unsupported, newer selection.
                local != null -> fields[key] = Field(local.value, 0)
            }
        }
        return updates.ifEmpty { null }
    }

    /** A slow tab must not overwrite edits that another tab has already confirmed and cached. */
    fun absorb(cached: String?): Boolean {
        val other = decode(cached)
        var changed = other.seen > seen
        seen = maxOf(seen, other.seen)
        for ((key, incoming) in other.fields) {
            val local = fields[key]
            if (local == null || incoming.newerThan(local) ||
                (local.pending && !incoming.pending && local.time == incoming.time && local.value == incoming.value)
            ) {
                fields[key] = incoming
                changed = true
            }
        }
        return changed
    }

    /** All accepted values are lowercase words, digits, or empty. @ marks an outstanding edit. */
    fun encode(): String = buildString {
        append(VERSION).append(';').append(SEEN).append('=').append(seen)
        for (key in PlayerPolicy.defaults.keys) {
            val field = fields[key] ?: continue
            append(';').append(key).append('=').append(field.value)
            if (field.time > 0) append(if (field.pending) '@' else '#').append(field.time)
        }
    }

    companion object {
        const val CLIENT = "ChiliFin.Playback"
        const val ID = "default"
        private const val STAMP = ".changedAt"
        private const val VERSION = "p1"
        private const val SEEN = "~seen"
        // Reserved for a future "use this device's previous settings" action.
        private const val RESET = "~"
        private const val MAX_TIME = 253402300799999L // end of year 9999 in milliseconds

        private fun valid(key: String, field: Field) =
            key in PlayerPolicy.defaults &&
                (PlayerPolicy.valid(key, field.value) || (field.value == RESET && field.time > 0))

        /** Reject malformed or overflowing timestamps before they can poison the local clock. */
        private fun parseTime(raw: String?): Long {
            if (raw == null || raw.length !in 1..15 || raw.any { it !in '0'..'9' }) return 0L
            return raw.toLongOrNull()?.takeIf { it <= MAX_TIME } ?: 0L
        }

        fun empty() = ProfileState()

        fun decode(cached: String?): ProfileState {
            val state = ProfileState()
            if (cached == null || cached.length > 4096) return state
            val parts = cached.split(';')
            if (parts.firstOrNull() != VERSION) return state
            for (part in parts.drop(1)) {
                val key = part.substringBefore('=', "")
                val rest = part.substringAfter('=', "")
                if (key == SEEN) {
                    state.seen = maxOf(state.seen, parseTime(rest))
                    continue
                }
                if (key !in PlayerPolicy.defaults || key in state.fields) continue
                val at = rest.indexOfAny(charArrayOf('@', '#'))
                val field = if (at < 0) {
                    Field(rest, 0)
                } else {
                    val time = parseTime(rest.substring(at + 1))
                    if (time == 0L) continue
                    Field(rest.substring(0, at), time, rest[at] == '@')
                }
                if (!valid(key, field)) continue
                state.fields[key] = field
                state.seen = maxOf(state.seen, field.time)
            }
            return state
        }
    }
}
