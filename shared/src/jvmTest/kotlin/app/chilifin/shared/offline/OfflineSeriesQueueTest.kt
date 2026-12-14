package app.chilifin.shared.offline

import app.chilifin.shared.FakeApiClient
import app.chilifin.shared.Fixtures
import app.chilifin.shared.Ids
import app.chilifin.shared.auth.Session
import app.chilifin.shared.browse.PlayQueue
import app.chilifin.shared.browse.PlayQueueKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OfflineSeriesQueueTest {
    private val root: Path = createTempDirectory("chilifin-offline-series")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fetcher = FakeFetcher()
    private val clock = FakeClock()
    private val downloads = OfflineDownloads(root, fetcher, clock, scope) { }

    @AfterTest
    fun cleanUp() {
        runBlocking { downloads.shutdown() }
        scope.cancel()
        root.toFile().deleteRecursively()
    }

    private fun api() = FakeApiClient(accessToken = TOKEN).apply {
        routes["GET /Users/Me"] = OfflineFixtures.user()
        routes["GET /MediaSegments/{itemId}"] = """{"Items":[],"TotalRecordCount":0,"StartIndex":0}"""
        routes["GET /UserItems/{itemId}/UserData"] = Fixtures.userData(Ids.EP1)
        routes["DELETE /Videos/ActiveEncodings"] = 204
        routes["POST /UserItems/{itemId}/UserData"] = Fixtures.userData(Ids.EP1)
    }

    private fun serve(id: String) {
        fetcher.files[OfflineFixtures.downloadPath(id)] = OfflineFixtures.bytes(1024)
        fetcher.files[OfflineFixtures.imagePath(id)] = OfflineFixtures.bytes(32, 3)
        fetcher.files[OfflineFixtures.subtitlePath(id, 4, "srt")] = "1\n00:00:01,000 --> 00:00:02,000\nHi\n".toByteArray()
    }

    private suspend fun until(what: String, check: () -> Boolean) {
        withTimeout(10_000) { while (!check()) delay(20) }
        assertTrue(check(), what)
    }

    private suspend fun downloadItem(session: Session, api: FakeApiClient, id: String, json: String) {
        api.routes["GET /Items/{itemId}"] = json
        serve(id)
        val offer = assertNotNull(downloads.offer(session, id))
        assertEquals(EnqueueResult.Queued(1), downloads.enqueue(session, offer, OfflineChoice(OfflineVariant.ORIGINAL)))
        until("$id done") { downloads.entries.value.firstOrNull { it.itemId == id }?.state == OfflineState.DONE }
    }

    @Test
    fun `offline series queue lists intact downloaded episodes in order without network and isolates accounts`() = runBlocking<Unit> {
        val otherSeries = "22222222-2222-2222-2222-222222222299"
        val epOtherSeries = "33333333-3333-3333-3333-333333333399"
        val api = api()
        val sessionA = OfflineFixtures.session(api)
        downloads.activate(sessionA)

        // Download out of order (ep3 in season 2, ep1, ep2) plus a movie and an episode of another series.
        downloadItem(
            sessionA,
            api,
            Ids.EP3,
            OfflineFixtures.item(Ids.EP3, type = "Episode", index = 1).replace("\"ParentIndexNumber\":1", "\"ParentIndexNumber\":2"),
        )
        downloadItem(sessionA, api, Ids.EP1, OfflineFixtures.item(Ids.EP1, type = "Episode", index = 1))
        downloadItem(sessionA, api, Ids.EP2, OfflineFixtures.item(Ids.EP2, type = "Episode", index = 2))
        downloadItem(sessionA, api, Ids.MOVIE, OfflineFixtures.item(Ids.MOVIE, type = "Movie"))
        downloadItem(
            sessionA,
            api,
            epOtherSeries,
            OfflineFixtures.item(epOtherSeries, type = "Episode", index = 1).replace(Ids.SERIES, otherSeries),
        )

        // Record local progress on EP2 so the offline list reflects the journal.
        downloads.journal(sessionA)!!.record(Ids.EP2, 3_000_000_000, 14_400_000_000, ended = false)

        val apiCallsBefore = api.calls.size
        val fetchCallsBefore = fetcher.requests.size

        val queue = assertNotNull(downloads.downloadedSeriesQueue(sessionA, Ids.EP2))
        assertEquals(apiCallsBefore, api.calls.size, "offline series list never touches the API")
        assertEquals(fetchCallsBefore, fetcher.requests.size, "offline series list never fetches from network")
        assertEquals(PlayQueueKind.OFFLINE_SERIES, queue.kind)
        assertEquals(sessionA.key, queue.accountKey)
        assertEquals(listOf(Ids.EP1, Ids.EP2, Ids.EP3), queue.entries.map { it.item.id })
        assertEquals(1, queue.index)
        assertEquals(Ids.EP1, queue.previousItem?.id)
        assertEquals(Ids.EP3, queue.nextItem?.id)
        assertEquals(3_000_000_000, queue.item.positionTicks)

        // First, last and missing episodes keep exact boundaries without touching the network.
        val first = assertNotNull(downloads.downloadedSeriesQueue(sessionA, Ids.EP1))
        assertNull(first.previousItem)
        assertNull(first.previous())
        assertEquals(Ids.EP2, first.nextItem?.id)

        val last = assertNotNull(downloads.downloadedSeriesQueue(sessionA, Ids.EP3))
        assertEquals(Ids.EP2, last.previousItem?.id)
        assertNull(last.nextItem)
        assertNull(last.next())

        assertNull(downloads.downloadedSeriesQueue(sessionA, "33333333-3333-3333-3333-333333333388"))
        assertEquals(apiCallsBefore, api.calls.size, "boundary checks never touch the API")
        assertEquals(fetchCallsBefore, fetcher.requests.size, "boundary checks never fetch from network")

        // Movies are not a series queue.
        assertNull(downloads.downloadedSeriesQueue(sessionA, Ids.MOVIE))

        // Deleting EP3's video file on disk removes it from the local list and playback refuses it.
        val (_, ep3File) = assertNotNull(downloads.finished(sessionA, Ids.EP3))
        Files.delete(ep3File)
        val afterDelete = assertNotNull(downloads.downloadedSeriesQueue(sessionA, Ids.EP1))
        assertEquals(listOf(Ids.EP1, Ids.EP2), afterDelete.entries.map { it.item.id })
        assertNull(downloads.downloadedSeriesQueue(sessionA, Ids.EP3))
        val newLast = assertNotNull(downloads.downloadedSeriesQueue(sessionA, Ids.EP2))
        assertEquals(Ids.EP1, newLast.previousItem?.id)
        assertNull(newLast.nextItem)
        assertNull(downloads.playback(sessionA, queue.entries[2].item, serverItem = null))

        // Account switch: old session can no longer read any offline queue, and B sees none of A's files.
        val sessionB = OfflineFixtures.session(api(), user = OfflineFixtures.SECOND_USER)
        downloads.activate(sessionB)
        until("account B active") { downloads.activeAccount == sessionB.key }
        assertNull(downloads.downloadedSeriesQueue(sessionA, Ids.EP1))
        assertNull(downloads.downloadedSeriesQueue(sessionB, Ids.EP1))
    }

    @Test
    fun `pure seriesEpisodes helper skips unfinished entries and sorts by season, episode and name`() {
        fun ep(id: String, season: Int?, number: Int?, name: String, state: OfflineState = OfflineState.DONE) = OfflineEntry(
            id = "entry-$id", itemId = id, kind = OfflineKind.EPISODE, name = name, variant = OfflineVariant.ORIGINAL,
            seriesId = Ids.SERIES, parentIndexNumber = season, indexNumber = number,
            state = state, file = if (state == OfflineState.DONE) "video.mkv" else null,
        )
        val entries = listOf(
            ep("e4", 2, 1, "S2E1"),
            ep("e2", 1, 2, "S1E2", OfflineState.PAUSED),
            ep("e3", 1, 3, "S1E3"),
            ep("E3", 1, 3, "S1E3 duplicate"),
            ep("e1", 1, 1, "S1E1"),
            ep("e5", 1, 4, "S1E4", OfflineState.FAILED),
        )
        val ordered = OfflinePlans.seriesEpisodes(entries, "e3")
        assertEquals(listOf("e1", "e3", "e4"), ordered.map { it.itemId })
        val items = ordered.map { OfflinePlans.mediaItem(it, point = null) }
        val middle = assertNotNull(PlayQueue.series("acc", items, "e3", offline = true))
        assertEquals("e1" to "e4", middle.previousItem?.id to middle.nextItem?.id)
        val first = assertNotNull(PlayQueue.series("acc", items, "e1", offline = true))
        assertEquals(null to "e3", first.previousItem?.id to first.nextItem?.id)
        val last = assertNotNull(PlayQueue.series("acc", items, "e4", offline = true))
        assertEquals("e3" to null, last.previousItem?.id to last.nextItem?.id)
        assertNull(PlayQueue.series("acc", items, "e9", offline = true))
        assertTrue(OfflinePlans.seriesEpisodes(entries, "e2").isEmpty(), "unfinished current item has no offline queue")
        assertTrue(OfflinePlans.seriesEpisodes(entries, "e9").isEmpty(), "missing current item has no offline queue")
    }
}
