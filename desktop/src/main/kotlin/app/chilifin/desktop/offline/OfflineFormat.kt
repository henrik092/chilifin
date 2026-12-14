package app.chilifin.desktop.offline

import app.chilifin.player.MediaVersions
import app.chilifin.shared.offline.OfflineEntry
import app.chilifin.shared.offline.OfflineKind
import app.chilifin.shared.offline.OfflineState
import app.chilifin.shared.offline.OfflineStream
import app.chilifin.shared.playback.StreamTrack
import java.util.Locale

/** Formatting and grouping for the downloads UI; pure so it is tested without Compose. */
object OfflineFormat {
    /** "850 MB", "1.4 GB" (German: "1,4 GB"). */
    fun bytes(n: Long, language: String): String {
        val locale = if (language == "de") Locale.GERMAN else Locale.ENGLISH
        val mb = n / (1024.0 * 1024.0)
        return when {
            n <= 0 -> "0 MB"
            mb < 1 -> "1 MB"
            mb < 1024 -> String.format(locale, "%.0f MB", mb)
            else -> String.format(locale, "%.1f GB", mb / 1024.0)
        }
    }

    /** Progress 0..100 of a download that is not done, from the live count if there is one. */
    fun percent(entry: OfflineEntry, live: Long?): Int? {
        val total = entry.totalBytes?.takeIf { it > 0 } ?: entry.expectedBytes.takeIf { it > 0 } ?: return null
        val loaded = live ?: entry.loadedBytes
        return ((loaded * 100) / total).toInt().coerceIn(0, 99)
    }

    /** Detail pages have one download slot per item, even if the viewer selected another cut. */
    fun detailStatus(
        entry: OfflineEntry,
        live: Long?,
        t: OfflineStrings,
        language: String,
        sourceId: String?,
        versions: Map<String, String?>,
    ): String {
        val status = status(entry, live, t, language)
        val label = versions.entries.firstOrNull { MediaVersions.same(it.key, entry.mediaSourceId) }?.value
        val saved = MediaVersions.label(label, versions.size > 1)
        if (saved != null) return "$status · $saved"
        if (entry.isDone && sourceId != null && !MediaVersions.same(sourceId, entry.mediaSourceId)) return t.otherVersion
        return status
    }

    /** Status line of a download. */
    fun status(entry: OfflineEntry, live: Long?, t: OfflineStrings, language: String): String {
        val loaded = live ?: entry.loadedBytes
        val size = (entry.totalBytes ?: entry.expectedBytes.takeIf { it > 0 })?.let { " / " + bytes(it, language) } ?: ""
        val amount = if (loaded > 0) bytes(loaded, language) + size else null
        return when (entry.state) {
            OfflineState.RUNNING -> listOfNotNull(t.downloading, percent(entry, live)?.let(t::percent), amount).joinToString(" · ")
            OfflineState.QUEUED -> if (entry.attempts > 0) t.waitingForNetwork else listOfNotNull(t.queued, amount).joinToString(" · ")
            OfflineState.PAUSED -> listOfNotNull(t.paused, amount).joinToString(" · ")
            OfflineState.FAILED -> t.error(entry.error)
            OfflineState.DONE -> t.downloaded
        }
    }

    /** "S1:E3 · Title" for episodes, the name otherwise. */
    fun title(entry: OfflineEntry): String = if (entry.kind == OfflineKind.EPISODE) {
        val number = listOfNotNull(entry.parentIndexNumber?.let { "S$it" }, entry.indexNumber?.let { "E$it" }).joinToString(":")
        listOf(number, entry.name).filter { it.isNotBlank() }.joinToString(" · ")
    } else {
        entry.name
    }

    /** What the Downloads page shows: unfinished ones, movies, and episodes grouped by series. */
    data class Overview(
        val active: List<OfflineEntry>,
        val movies: List<OfflineEntry>,
        val shows: List<Pair<String, List<OfflineEntry>>>,
    ) {
        val isEmpty: Boolean get() = active.isEmpty() && movies.isEmpty() && shows.isEmpty()
    }

    fun overview(entries: List<OfflineEntry>): Overview {
        val done = entries.filter { it.state == OfflineState.DONE }
        val shows = done.filter { it.kind == OfflineKind.EPISODE }
            .groupBy { it.seriesId ?: it.seriesName ?: it.itemId }
            .map { (_, eps) ->
                (eps.first().seriesName ?: eps.first().name) to
                    eps.sortedWith(compareBy<OfflineEntry>({ it.parentIndexNumber ?: 0 }, { it.indexNumber ?: 0 }, { it.name }))
            }
            .sortedBy { it.first.lowercase() }
        return Overview(
            active = entries.filter { it.state != OfflineState.DONE },
            movies = done.filter { it.kind != OfflineKind.EPISODE }.sortedBy { it.name.lowercase() },
            shows = shows,
        )
    }

    /** The stream as a player track, for the shared track label. */
    fun track(s: OfflineStream): StreamTrack = StreamTrack(
        index = s.index,
        title = s.title,
        language = s.language,
        codec = s.codec,
        channelLayout = s.channelLayout,
        isDefault = s.isDefault,
        isForced = s.isForced,
        mpvId = null,
        externalUrl = null,
    )

    /** Unfinished episodes of [seasonId] (a season run still going). */
    fun seasonRun(entries: List<OfflineEntry>, seasonId: String): Pair<Int, Int>? {
        val season = entries.filter { it.seasonId.equals(seasonId, ignoreCase = true) }
        val open = season.count { it.state == OfflineState.QUEUED || it.state == OfflineState.RUNNING || it.state == OfflineState.PAUSED }
        if (open == 0) return null
        return season.count { it.state == OfflineState.DONE } to season.size
    }
}
