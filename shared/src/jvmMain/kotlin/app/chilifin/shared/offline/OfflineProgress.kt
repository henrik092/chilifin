package app.chilifin.shared.offline

import app.chilifin.shared.browse.PlayedState
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.api.client.extensions.timeSyncApi
import org.jellyfin.sdk.model.api.UpdateUserItemDataDto
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.jellyfin.sdk.model.api.UtcTimeResponse
import org.jellyfin.sdk.model.serializer.toUUID
import java.lang.ref.WeakReference
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.UUID

/** Wall clock and a monotonic clock that is only comparable within one app run. */
interface OfflineClock {
    fun nowMs(): Long
    fun mono(): MonoStamp
}

object SystemOfflineClock : OfflineClock {
    private val run = UUID.randomUUID().toString()
    private val origin = System.nanoTime()
    override fun nowMs(): Long = System.currentTimeMillis()
    override fun mono(): MonoStamp = MonoStamp(run, (System.nanoTime() - origin) / 1_000_000)
}

/**
 * The account's local playback states of downloaded titles (`progress.json` next to the
 * downloads index). Offline playback writes here; [sync] sends unsent states to Jellyfin when the
 * server is reachable, or takes a newer server state over (last write wins, decisions.md).
 * The journal is separate from the downloads, so deleting a download never loses unsent progress.
 */
