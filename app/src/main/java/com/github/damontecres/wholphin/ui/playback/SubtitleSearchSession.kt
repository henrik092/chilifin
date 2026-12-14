package com.github.damontecres.wholphin.ui.playback

import app.chilifin.player.PlayerPolicy
import kotlinx.coroutines.Job
import java.util.UUID

// ChiliFin: binds Wholphin's subtitle search and download (SubtitleSearchUtils.kt) to the
// playback they were started for, so a late answer never reaches another title, version or account.

/** The playback a subtitle search or download belongs to. */
internal data class SubtitleSearchTarget(
    val userId: UUID?,
    val itemId: UUID,
    /** Jellyfin's media source id of the played version, as the server lists it. */
    val mediaSourceId: String?,
    /** The version's own item (alternate versions are items of their own), else the title. */
    val versionId: UUID,
)

/**
 * At most one search or download runs at a time. Starting a new one, cancelling or a change of
 * the played media invalidates everything started before, and answers of invalidated runs are
 * dropped instead of shown.
 */
internal class SubtitleSearchSession {
    class Ticket internal constructor(
        internal val generation: Long,
        val target: SubtitleSearchTarget,
    )

    private var generation = 0L
    private var job: Job? = null

    /** Invalidates the previous run. Returns null when nothing is playing. */
    @Synchronized
    fun begin(target: SubtitleSearchTarget?): Ticket? {
        job?.cancel()
        job = null
        generation++
        return target?.let { Ticket(generation, it) }
    }

    /** Keeps [job] for cancelling; cancels it at once when the ticket was invalidated meanwhile. */
    @Synchronized
    fun attach(
        ticket: Ticket,
        job: Job,
    ): Boolean {
        if (ticket.generation != generation) {
            job.cancel()
            return false
        }
        this.job = job
        return true
    }

    /** Cancel or media change: nothing started before may change the state any more. */
    fun invalidate() {
        begin(null)
    }

    /** Whether [ticket] is the latest run and [now] (the current playback) is still its target. */
    @Synchronized
    fun isCurrent(
        ticket: Ticket,
        now: () -> SubtitleSearchTarget?,
    ): Boolean = ticket.generation == generation && now() == ticket.target

    /** Runs [block] only for the current run, atomically with respect to [begin] and [invalidate]. */
    @Synchronized
    fun <R> ifCurrent(
        ticket: Ticket,
        now: () -> SubtitleSearchTarget?,
        block: () -> R,
    ): R? = if (isCurrent(ticket, now)) block() else null

    /** Whether [ticket] is the latest run, whatever plays now. */
    @Synchronized
    fun isLatest(ticket: Ticket): Boolean = ticket.generation == generation

    /** Runs [block] only while [ticket] is the latest run. */
    @Synchronized
    fun <R> ifLatest(
        ticket: Ticket,
        block: () -> R,
    ): R? = if (isLatest(ticket)) block() else null

    @Synchronized
    fun finish(ticket: Ticket) {
        if (ticket.generation == generation) job = null
    }
}

/**
 * The code to search with. [requested] is what the user typed: null when it is not a plain
 * language code. Without a request: the account's subtitle language, else the UI language, else English.
 */
internal fun subtitleSearchLanguage(
    requested: String?,
    preferred: String?,
    uiLanguage: String?,
): String? =
    if (requested != null) {
        PlayerPolicy.subtitleSearchCode(requested)
    } else {
        PlayerPolicy.subtitleSearchCode(preferred) ?: PlayerPolicy.subtitleSearchCode(uiLanguage) ?: "eng"
    }

/**
 * The audio index after the server added the subtitle at [addedIndex] and renumbered its streams
 * by [indexMap]. Negative values (unspecified, disabled) stay. A stream the map does not know
 * moves up by one when the new subtitle was put before it, as Wholphin did.
 */
internal fun movedAudioIndex(
    audioIndex: Int,
    indexMap: Map<Int, Int>,
    addedIndex: Int,
): Int =
    when {
        audioIndex < 0 -> audioIndex
        else -> indexMap[audioIndex] ?: if (audioIndex >= addedIndex) audioIndex + 1 else audioIndex
    }
