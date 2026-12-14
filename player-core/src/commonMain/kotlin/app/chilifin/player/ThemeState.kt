package app.chilifin.player

/**
 * The account color theme of one server and user, shared by every ChiliFin client through
 * Jellyfin display preferences (id [ID], client [CLIENT], fields `theme` and `changedAt`).
 * This class holds the merge rules; the Android, desktop and browser wrappers only do I/O and
 * keep their own cache formats.
 *
 * - [theme] is the last usable theme name, or null while nothing is known. A null theme means
 *   "host default" and is never written.
 * - Only an explicit [select] creates a pending edit with a timestamp ([pendingAt]); it is the
 *   only source of uploads. A plain cached or server value never causes a write.
 * - [merge] compares a pending edit with the server: confirmed, still to be written, or replaced
 *   by a newer remote edit. A newer remote theme this version cannot render retires the edit
 *   but keeps the local theme as fallback.
 * - After a successful write the caller passes the written fields to [confirm]. An edit made
 *   while the write was running stays pending and needs its own round.
 * - A confirmed own choice keeps its timestamp ([confirmedAt]). Jellyfin stores whole documents,
 *   so another device's delayed write can put back an older color after ours was confirmed. If
 *   the server later shows a known theme with an older timestamp, the choice becomes pending
 *   again with its original time and is repaired. A missing value or timestamp, a tie, a newer
 *   or an unknown remote theme never trigger this.
 * - A remote edit taken over keeps its timestamp, too ([observedAt]). It never causes a write,
 *   but an older answer (a stale response or a delayed write) no longer replaces it, and another
 *   copy of this state (a browser tab, the cache after a restart) learns from it that an older
 *   pending edit was superseded. A remote theme this version cannot render keeps the local
 *   theme as fallback with the remote time.
 *
 * Keys of other features in the same document are never touched by these rules.
 * Not thread-safe: call from one thread (the UI thread) or under a lock.
 */
class ThemeState(
    theme: String? = null,
    pendingAt: Long? = null,
    confirmedAt: Long? = null,
    observedAt: Long? = null,
) {
    var theme: String? = theme?.takeIf { ThemePalette.parse(it) != null }
        private set

    /** Timestamp of the unconfirmed explicit choice, epoch milliseconds, or null. */
    var pendingAt: Long? = pendingAt?.takeIf { it > 0 && this.theme != null }
        private set

    /** Timestamp of the own explicit choice the server confirmed, or null. Never set with [pendingAt]. */
    var confirmedAt: Long? = confirmedAt?.takeIf { it > 0 && this.theme != null && this.pendingAt == null }
        private set

    /**
     * Timestamp of the remote edit the local theme follows (or falls back from, if it was
     * unknown), or null. Never set together with [pendingAt] or [confirmedAt].
     */
    var observedAt: Long? = observedAt?.takeIf {
        it > 0 && this.theme != null && this.pendingAt == null && this.confirmedAt == null
    }
        private set

    /** Time of the edit this state reflects, or null for a plain value. */
    private val version: Long? get() = pendingAt ?: confirmedAt ?: observedAt

    // Latest edit time seen anywhere; restored from the stored version.
    private var seen: Long = version ?: 0

    /** Applies an explicit choice, also of the current theme. Unknown names are ignored. */
    fun select(name: String, now: Long): Boolean {
        if (ThemePalette.parse(name) == null) return false
        // An explicit choice made after seeing any edit, remote or local, supersedes it,
        // even if this device's clock is behind or was turned back.
        val time = maxOf(now, if (seen == Long.MAX_VALUE) seen else seen + 1)
        seen = time
        theme = name
        pendingAt = time
        confirmedAt = null
        observedAt = null
        return true
    }

    /**
     * Merges the server's custom preferences. Returns the fields to add to them before
     * writing, or null if nothing must be written.
     */
    fun merge(remote: Map<String, String?>?): Map<String, String>? {
        val prefs = remote.orEmpty()
        val raw = prefs[COLOR]
        val known = raw?.takeIf { ThemePalette.parse(it) != null }
        val changed = parseTime(prefs[CHANGED])
        seen = maxOf(seen, changed)
        val own = confirmedAt
        // A delayed write of another device put back an older known theme: repair our choice.
        if (own != null && known != null && changed in 1 until own) {
            pendingAt = own
            confirmedAt = null
        }
        val time = pendingAt
        val observed = observedAt
        when {
            time == null -> when {
                // Without a server value the last local theme and its timestamp stay.
                raw == null -> {}
                raw == theme && changed == (own ?: observed ?: 0) -> {}
                // A stale answer or a delayed older write never replaces a newer remote edit.
                observed != null && changed < observed -> {}
                else -> follow(known, changed)
            }
            // Confirmed, also after a write whose response never arrived.
            raw == theme && changed == time -> {
                pendingAt = null
                confirmedAt = time
            }
            raw == null || time >= changed -> return mapOf(COLOR to theme!!, CHANGED to time.toString())
            else -> {
                pendingAt = null
                follow(known, changed)
            }
        }
        return null
    }

    /** Takes over a remote edit; an unknown theme keeps the local one as fallback. */
    private fun follow(known: String?, changed: Long) {
        confirmedAt = null
        if (known != null) theme = known
        observedAt = changed.takeIf { it > 0 && theme != null }
    }

    /** Clears the pending edit if [written] (a result of [merge]) still describes it. */
    fun confirm(written: Map<String, String>): Boolean {
        val time = pendingAt ?: return false
        if (written[COLOR] != theme || parseTime(written[CHANGED]) != time) return false
        pendingAt = null
        confirmedAt = time
        return true
    }

    /**
     * Takes over a newer edit, pending, confirmed or observed, from another copy of this state,
     * such as another browser tab of the same account. Returns true if this state changed.
     */
    fun absorb(theme: String?, pendingAt: Long?, confirmedAt: Long? = null, observedAt: Long? = null): Boolean {
        val other = ThemeState(theme, pendingAt, confirmedAt, observedAt)
        val time = other.version ?: return false
        seen = maxOf(seen, time)
        val mine = version
        when {
            mine == null || time > mine -> {
                this.theme = other.theme
                this.pendingAt = other.pendingAt
                this.confirmedAt = other.confirmedAt
                this.observedAt = other.observedAt
            }
            // The other copy has already seen the server hold the edit this one still sends.
            time == mine && this.pendingAt != null && other.pendingAt == null && other.theme == this.theme -> {
                this.pendingAt = null
                this.confirmedAt = time
            }
            else -> return false
        }
        return true
    }

    companion object {
        const val CLIENT = "ChiliFin.Theme"
        const val ID = "default"
        private const val COLOR = "theme"
        private const val CHANGED = "changedAt"

        /** Strict epoch milliseconds; anything else counts as "no timestamp". */
        private fun parseTime(raw: String?): Long {
            if (raw == null || raw.isEmpty() || raw.length > 19 || raw.any { it !in '0'..'9' }) return 0
            return raw.toLongOrNull()?.takeIf { it > 0 } ?: 0
        }
    }
}