class OfflineProgressJournal(private val store: OfflineAccountStore, private val clock: OfflineClock) {
    private val file: Path = store.dir.resolve("progress.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    // A session can close and reopen while an earlier response or the final stop is still
    // pending. All journal instances for the same file serialize changes and observe new writes.
    private class Access {
        val syncing = Mutex()
        var revision = 0L
    }

    private companion object {
        private val files = mutableMapOf<Path, WeakReference<Access>>()

        private fun access(path: Path): Access = synchronized(files) {
            files.entries.removeIf { it.value.get() == null }
            files[path]?.get() ?: Access().also { files[path] = WeakReference(it) }
        }
    }

    private val lock = access(file.toAbsolutePath().normalize())
    private var cache: ProgressFile? = null
    private var revision = -1L

    fun point(itemId: String): ProgressPoint? = synchronized(lock) { load().points.firstOrNull { it.itemId.equals(itemId, true) } }

    fun pending(): List<ProgressPoint> = synchronized(lock) { load().points.filter { it.pending } }

    /**
     * Stores a playback position of [itemId] (Jellyfin rules: under 5 % none, from 90 % watched).
     * Returns true if the state changed and is now waiting to be sent.
     */
    fun record(
        itemId: String,
        positionTicks: Long,
        runTimeTicks: Long?,
        ended: Boolean,
        startedWithoutCheckpoint: Boolean = false,
    ): Boolean {
        val (ticks, played) = OfflineRules.evaluate(positionTicks, runTimeTicks, ended)
        return synchronized(lock) {
            val old = load().points.firstOrNull { it.itemId.equals(itemId, true) }
            // The very first fetch may have finished during playback. Do not write an implicit
            // restart over the progress the viewer would have resumed if that fetch had completed.
            if (startedWithoutCheckpoint && !played && old != null && !old.pending &&
                old.positionTicks > ticks
            ) return@synchronized false
            val change = OfflineRules.nextPoint(old, itemId, ticks, played, clock.nowMs(), clock.mono()) ?: return@synchronized false
            val base = when {
                old == null -> null
                old.pending -> old.base
                else -> OfflineBaseline(old.positionTicks, old.played, old.at)
            }
            val next = change.copy(
                startedWithoutCheckpoint = old?.startedWithoutCheckpoint == true || (startedWithoutCheckpoint && old == null),
                base = base,
                sent = old?.sent,
            )
            save { points -> points.filterNot { it.itemId.equals(itemId, true) } + next }
            true
        }
    }

    /** Where offline playback of [itemId] starts, in seconds; [server] is the server state if known. */
    fun resumeSeconds(itemId: String, server: ServerState?): Double {
        val local = point(itemId)
        val use = when {
            local == null -> server?.let { it.positionTicks to it.played }
            server != null && newerServer(local, server, local.at) -> server.positionTicks to server.played
            else -> local.positionTicks to local.played
        } ?: return 0.0
        return if (use.second && use.first == 0L) 0.0 else use.first / 10_000_000.0
    }

    /** When streaming, an unreported offline stop still counts after the file is removed. */
    fun forStream(item: MediaItem): MediaItem {
        val local = point(item.id)?.takeIf { it.pending } ?: return item
        if (newerServer(local, OfflinePlans.serverState(item), local.at)) return item
        return item.copy(positionTicks = local.positionTicks, played = local.played)
    }

    /** A playback state as the server reported it ([at] = last played, ms; null if unknown). */
    data class ServerState(val positionTicks: Long, val played: Boolean, val at: Long?)

    private fun newerServer(point: ProgressPoint, server: ServerState, localAt: Long): Boolean =
        when {
            // A confirmed local copy is only a cache. LastPlayedDate can stay unchanged
            // while a different device advances, finishes or rewinds a title.
            !point.pending -> true
            // A lost response must not turn our own previous upload into an unseen advance.
            point.sent?.matches(server) == true -> false
            // A download can start offline from a cached position. Do not send an implicit
            // restart over progress that happened after that snapshot on another device.
            // Comparing against the base (not just the local position) preserves rewinds.
            point.pending && point.base != null && changedOnServer(point, point.base, server) -> true
            point.startedWithoutCheckpoint && !point.played &&
                (server.positionTicks > point.positionTicks || server.played && point.positionTicks == 0L) -> true
            else -> OfflineRules.syncDecision(localAt, point.pending, server.at) == OfflineRules.SyncDecision.TAKE_SERVER
        }

    private fun OfflineBaseline.matches(server: ServerState): Boolean =
        server.at == at && server.positionTicks == positionTicks &&
            (positionTicks != 0L || server.played == played)

    private fun changedOnServer(point: ProgressPoint, base: OfflineBaseline, server: ServerState): Boolean {
        // An explicit reset is distinguishable if we previously saw a dated or watched state.
        if (server.at == null && !server.played && server.positionTicks == 0L &&
            (base.played || base.at > 0 || base.positionTicks > 0)
        ) return true
        if (point.played) return false
        if (server.at != null && server.at < base.at) return false
        if (server.played && server.positionTicks == 0L && !base.played) return true
        return server.positionTicks > maxOf(base.positionTicks, point.positionTicks)
    }

    private suspend fun readServer(api: ApiClient, userId: UUID, id: String): ServerState {
        val data = api.itemsApi.getItemUserData(itemId = id.toUUID(), userId = userId).content
        currentCoroutineContext().ensureActive()
        return ServerState(data.playbackPositionTicks, data.played, data.lastPlayedMs())
    }

    /** Refresh just the selected download. It must still start promptly on an unreachable server. */
    suspend fun refreshForPlayback(api: ApiClient, userId: UUID, id: String, timeoutMs: Long = 1_000) {
        withTimeoutOrNull(timeoutMs) {
            runCatchingCancellable {
                lock.syncing.withLock {
                    val before = point(id)
                    val server = readServer(api, userId, id)
                    if (before == null || newerServer(before, server, before.at)) {
                        takeServer(id, before, server)
                    }
                }
            }
        }
    }

    /** Reconcile downloaded episodes affected by an explicit whole-season or series action.
     * A checkpoint written during the request still wins. */
    suspend fun setGroupPlayed(id: String, series: Boolean, write: suspend () -> PlayedState): PlayedState =
        lock.syncing.withLock {
            val before = store.entries().filter { (if (series) it.seriesId else it.seasonId) == id }
                .mapNotNull { point(it.itemId) }
            val confirmed = write()
            before.forEach { takeServer(it.itemId, it, ServerState(0, confirmed.played, null)) }
            confirmed
        }

    /** Order an explicit watched action after any in-flight report. Only success replaces the
     * previous checkpoint and a new local stop during the request is a separate, later change. */
    suspend fun setPlayed(itemId: String, write: suspend () -> PlayedState): PlayedState =
        lock.syncing.withLock {
            val before = point(itemId)
            val confirmed = write()
            if (before != null) {
                takeServer(itemId, before, ServerState(confirmed.positionTicks, confirmed.played, null))
            }
            confirmed
        }

    /**
     * Sends unsent states and takes newer server states over. Refresh only [refresh] and
     * pending items. Give an explicit action a turn between individual background requests.
     */
    suspend fun sync(api: ApiClient, userId: UUID, refresh: Collection<String> = emptyList()): Int {
        val ids = (pending().map { it.itemId } + refresh).map { it.lowercase() }.distinct().filter { OfflinePaths.isUuid(it) }
        var clockSample: OfflineRules.ServerClockSample? = null
        var clockAsked = false
        for (id in ids) {
            currentCoroutineContext().ensureActive()
            if (point(id)?.mono != null && !clockAsked) {
                clockAsked = true
                clockSample = serverClock(api)
            }
            lock.syncing.withLock {
                val point = point(id)
                try {
                    syncOne(api, userId, id, point, clockSample)
                } catch (e: InvalidStatusException) {
                    currentCoroutineContext().ensureActive()
                    if (e.status == 404) drop(id, point)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Offline or a slow server: try again on the next sync.
                    currentCoroutineContext().ensureActive()
                }
            }
        }
        return pending().size
    }

    /**
     * Refresh the offline resume points of completed downloads in bounded batches. This is
     * independent of the write path. An incomplete list, a late reply or a concurrent local
     * change must never remove or overwrite a position. One atomic journal write per batch.
     */
    internal suspend fun refreshDownloaded(api: ApiClient, userId: UUID, ids: Collection<String>) {
        val wanted = ids.asSequence().filter(OfflinePaths::isUuid).map { it.lowercase() }.distinct().toList()
        for (batch in wanted.chunked(80)) {
            currentCoroutineContext().ensureActive()
            val before = synchronized(lock) {
                val points = load().points.associateBy { it.itemId.lowercase() }
                batch.filter { points[it]?.pending != true }.associateWith { points[it] }
            }
            if (before.isEmpty()) continue
            val result = api.itemsApi.getItems(
                userId = userId,
                ids = before.keys.map { it.toUUID() },
                enableUserData = true,
                enableImages = false,
                enableTotalRecordCount = false,
            ).content
            currentCoroutineContext().ensureActive()
            val snapshots = result.items.mapNotNull { item ->
                val data = item.userData ?: return@mapNotNull null
                val id = item.id.toString()
                if (id !in before) return@mapNotNull null
                val state = ServerState(data.playbackPositionTicks, data.played, data.lastPlayedMs())
                id to serverPoint(id, state)
            }.toMap()
            if (snapshots.isEmpty()) continue
            // A batch read must not invalidate an explicit watched action between the
            // server accepting it and setPlayed committing the result. Only serialize the
            // short local commit, never the whole batch request.
            lock.syncing.withLock {
                synchronized(lock) {
                    save { points ->
                        val updated = points.associateByTo(linkedMapOf()) { it.itemId.lowercase() }
                        for ((id, snapshot) in snapshots) {
                            if (updated[id] == before[id]) updated[id] = snapshot
                        }
                        updated.values.toList()
                    }
                }
            }
        }
    }

    private suspend fun syncOne(api: ApiClient, userId: UUID, id: String, point: ProgressPoint?, clock: OfflineRules.ServerClockSample?) {
        val server = readServer(api, userId, id)
        val localAt = point?.let { OfflineRules.syncTime(it, clock) } ?: 0L
        if (point == null || newerServer(point, server, localAt)) {
            takeServer(id, point, server)
        } else if (point.pending) {
            // Freeze the time before sending: a second sample must not make our own write look newer.
            val sent = OfflineBaseline(point.positionTicks, point.played, localAt)
            if (point.sent == sent && sent.matches(server)) {
                takeServer(id, point, server)
                return
            }
            val frozen = replaceIfSame(point) { it.copy(at = localAt, mono = null, sent = sent) } ?: return
            if (frozen.played) {
                api.playStateApi.markPlayedItem(
                    itemId = id.toUUID(), userId = userId,
                    datePlayed = LocalDateTime.ofInstant(Instant.ofEpochMilli(localAt), ZoneId.systemDefault()),
                )
            } else {
                // "Played" stays as it is on the server (re-watching does not unmark it).
                api.itemsApi.updateItemUserData(itemId = id.toUUID(), userId = userId, data = progressUpdate(frozen.positionTicks, localAt))
            }
            currentCoroutineContext().ensureActive()
            replaceIfSame(frozen) { it.copy(pending = false, startedWithoutCheckpoint = false, base = null, sent = null) }
        }
    }

    private fun serverPoint(id: String, server: ServerState) =
        ProgressPoint(
            itemId = id,
            positionTicks = server.positionTicks,
            // Jellyfin keeps "played" while a watched item is being watched again.
            played = server.played && server.positionTicks == 0L,
            at = server.at ?: 0L,
            pending = false,
        )

    private fun takeServer(id: String, before: ProgressPoint?, server: ServerState) {
        val next = serverPoint(id, server)
        if (before == null) {
            synchronized(lock) {
                if (load().points.none { it.itemId.equals(id, true) }) save { it + next }
            }
        } else {
            replaceIfSame(before) { next }
        }
    }

    /** Removes the point of an item the server no longer has, if nothing changed meanwhile. */
    private fun drop(id: String, point: ProgressPoint?) = synchronized(lock) {
        if (point == null) return@synchronized
        if (load().points.firstOrNull { it.itemId.equals(id, true) } == point) save { list -> list.filterNot { it.itemId.equals(id, true) } }
    }

    /** Forgets points that are sent and whose item is no longer downloaded. */
    fun prune(keep: Set<String>) = synchronized(lock) {
        val lower = keep.map { it.lowercase() }.toSet()
        if (load().points.any { !it.pending && it.itemId.lowercase() !in lower }) {
            save { list -> list.filter { it.pending || it.itemId.lowercase() in lower } }
        }
    }

    private fun replaceIfSame(expected: ProgressPoint, transform: (ProgressPoint) -> ProgressPoint): ProgressPoint? = synchronized(lock) {
        val current = load().points.firstOrNull { it.itemId.equals(expected.itemId, true) }
        // A pause, seek or second playback during the request stays pending for the next run.
        if (current != expected) return@synchronized null
        val next = transform(current)
        save { list -> list.map { if (it.itemId.equals(expected.itemId, true)) next else it } }
        next
    }

    private suspend fun serverClock(api: ApiClient): OfflineRules.ServerClockSample? {
        val before = clock.mono()
        return try {
            val time = withTimeoutOrNull(5_000) { api.timeSyncApi.getUtcTime().content } ?: return null
            val after = clock.mono()
            val elapsed = after.elapsedMs - before.elapsedMs
            if (elapsed !in 0..5_000L || before.run != after.run) return null
            // The SDK hands out a local time without offset; in the repeated hour it is ambiguous.
            if (ZoneId.systemDefault().rules.getValidOffsets(time.responseTransmissionTime).size != 1) return null
            OfflineRules.ServerClockSample(after, time.serverTimeMs() + elapsed / 2)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private fun load(): ProgressFile {
        if (revision == lock.revision) cache?.let { return it }
        val read = if (Files.isRegularFile(file)) {
            runCatchingCancellable { json.decodeFromString(ProgressFile.serializer(), Files.readString(file)) }.getOrNull()
        } else {
            null
        }
        val loaded = read?.takeIf { it.account == store.account }
            ?.let { f -> f.copy(points = f.points.filter { OfflinePaths.isUuid(it.itemId) }) }
            ?: ProgressFile(account = store.account)
        if (read == null && Files.isRegularFile(file)) {
            // Keep a damaged journal aside instead of overwriting it with an empty one.
            runCatchingCancellable { OfflineIo.move(file, store.dir.resolve("progress.json.bad")) }
        }
        cache = loaded
        revision = lock.revision
        return loaded
    }

    private fun save(transform: (List<ProgressPoint>) -> List<ProgressPoint>) {
        val old = load()
        val next = old.copy(points = transform(old.points))
        if (next == old) return
        OfflineIo.writeAtomically(file, json.encodeToString(ProgressFile.serializer(), next).toByteArray())
        cache = next
        revision = ++lock.revision
    }
}

// SDK 1.7.1 caches the default zone per model date field (decisions.md, "Date offline progress on
// the server clock"). Read and write dates through each model's own serializer, which carries the
// offset it actually used.
private const val LAST_PLAYED = "LastPlayedDate"

private fun offsetOf(element: kotlinx.serialization.json.JsonElement, field: String) =
    OffsetDateTime.parse(element.jsonObject.getValue(field).jsonPrimitive.content).offset

internal fun UserItemDataDto.lastPlayedMs(): Long? = lastPlayedDate?.let {
    val element = Json.encodeToJsonElement(UserItemDataDto.serializer(), this)
    it.atOffset(offsetOf(element, LAST_PLAYED)).toInstant().toEpochMilli()
}

internal fun UtcTimeResponse.serverTimeMs(): Long {
    val element = Json.encodeToJsonElement(UtcTimeResponse.serializer(), this)
    return responseTransmissionTime.atOffset(offsetOf(element, "ResponseTransmissionTime")).toInstant().toEpochMilli()
}

internal fun progressUpdate(positionTicks: Long, playedAtMs: Long): UpdateUserItemDataDto {
    val date = buildJsonObject { put(LAST_PLAYED, Instant.ofEpochMilli(playedAtMs).toString()) }
    return Json.decodeFromJsonElement(UpdateUserItemDataDto.serializer(), date).copy(playbackPositionTicks = positionTicks)
}
