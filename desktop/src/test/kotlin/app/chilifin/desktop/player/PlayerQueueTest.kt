package app.chilifin.desktop.player

import app.chilifin.desktop.ui.FakeBrowseApi
import app.chilifin.desktop.ui.TestItems
import app.chilifin.shared.auth.Session
import app.chilifin.shared.browse.PlayQueue
import app.chilifin.shared.browse.PlayQueueKind
import app.chilifin.shared.browse.QueueEntry
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.store.StoredServer
import app.chilifin.shared.store.StoredUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerQueueTest {
    private val server = StoredServer("server-1", "Test server", "http://jellyfin.test:8096")
    private val sessionA = Session(server, StoredUser(TestItems.USER, "henrik"), FakeBrowseApi())
    private val sessionB = Session(server, StoredUser("11111111-1111-1111-1111-111111111112", "guest"), FakeBrowseApi())

    private val seriesA = "22222222-2222-2222-2222-222222222201"
    private val seriesB = "22222222-2222-2222-2222-222222222202"
    private val movie = MediaItem(TestItems.MOVIE, "Apollo 11", ItemKind.MOVIE)
    private val ep1 = MediaItem(TestItems.EP1, "Pilot", ItemKind.EPISODE, seriesId = seriesA, seriesName = "Show A", parentIndexNumber = 1, indexNumber = 1)
    private val ep2 = MediaItem(TestItems.EP2, "Second", ItemKind.EPISODE, seriesId = seriesA, seriesName = "Show A", parentIndexNumber = 1, indexNumber = 2)
    private val ep3 = MediaItem("33333333-3333-3333-3333-333333333304", "Third", ItemKind.EPISODE, seriesId = seriesA, seriesName = "Show A", parentIndexNumber = 1, indexNumber = 3)
    private val otherEp = MediaItem("33333333-3333-3333-3333-333333333305", "Other", ItemKind.EPISODE, seriesId = seriesB, seriesName = "Show B", parentIndexNumber = 1, indexNumber = 1)

    @Test
    fun `online and offline series moves resume episodes and carry tracks, while playlists start at 0`() {
        val online = assertNotNull(PlayQueue.series(sessionA.key, listOf(ep1, ep2, ep3), ep1.id, offline = false))
        val offline = assertNotNull(PlayQueue.series(sessionA.key, listOf(ep1, ep2, ep3), ep1.id, offline = true))
        val playlist = PlayQueue(
            sessionA.key,
            listOf(
                QueueEntry("e1", movie),
                QueueEntry("e2", ep1),
                QueueEntry("e3", ep2),
                QueueEntry("e4", otherEp),
                QueueEntry("e5", movie),
            ),
            index = 0,
            kind = PlayQueueKind.PLAYLIST,
        )

        // Online series: next (auto), jump to ep3, previous all resume (startSeconds == null) and carry tracks.
        val autoNext = planQueueMove(ep1, ep2, online.next(), automatic = true)
        assertNull(autoNext.startSeconds, "series continues with normal resume")
        assertTrue(autoNext.carryTracks)
        assertTrue(autoNext.automaticEpisode)

        val pickedEp3 = assertNotNull(pickQueueTarget(online, online, 2, sessionA, offline = false))
        val jump = planQueueMove(ep1, pickedEp3.item, pickedEp3, automatic = false)
        assertNull(jump.startSeconds, "jumping to an episode resumes like the web player")
        assertTrue(jump.carryTracks)
        assertFalse(jump.automaticEpisode)

        // Offline series: same resume + track rules, strictly bound to offline mode.
        val pickedOffline = assertNotNull(pickQueueTarget(offline, offline, 2, sessionA, offline = true))
        val offlineJump = planQueueMove(ep1, pickedOffline.item, pickedOffline, automatic = false)
        assertNull(offlineJump.startSeconds)
        assertTrue(offlineJump.carryTracks)
        assertNull(pickQueueTarget(offline, offline, 2, sessionA, offline = false), "online player must reject offline queue")
        assertNull(pickQueueTarget(online, online, 2, sessionA, offline = true), "offline player must reject online queue")

        // Playlist with duplicates: jumping from copy 1 (index 0) to copy 2 (index 4) starts at 0.
        val secondCopy = assertNotNull(pickQueueTarget(playlist, playlist, 4, sessionA, offline = false))
        assertEquals(4, secondCopy.index)
        assertEquals(movie.id, secondCopy.item.id)
        val duplicateMove = planQueueMove(movie, secondCopy.item, secondCopy, automatic = false)
        assertEquals(0.0, duplicateMove.startSeconds)
        assertFalse(duplicateMove.carryTracks)

        // Playlist episodes carry tracks only within the same series, still starting at 0.
        val sameSeriesInPlaylist = planQueueMove(ep1, ep2, playlist.copy(index = 2), automatic = true)
        assertEquals(0.0, sameSeriesInPlaylist.startSeconds)
        assertTrue(sameSeriesInPlaylist.carryTracks)
        assertTrue(sameSeriesInPlaylist.automaticEpisode)

        val crossSeriesInPlaylist = planQueueMove(ep2, otherEp, playlist.copy(index = 3), automatic = true)
        assertEquals(0.0, crossSeriesInPlaylist.startSeconds)
        assertFalse(crossSeriesInPlaylist.carryTracks)
        assertFalse(crossSeriesInPlaylist.automaticEpisode)
    }

    @Test
    fun `pickQueueTarget rejects stale snapshots, same index, wrong account and wrong offline mode`() {
        val q = assertNotNull(PlayQueue.series(sessionA.key, listOf(ep1, ep2, ep3), ep1.id, offline = false))
        val copy = q.copy()
        assertNull(pickQueueTarget(q, copy, 1, sessionA, offline = false), "must match exact displayed instance")
        assertNull(pickQueueTarget(q, q, 0, sessionA, offline = false), "current index is a no-op")
        assertNull(pickQueueTarget(q, q, 1, sessionB, offline = false), "wrong account")
        assertNull(pickQueueTarget(q, q, 1, null, offline = false), "signed out")
        assertNull(pickQueueTarget(q, q, 99, sessionA, offline = false), "out of range")
        assertFalse(q.isAcceptedBy(sessionA, ep2, offline = false), "item id must match current queue entry")
        assertFalse(q.isAcceptedBy(sessionA, ep1, offline = true), "online queue rejected offline")
        assertTrue(q.isAcceptedBy(sessionA, ep1, offline = false))
    }

    @Test
    fun `late episode answers after title switch, same-title restart, account switch or close are ignored`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val firstGate = CompletableDeferred<PlayQueue?>()
            val secondGate = CompletableDeferred<PlayQueue?>()
            var call = 0
            var activeAccount = true
            val loader = EpisodeQueueLoader(
                scope = scope,
                session = sessionA,
                offline = false,
                loadOnline = { _, _ -> if (++call == 1) firstGate.await() else secondGate.await() },
                loadOffline = { _, _ -> error("online loader must never call offline") },
                isActiveSession = { activeAccount },
            )
            val delivered = mutableListOf<Pair<String, PlayQueue?>>()

            // Start ep1, then switch to ep2 before ep1's answer returns.
            val t1 = loader.begin()
            loader.load(ep1, t1) { q, isCurrent -> if (isCurrent()) delivered += "t1" to q }
            val t2 = loader.begin()
            loader.load(ep2, t2) { q, isCurrent -> if (isCurrent()) delivered += "t2" to q }

            val q1 = assertNotNull(PlayQueue.series(sessionA.key, listOf(ep1, ep2), ep1.id))
            val q2 = assertNotNull(PlayQueue.series(sessionA.key, listOf(ep1, ep2), ep2.id))
            firstGate.complete(q1)
            secondGate.complete(q2)
            assertEquals(listOf<Pair<String, PlayQueue?>>("t2" to q2), delivered)

            // Re-opening the same episode invalidates the older token even though item.id matches.
            val gate3 = CompletableDeferred<PlayQueue?>()
            val loader2 = EpisodeQueueLoader(
                scope = scope,
                session = sessionA,
                offline = false,
                loadOnline = { _, _ -> gate3.await() },
                loadOffline = { _, _ -> error("unused") },
                isActiveSession = { activeAccount },
            )
            val oldToken = loader2.begin()
            loader2.load(ep1, oldToken) { q, isCurrent -> if (isCurrent()) delivered += "old-ep1" to q }
            val newToken = loader2.begin()
            assertTrue(newToken > oldToken)
            gate3.complete(q1)
            assertEquals(1, delivered.size, "stale response for same item id must be dropped")

            // Account switch during an in-flight load drops the response.
            val accountGate = CompletableDeferred<PlayQueue?>()
            val loader3 = EpisodeQueueLoader(
                scope = scope,
                session = sessionA,
                offline = true,
                loadOnline = { _, _ -> error("offline loader must never call online") },
                loadOffline = { _, _ -> accountGate.await() },
                isActiveSession = { activeAccount },
            )
            val t3 = loader3.begin()
            loader3.load(ep1, t3) { q, isCurrent -> if (isCurrent()) delivered += "offline" to q }
            activeAccount = false
            accountGate.complete(PlayQueue.series(sessionA.key, listOf(ep1, ep2), ep1.id, offline = true))
            assertEquals(1, delivered.size, "account switch drops late offline response")

            // Closing the loader drops any late response permanently.
            activeAccount = true
            val closeGate = CompletableDeferred<PlayQueue?>()
            val loader4 = EpisodeQueueLoader(
                scope = scope,
                session = sessionA,
                offline = false,
                loadOnline = { _, _ -> closeGate.await() },
                loadOffline = { _, _ -> error("unused") },
            )
            val t4 = loader4.begin()
            loader4.load(ep1, t4) { q, isCurrent -> if (isCurrent()) delivered += "closed" to q }
            loader4.close()
            closeGate.complete(q1)
            assertEquals(1, delivered.size)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `offline loader never touches online and network failure resolves as null while cancellation does not`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            var onlineCalls = 0
            val offlineQueue = assertNotNull(PlayQueue.series(sessionA.key, listOf(ep1, ep2), ep1.id, offline = true))
            val offlineLoader = EpisodeQueueLoader(
                scope = scope,
                session = sessionA,
                offline = true,
                loadOnline = { _, _ -> onlineCalls++; error("network forbidden offline") },
                loadOffline = { _, _ -> offlineQueue },
            )
            var result: PlayQueue? = null
            val t1 = offlineLoader.begin()
            offlineLoader.load(ep1, t1) { q, isCurrent -> if (isCurrent()) result = q }
            assertEquals(offlineQueue, result)
            assertEquals(0, onlineCalls)

            // Network error still calls apply(null) so nextResolved becomes true.
            var resolvedNull = false
            val failingLoader = EpisodeQueueLoader(
                scope = scope,
                session = sessionA,
                offline = false,
                loadOnline = { _, _ -> throw IOException("offline") },
                loadOffline = { _, _ -> error("unused") },
            )
            val t2 = failingLoader.begin()
            failingLoader.load(ep1, t2) { q, isCurrent ->
                if (isCurrent() && q == null) resolvedNull = true
            }
            assertTrue(resolvedNull)

            // Cancellation must not call apply.
            var calledOnCancel = false
            val cancellingLoader = EpisodeQueueLoader(
                scope = scope,
                session = sessionA,
                offline = false,
                loadOnline = { _, _ -> throw CancellationException("cancelled") },
                loadOffline = { _, _ -> error("unused") },
            )
            val t3 = cancellingLoader.begin()
            cancellingLoader.load(ep1, t3) { _, _ -> calledOnCancel = true }
            assertFalse(calledOnCancel)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `player ui derives neighbors from queue while keeping nextResolved separate`() {
        fun check(ui: PlayerUi, previous: MediaItem?, next: MediaItem?, resolved: Boolean = true) {
            assertEquals(previous, ui.previousEpisode)
            assertEquals(next, ui.nextEpisode)
            assertEquals(resolved, ui.nextResolved)
        }

        val loading = PlayerUi(item = ep1, queue = null, nextResolved = false)
        check(loading, null, null, resolved = false)
        val ready = loading.copy(nextResolved = true)
        check(ready, null, null)
        val first = assertNotNull(PlayQueue.series(sessionA.key, listOf(ep1, ep2, ep3), ep1.id, offline = false))
        val middle = assertNotNull(first.next())
        check(ready.copy(queue = first), null, ep2)
        check(ready.copy(item = ep2, queue = middle), ep1, ep3)
        check(ready.copy(item = ep3, queue = assertNotNull(middle.next())), ep2, null)

        val playlist = PlayQueue(
            sessionA.key,
            listOf(movie, ep1, movie, ep2).mapIndexed { i, item -> QueueEntry("c${i + 1}", item) },
            index = 0, kind = PlayQueueKind.PLAYLIST,
        )
        check(ready.copy(item = movie, queue = playlist), null, ep1)
        check(ready.copy(item = movie, queue = assertNotNull(playlist.select(2))), ep1, ep2)

        val offline = assertNotNull(PlayQueue.series(sessionA.key, listOf(ep1, ep2), ep2.id, offline = true))
        check(ready.copy(item = ep2, queue = offline, offline = true), ep1, null)
    }
}
