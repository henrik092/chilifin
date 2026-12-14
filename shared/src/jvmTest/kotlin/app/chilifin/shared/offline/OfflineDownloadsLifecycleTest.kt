package app.chilifin.shared.offline

import app.chilifin.shared.FakeApiClient
import app.chilifin.shared.Ids
import app.chilifin.shared.auth.Session
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.api.client.HttpMethod
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.Collections
import java.util.concurrent.CountDownLatch
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Regressions from the acceptance review of the PC downloads: account switches with work still
 * running, answers of the wrong length, hanging covers and subtitles, queued sizes and the number
 * of progress requests.
 */
class OfflineDownloadsLifecycleTest {
    private val root: Path = createTempDirectory("chilifin-offline-life")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fetcher = FakeFetcher()
    private val clock = FakeClock()
    private val instances = Collections.synchronizedList(mutableListOf<OfflineDownloads>())
    private val downloads = downloads()

    private fun downloads(fetcher: MediaFetcher = this.fetcher, smallFileTimeoutMs: Long = 60_000) =
        OfflineDownloads(root, fetcher, clock, scope, smallFileTimeoutMs = smallFileTimeoutMs, syncBundleMs = 100) {}.also { instances += it }

    @AfterTest
    fun cleanUp() {
        runBlocking { instances.forEach { it.shutdown() } }
        scope.cancel()
        root.toFile().deleteRecursively()
    }

    private fun api(user: String = Ids.USER) = FakeApiClient(accessToken = TOKEN).apply {
        routes["GET /Users/Me"] = OfflineFixtures.user()
        routes["GET /MediaSegments/{itemId}"] = """{"Items":[],"TotalRecordCount":0,"StartIndex":0}"""
        routes["GET /UserItems/{itemId}/UserData"] = app.chilifin.shared.Fixtures.userData(Ids.MOVIE)
        routes["DELETE /Videos/ActiveEncodings"] = 204
        routes["POST /UserItems/{itemId}/UserData"] = app.chilifin.shared.Fixtures.userData(Ids.MOVIE)
    }

    private fun serve(id: String, data: ByteArray) {
        fetcher.files[OfflineFixtures.downloadPath(id)] = data
        fetcher.files[OfflineFixtures.imagePath(id)] = OfflineFixtures.bytes(50, 3)
        fetcher.files[OfflineFixtures.subtitlePath(id, 4, "srt")] = "1\n00:00:01,000 --> 00:00:02,000\nHi\n".toByteArray()
    }

    private suspend fun until(what: String, millis: Long = 10_000, check: () -> Boolean) {
        try {
            withTimeout(millis) { while (!check()) delay(20) }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("timed out: $what")
        }
    }

    private fun OfflineDownloads.entry(id: String) = entries.value.firstOrNull { it.itemId == id }

    private suspend fun OfflineDownloads.start(session: Session, id: String, choice: OfflineChoice = OfflineChoice(OfflineVariant.ORIGINAL)): EnqueueResult {
        val offer = assertNotNull(offer(session, id))
        return enqueue(session, offer, choice)
    }

    private fun accountDir(session: Session) = root.resolve(OfflinePaths.accountFolder(session.key))

    private fun indexOnDisk(session: Session): OfflineIndex =
        Json { ignoreUnknownKeys = true }.decodeFromString(OfflineIndex.serializer(), Files.readString(accountDir(session).resolve("index.json")))

    private fun progressOnDisk(session: Session): ProgressFile =
        Json { ignoreUnknownKeys = true }.decodeFromString(ProgressFile.serializer(), Files.readString(accountDir(session).resolve("progress.json")))

    private fun FakeApiClient.userDataCalls(method: HttpMethod) =
        callsTo("/UserItems/{itemId}/UserData").filter { it.method == method }

    // ---- 1: a late worker of an earlier activation ------------------------------------------

    @Test
    fun `a worker stuck on a cover cannot overwrite the list after leaving and reopening the account`() = runBlocking<Unit> {
        leaveAndReturnWhileCoverHangs(viaOtherAccount = false)
    }

