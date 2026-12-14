package app.chilifin.shared.offline

import app.chilifin.shared.runCatchingCancellable
import app.chilifin.shared.auth.Session
import app.chilifin.shared.browse.PlayQueue
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.model.secondsToTicks
import app.chilifin.shared.playback.PlaybackPlan
import app.chilifin.shared.playback.PlayerSnapshot
import app.chilifin.shared.playback.ProgressReporter
import app.chilifin.shared.playback.Segment
import app.chilifin.shared.playback.StreamTrack
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.api.PlayMethod
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * How the player reports a playback: to the server ([ServerPlaybackReports]) or into the offline
 * journal ([OfflineProgressRecorder]). Same calls and order as [ProgressReporter].
 */
interface PlaybackReports {
    suspend fun start(s: PlayerSnapshot)

    /** Call regularly; returns true if it saved or sent something. */
    suspend fun tick(s: PlayerSnapshot): Boolean
    suspend fun stop(positionSeconds: Double, failed: Boolean = false)
}

/** The existing server reporter behind [PlaybackReports]. */
class ServerPlaybackReports(
    private val reporter: ProgressReporter,
    private val onStopped: () -> Unit = {},
) : PlaybackReports {
    override suspend fun start(s: PlayerSnapshot) = reporter.start(s)
    override suspend fun tick(s: PlayerSnapshot): Boolean = reporter.tick(s)
    override suspend fun stop(positionSeconds: Double, failed: Boolean) {
        reporter.stop(positionSeconds, failed)
        if (!failed) onStopped()
    }
}

/**
 * Offline playback writes its position into the account's journal instead of the server: every
 * [intervalMillis] while it moves, right away on pause and at the stop. Nothing is written for a
 * playback that never moved (opened and closed again) or failed, so a closed player cannot
 * overwrite a newer state with its start position. After the stop [onStopped] runs (the app
 * starts a sync there; it fails quietly offline).
 */
class OfflineProgressRecorder(
    private val journal: OfflineProgressJournal,
    private val itemId: String,
    private val runTimeTicks: Long?,
    startSeconds: Double,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val intervalMillis: Long = 10_000,
    private var startedWithoutCheckpoint: Boolean = false,
    private val onStopped: suspend () -> Unit = {},
) : PlaybackReports {
    private val order = Mutex()
    private var started = false
    private var stopped = false
    private var lastSaved = startSeconds
    private var lastSavedAt = Long.MIN_VALUE
    private var lastPaused: Boolean? = null

    override suspend fun start(s: PlayerSnapshot) = order.withLock {
        if (started || stopped) return@withLock
        started = true
        lastPaused = s.paused
        lastSavedAt = nowMs()
    }

    override suspend fun tick(s: PlayerSnapshot): Boolean = order.withLock {
        if (!started || stopped) return@withLock false
        val moved = kotlin.math.abs(s.positionSeconds - lastSaved) >= 1.0
        val pauseChanged = lastPaused != s.paused
        lastPaused = s.paused
        val due = nowMs() - lastSavedAt >= intervalMillis
        if (!moved || !(due || pauseChanged)) return@withLock false
        save(s.positionSeconds)
    }

    override suspend fun stop(positionSeconds: Double, failed: Boolean) {
        val changed = order.withLock {
            if (stopped) return
            stopped = true
            if (!started || failed || kotlin.math.abs(positionSeconds - lastSaved) < 1.0) return@withLock false
            save(positionSeconds)
        }
        // Also after an earlier tick saved something: the stop is the moment to send it.
        if (changed || journal.pending().isNotEmpty()) onStopped()
    }

    private fun save(seconds: Double): Boolean {
        return runCatchingCancellable {
            val changed = journal.record(itemId, secondsToTicks(seconds), runTimeTicks, ended = false, startedWithoutCheckpoint)
            if (changed) {
                // The journal remembers the unknown baseline until the first confirmation.
                // A rewind after that confirmation is a new, intentional local position.
                startedWithoutCheckpoint = false
            }
            lastSaved = seconds
            lastSavedAt = nowMs()
            changed
        }.getOrDefault(false)
    }
}

/** What the player needs to play a download: the plan for mpv and where progress goes. */
class OfflinePlayback(
    val entry: OfflineEntry,
    val plan: PlaybackPlan,
    val reports: OfflineProgressRecorder,
)

