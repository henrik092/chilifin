package app.chilifin.shared.offline

import app.chilifin.shared.FakeApiClient
import app.chilifin.shared.Ids
import app.chilifin.shared.auth.Session
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OfflineDownloadsTest {
    private val root: Path = createTempDirectory("chilifin-offline")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fetcher = FakeFetcher()
    private val clock = FakeClock()
    private val logs = java.util.Collections.synchronizedList(mutableListOf<String>())
    private val downloads = OfflineDownloads(root, fetcher, clock, scope) { logs += it }

    @AfterTest
    fun cleanUp() {
        runBlocking { downloads.shutdown() }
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

    private suspend fun until(what: String, check: () -> Boolean) {
        withTimeout(10_000) { while (!check()) delay(20) }
            .also { assertTrue(check(), what) }
    }

    private fun state(id: String) = downloads.entries.value.firstOrNull { it.itemId == id }?.state

    private suspend fun start(session: Session, id: String = Ids.MOVIE, choice: OfflineChoice = OfflineChoice(OfflineVariant.ORIGINAL)): EnqueueResult {
        val offer = assertNotNull(downloads.offer(session, id))
        return downloads.enqueue(session, offer, choice)
    }

    @Test
    fun `original download is saved atomically with header authorization and no token on disk`() = runBlocking<Unit> {
        val api = api()
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE, size = 700_000)
        val data = OfflineFixtures.bytes(700_000)
        serve(Ids.MOVIE, data)
        val session = OfflineFixtures.session(api)
        downloads.activate(session)

        assertEquals(EnqueueResult.Queued(1), start(session))
        until("done") { state(Ids.MOVIE) == OfflineState.DONE }

        val (entry, file) = assertNotNull(downloads.finished(session, Ids.MOVIE))
        assertEquals("video.mkv", file.fileName.toString())
        assertContentEquals(data, Files.readAllBytes(file))
        assertFalse(Files.exists(file.resolveSibling("video.mkv.part")))
        assertEquals("sub-4.srt", entry.streams.first { it.index == 4 }.file)
        assertEquals("image.jpg", entry.image)
        // The token goes only into the Authorization header, never into a URL or a file.
        val requests = fetcher.requests.toList()
        assertTrue(requests.isNotEmpty())
        assertTrue(requests.all { it.headers["Authorization"]?.contains(TOKEN) == true })
        assertTrue(requests.none { it.url.contains(TOKEN) })
        assertFalse(OfflineFixtures.allText(root).contains(TOKEN))
        assertTrue(logs.none { it.contains(TOKEN) || it.contains("http") })
        // Files of the account are inside its own hashed folder, under the entry's random id.
        assertTrue(file.startsWith(root.resolve(OfflinePaths.accountFolder(session.key))))
    }

    @Test
    fun `the alternate cut supplies its own original file and server track defaults`() = runBlocking<Unit> {
        val api = api()
        val alternate = Ids.EP2
        val main = OfflineFixtures.source(1000)
        val cut = OfflineFixtures.source(2400).replace(SOURCE_ID, alternate)
            .replace(""""Type":"Default"""", """"Name":"Theatrical","Type":"Default"""")
            .replace(""""DefaultAudioStreamIndex":2""", """"DefaultAudioStreamIndex":1,"DefaultSubtitleStreamIndex":4""")
        val item = OfflineFixtures.item(Ids.MOVIE).replace(main, "$main,$cut")
        api.routes["GET /Items/{itemId}"] = item
        val expectedBytes = OfflineFixtures.bytes(2400)
        serve(Ids.MOVIE, OfflineFixtures.bytes(1000))
        fetcher.files[OfflineFixtures.downloadPath(alternate)] = expectedBytes
        fetcher.files[OfflineFixtures.subtitlePath(Ids.MOVIE, 4, "srt").replace(SOURCE_ID, alternate)] = "Dialogue".toByteArray()
        val session = OfflineFixtures.session(api)
        downloads.activate(session)
        assertNull(downloads.offer(session, Ids.MOVIE, Ids.EP1))
        val selected = assertNotNull(downloads.offer(session, Ids.MOVIE, alternate))
        assertEquals(2400L, selected.originalBytes)
        assertEquals(1, selected.defaultAudioIndex)
        assertTrue(selected.template.name.endsWith(" · Theatrical"))
        assertEquals(1, OfflineOffers.audioFor(selected.template, "en"))
        assertEquals(3, OfflineOffers.subtitleFor(selected.template, "deu"))
        downloads.enqueue(session, selected, OfflineChoice(OfflineVariant.ORIGINAL))
        until("alternate done") { state(Ids.MOVIE) == OfflineState.DONE }
        val (entry, file) = assertNotNull(downloads.finished(session, Ids.MOVIE))
        assertContentEquals(expectedBytes, Files.readAllBytes(file))
        val movie = MediaItem(id = Ids.MOVIE, name = "Movie", kind = ItemKind.MOVIE)
        val plan = OfflinePlans.plan(entry, file, file.parent, movie, 0.0)
        assertEquals(alternate, plan.mediaSourceId)
        assertEquals(1, plan.audioIndex)
        assertEquals(4, plan.subtitleIndex)
        assertEquals(1 to 4, app.chilifin.shared.playback.TrackDefaults.pick(plan, "", "", "auto"))
        val burned = entry.copy(variant = OfflineVariant.SMALLER, burnSubtitleIndex = 3)
        assertNull(OfflinePlans.plan(burned, file, file.parent, movie, 0.0).subtitleIndex)
        val missing = entry.copy(streams = entry.streams.filterNot { it.index == 4 })
        assertNull(OfflinePlans.plan(missing, file, file.parent, movie, 0.0).subtitleIndex)
    }

    @Test
    fun `a vanished alternate fails without fetching a different cut`() = runBlocking<Unit> {
        val api = api()
        val item = OfflineFixtures.item(Ids.MOVIE)
        val main = OfflineFixtures.source(1000)
        val cut = main.replace(SOURCE_ID, Ids.EP2)
        api.routes["GET /Items/{itemId}"] = item.replace(main, "$main,$cut")
        val session = OfflineFixtures.session(api)
        downloads.activate(session)
        val selected = assertNotNull(downloads.offer(session, Ids.MOVIE, Ids.EP2))
        api.routes["GET /Items/{itemId}"] = item
        downloads.enqueue(session, selected, OfflineChoice(OfflineVariant.ORIGINAL))
        until("alternate unavailable") { state(Ids.MOVIE) == OfflineState.FAILED }
        assertEquals(OfflineError.NOT_FOUND, downloads.entries.value.single().error)
        assertTrue(fetcher.requests.isEmpty())
    }

    @Test
    fun `no permission means no download`() = runBlocking<Unit> {
        val api = api()
        api.routes["GET /Users/Me"] = OfflineFixtures.user(download = false)
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE)
        val session = OfflineFixtures.session(api)
        downloads.activate(session)
        val offer = assertNotNull(downloads.offer(session, Ids.MOVIE))
        assertFalse(offer.anyAllowed)
        assertEquals(EnqueueResult.NotAllowed, downloads.enqueue(session, offer, OfflineChoice(OfflineVariant.ORIGINAL)))
        assertEquals(EnqueueResult.NotAllowed, downloads.enqueue(session, offer, OfflineChoice(OfflineVariant.SMALLER)))
        assertTrue(fetcher.requests.isEmpty())
    }

    @Test
    fun `item that forbids downloading offers only smaller, and a revoked permission fails the queued download`() = runBlocking<Unit> {
        val api = api()
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE, canDownload = false)
        val session = OfflineFixtures.session(api)
        downloads.activate(session)
        val offer = assertNotNull(downloads.offer(session, Ids.MOVIE))
        assertFalse(offer.originalAllowed)
        assertTrue(offer.smallerAllowed)

        // Allowed when queued, revoked before it starts: the worker checks again.
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE, canDownload = true)
        val allowed = assertNotNull(downloads.offer(session, Ids.MOVIE))
        api.routes["GET /Users/Me"] = OfflineFixtures.user(download = false)
        downloads.enqueue(session, allowed, OfflineChoice(OfflineVariant.ORIGINAL))
        until("failed") { state(Ids.MOVIE) == OfflineState.FAILED }
        assertEquals(OfflineError.NOT_ALLOWED, downloads.entries.value.single().error)
        assertTrue(fetcher.requests.none { it.url.contains("/Download") })
    }

    @Test
    fun `an interrupted original continues with Range and If-Range`() = runBlocking<Unit> {
        val api = api()
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE, size = 600_000)
        val data = OfflineFixtures.bytes(600_000)
        serve(Ids.MOVIE, data)
        fetcher.failAfter[OfflineFixtures.downloadPath(Ids.MOVIE)] = 300_000
        val session = OfflineFixtures.session(api)
        downloads.activate(session)
        start(session)
        until("waiting after the error") { downloads.entries.value.singleOrNull()?.let { it.state == OfflineState.QUEUED && it.attempts == 1 } == true }
        assertTrue(downloads.entries.value.single().retryAt > clock.now)
        downloads.retryNow(session)
        until("done") { state(Ids.MOVIE) == OfflineState.DONE }

        val video = fetcher.requests.filter { it.url.endsWith("/Download") }
        assertEquals(2, video.size)
        assertEquals("bytes=300000-", video[1].headers["Range"])
        assertEquals("\"v1\"", video[1].headers["If-Range"])
        assertContentEquals(data, Files.readAllBytes(downloads.finished(session, Ids.MOVIE)!!.second))
    }

    @Test
    fun `a changed file on the server is loaded from the start`() = runBlocking<Unit> {
        val api = api()
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE, size = 400_000)
        serve(Ids.MOVIE, OfflineFixtures.bytes(400_000))
        fetcher.failAfter[OfflineFixtures.downloadPath(Ids.MOVIE)] = 100_000
        val session = OfflineFixtures.session(api)
        downloads.activate(session)
        start(session)
        until("waiting") { downloads.entries.value.singleOrNull()?.attempts == 1 }
        val replaced = OfflineFixtures.bytes(450_000, seed = 99)
        fetcher.files[OfflineFixtures.downloadPath(Ids.MOVIE)] = replaced
        fetcher.etags[OfflineFixtures.downloadPath(Ids.MOVIE)] = "\"v2\""
        assertTrue(downloads.entries.value.single().retryAt > clock.now)
        downloads.retryNow(session)
        until("done") { state(Ids.MOVIE) == OfflineState.DONE }
        assertContentEquals(replaced, Files.readAllBytes(downloads.finished(session, Ids.MOVIE)!!.second))
    }

    @Test
    fun `pause keeps the part of an original, cancel deletes it`() = runBlocking<Unit> {
        val api = api()
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE, size = 500_000)
        serve(Ids.MOVIE, OfflineFixtures.bytes(500_000))
        val latch = CountDownLatch(1)
        fetcher.gate = OfflineFixtures.downloadPath(Ids.MOVIE) to latch
        val session = OfflineFixtures.session(api)
        downloads.activate(session)
        start(session)
        until("running") { state(Ids.MOVIE) == OfflineState.RUNNING && fetcher.requests.any { it.url.endsWith("/Download") } }
        val entry = downloads.entries.value.single()
        assertTrue(downloads.pause(session, entry.id))
        until("paused") { state(Ids.MOVIE) == OfflineState.PAUSED }
        val dir = root.resolve(OfflinePaths.accountFolder(session.key)).resolve("items").resolve(entry.id)
        until("worker stopped") { downloads.bytes.value.isEmpty() }
        assertTrue(Files.isDirectory(dir))

        assertTrue(downloads.cancel(session, entry.id))
        until("folder gone") { !Files.exists(dir) }
        assertTrue(downloads.entries.value.isEmpty())
        latch.countDown()
    }

    @Test
    fun `finished downloads are never replaced and season runs keep finished episodes`() = runBlocking<Unit> {
        val api = api()
        val ep1 = OfflineFixtures.item(Ids.EP1, type = "Episode", index = 1)
        val ep2 = OfflineFixtures.item(Ids.EP2, type = "Episode", index = 2)
        val ep3 = OfflineFixtures.item(Ids.EP3, type = "Episode", index = 3)
        api.routes["GET /Items/{itemId}"] = ep1
        api.routes["GET /Shows/{seriesId}/Episodes"] = OfflineFixtures.episodes(ep1, ep2, ep3)
        serve(Ids.EP1, OfflineFixtures.bytes(1000))
        val session = OfflineFixtures.session(api)
        downloads.activate(session)
        start(session, Ids.EP1)
        until("ep1 done") { state(Ids.EP1) == OfflineState.DONE }
        assertEquals(EnqueueResult.AlreadyPresent, start(session, Ids.EP1))

        // EP2 and EP3 hang until the season is cancelled.
        val latch = CountDownLatch(1)
        fetcher.gate = OfflineFixtures.downloadPath(Ids.EP2) to latch
        serve(Ids.EP2, OfflineFixtures.bytes(1000))
        api.routes["GET /Items/{itemId}"] = ep2
        val season = assertNotNull(downloads.seasonOffer(session, Ids.SERIES, Ids.SEASON1))
        assertEquals(listOf(Ids.EP2, Ids.EP3), season.missing.map { it.itemId })
        assertEquals(1, season.present)
        assertEquals(EnqueueResult.Queued(2), downloads.enqueueSeason(session, season, SeasonChoice(OfflineVariant.ORIGINAL)))
        until("ep2 running") { state(Ids.EP2) == OfflineState.RUNNING }
        assertEquals(2, downloads.cancelSeason(session, Ids.SEASON1))
        until("only ep1 left") { downloads.entries.value.map { it.itemId } == listOf(Ids.EP1) }
        assertNotNull(downloads.finished(session, Ids.EP1))
        latch.countDown()
    }

    @Test
    fun `accounts are separated and a late action of another account does nothing`() = runBlocking<Unit> {
        val apiA = api()
        apiA.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE)
        serve(Ids.MOVIE, OfflineFixtures.bytes(1000))
        val a = OfflineFixtures.session(apiA)
        downloads.activate(a)
        start(a)
        until("done") { state(Ids.MOVIE) == OfflineState.DONE }
        val entryId = downloads.entries.value.single().id

        val apiB = api()
        val b = OfflineFixtures.session(apiB, user = OfflineFixtures.SECOND_USER)
        downloads.activate(b)
        until("b is active") { downloads.activeAccount == b.key }
        assertTrue(downloads.entries.value.isEmpty())
        assertNull(downloads.finished(b, Ids.MOVIE))
        // Same user id on another server is another account too.
        assertNull(downloads.finished(OfflineFixtures.session(apiA, server = "server-2"), Ids.MOVIE))
        // A's session can no longer act while B is active.
        assertNull(downloads.finished(a, Ids.MOVIE))
        assertFalse(downloads.remove(a, entryId))
        assertFalse(downloads.cancel(a, entryId))

        downloads.activate(a)
        until("a again") { downloads.entries.value.size == 1 }
        assertNotNull(downloads.finished(a, Ids.MOVIE))
    }

    @Test
    fun `remove deletes files but keeps unsent progress`() = runBlocking<Unit> {
        val api = api()
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE)
        // The server is unavailable for progress, so nothing gets sent meanwhile.
        api.routes["POST /UserItems/{itemId}/UserData"] = 503
        serve(Ids.MOVIE, OfflineFixtures.bytes(1000))
        val session = OfflineFixtures.session(api)
        downloads.activate(session)
        start(session)
        until("done") { state(Ids.MOVIE) == OfflineState.DONE }
        val (entry, file) = downloads.finished(session, Ids.MOVIE)!!
        assertTrue(downloads.journal(session)!!.record(Ids.MOVIE, 7_000_000_000, 14_400_000_000, ended = false))

        assertTrue(downloads.remove(session, entry.id))
        assertFalse(Files.exists(file.parent))
        assertEquals(1, downloads.journal(session)!!.pending().size)
    }

    @Test
    fun `401 fails as signed out, 404 as not found`() = runBlocking<Unit> {
        val api = api()
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE)
        fetcher.status[OfflineFixtures.downloadPath(Ids.MOVIE)] = 401
        val session = OfflineFixtures.session(api)
        downloads.activate(session)
        start(session)
        until("failed") { state(Ids.MOVIE) == OfflineState.FAILED }
        assertEquals(OfflineError.SIGNED_OUT, downloads.entries.value.single().error)

        fetcher.status[OfflineFixtures.downloadPath(Ids.MOVIE)] = 404
        assertTrue(downloads.retry(session, downloads.entries.value.single().id))
        until("failed again") { downloads.entries.value.single().let { it.state == OfflineState.FAILED && it.error == OfflineError.NOT_FOUND } }
    }

    @Test
    fun `smaller conversion that ends early is not kept`() = runBlocking<Unit> {
        val api = api()
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.MOVIE)
        // Plain bytes contain no MPEG-TS clock: the duration cannot be proven.
        fetcher.files[OfflineFixtures.streamPath(Ids.MOVIE)] = OfflineFixtures.bytes(5000)
        val session = OfflineFixtures.session(api)
        downloads.activate(session)
        start(session, choice = OfflineChoice(OfflineVariant.SMALLER, audioIndex = 1, burnSubtitleIndex = 3))
        until("waiting after an incomplete conversion") { downloads.entries.value.singleOrNull()?.attempts == 1 }
        val request = fetcher.requests.first { it.url.contains("/stream.ts") }
        assertTrue(request.url.contains("audioStreamIndex=1"))
        assertTrue(request.url.contains("subtitleStreamIndex=3"))
        assertTrue(request.url.contains("subtitleMethod=Encode"))
        assertTrue(request.url.contains("deviceId=device-1-download"))
        assertFalse(request.url.contains(TOKEN))
        val entry = downloads.entries.value.single()
        assertFalse(Files.exists(root.resolve(OfflinePaths.accountFolder(session.key)).resolve("items/${entry.id}/video.ts.part")))
        // The server is asked to stop the abandoned conversion.
        until("stop sent") { api.callsTo("/Videos/ActiveEncodings").isNotEmpty() }
    }

    @Test
    fun `a downloaded episode becomes a local plan and offline progress is journaled`() = runBlocking<Unit> {
        val api = api()
        api.routes["GET /Items/{itemId}"] = OfflineFixtures.item(Ids.EP1, type = "Episode")
        serve(Ids.EP1, OfflineFixtures.bytes(1000))
        val session = OfflineFixtures.session(api)
        downloads.activate(session)
        start(session, Ids.EP1)
        until("done") { state(Ids.EP1) == OfflineState.DONE }
        val item = MediaItem(id = Ids.EP1, name = "Episode 1", kind = ItemKind.EPISODE, runTimeTicks = 14_400_000_000)

        val playback = assertNotNull(downloads.playback(session, item, serverItem = null))
        val plan = playback.plan
        assertTrue(Files.isRegularFile(Path.of(plan.url)))
        assertTrue(plan.httpHeaders.isEmpty())
        assertEquals(listOf(1, 2), plan.audioTracks.map { it.mpvId })
        assertEquals(2, plan.audioIndex)
        val external = plan.subtitleTracks.single { it.index == 4 }
        assertTrue(Files.isRegularFile(Path.of(external.externalUrl!!)))
        assertEquals(1, plan.subtitleTracks.single { it.index == 3 }.mpvId)
        assertNull(plan.burnedSubtitle)
        val converted = OfflinePlans.plan(
            playback.entry.copy(variant = OfflineVariant.SMALLER, burnSubtitleIndex = 3),
            Path.of(plan.url), Path.of(plan.url).parent, item, 0.0,
        )
        assertEquals(3, converted.burnedSubtitle?.index)
        assertEquals(listOf(4), converted.subtitleTracks.map { it.index })
        val extra = converted.subtitleTracks.single()
        fun pick(plan: app.chilifin.shared.playback.PlaybackPlan) =
            app.chilifin.shared.playback.TrackDefaults.pick(plan, "", extra.language.orEmpty(), "always").second
        assertEquals(extra.index, pick(converted.copy(burnedSubtitle = null)))
        assertNull(pick(converted))
        val carried = app.chilifin.shared.playback.TrackPreference.NONE.withSubtitle(extra)
        val prefs = app.chilifin.shared.playback.PlayerPrefs.effective(emptyMap())
        fun continued(next: app.chilifin.shared.playback.PlaybackPlan) =
            app.chilifin.shared.playback.TrackDefaults.resolve(next, carried, prefs).second
        assertNull(continued(converted))
        assertEquals(extra.index, continued(converted.copy(burnedSubtitle = null)))
        assertEquals(0.0, plan.startSeconds)

        val r = playback.reports
        r.start(app.chilifin.shared.playback.PlayerSnapshot(0.0, paused = false))
        r.stop(600.0)
        val point = assertNotNull(downloads.journal(session)!!.point(Ids.EP1))
        assertEquals(6_000_000_000, point.positionTicks)
        // The next offline start resumes there.
        assertEquals(600.0, downloads.playback(session, item, null)!!.plan.startSeconds)
        // Not downloaded: the player streams as before.
        assertNull(downloads.playback(session, item.copy(id = Ids.EP2), null))
    }

    @Test
    fun `a damaged list is kept aside and its videos are not deleted`() = runBlocking<Unit> {
        val api = api()
        val session = OfflineFixtures.session(api)
        val dir = root.resolve(OfflinePaths.accountFolder(session.key))
        val orphan = dir.resolve("items").resolve("0b8e1d6e-2a5a-4c55-9b35-3c3f6b4ad001")
        Files.createDirectories(orphan)
        Files.writeString(orphan.resolve("video.mkv"), "x")
        Files.writeString(dir.resolve("index.json"), "{not json")
        downloads.activate(session)
        until("active") { downloads.activeAccount == session.key }
        delay(200)
        assertTrue(Files.exists(dir.resolve("index.json.bad")))
        assertTrue(Files.exists(orphan.resolve("video.mkv")))
        assertIs<List<OfflineEntry>>(downloads.entries.value)
        assertTrue(downloads.entries.value.isEmpty())
    }
}