    @Test
    fun `the same holds when another account was active in between`() = runBlocking<Unit> {
        leaveAndReturnWhileCoverHangs(viaOtherAccount = true)
    }

    /** Holds the first cover request of [path] until [release]; later ones are answered at once. */
    private inner class FirstCoverHangs(private val path: String, private val release: CountDownLatch) : MediaFetcher {
        @Volatile var held = false

        override suspend fun open(url: String, headers: Map<String, String>): MediaResponse {
            val r = fetcher.open(url, headers)
            if (held || java.net.URI(url).path != path) return r
            held = true
            val inner = r.body
            val gated = object : InputStream() {
                @Volatile var closed = false
                override fun read(): Int = throw UnsupportedOperationException()
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    // Like a blocking socket: only closing the answer ends the wait early.
                    while (!release.await(20, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                        if (closed) throw java.io.IOException("closed")
                    }
                    return inner.read(b, off, len)
                }
                override fun close() {
                    closed = true
                }
            }
            return object : MediaResponse {
                override val status = r.status
                override fun header(name: String) = r.header(name)
                override val body: InputStream = gated
                override fun close() = gated.close()
            }
        }
    }

    private suspend fun leaveAndReturnWhileCoverHangs(viaOtherAccount: Boolean) {
        val release = CountDownLatch(1)
        val hanging = FirstCoverHangs(OfflineFixtures.imagePath(Ids.MOVIE), release)
        val d = downloads(hanging)
        val api = api()
        // Both items have the same size, so the item answer can stay the same for both.
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE, size = 1000)
        serve(Ids.MOVIE, OfflineFixtures.bytes(1000, 1))
        serve(Ids.EP1, OfflineFixtures.bytes(1000, 2))
        val a = OfflineFixtures.session(api)
        d.activate(a)
        d.start(a, Ids.MOVIE)
        until("cover requested") { hanging.held }
        val awaitOldActivation = assertNotNull(d.activationCompletion(a))

