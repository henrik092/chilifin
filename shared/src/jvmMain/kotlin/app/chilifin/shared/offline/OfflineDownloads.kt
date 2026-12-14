package app.chilifin.shared.offline

import app.chilifin.player.MediaVersions
import app.chilifin.shared.auth.Session
import app.chilifin.shared.playback.PlaybackService
import app.chilifin.shared.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.hlsSegmentApi
import org.jellyfin.sdk.api.client.extensions.imageApi
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.subtitleApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.client.extensions.videosApi
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.jellyfin.sdk.model.serializer.toUUID
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Result of a download request from the UI. */
sealed interface EnqueueResult {
    data class Queued(val count: Int) : EnqueueResult

    /** Already downloaded, queued or paused (nothing was replaced). */
    data object AlreadyPresent : EnqueueResult

    /** The server or the user policy does not allow this variant. */
    data object NotAllowed : EnqueueResult

    /** The signed-in account changed since the dialog opened. */
    data object AccountChanged : EnqueueResult

    /** The list could not be saved. */
    data object StorageFailed : EnqueueResult
}

/**
 * The PC app's offline downloads (docs/decisions.md, "PC offline downloads"). One instance per
 * app. Only the account of the active session is visible and only its downloads run: [activate]
 * switches, and every action names the session it was started for, so a late click never acts on
 * another account. Downloads start only from [enqueue]/[enqueueSeason], which the UI calls on an
 * explicit choice of the user, and only if the server's user policy allows them.
 *
 * Files: see [OfflineAccountStore]. One download runs at a time; a network error waits and tries
 * again ([OfflineRules.MAX_ATTEMPTS]), an "original" continues with an HTTP Range request.
 *
 * Each account has one list and one progress journal for the life of this instance, shared by all
 * its activations, so work that ends late never writes an older copy over a newer one. Everything
 * an activation starts (worker, progress syncs) belongs to it and is cancelled when another
 * account becomes active; the next activation of the same account waits until it has stopped.
 */