/** Builds plans for downloaded files. Pure apart from the journal; tested without a server. */
object OfflinePlans {
    /**
     * The plan for [file] of [entry]. Original files carry their embedded streams (mpv numbers
     * them in index order, like for a server stream), a conversion has exactly one audio track;
     * separate subtitle files of the download are added as local files.
     */
    fun plan(entry: OfflineEntry, file: Path, dir: Path, item: MediaItem, startSeconds: Double): PlaybackPlan {
        val original = entry.variant == OfflineVariant.ORIGINAL
        val embeddedAudio = entry.streams.filter { it.audio && it.embedded }
        val audio = if (original) {
            embeddedAudio.mapIndexed { i, s -> s.track(mpvId = i + 1, external = null) }
        } else {
            // The conversion keeps only the chosen (or the default) audio stream.
            val chosen = entry.streams.firstOrNull { it.audio && it.index == (entry.audioIndex ?: entry.defaultAudioIndex) }
                ?: embeddedAudio.firstOrNull { it.isDefault } ?: embeddedAudio.firstOrNull()
            listOfNotNull(chosen?.track(mpvId = 1, external = null))
        }
        val embeddedSubs = entry.streams.filter { !it.audio && it.embedded }
        val subtitles = entry.streams.filter { !it.audio }.mapNotNull { s ->
            val local = s.file?.let { name -> runCatchingCancellable { OfflinePaths.inside(dir, name) }.getOrNull() }
            when {
                local != null -> s.track(mpvId = null, external = local.toAbsolutePath().toString())
                original && s.embedded -> s.track(mpvId = embeddedSubs.indexOf(s) + 1, external = null)
                else -> null
            }
        }
        val audioIndex = audio.firstOrNull { it.index == (entry.audioIndex ?: entry.defaultAudioIndex) }?.index
            ?: audio.firstOrNull { it.isDefault }?.index ?: audio.firstOrNull()?.index
        return PlaybackPlan(
            item = item,
            url = file.toAbsolutePath().toString(),
            playMethod = PlayMethod.DIRECT_PLAY,
            mediaSourceId = entry.mediaSourceId ?: entry.itemId,
            playSessionId = null,
            audioTracks = audio,
            subtitleTracks = subtitles,
            audioIndex = audioIndex,
            // A sidecar may be missing, and a converted video may already have captions.
            subtitleIndex = subtitles.firstOrNull {
                it.index == entry.defaultSubtitleIndex && (original || entry.burnSubtitleIndex == null)
            }?.index,
            burnedSubtitle = entry.streams.firstOrNull {
                !original && !it.audio && it.index == entry.burnSubtitleIndex
            }?.track(mpvId = null, external = null),
            startSeconds = startSeconds,
            durationSeconds = entry.runTimeTicks?.let { it / 10_000_000.0 },
            httpHeaders = emptyMap(),
            segments = entry.segments.mapNotNull { s ->
                runCatchingCancellable { MediaSegmentType.valueOf(s.type) }.getOrNull()?.let { Segment(it, s.start, s.end) }
            },
            details = null,
        )
    }

    private fun OfflineStream.track(mpvId: Int?, external: String?) = StreamTrack(
        index = index,
        title = title,
        language = language,
        codec = codec,
        channelLayout = channelLayout,
        isDefault = isDefault,
        isForced = isForced,
        isHearingImpaired = isHearingImpaired,
        isExternal = !embedded,
        channels = channels,
        mpvId = mpvId,
        externalUrl = external,
    )

    /** The download as a [MediaItem] for lists and the player, with the journal's position. */
    fun mediaItem(entry: OfflineEntry, point: ProgressPoint?): MediaItem = MediaItem(
        id = entry.itemId,
        name = entry.name,
        kind = when (entry.kind) {
            OfflineKind.MOVIE -> ItemKind.MOVIE
            OfflineKind.EPISODE -> ItemKind.EPISODE
            OfflineKind.VIDEO -> ItemKind.VIDEO
        },
        overview = entry.overview,
        productionYear = entry.productionYear,
        runTimeTicks = entry.runTimeTicks,
        seriesId = entry.seriesId,
        seriesName = entry.seriesName,
        seasonId = entry.seasonId,
        seasonName = entry.seasonName,
        indexNumber = entry.indexNumber,
        parentIndexNumber = entry.parentIndexNumber,
        positionTicks = point?.positionTicks ?: 0,
        played = point?.played ?: false,
    )