        if (viaOtherAccount) {
            d.activate(OfflineFixtures.session(api(), user = OfflineFixtures.SECOND_USER))
        } else {
            d.activate(null)
        }
        d.activate(a)
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.EP1, type = "Episode", size = 1000)
        until("list shown again") { d.entries.value.size == 1 }
        assertEquals(EnqueueResult.Queued(1), d.start(a, Ids.EP1))
        until("both done") { d.entries.value.count { it.state == OfflineState.DONE } == 2 }
        // Only now does the server answer the first cover request of the earlier activation.
        release.countDown()
        withTimeout(10_000) { awaitOldActivation() }

        val saved = indexOnDisk(a).entries
        assertEquals(2, saved.size, "index on disk: $saved")
        assertTrue(saved.all { it.state == OfflineState.DONE })
        // The next app start must keep both files.
        d.shutdown()
        val restarted = downloads()
        restarted.activate(a)
        until("restarted list") { restarted.entries.value.size == 2 }
        assertTrue(restarted.entries.value.all { it.isDone }, "both files survived recovery")
        assertContentEquals(OfflineFixtures.bytes(1000, 1), Files.readAllBytes(assertNotNull(restarted.finished(a, Ids.MOVIE)).second))
        assertContentEquals(OfflineFixtures.bytes(1000, 2), Files.readAllBytes(assertNotNull(restarted.finished(a, Ids.EP1)).second))
    }

    // ---- 2: a progress sync that outlives the account switch --------------------------------

    @Test
    fun `a sync that was running when the account changed never writes an older state`() = runBlocking<Unit> {
        val api = api()
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE, size = 1000)
        serve(Ids.MOVIE, OfflineFixtures.bytes(1000))
        // The first send waits for [answer], later ones for a server that does not answer.
        val answer = CompletableDeferred<Unit>()
        val never = CompletableDeferred<Unit>()
        val posts = Collections.synchronizedList(mutableListOf<String>())
        val firstCancelled = CompletableDeferred<Unit>()
        api.beforeResponse = { call ->
            if (call.method == HttpMethod.POST && call.path == "/UserItems/{itemId}/UserData") {
                posts += call.body.orEmpty()
                if (posts.size == 1) {
                    try {
                        answer.await()
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        firstCancelled.complete(Unit)
                        throw e
                    }
                } else {
                    never.await()
                }
            }
        }
        val a = OfflineFixtures.session(api)
        downloads.activate(a)
        downloads.start(a, Ids.MOVIE)
        until("done") { downloads.entry(Ids.MOVIE)?.state == OfflineState.DONE }
        val runtime = 14_400_000_000L
        assertTrue(assertNotNull(downloads.journal(a)).record(Ids.MOVIE, 3_000_000_000, runtime, ended = false))
        downloads.requestSync(a)
        until("300 s are being sent") { posts.isNotEmpty() }
        val awaitOldActivation = assertNotNull(downloads.activationCompletion(a))

        downloads.activate(OfflineFixtures.session(api(), user = OfflineFixtures.SECOND_USER))
        // The run belongs to the account's activation and ends with it.
        withTimeout(2_000) { firstCancelled.await() }
        downloads.activate(a)
        until("a again") { downloads.entries.value.size == 1 }
        assertTrue(assertNotNull(downloads.journal(a)).record(Ids.MOVIE, 8_000_000_000, runtime, ended = false))
        // The answer to the old request arrives late.
        answer.complete(Unit)
        withTimeout(2_000) { awaitOldActivation() }

        val memory = assertNotNull(downloads.journal(a)!!.point(Ids.MOVIE))
        assertEquals(8_000_000_000, memory.positionTicks)
        val disk = progressOnDisk(a).points.single()
        assertEquals(8_000_000_000, disk.positionTicks)
        // Nothing confirmed the new value, so it still waits; the old answer changed nothing.
        assertTrue(memory.pending)
        assertTrue(disk.pending)
    }

    @Test
    fun `a waiting manual sync returns when the account changes, and its run stops`() = runBlocking<Unit> {
        val api = api()
        val gets = CompletableDeferred<Unit>()
        api.beforeResponse = { call -> if (call.method == HttpMethod.GET && call.path == "/UserItems/{itemId}/UserData") gets.await() }
        val a = OfflineFixtures.session(api)
        downloads.activate(a)
        until("active") { downloads.activeAccount == a.key }
        assertTrue(assertNotNull(downloads.journal(a)).record(Ids.MOVIE, 3_000_000_000, 14_400_000_000, ended = false))
        val waiting = scope.async { downloads.sync(a) }
        until("sync asks the server") { api.userDataCalls(HttpMethod.GET).isNotEmpty() }
        assertFalse(waiting.isCompleted)
        val awaitOldActivation = assertNotNull(downloads.activationCompletion(a))
        downloads.activate(null)
        withTimeout(2_000) { waiting.await() }
        gets.complete(Unit)
        withTimeout(2_000) { awaitOldActivation() }
        assertTrue(api.userDataCalls(HttpMethod.POST).isEmpty())
        assertEquals(1, progressOnDisk(a).points.count { it.pending })
    }

    // ---- 3: answers of the wrong length ------------------------------------------------------

    /** Answers the video request with [answers] in turn (each gets the request headers), all else from [fetcher]. */
    private inner class Scripted(private val answers: List<(Map<String, String>) -> MediaResponse>) : MediaFetcher {
        val video = Collections.synchronizedList(mutableListOf<Map<String, String>>())

        override suspend fun open(url: String, headers: Map<String, String>): MediaResponse {
            if (!url.contains("/Download")) return fetcher.open(url, headers)
            video += headers
            return answers[minOf(video.size, answers.size) - 1](headers)
        }
    }

    private fun answer(status: Int, headers: Map<String, String>, data: ByteArray): MediaResponse = object : MediaResponse {
        override val status = status
        override fun header(name: String) = headers.entries.firstOrNull { it.key.equals(name, true) }?.value
        override val body: InputStream = ByteArrayInputStream(data)
        override fun close() = body.close()
    }

    @Test
    fun `a partial answer is not a whole file and is continued with Range and If-Range`() = runBlocking<Unit> {
        val data = OfflineFixtures.bytes(1000)
        val scripted = Scripted(
            listOf(
                { _ -> answer(206, mapOf("Content-Range" to "bytes 0-99/1000", "Content-Length" to "100", "ETag" to "\"v1\""), data.copyOfRange(0, 100)) },
                { h ->
                    if (h["Range"] == "bytes=100-" && h["If-Range"] == "\"v1\"") {
                        answer(206, mapOf("Content-Range" to "bytes 100-999/1000", "Content-Length" to "900", "ETag" to "\"v1\""), data.copyOfRange(100, 1000))
                    } else {
                        answer(500, emptyMap(), ByteArray(0))
                    }
                },
            ),
        )
        val d = downloads(scripted)
        val api = api()
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE, size = 1000)
        serve(Ids.MOVIE, data)
        val session = OfflineFixtures.session(api)
        d.activate(session)
        d.start(session, Ids.MOVIE)
        until("waiting after the short answer") { d.entry(Ids.MOVIE)?.attempts == 1 }
        assertEquals(OfflineState.QUEUED, d.entry(Ids.MOVIE)?.state)
        assertNull(d.finished(session, Ids.MOVIE))
        d.retryNow(session)
        until("done") { d.entry(Ids.MOVIE)?.state == OfflineState.DONE }
        assertContentEquals(data, Files.readAllBytes(assertNotNull(d.finished(session, Ids.MOVIE)).second))
    }

    @Test
    fun `an answer without a length must reach the size the server's library knows`() = runBlocking<Unit> {
        val data = OfflineFixtures.bytes(1000)
        // No Content-Length and no validator: the next try cannot continue and starts over.
        val scripted = Scripted(
            listOf(
                { _ -> answer(200, emptyMap(), data.copyOfRange(0, 100)) },
                { _ -> answer(200, emptyMap(), data) },
            ),
        )
        val d = downloads(scripted)
        val api = api()
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE, size = 1000)
        serve(Ids.MOVIE, data)
        val session = OfflineFixtures.session(api)
        d.activate(session)
        d.start(session, Ids.MOVIE)
        until("waiting after the short answer") { d.entry(Ids.MOVIE)?.attempts == 1 }
        assertNull(d.finished(session, Ids.MOVIE))
        d.retryNow(session)
        until("done") { d.entry(Ids.MOVIE)?.state == OfflineState.DONE }
        assertNull(scripted.video[1]["Range"], "a part without validator must not be continued")
        assertContentEquals(data, Files.readAllBytes(assertNotNull(d.finished(session, Ids.MOVIE)).second))
    }

    @Test
    fun `an index write error leaves a failed entry and a retryable partial download`() = runBlocking<Unit> {
        val api = api()
        val session = OfflineFixtures.session(api)
        val bytes = OfflineFixtures.bytes(1000)
        val path = OfflineFixtures.downloadPath(Ids.MOVIE)
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE, size = 1000)
        serve(Ids.MOVIE, bytes)
        val hold = CountDownLatch(1)
        fetcher.gate = path to hold
        fetcher.failAfter[path] = 500L
        downloads.activate(session)
        downloads.start(session, Ids.MOVIE)
        val dir = accountDir(session)
        val index = dir.resolve("index.json")
        val backup = dir.resolve("original")
        until("worker at video body") {
            // The empty .part is opened just before saving the validator. Let that write finish
            // so the simulated disk error happens after the first 500 bytes have arrived.
            indexOnDisk(session).entries.singleOrNull()?.validator != null
        }
        val id = downloads.entry(Ids.MOVIE)!!.id
        Files.move(index, backup)
        Files.createDirectory(index)
        try {
            hold.countDown()
            until("storage error") { downloads.entry(Ids.MOVIE)?.error == OfflineError.STORAGE }
            assertEquals(500L, Files.size(dir.resolve("items").resolve(id).resolve("video.mkv.part")))
        } finally {
            hold.countDown()
            Files.delete(index)
            Files.move(backup, index)
        }
        assertTrue(downloads.retry(session, id))
        until("completed after storage recovered") { downloads.entry(Ids.MOVIE)?.isDone == true }
        assertContentEquals(bytes, Files.readAllBytes(assertNotNull(downloads.finished(session, Ids.MOVIE)).second))
    }

    @Test
    fun `a partial answer of another range or without total is started over`() = runBlocking<Unit> {
        val data = OfflineFixtures.bytes(1000)
        val scripted = Scripted(
            listOf(
                { _ -> answer(206, mapOf("Content-Range" to "bytes 0-99/*", "ETag" to "\"v1\""), data.copyOfRange(0, 100)) },
                { _ -> answer(206, mapOf("Content-Range" to "bytes 500-999/1000", "ETag" to "\"v1\""), data.copyOfRange(500, 1000)) },
                { _ -> answer(200, mapOf("Content-Length" to "1000", "ETag" to "\"v1\""), data) },
            ),
        )
        val d = downloads(scripted)
        val api = api()
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE, size = 1000)
        serve(Ids.MOVIE, data)
        val session = OfflineFixtures.session(api)
        d.activate(session)
        d.start(session, Ids.MOVIE)
        // Without a total it starts over at once; a part that does not start at 0 waits as an error.
        until("waiting") { d.entry(Ids.MOVIE)?.attempts == 1 }
        assertEquals(2, scripted.video.size)
        assertNull(d.finished(session, Ids.MOVIE))
        d.retryNow(session)
        until("done") { d.entry(Ids.MOVIE)?.state == OfflineState.DONE }
        assertContentEquals(data, Files.readAllBytes(assertNotNull(d.finished(session, Ids.MOVIE)).second))
    }

    @Test
    fun `a finished file cut short on disk is not played and can be loaded again`() = runBlocking<Unit> {
        val api = api()
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE, size = 1000)
        serve(Ids.MOVIE, OfflineFixtures.bytes(1000))
        val session = OfflineFixtures.session(api)
        downloads.activate(session)
        downloads.start(session, Ids.MOVIE)
        until("done") { downloads.entry(Ids.MOVIE)?.state == OfflineState.DONE }
        val file = assertNotNull(downloads.finished(session, Ids.MOVIE)).second
        Files.newOutputStream(file).close()
        assertNull(downloads.finished(session, Ids.MOVIE))

        downloads.shutdown()
        val restarted = downloads()
        restarted.activate(session)
        until("marked as failed") { restarted.entry(Ids.MOVIE)?.state == OfflineState.FAILED }
        assertEquals(OfflineError.STORAGE, restarted.entry(Ids.MOVIE)?.error)
        assertTrue(restarted.retry(session, restarted.entry(Ids.MOVIE)!!.id))
        until("loaded again") { restarted.entry(Ids.MOVIE)?.state == OfflineState.DONE }
        assertContentEquals(OfflineFixtures.bytes(1000), Files.readAllBytes(assertNotNull(restarted.finished(session, Ids.MOVIE)).second))
    }

    // ---- 4: hanging covers and subtitles ----------------------------------------------------

    @Test
    fun `pause and cancel end a download that hangs on its cover`() = runBlocking<Unit> {
        val api = api()
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE, size = 1000)
        serve(Ids.MOVIE, OfflineFixtures.bytes(1000))
        val never = CountDownLatch(1)
        fetcher.gate = OfflineFixtures.imagePath(Ids.MOVIE) to never
        val session = OfflineFixtures.session(api)
        downloads.activate(session)
        downloads.start(session, Ids.MOVIE)
        until("cover requested") { fetcher.requests.any { it.url.contains("/Images/") } }
        val entry = downloads.entry(Ids.MOVIE)!!
        assertTrue(downloads.pause(session, entry.id))
        until("paused", 3_000) { downloads.entry(Ids.MOVIE)?.state == OfflineState.PAUSED }
        // The worker is free again: a resumed download asks for the cover once more.
        assertTrue(downloads.resume(session, entry.id))
        until("cover requested again", 3_000) { fetcher.requests.count { it.url.contains("/Images/") } == 2 }
        assertTrue(downloads.cancel(session, entry.id))
        val dir = accountDir(session).resolve("items").resolve(entry.id)
        until("folder gone", 3_000) { !Files.exists(dir) }
        never.countDown()
    }

    @Test
    fun `a subtitle that never arrives is skipped after the time limit and the queue goes on`() = runBlocking<Unit> {
        val d = downloads(smallFileTimeoutMs = 300)
        val api = api()
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE, size = 1000)
        serve(Ids.MOVIE, OfflineFixtures.bytes(1000))
        val never = CountDownLatch(1)
        fetcher.gate = OfflineFixtures.subtitlePath(Ids.MOVIE, 4, "srt") to never
        val session = OfflineFixtures.session(api)
        d.activate(session)
        d.start(session, Ids.MOVIE)
        until("done without the subtitle", 5_000) { d.entry(Ids.MOVIE)?.state == OfflineState.DONE }
        val entry = d.entry(Ids.MOVIE)!!
        assertNull(entry.streams.first { it.index == 4 }.file)
        assertEquals("image.jpg", entry.image)
        assertFalse(Files.exists(accountDir(session).resolve("items/${entry.id}/sub-4.srt.tmp")))
        never.countDown()
    }

    // ---- 5: sizes of a queued season --------------------------------------------------------

    @Test
    fun `a queued season counts its size for the next space check`() = runBlocking<Unit> {
        val api = api()
        val ep1 = OfflineFixtures.item(Ids.EP1, type = "Episode", index = 1, size = 6000)
        val ep2 = OfflineFixtures.item(Ids.EP2, type = "Episode", index = 2, size = 6000)
        api.routes["GET /Shows/{seriesId}/Episodes"] = OfflineFixtures.episodes(ep1, ep2)
        api.routes["GET /Items/{itemId}"] = ep1
        serve(Ids.EP1, OfflineFixtures.bytes(6000))
        serve(Ids.EP2, OfflineFixtures.bytes(6000))
        val hold = CountDownLatch(1)
        fetcher.gate = OfflineFixtures.downloadPath(Ids.EP1) to hold
        val session = OfflineFixtures.session(api)
        downloads.activate(session)
        val season = assertNotNull(downloads.seasonOffer(session, Ids.SERIES, Ids.SEASON1))
        assertEquals(12_000, season.originalBytes)
        assertEquals(0, season.outstandingBytes)
        assertEquals(EnqueueResult.Queued(2), downloads.enqueueSeason(session, season, SeasonChoice(OfflineVariant.ORIGINAL)))
        assertEquals(listOf(6000L, 6000L), downloads.entries.value.map { it.expectedBytes })
        assertEquals(12_000, OfflineRules.outstandingBytes(downloads.entries.value))
        until("first episode loading") { downloads.entry(Ids.EP1)?.state == OfflineState.RUNNING }
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE, size = 1000)
        assertEquals(12_000, assertNotNull(downloads.offer(session, Ids.MOVIE)).outstandingBytes)
        hold.countDown()
    }

    // ---- 6: number of progress requests -----------------------------------------------------

    private fun episodeId(n: Int) = "55555555-5555-5555-5555-5555555556%02d".format(n)

    @Test
    fun `a season of twelve asks once per episode and refreshes the other positions as a batch on restart`() = runBlocking<Unit> {
        val api = api()
        val episodes = (1..12).map { OfflineFixtures.item(episodeId(it), type = "Episode", index = it, size = 1000) }
        api.routes["GET /Shows/{seriesId}/Episodes"] = OfflineFixtures.episodes(*episodes.toTypedArray())
        api.routes["GET /Items/{itemId}"] = episodes[0]
        (1..12).forEach { serve(episodeId(it), OfflineFixtures.bytes(1000, it)) }
        val session = OfflineFixtures.session(api)
        downloads.activate(session)
        val season = assertNotNull(downloads.seasonOffer(session, Ids.SERIES, Ids.SEASON1))
        downloads.enqueueSeason(session, season, SeasonChoice(OfflineVariant.ORIGINAL))
        until("all done") { downloads.entries.value.count { it.state == OfflineState.DONE } == 12 }
        // The worker requests each episode's sync before publishing its DONE state.
        withTimeout(10_000) { downloads.awaitRequestedSync(session) }
        val gets = api.userDataCalls(HttpMethod.GET)
        assertTrue(gets.size <= 12, "progress requests: ${gets.size}")
        assertEquals(gets.size, gets.map { it.pathParameters["itemId"].toString() }.distinct().size, "an episode was asked twice")
        val permissionCalls = api.callsTo("/Users/Me").size
        // Activation, season dialog, one check for the whole run.
        assertTrue(permissionCalls <= 3, "permission requests: $permissionCalls")

        // A restart sends one open change and refreshes the eleven known items in one list.
        assertTrue(assertNotNull(downloads.journal(session)).record(episodeId(3), 3_000_000_000, 14_400_000_000, ended = false))
        downloads.shutdown()
        val restartedApi = api().apply { routes["GET /Items"] = app.chilifin.shared.Fixtures.result() }
        val restarted = downloads()
        val again = OfflineFixtures.session(restartedApi)
        restarted.activate(again)
        until("permissions and pending post") {
            restarted.permissions.value != null && restartedApi.userDataCalls(HttpMethod.POST).isNotEmpty()
        }
        withTimeout(10_000) { restarted.awaitRequestedSync(again) }
        assertEquals(listOf(episodeId(3)), restartedApi.userDataCalls(HttpMethod.GET).map { it.pathParameters["itemId"].toString() })
        assertEquals(1, restartedApi.callsTo("/Users/Me").size)
        val request = restartedApi.callsTo("/Items").single()
        assertEquals((1..12).filter { it != 3 }.map { episodeId(it) }.toSet(),
            (request.query["ids"] as Collection<*>).map { it.toString() }.toSet())
        assertEquals(0, restarted.pendingProgress.value)
    }

    @Test
    fun `a manual refresh during an earlier read waits for a new answer`() = runBlocking {
        val api = api()
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE, size = 1000)
        api.routes["GET /Items"] = app.chilifin.shared.Fixtures.result()
        serve(Ids.MOVIE, OfflineFixtures.bytes(1000))
        val session = OfflineFixtures.session(api)
        downloads.activate(session)
        downloads.start(session, Ids.MOVIE)
        until("download complete") { downloads.entry(Ids.MOVIE)?.state == OfflineState.DONE }
        withTimeout(10_000) {
            downloads.awaitRequestedSync(session)
            api.calls.clear()
            val replies = Channel<Unit>()
            api.beforeResponse = { if (it.path == "/Items") replies.receive() }
            val first = async { downloads.sync(session) }
            until("first refresh") { api.callsTo("/Items").size == 1 }
            val second = async(start = CoroutineStart.UNDISPATCHED) { downloads.sync(session) }
            replies.send(Unit)
            first.await()
            until("next refresh") { api.callsTo("/Items").size == 2 }
            assertFalse(second.isCompleted)
            replies.send(Unit)
            second.await()
        }
    }

    @Test
    fun `sync requests never block and are bundled into one run`() = runBlocking<Unit> {
        val api = api()
        val server = CompletableDeferred<Unit>()
        api.beforeResponse = { call -> if (call.path == "/UserItems/{itemId}/UserData") server.await() }
        val session = OfflineFixtures.session(api)
        downloads.activate(session)
        until("active") { downloads.activeAccount == session.key }
        val journal = assertNotNull(downloads.journal(session))
        listOf(Ids.MOVIE, Ids.EP1, Ids.EP2).forEach { assertTrue(journal.record(it, 3_000_000_000, 14_400_000_000, ended = false)) }
        val started = System.nanoTime()
        repeat(20) { downloads.requestSync(session) }
        assertTrue((System.nanoTime() - started) / 1_000_000 < 200, "requestSync blocked")
        until("pending shown") { downloads.pendingProgress.value == 3 }
        until("first request waits") { api.userDataCalls(HttpMethod.GET).isNotEmpty() }
        // More requests while the server is slow do not pile up.
        repeat(20) { downloads.requestSync(session) }
        server.complete(Unit)
        until("all sent") { downloads.pendingProgress.value == 0 }
        withTimeout(10_000) { downloads.awaitRequestedSync(session) }
        val gets = api.userDataCalls(HttpMethod.GET).map { it.pathParameters["itemId"].toString() }
        assertEquals(3, gets.size, "requests: $gets")
        assertEquals(3, api.userDataCalls(HttpMethod.POST).size)
    }
}