class OfflineDownloads(
    val root: Path = OfflinePaths.defaultRoot(),
    private val fetcher: MediaFetcher = JdkMediaFetcher(),
    private val clock: OfflineClock = SystemOfflineClock,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    /** Longest time a cover or subtitle file may take before it is skipped. */
    private val smallFileTimeoutMs: Long = 60_000,
    /** Sync requests within this time are sent as one run. */
    private val syncBundleMs: Long = 500,
    private val log: (String) -> Unit = { System.err.println("offline: $it") },
) {
    /** One account's files; one instance per account and process. */
    private class Account(val store: OfflineAccountStore, val journal: OfflineProgressJournal) {
        /** All work of the account's previous activation; the next one starts after it ended. */
        var previous: Job? = null

        /** Interrupted downloads were put back and stray folders removed (once per process). */
        @Volatile var recovered = false
    }

    private class Active(val session: Session, val account: Account, parent: Job?, context: kotlin.coroutines.CoroutineContext) {
        val store: OfflineAccountStore get() = account.store
        val journal: OfflineProgressJournal get() = account.journal
        val key: String get() = session.key

        /** Parent of everything this activation runs; cancelled when it ends. */
        val job = SupervisorJob(parent)
        val work = CoroutineScope(context + job)
        var running: Pair<String, Job>? = null
        val wake = Channel<Unit>(Channel.CONFLATED)

        // Progress sync requests: items to refresh, a counter of requests and of finished runs.
        val syncLock = Any()
        val syncItems = mutableSetOf<String>()
        var refreshFinished = false
        var syncRequested = 0L
        val syncDone = MutableStateFlow(0L)
        val syncWake = Channel<Unit>(Channel.CONFLATED)
    }

    private val lock = Any()
    private val accounts = mutableMapOf<String, Account>()
    @Volatile private var active: Active? = null

    private val _entries = MutableStateFlow<List<OfflineEntry>>(emptyList())

    /** Downloads of the active account, newest request last. */
    val entries: StateFlow<List<OfflineEntry>> = _entries.asStateFlow()

    private val _bytes = MutableStateFlow<Map<String, Long>>(emptyMap())

    /** Live byte counts of running downloads (entry id → bytes), updated at most four times a second. */
    val bytes: StateFlow<Map<String, Long>> = _bytes.asStateFlow()

    private val _permissions = MutableStateFlow<OfflinePermissions?>(null)

    /** The active user's download permissions; null until the server answered (e.g. offline). */
    val permissions: StateFlow<OfflinePermissions?> = _permissions.asStateFlow()

    private val _pendingProgress = MutableStateFlow(0)

    /** Playback states waiting to be sent to the server. */
    val pendingProgress: StateFlow<Int> = _pendingProgress.asStateFlow()

    /** The account key whose downloads are shown, null without a session. */
    val activeAccount: String? get() = active?.key

    /**
     * Makes [session]'s account the active one (null: none). Stops the download of the previous
     * account (it continues when that account is active again), loads the new account's list,
     * asks the server for the permissions and starts queued downloads. Call it on every session
     * change; calling it again with the same session does nothing.
     */
    fun activate(session: Session?) {
        val (old, next, previous) = synchronized(lock) {
            val current = active
            if (current?.session === session) return
            val created = session?.let { s ->
                val account = accounts.getOrPut(s.key) {
                    val store = OfflineAccountStore(root, s.key)
                    Account(store, OfflineProgressJournal(store, clock))
                }
                Active(s, account, scope.coroutineContext[Job], scope.coroutineContext)
            }
            val previous = created?.account?.previous
            created?.let { it.account.previous = it.job }
            active = created
            Triple(current, created, previous)
        }
        old?.let { end(it) }
        _bytes.value = emptyMap()
        _permissions.value = null
        _entries.value = emptyList()
        _pendingProgress.value = 0
        if (next == null) return
        next.work.launch {
            // The account's previous activation (A → B → A) must have put its entry back and
            // finished its syncs before this one touches the same files.
            previous?.join()
            if (!next.account.recovered) {
                runCatchingCancellable { next.store.recover() }.onFailure { log("index of the account not readable: ${it.javaClass.simpleName}") }
                next.account.recovered = true
            }
            publish(next)
            _pendingProgress.value = runCatchingCancellable { next.journal.pending().size }.getOrDefault(0)
            launch { refreshPermissions(next) }
            launch { syncLoop(next) }
            // Update the offline resume list without issuing one request per saved title.
            requestSync(next, emptyList(), refreshFinished = true)
            work(next)
        }
    }

    /** Ends an activation: its worker, download and syncs stop; waiting [sync] calls return. */
    private fun end(a: Active) {
        a.job.cancel()
        a.syncDone.value = Long.MAX_VALUE
    }

    /** The active account if [session] belongs to it; a late action of another account gets null. */
    private fun current(session: Session): Active? = active?.takeIf { it.key == session.key }

    /** Lifecycle tests can join this activation after switching accounts without getting a cancellable job. */
    internal fun activationCompletion(session: Session): (suspend () -> Unit)? {
        val a = current(session) ?: return null
        return a.job::join
    }

    private fun publish(a: Active) {
        if (active !== a) return
        _entries.value = runCatchingCancellable { a.store.entries().sortedWith(OfflineRules.queueOrder) }.getOrDefault(emptyList())
    }

    private suspend fun refreshPermissions(a: Active): OfflinePermissions? {
        val user = runCatchingCancellable { a.session.currentUser() }.getOrNull() ?: return null
        val policy = user.policy ?: return OfflinePermissions(download = false, transcode = false).also { if (active === a) _permissions.value = it }
        val p = OfflinePermissions(download = policy.enableContentDownloading, transcode = policy.enableVideoPlaybackTranscoding)
        if (active === a) _permissions.value = p
        return p
    }

    private suspend fun permissionsOf(a: Active): OfflinePermissions =
        refreshPermissions(a) ?: throw IOException("permissions unavailable")

    // ---- Dialog data -------------------------------------------------------------------------

    /** Dialog data for one movie or episode; throws if the server cannot be reached. */
    suspend fun offer(session: Session, itemId: String, sourceId: String? = null): OfflineOffer? {
        val a = current(session) ?: return null
        require(OfflinePaths.isUuid(itemId)) { "unexpected item id" }
        val permissions = permissionsOf(a)
        val item = a.session.api.userLibraryApi.getItem(itemId = itemId.toUUID(), userId = a.session.userId).content
        val source = OfflineOffers.sourceOf(item, sourceId)
        val template = OfflineOffers.template(item, source, clock.nowMs()) ?: return null
        val existing = a.store.forItem(template.itemId)
        return OfflineOffer(
            template = template,
            originalAllowed = OfflineOffers.originalAllowed(item, permissions),
            smallerAllowed = OfflineOffers.smallerAllowed(permissions),
            originalBytes = OfflineOffers.originalBytes(source),
            smallerBytes = OfflineOffers.smallerBytes(item, source),
            audio = template.streams.filter { it.audio },
            subtitles = template.streams.filter { !it.audio },
            defaultAudioIndex = source?.defaultAudioStreamIndex,
            existing = existing,
            freeBytes = a.store.freeBytes(),
            outstandingBytes = OfflineRules.outstandingBytes(a.store.entries()),
        )
    }

    /** Dialog data for a season: the episodes that are not present yet. */
    suspend fun seasonOffer(session: Session, seriesId: String, seasonId: String): SeasonOffer? {
        val a = current(session) ?: return null
        require(OfflinePaths.isUuid(seriesId) && OfflinePaths.isUuid(seasonId)) { "unexpected id" }
        val permissions = permissionsOf(a)
        val episodes = a.session.api.tvShowsApi.getEpisodes(
            seriesId = seriesId.toUUID(),
            seasonId = seasonId.toUUID(),
            userId = a.session.userId,
            isMissing = false,
            fields = listOf(ItemFields.MEDIA_SOURCES, ItemFields.CAN_DOWNLOAD, ItemFields.OVERVIEW),
        ).content.items
        val now = clock.nowMs()
        val stored = a.store.entries()
        var present = 0
        val missing = mutableListOf<Pair<BaseItemDto, OfflineEntry>>()
        episodes.forEachIndexed { i, e ->
            val source = OfflineOffers.sourceOf(e)
            val template = OfflineOffers.template(e, source, now, order = i) ?: return@forEachIndexed
            val existing = stored.firstOrNull { it.itemId.equals(template.itemId, true) }
            if (OfflineRules.mayReplace(existing)) missing += e to template else present++
        }
        val templates = missing.map { it.second }
        val originalSizes = missing.associate { (item, t) -> t.itemId.lowercase() to (OfflineOffers.originalBytes(OfflineOffers.sourceOf(item)) ?: 0L) }
        val smallerSizes = missing.associate { (item, t) -> t.itemId.lowercase() to (OfflineOffers.smallerBytes(item, OfflineOffers.sourceOf(item)) ?: 0L) }
        return SeasonOffer(
            seriesId = seriesId,
            seasonId = seasonId,
            missing = templates,
            present = present,
            originalAllowed = missing.isNotEmpty() && missing.all { OfflineOffers.originalAllowed(it.first, permissions) },
            smallerAllowed = missing.isNotEmpty() && OfflineOffers.smallerAllowed(permissions),
            originalBytes = originalSizes.values.sum(),
            smallerBytes = smallerSizes.values.sum(),
            originalSizes = originalSizes,
            smallerSizes = smallerSizes,
            audioLanguages = OfflineOffers.languages(templates, audio = true),
            subtitleLanguages = OfflineOffers.languages(templates, audio = false),
            freeBytes = a.store.freeBytes(),
            outstandingBytes = OfflineRules.outstandingBytes(stored),
        )
    }

    // ---- User actions ------------------------------------------------------------------------

    /** Queues [offer]'s item with [choice]. Call only on an explicit choice of the user. */
    fun enqueue(session: Session, offer: OfflineOffer, choice: OfflineChoice): EnqueueResult {
        val a = current(session) ?: return EnqueueResult.AccountChanged
        val allowed = if (choice.variant == OfflineVariant.ORIGINAL) offer.originalAllowed else offer.smallerAllowed
        if (!allowed) return EnqueueResult.NotAllowed
        val expected = if (choice.variant == OfflineVariant.ORIGINAL) offer.originalBytes else offer.smallerBytes
        val entry = OfflineOffers.entryFor(offer.template.copy(createdAt = clock.nowMs()), choice, OfflinePaths.newEntryId(), expected)
        return add(a, listOf(entry))
    }

    /** Queues the missing episodes of [offer] in episode order. Call only on an explicit choice. */
    fun enqueueSeason(session: Session, offer: SeasonOffer, choice: SeasonChoice): EnqueueResult {
        val a = current(session) ?: return EnqueueResult.AccountChanged
        val allowed = if (choice.variant == OfflineVariant.ORIGINAL) offer.originalAllowed else offer.smallerAllowed
        if (!allowed) return EnqueueResult.NotAllowed
        val now = clock.nowMs()
        val entries = offer.missing.mapIndexed { i, t ->
            val c = OfflineChoice(
                variant = choice.variant,
                audioIndex = OfflineOffers.audioFor(t, choice.audioLanguage),
                burnSubtitleIndex = OfflineOffers.subtitleFor(t, choice.burnSubtitleLanguage),
            )
            // Each episode's own size, so the queue counts in the space check of the next dialog.
            OfflineOffers.entryFor(t.copy(createdAt = now, order = i), c, OfflinePaths.newEntryId(), offer.expectedBytes(t.itemId, choice.variant))
        }
        return add(a, entries)
    }

    private fun add(a: Active, new: List<OfflineEntry>): EnqueueResult {
        if (new.isEmpty()) return EnqueueResult.AlreadyPresent
        val replaced = mutableListOf<String>()
        var added = 0
        try {
            a.store.update { list ->
                var next = list
                for (e in new) {
                    val existing = next.firstOrNull { it.itemId.equals(e.itemId, true) }
                    // Checked under the list's lock: never replace a queued, paused or finished download.
                    if (!OfflineRules.mayReplace(existing)) continue
                    if (existing != null) {
                        replaced += existing.id
                        next = next - existing
                    }
                    next = next + e
                    added++
                }
                next
            }
        } catch (e: Exception) { // not a coroutine: plain file write
            log("download list not saved: ${e.javaClass.simpleName}")
            return EnqueueResult.StorageFailed
        }
        replaced.forEach { id -> runCatchingCancellable { a.store.deleteFiles(id) } }
        publish(a)
        a.wake.trySend(Unit)
        return if (added == 0) EnqueueResult.AlreadyPresent else EnqueueResult.Queued(added)
    }

    /** Pauses a queued or running download; an "original" keeps what it has, a "smaller" starts over. */
    fun pause(session: Session, entryId: String) = transition(session, entryId) {
        if (it.state == OfflineState.QUEUED || it.state == OfflineState.RUNNING) it.copy(state = OfflineState.PAUSED) else it
    }

    /** Continues a paused download. */
    fun resume(session: Session, entryId: String) = transition(session, entryId) {
        if (it.state == OfflineState.PAUSED) it.copy(state = OfflineState.QUEUED, attempts = 0, retryAt = 0, error = null) else it
    }

    /** Tries a failed download again. */
    fun retry(session: Session, entryId: String) = transition(session, entryId) {
        if (it.state == OfflineState.FAILED) it.copy(state = OfflineState.QUEUED, attempts = 0, retryAt = 0, error = null) else it
    }

    /**
     * Ends the wait after network errors and tries the waiting downloads now (e.g. "Try now" or
     * when the connection is back). Does nothing for paused or failed downloads.
     */
    fun retryNow(session: Session) {
        val a = current(session) ?: return
        runCatchingCancellable {
            a.store.update { list -> list.map { if (it.state == OfflineState.QUEUED && it.retryAt > 0) it.copy(retryAt = 0) else it } }
        }
        publish(a)
        a.wake.trySend(Unit)
    }

    private fun transition(session: Session, entryId: String, change: (OfflineEntry) -> OfflineEntry): Boolean {
        val a = current(session) ?: return false
        val changed = runCatchingCancellable { a.store.change(entryId) { change(it) } }.getOrNull() ?: return false
        stopIfRunning(a, entryId, unless = OfflineState.RUNNING, now = changed.state)
        publish(a)
        a.wake.trySend(Unit)
        return true
    }

    private fun stopIfRunning(a: Active, entryId: String, unless: OfflineState? = null, now: OfflineState? = null) {
        val running = a.running ?: return
        if (running.first != entryId) return
        if (unless != null && now == unless) return
        running.second.cancel()
    }

    /**
     * Cancels a download that is not finished: the entry and its partial files go away. Finished
     * downloads stay (use [remove] after asking the user).
     */
    fun cancel(session: Session, entryId: String): Boolean {
        val a = current(session) ?: return false
        val entry = a.store.find(entryId) ?: return false
        if (entry.state == OfflineState.DONE) return false
        return drop(a, entryId)
    }

    /** Cancels the unfinished downloads of a season; finished episodes stay. */
    fun cancelSeason(session: Session, seasonId: String): Int {
        val a = current(session) ?: return 0
        val ids = a.store.entries().filter { it.seasonId.equals(seasonId, true) && it.state != OfflineState.DONE }.map { it.id }
        ids.forEach { drop(a, it) }
        return ids.size
    }

    /** Deletes a download with its files. Ask the user first. Unsent progress stays in the journal. */
    suspend fun remove(session: Session, entryId: String): Boolean {
        val a = current(session) ?: return false
        return withContext(Dispatchers.IO) { drop(a, entryId) }
    }

    private fun drop(a: Active, entryId: String): Boolean {
        val removed = runCatchingCancellable {
            var found = false
            a.store.update { list -> list.filterNot { (it.id == entryId).also { hit -> if (hit) found = true } } }
            found
        }.getOrDefault(false)
        if (!removed) return false
        val running = a.running
        if (running?.first == entryId) {
            // The worker deletes the folder once it has stopped writing.
            running.second.cancel()
        } else {
            runCatchingCancellable { a.store.deleteFiles(entryId) }.onFailure { log("files of a removed download not deleted: ${it.javaClass.simpleName}") }
        }
        _bytes.value = _bytes.value - entryId
        publish(a)
        return true
    }

    // ---- Queries for UI and player -----------------------------------------------------------

    /** The finished download of [itemId] for [session]'s account with its file, or null. */
    fun finished(session: Session, itemId: String): Pair<OfflineEntry, Path>? {
        val a = current(session) ?: return null
        val entry = a.store.forItem(itemId)?.takeIf { it.isDone } ?: return null
        val file = a.store.videoFile(entry) ?: return null
        return entry to file
    }

    /**
     * Snapshot of finished, intact downloads and journal for [session]'s account; null when
     * another account is active or takes over during the read.
     */
    internal fun finishedSnapshot(session: Session): Pair<List<OfflineEntry>, OfflineProgressJournal>? {
        val a = current(session) ?: return null
        val intact = a.store.entries().filter { it.isDone && a.store.videoFile(it) != null }
        if (current(session) !== a) return null
        return intact to a.journal
    }

    /** The download entry of [itemId] in any state (for the button on the detail page). */
    fun entryFor(session: Session, itemId: String): OfflineEntry? = current(session)?.store?.forItem(itemId)

    /** Cover image file of [entry], if saved. */
    fun imageFile(session: Session, entry: OfflineEntry): Path? {
        val a = current(session) ?: return null
        val name = entry.image ?: return null
        return runCatchingCancellable { a.store.file(entry, name) }.getOrNull()?.takeIf { Files.isRegularFile(it) }
    }

    /** Disk use of the active account's downloads and free space; null without a session. */
    fun storage(session: Session): Pair<Long, Long>? {
        val a = current(session) ?: return null
        return runCatchingCancellable { a.store.usedBytes() to a.store.freeBytes() }.getOrNull()
    }

    /** The progress journal of the active account (offline playback), or null. */
    fun journal(session: Session): OfflineProgressJournal? = current(session)?.journal

    /**
     * Sends unsent playback states (and takes a newer server state over instead) and waits for
     * the run. Requests made meanwhile share one run; returns early when the account changes.
     */
    suspend fun sync(session: Session) {
        val a = current(session) ?: return
        val request = requestSync(a, emptyList(), refreshFinished = true)
        a.syncDone.first { it >= request }
    }

    /** For lifecycle tests, include requests queued during a run without triggering another sync. */
    internal suspend fun awaitRequestedSync(session: Session) {
        val a = current(session) ?: return
        a.syncDone.first { done -> synchronized(a.syncLock) { done >= a.syncRequested } }
    }

    /**
     * Asks for a sync of unsent playback states without waiting (e.g. after a playback stopped).
     * Never blocks: requests are bundled, and the run belongs to the active account.
     */
    fun requestSync(session: Session) {
        val a = current(session) ?: return
        requestSync(a, emptyList())
        // Show the new count even while an earlier run is still waiting for the server.
        a.work.launch { if (active === a) _pendingProgress.value = runCatchingCancellable { a.journal.pending().size }.getOrDefault(0) }
    }

    /** Streaming the online copy also updates the resume point of a local download. */
    fun afterStreaming(session: Session, itemId: String) {
        val a = current(session) ?: return
        if (a.store.forItem(itemId)?.isDone == true) requestSync(a, listOf(itemId))
    }

    private fun requestSync(a: Active, items: Collection<String>, refreshFinished: Boolean = false): Long {
        val request = synchronized(a.syncLock) {
            if (refreshFinished) a.refreshFinished = true
            a.syncItems += items.map { it.lowercase() }
            ++a.syncRequested
        }
        a.syncWake.trySend(Unit)
        return request
    }

    /**
     * Runs the requested syncs of [a] one after another, each with everything requested until
     * it starts (no queue of runs builds up while the server is slow), at most [SYNC_TIMEOUT_MS].
     */
    private suspend fun syncLoop(a: Active) {
        for (signal in a.syncWake) {
            if (active === a) _pendingProgress.value = runCatchingCancellable { a.journal.pending().size }.getOrDefault(0)
            delay(syncBundleMs)
            val (items, request, refreshFinished) = synchronized(a.syncLock) {
                Triple(a.syncItems.toList(), a.syncRequested, a.refreshFinished).also {
                    a.syncItems.clear()
                    a.refreshFinished = false
                }
            }
            withTimeoutOrNull(SYNC_TIMEOUT_MS) {
                runCatchingCancellable {
                    val finished = if (refreshFinished) {
                        val individual = items.toSet() + a.journal.pending().map { it.itemId.lowercase() }
                        a.store.entries().filter { it.isDone && it.itemId.lowercase() !in individual }.map { it.itemId }
                    } else emptyList()
                    a.journal.sync(a.session.api, a.session.userId, items)
                    if (finished.isNotEmpty()) a.journal.refreshDownloaded(a.session.api, a.session.userId, finished)
                }
            } ?: log("progress sync did not finish")
            runCatchingCancellable { a.journal.prune(a.store.entries().map { it.itemId }.toSet()) }
            if (active === a) _pendingProgress.value = runCatchingCancellable { a.journal.pending().size }.getOrDefault(0)
            a.syncDone.update { maxOf(it, request) }
        }
    }

    /** Recount after a local playback state was written (the offline player calls it). */
    internal fun progressChanged(session: Session) {
        val a = current(session) ?: return
        _pendingProgress.value = runCatchingCancellable { a.journal.pending().size }.getOrDefault(0)
    }

    /** Stops all work. The entries stay queued for the next start. */
    suspend fun shutdown() {
        val a = synchronized(lock) { active.also { active = null } }
        a?.let {
            end(it)
            it.job.join()
        }
    }

    // ---- Worker ------------------------------------------------------------------------------

    /** Permissions checked by the worker: asked again for each run of downloads, at most every few minutes. */
    private class Checked(val permissions: OfflinePermissions, val atNs: Long)

    private suspend fun work(a: Active) {
        var checked: Checked? = null
        while (currentCoroutineContext().isActive && active === a) {
            val now = clock.nowMs()
            val queued = a.store.entries().filter { it.state == OfflineState.QUEUED }
            val next = queued.filter { it.retryAt <= now }.minWithOrNull(OfflineRules.queueOrder)
            if (next == null) {
                checked = null
                val wait = queued.minOfOrNull { it.retryAt - now }?.coerceIn(1_000, 60_000) ?: 60_000
                withTimeoutOrNull(wait) { a.wake.receive() }
                continue
            }
            if (checked != null && System.nanoTime() - checked.atNs > PERMISSIONS_MAX_AGE_NS) checked = null
            val permissions = checked?.permissions ?: refreshPermissions(a)?.also { checked = Checked(it, System.nanoTime()) }
            coroutineScope {
                val job = launch {
                    try {
                        runOne(a, next, permissions)
                    } catch (e: IOException) {
                        // This includes writing the failure state itself. Keep partial files,
                        // leave Retry available and let the next entry run after storage recovers.
                        log("download index not writable (${e.javaClass.simpleName})")
                        a.store.change(next.id, persist = false) {
                            if (it.isActive) it.copy(state = OfflineState.FAILED, error = OfflineError.STORAGE) else it
                        }
                    }
                }
                synchronized(lock) { a.running = next.id to job }
                try {
                    job.join()
                } finally {
                    synchronized(lock) { if (a.running?.second === job) a.running = null }
                }
            }
            if (active === a) _bytes.value = _bytes.value - next.id
            publish(a)
        }
    }

    /** Thrown inside the worker to end a download with [error]. */
    private class Failed(val error: OfflineError, message: String) : Exception(message)

    /** The server answered the media request with [status]. */
    private class HttpStatus(val status: Int) : Exception("HTTP $status")

    /** A part that cannot be continued; load from the start. */
    private class Restart(message: String) : Exception(message)

    private suspend fun runOne(a: Active, start: OfflineEntry, checkedPermissions: OfflinePermissions?) {
        val id = start.id
        // Paused or removed between choosing it and starting: leave it.
        val queued = a.store.find(id)?.takeIf { it.state == OfflineState.QUEUED } ?: return
        a.store.committedVideo(queued)?.let { committed ->
            a.store.change(id) { if (it == queued) committed else it }
            requestSync(a, listOf(queued.itemId))
            return
        }
        val entry = a.store.change(id) { if (it.state == OfflineState.QUEUED) it.copy(state = OfflineState.RUNNING, error = null) else it }
            ?.takeIf { it.state == OfflineState.RUNNING } ?: return
        publish(a)
        var transcode: Pair<String, String>? = null
        var finished = false
        try {
            val api = a.session.api
            val baseUrl = api.baseUrl ?: throw Failed(OfflineError.UNSAFE_ADDRESS, "no server address")
            val permissions = checkedPermissions ?: throw IOException("permissions unavailable")
            val item = api.userLibraryApi.getItem(itemId = entry.itemId.toUUID(), userId = a.session.userId).content
            val source = OfflineOffers.sourceOf(item, entry.mediaSourceId)
            val allowed = when (entry.variant) {
                OfflineVariant.ORIGINAL -> OfflineOffers.originalAllowed(item, permissions)
                OfflineVariant.SMALLER -> OfflineOffers.smallerAllowed(permissions)
            }
            if (!allowed) throw Failed(OfflineError.NOT_ALLOWED, "not allowed")
            if (source == null) throw Failed(OfflineError.NOT_FOUND, "version unavailable")
            ensureSpace(a)
            val dir = a.store.entryDir(id)
            withContext(Dispatchers.IO) { OfflineIo.ensurePrivateDir(dir) }
            val auth = authorization(api)

            var current = entry
            if (current.image == null) {
                val image = saveImage(a, api, baseUrl, auth, current)
                current = a.store.change(id) { it.copy(image = image) } ?: throw Removed()
            }
            if (current.streams.none { it.file != null }) {
                val streams = saveSubtitles(a, api, baseUrl, auth, current, source)
                current = a.store.change(id) {
                    it.copy(
                        streams = streams,
                        defaultAudioIndex = source.defaultAudioStreamIndex,
                        defaultSubtitleIndex = source.defaultSubtitleStreamIndex,
                    )
                } ?: throw Removed()
            }
            if (current.segments.isEmpty()) {
                val segments = runCatchingCancellable { PlaybackService(a.session).segments(current.itemId) }.getOrDefault(emptyList())
                    .map { OfflineSegment(it.type.name, it.start, it.end) }
                current = a.store.change(id) { it.copy(segments = segments) } ?: throw Removed()
            }

            val extension = OfflinePaths.videoExtension(source.container ?: current.container, current.variant)
            val name = "video.$extension"
            val part = a.store.file(current, "$name.part")
            val url = when (current.variant) {
                OfflineVariant.ORIGINAL -> {
                    // The download endpoint takes an item id. Each alternate cut has its own id.
                    val downloadId = MediaVersions.originalId(current.itemId, current.mediaSourceId, item.mediaSources.orEmpty().size > 1)
                        ?: throw Failed(OfflineError.NOT_FOUND, "version unavailable")
                    api.libraryApi.getDownloadUrl(downloadId.toUUID())
                }
                OfflineVariant.SMALLER -> {
                    val device = api.deviceInfo.id + "-download"
                    val playSession = UUID.randomUUID().toString().replace("-", "")
                    transcode = device to playSession
                    api.videosApi.getVideoStreamByContainerUrl(
                        itemId = current.itemId.toUUID(),
                        container = OfflineRules.SMALLER_CONTAINER,
                        static = false,
                        mediaSourceId = source.id ?: current.mediaSourceId,
                        // Own device id: Jellyfin ends a device's conversions when that device
                        // starts another playback, which would cut off the download.
                        deviceId = device,
                        playSessionId = playSession,
                        videoCodec = "h264",
                        audioCodec = "aac",
                        videoBitRate = OfflineRules.SMALLER_VIDEO_BITRATE,
                        audioBitRate = OfflineRules.SMALLER_AUDIO_BITRATE,
                        audioChannels = 2,
                        maxWidth = OfflineRules.SMALLER_MAX_WIDTH,
                        maxHeight = OfflineRules.SMALLER_MAX_HEIGHT,
                        audioStreamIndex = current.audioIndex,
                        subtitleStreamIndex = current.burnSubtitleIndex,
                        subtitleMethod = current.burnSubtitleIndex?.let { SubtitleDeliveryMethod.ENCODE },
                    )
                }
            }
            if (!OfflineUrls.sameOrigin(url, baseUrl)) throw Failed(OfflineError.UNSAFE_ADDRESS, "address outside the server")
            // The size the server's library knows for the original file: an answer without a length
            // must reach it, one with another length is not taken as the whole file.
            val expected = if (current.variant == OfflineVariant.ORIGINAL) OfflineOffers.originalBytes(source) else null
            val total = try {
                loadVideo(a, current, url, auth, part, expected)
            } catch (e: Restart) {
                log("download $id: ${e.message}, loading from the start")
                withContext(Dispatchers.IO) { Files.deleteIfExists(part) }
                current = a.store.change(id) { it.copy(loadedBytes = 0, totalBytes = null, validator = null) } ?: throw Removed()
                loadVideo(a, current, url, auth, part, expected)
            }
            if (current.variant == OfflineVariant.SMALLER) {
                val duration = withContext(Dispatchers.IO) { runCatchingCancellable { TsDuration.ofFile(part) }.getOrNull() }
                if (!OfflineRules.smallerComplete(duration, current.runTimeTicks)) throw Incomplete()
            }
            val finalFile = a.store.file(current, name)
            // Only the commit of a fully verified file survives cancellation. Removing the
            // entry still wins. A crash between rename and DONE is recovered from name + size.
            val size = withContext(NonCancellable + Dispatchers.IO) {
                FileChannel.open(part, StandardOpenOption.WRITE).use { it.force(true) }
                val partSize = Files.size(part)
                if (partSize <= 0 || (total != null && partSize != total)) throw IOException("file has the wrong size")
                a.store.change(id) { it.copy(file = name, loadedBytes = partSize, totalBytes = partSize) } ?: throw Removed()
                OfflineIo.move(part, finalFile)
                a.store.change(id) {
                    it.copy(state = OfflineState.DONE, attempts = 0, retryAt = 0, error = null)
                } ?: throw Removed()
                finished = true
                partSize
            }
            log("download $id done (${current.variant}, $size bytes)")
            // Take over the server's position of this title now (bundled with other finished ones),
            // so offline playback starts where the user stopped.
            requestSync(a, listOf(current.itemId))
        } catch (e: Removed) {
            withContext(NonCancellable + Dispatchers.IO) { runCatchingCancellable { a.store.deleteFiles(id) } }
        } catch (e: CancellationException) {
            withContext(NonCancellable) { interrupted(a, id, transcode) }
            throw e
        } catch (e: Failed) {
            log("download $id failed: ${e.error}")
            finishFailed(a, id, e.error)
        } catch (e: HttpStatus) {
            log("download $id: server answered ${e.status}")
            finishFailed(a, id, errorOf(e.status))
        } catch (e: InvalidStatusException) {
            log("download $id: server answered ${e.status}")
            finishFailed(a, id, errorOf(e.status))
        } catch (e: Exception) {
            if (isNoSpace(e)) {
                log("download $id: storage full")
                finishFailed(a, id, OfflineError.NO_SPACE)
            } else if (e is java.nio.file.FileSystemException) {
                log("download $id: local file not writable (${e.javaClass.simpleName})")
                finishFailed(a, id, OfflineError.STORAGE)
            } else {
                networkError(a, id, e)
            }
        } finally {
            transcode?.takeUnless { finished }?.let { (device, playSession) ->
                // Let the server stop a conversion nobody reads any more (best effort).
                withContext(NonCancellable) {
                    runCatchingCancellable {
                        withTimeoutOrNull(5_000) { a.session.api.hlsSegmentApi.stopEncodingProcess(deviceId = device, playSessionId = playSession) }
                    }
                }
            }
        }
    }

    /** The entry was removed while running: delete its folder after writing stopped. */
    private class Removed : Exception("removed")

    /** The server's conversion ended before the end of the title; tried again like a network error. */
    private class Incomplete : IOException("converted file shorter than the title")

    private fun errorOf(status: Int): OfflineError = when (status) {
        401 -> OfflineError.SIGNED_OUT
        403 -> OfflineError.NOT_ALLOWED
        404 -> OfflineError.NOT_FOUND
        in 300..399 -> OfflineError.UNSAFE_ADDRESS
        else -> OfflineError.SERVER
    }

    private fun isNoSpace(e: Throwable): Boolean =
        generateSequence(e) { it.cause }.any { it is IOException && it.message?.contains("space", ignoreCase = true) == true }

    private suspend fun finishFailed(a: Active, id: String, error: OfflineError) {
        val entry = a.store.change(id) { it.copy(state = OfflineState.FAILED, error = error) }
        // A converted part cannot be continued; it would only take space.
        if (entry != null && entry.file == null && entry.variant == OfflineVariant.SMALLER) discardPart(a, entry)
        if (entry == null) withContext(NonCancellable + Dispatchers.IO) { runCatchingCancellable { a.store.deleteFiles(id) } }
    }

    private suspend fun networkError(a: Active, id: String, e: Exception) {
        log("download $id interrupted (${e.javaClass.simpleName})")
        val entry = a.store.change(id) {
            val attempts = it.attempts + 1
            if (attempts >= OfflineRules.MAX_ATTEMPTS) {
                it.copy(state = OfflineState.FAILED, error = if (e is Incomplete) OfflineError.INCOMPLETE else OfflineError.NETWORK, attempts = attempts)
            } else {
                it.copy(state = OfflineState.QUEUED, attempts = attempts, retryAt = clock.nowMs() + OfflineRules.retryDelay(attempts))
            }
        }
        if (entry == null) {
            withContext(NonCancellable + Dispatchers.IO) { runCatchingCancellable { a.store.deleteFiles(id) } }
        } else if (entry.file == null && entry.variant == OfflineVariant.SMALLER) {
            discardPart(a, entry)
        }
    }

    /** Cancelled: paused by the user, removed, or the account/app changed. */
    private suspend fun interrupted(a: Active, id: String, transcode: Pair<String, String>?) {
        val entry = try {
            a.store.change(id) { if (it.state == OfflineState.RUNNING) it.copy(state = OfflineState.QUEUED) else it }
        } catch (e: IOException) {
            // An inaccessible index says nothing about whether the entry still exists.
            log("keeping interrupted download after index write failure (${e.javaClass.simpleName})")
            a.store.change(id, persist = false) {
                if (it.state == OfflineState.RUNNING) it.copy(state = OfflineState.QUEUED) else it
            }
            publish(a)
            return
        }
        when {
            entry == null -> withContext(Dispatchers.IO) { runCatchingCancellable { a.store.deleteFiles(id) } }
            // A conversion cannot be continued; its part would only take space.
            !entry.isDone && entry.file == null && entry.variant == OfflineVariant.SMALLER && transcode != null -> discardPart(a, entry)
        }
        publish(a)
    }

    private suspend fun discardPart(a: Active, entry: OfflineEntry) = withContext(NonCancellable + Dispatchers.IO) {
        runCatchingCancellable {
            Files.deleteIfExists(a.store.file(entry, "video.${OfflineRules.SMALLER_CONTAINER}.part"))
            a.store.change(entry.id) { it.copy(loadedBytes = 0, totalBytes = null) }
        }
        Unit
    }

    private fun ensureSpace(a: Active) {
        if (a.store.freeBytes() < OfflineRules.MIN_FREE_BYTES) throw Failed(OfflineError.NO_SPACE, "not enough space")
    }

    private fun authorization(api: ApiClient): String {
        val token = api.accessToken ?: throw Failed(OfflineError.SIGNED_OUT, "no token")
        val c = api.clientInfo
        val d = api.deviceInfo
        return AuthorizationHeaderBuilder.buildHeader(c.name, c.version, d.id, d.name, token)
    }

    /**
     * Loads [url] into [part]. An "original" continues an existing part with a Range request and
     * If-Range with the saved validator (without one it starts over); if the server sends the
     * whole file instead, it starts over. The answer must name its length (Content-Range total or
     * Content-Length, else [expected], the size in the server's library) and deliver exactly that
     * many bytes. Returns the total size if known.
     */
    private suspend fun loadVideo(a: Active, entry: OfflineEntry, url: String, auth: String, part: Path, expected: Long?): Long? = withContext(Dispatchers.IO) {
        val resumable = entry.variant == OfflineVariant.ORIGINAL
        // Without a validator the server cannot tell whether the part belongs to its file.
        val have = if (resumable && entry.validator != null && Files.isRegularFile(part)) Files.size(part) else 0L
        if (have == 0L) Files.deleteIfExists(part)
        val headers = buildMap {
            put("Authorization", auth)
            if (have > 0) {
                put("Range", "bytes=$have-")
                put("If-Range", entry.validator!!)
            }
        }
        val response = fetcher.open(url, headers)
        response.use { r ->
            if (r.status == 416 && have > 0) {
                // Nothing after the part: complete if it has the whole size (stopped before the rename).
                val total = OfflineUrls.contentRangeTotal(r.header("Content-Range")) ?: entry.totalBytes
                if (total == have && (entry.totalBytes ?: have) == have) return@withContext total
                throw Restart("range not satisfiable")
            }
            if (r.status !in 200..299) throw HttpStatus(r.status)
            val validator = if (resumable) validatorOf(r) else null
            val range = if (r.status == 206) {
                val header = r.header("Content-Range")
                val start = OfflineUrls.contentRangeStart(header)
                val total = OfflineUrls.contentRangeTotal(header)
                // A part of the file must say where it starts and how long the whole file is, and
                // continue exactly where the saved part ends.
                if (start == null || total == null || total <= 0) throw Restart("partial answer without its range")
                if (start != have) throw Restart("server continues elsewhere")
                if (have > 0 && entry.totalBytes != null && total != entry.totalBytes) throw Restart("file on the server changed")
                if (have > 0 && validator != null && validator != entry.validator) throw Restart("file on the server changed")
                total
            } else {
                null
            }
            val resume = range != null && have > 0
            val total = range
                ?: r.header("Content-Length")?.trim()?.toLongOrNull()?.takeIf { it > 0 }
                ?: expected?.takeIf { it > 0 }
            var loaded = if (resume) have else 0L
            // Truncate a replaced file before saving the new validator: old bytes must never be
            // continued with the validator of a new file.
            FileChannel.open(part, StandardOpenOption.CREATE, StandardOpenOption.WRITE, if (resume) StandardOpenOption.APPEND else StandardOpenOption.TRUNCATE_EXISTING).use { out ->
                val saved = if (resume) entry.validator else validator
                a.store.change(entry.id) { it.copy(loadedBytes = loaded, totalBytes = total, validator = saved) } ?: throw Removed()
                copyBody(a, entry.id, r, out, loaded, total) { loaded = it }
            }
            if (total != null && loaded < total) throw IOException("connection ended early")
            if (loaded == 0L) throw IOException("empty answer")
            total
        }
    }

    /** A strong ETag, else Last-Modified: what If-Range accepts (weak ETags never match). */
    private fun validatorOf(r: MediaResponse): String? {
        val etag = r.header("ETag")?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("W/") }
        return (etag ?: r.header("Last-Modified")?.trim()?.takeIf { it.isNotEmpty() })?.take(200)
    }

    private suspend fun copyBody(
        a: Active,
        id: String,
        r: MediaResponse,
        out: FileChannel,
        start: Long,
        total: Long?,
        progress: (Long) -> Unit,
    ) = coroutineScope {
        val lastByte = AtomicLong(System.nanoTime())
        val stalled = AtomicBoolean(false)
        // A stalled connection never ends a blocking read; closing the response does.
        val watchdog = launch {
            while (true) {
                delay(2_000)
                if ((System.nanoTime() - lastByte.get()) / 1_000_000 > OfflineRules.STALL_TIMEOUT_MS) {
                    stalled.set(true)
                    r.close()
                    return@launch
                }
            }
        }
        val closer = closeOnCancel(r)
        try {
            val buffer = ByteArray(256 * 1024)
            var loaded = start
            var lastShown = 0L
            var lastSaved = System.nanoTime()
            val body = r.body
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = try {
                    body.read(buffer)
                } catch (e: IOException) {
                    currentCoroutineContext().ensureActive()
                    if (stalled.get()) throw IOException("no data for ${OfflineRules.STALL_TIMEOUT_MS / 1000} s")
                    throw e
                }
                if (n < 0) break
                lastByte.set(System.nanoTime())
                val bb = java.nio.ByteBuffer.wrap(buffer, 0, n)
                while (bb.hasRemaining()) out.write(bb)
                loaded += n
                progress(loaded)
                val nowNs = System.nanoTime()
                if (nowNs - lastShown >= 250_000_000L) {
                    lastShown = nowNs
                    if (active === a) _bytes.value = _bytes.value + (id to loaded)
                    if (a.store.freeBytes() < OfflineRules.MIN_FREE_BYTES) throw Failed(OfflineError.NO_SPACE, "not enough space")
                    val save = nowNs - lastSaved >= 10_000_000_000L
                    if (save) {
                        lastSaved = nowNs
                        out.force(false)
                    }
                    a.store.change(id, persist = save) { it.copy(loadedBytes = loaded) } ?: throw Removed()
                }
                if (total != null && loaded > total) throw IOException("more data than announced")
            }
        } finally {
            watchdog.cancel()
            closer.cancel()
        }
    }

    private suspend fun saveImage(a: Active, api: ApiClient, baseUrl: String, auth: String, entry: OfflineEntry): String? {
        val url = api.imageApi.getItemImageUrl(itemId = entry.itemId.toUUID(), imageType = ImageType.PRIMARY, fillWidth = 400, quality = 90)
        return if (smallFile(a, entry, url, baseUrl, auth, "image.jpg", maxBytes = 10L * 1024 * 1024)) "image.jpg" else null
    }

    /**
     * Downloads separate subtitle files: for an "original" the external ones (embedded ones are in
     * the file), for "smaller" every text subtitle except the burnt-in one (the conversion carries
     * none). Image subtitles cannot be converted to files. A missing subtitle is not an error.
     */
    private suspend fun saveSubtitles(a: Active, api: ApiClient, baseUrl: String, auth: String, entry: OfflineEntry, source: MediaSourceInfo): List<OfflineStream> {
        val sourceId = source.id ?: return entry.streams
        val subs = source.mediaStreams.orEmpty().filter { it.type == MediaStreamType.SUBTITLE && it.isTextSubtitleStream }
        val files = mutableMapOf<Int, String>()
        for (s in subs) {
            val wanted = when (entry.variant) {
                OfflineVariant.ORIGINAL -> s.isExternal
                OfflineVariant.SMALLER -> s.index != entry.burnSubtitleIndex
            }
            if (!wanted) continue
            val format = when (s.codec?.lowercase()) {
                "ass", "ssa" -> "ass"
                "webvtt", "vtt" -> "vtt"
                else -> "srt"
            }
            val name = OfflinePaths.subtitleFile(s.index, format)
            val url = api.subtitleApi.getSubtitleUrl(
                routeItemId = entry.itemId.toUUID(),
                routeMediaSourceId = sourceId,
                routeIndex = s.index,
                routeFormat = format,
            )
            if (smallFile(a, entry, url, baseUrl, auth, name, maxBytes = 20L * 1024 * 1024)) files[s.index] = name
        }
        return entry.streams.map { st -> if (!st.audio && files.containsKey(st.index)) st.copy(file = files[st.index]) else st }
    }

    /**
     * Loads a small file (image, subtitle) atomically; false on any problem except cancellation.
     * It may take at most [smallFileTimeoutMs], and pausing or cancelling ends it right away, so a
     * server that never finishes a cover cannot hold up the download or the queue.
     */
    private suspend fun smallFile(a: Active, entry: OfflineEntry, url: String, baseUrl: String, auth: String, name: String, maxBytes: Long): Boolean {
        if (!OfflineUrls.sameOrigin(url, baseUrl)) return false
        val target = a.store.file(entry, name)
        val tmp = a.store.file(entry, "$name.tmp")
        return withContext(Dispatchers.IO) {
            val ok = runCatchingCancellable {
                val copied = withTimeoutOrNull(smallFileTimeoutMs) { copySmall(url, auth, tmp, maxBytes) } ?: false.also {
                    log("${name.substringBefore('.')} skipped: no answer in time")
                }
                copied && run { OfflineIo.move(tmp, target); true }
            }.getOrDefault(false)
            if (!ok) runCatchingCancellable { Files.deleteIfExists(tmp) }
            ok
        }
    }

    private suspend fun copySmall(url: String, auth: String, tmp: Path, maxBytes: Long): Boolean {
        fetcher.open(url, mapOf("Authorization" to auth)).use { r ->
            if (r.status !in 200..299) return false
            return coroutineScope {
                val closer = closeOnCancel(r)
                try {
                    var total = 0L
                    Files.newOutputStream(tmp).use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = try {
                                r.body.read(buf)
                            } catch (e: IOException) {
                                // Closed because of a pause, a cancel or the time limit.
                                currentCoroutineContext().ensureActive()
                                throw e
                            }
                            if (n < 0) break
                            total += n
                            if (total > maxBytes) return@coroutineScope false
                            out.write(buf, 0, n)
                        }
                    }
                    total > 0
                } finally {
                    closer.cancel()
                }
            }
        }
    }

    /**
     * A blocking read reacts neither to cancellation nor to a time limit; this closes [r] when the
     * calling scope is cancelled, which ends the read. Started undispatched so it is armed before
     * the first read, even if cancelled right away. Cancel the returned job when done.
     */
    private fun CoroutineScope.closeOnCancel(r: MediaResponse): Job = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
        try {
            kotlinx.coroutines.awaitCancellation()
        } finally {
            r.close()
        }
    }

    private companion object {
        /** Longest progress sync run; what is left stays pending for the next one. */
        const val SYNC_TIMEOUT_MS = 120_000L

        /** The worker asks for the permissions again after this long within a run of downloads. */
        const val PERMISSIONS_MAX_AGE_NS = 10L * 60 * 1_000_000_000
    }
}