    /** Server state of an item as the online pages know it (MediaItem.lastPlayed is local time). */
    fun serverState(item: MediaItem): OfflineProgressJournal.ServerState = OfflineProgressJournal.ServerState(
        positionTicks = item.positionTicks,
        played = item.played,
        at = item.lastPlayed?.let { runCatchingCancellable { LocalDateTime.parse(it).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull() },
    )

    /** Finished episodes of the same series as [itemId], in season and episode order. */
    fun seriesEpisodes(entries: List<OfflineEntry>, itemId: String): List<OfflineEntry> {
        val me = entries.firstOrNull { it.isDone && it.itemId.equals(itemId, true) } ?: return emptyList()
        val series = me.seriesId ?: return emptyList()
        return entries
            .filter { it.isDone && it.kind == OfflineKind.EPISODE && it.seriesId.equals(series, true) }
            .distinctBy { it.itemId.lowercase() }
            .sortedWith(compareBy<OfflineEntry>({ it.parentIndexNumber ?: 0 }, { it.indexNumber ?: 0 }, { it.name }))
    }

    /** Finished episodes of the same series before and after [itemId], in episode order. */
    fun neighbors(entries: List<OfflineEntry>, itemId: String): Pair<OfflineEntry?, OfflineEntry?> {
        val list = seriesEpisodes(entries, itemId)
        val i = list.indexOfFirst { it.itemId.equals(itemId, true) }
        if (i < 0) return null to null
        return list.getOrNull(i - 1) to list.getOrNull(i + 1)
    }
}

/**
 * The download of [item] for [session]'s account as a ready plan. A missing file never silently
 * switches the player to a network stream. [serverItem] is the server's current state of the item when the
 * app is online (null offline); the newer of it and the journal decides where to start, unless
 * [startSeconds] is given.
 */
fun OfflineDownloads.playback(session: Session, item: MediaItem, serverItem: MediaItem?, startSeconds: Double? = null): OfflinePlayback? {
    val (entry, file) = finished(session, item.id) ?: return null
    val journal = journal(session) ?: return null
    val start = startSeconds ?: journal.resumeSeconds(entry.itemId, serverItem?.let { OfflinePlans.serverState(it) })
    val dir = file.parent
    val plan = OfflinePlans.plan(entry, file, dir, item, start)
    val recorder = OfflineProgressRecorder(
        journal = journal,
        itemId = entry.itemId,
        runTimeTicks = entry.runTimeTicks,
        startSeconds = start,
        startedWithoutCheckpoint = startSeconds == null && serverItem == null && journal.point(entry.itemId) == null,
        onStopped = {
            progressChanged(session)
            requestSync(session)
        },
    )
    return OfflinePlayback(entry, plan, recorder)
}

/**
 * All finished, intact downloaded episodes of the same series as [itemId] for [session]'s account,
 * positioned at [itemId]. Purely local: never touches the network, and returns null if another
 * account is active.
 */
fun OfflineDownloads.downloadedSeriesQueue(session: Session, itemId: String): PlayQueue? {
    val (local, journal) = finishedSnapshot(session) ?: return null
    val episodes = OfflinePlans.seriesEpisodes(local, itemId)
        .map { OfflinePlans.mediaItem(it, journal.point(it.itemId)) }
    return PlayQueue.series(session.key, episodes, itemId, offline = true)
}

/** Next and previous finished episode of the same series for offline playback. */
fun OfflineDownloads.downloadedNeighbors(session: Session, itemId: String): Pair<MediaItem?, MediaItem?> {
    val q = downloadedSeriesQueue(session, itemId) ?: return null to null
    return q.previousItem to q.nextItem
}

/** The finished download of [entryId] as an item to hand to the player. */
fun OfflineDownloads.playableItem(session: Session, entryId: String): MediaItem? {
    val entry = entries.value.firstOrNull { it.id == entryId && it.isDone } ?: return null
    return OfflinePlans.mediaItem(entry, journal(session)?.point(entry.itemId))
}
