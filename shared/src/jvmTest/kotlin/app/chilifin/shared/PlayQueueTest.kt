package app.chilifin.shared

import app.chilifin.shared.browse.PlayQueue
import app.chilifin.shared.browse.PlayQueueKind
import app.chilifin.shared.browse.PlaylistEntry
import app.chilifin.shared.browse.PlaylistOrder
import app.chilifin.shared.browse.QueueEntry
import app.chilifin.shared.browse.toQueueEntry
import app.chilifin.shared.browse.visibleEntries
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayQueueTest {
    private val account = testSession().key
    private val movie = MediaItem(Ids.MOVIE, "Apollo 11", ItemKind.MOVIE)
    private val ep1 = MediaItem(Ids.EP1, "Episode 1", ItemKind.EPISODE)
    private val ep2 = MediaItem(Ids.EP2, "Episode 2", ItemKind.EPISODE)
    private val series = MediaItem(Ids.SERIES, "Test Show", ItemKind.SERIES)

    /** movie, ep1, series (not playable), movie again, ep2 */
    private val playlist = listOf(
        PlaylistEntry("e1", "e1", movie),
        PlaylistEntry("e2", "e2", ep1),
        PlaylistEntry("e3", "e3", series),
        PlaylistEntry("e4", "e4", movie),
        PlaylistEntry("e5", "e5", ep2),
    )

    private fun queue(order: PlaylistOrder = PlaylistOrder.ORIGINAL) = visibleEntries(playlist, "", order).map { it.toQueueEntry() }

    @Test
    fun `starting at the second copy of a video plays from that entry, not the first copy`() {
        val q = assertNotNull(PlayQueue.startingAt(account, queue(), "e4"))
        assertEquals("e4", q.current.key)
        assertEquals(ep2, q.nextItem)
        assertEquals(ep1, q.previousItem, "the series is skipped, it cannot be played")
        assertEquals(listOf("e1", "e2", "e4", "e5"), q.entries.map { it.key })
    }

    @Test
    fun `the end of the queue stops instead of wrapping around`() {
        val last = assertNotNull(PlayQueue.startingAt(account, queue(), "e5"))
        assertFalse(last.hasNext)
        assertNull(last.next())
        assertNull(last.nextItem)
        val first = assertNotNull(PlayQueue.fromStart(account, queue()))
        assertFalse(first.hasPrevious)
        assertNull(first.previous())
        assertNull(first.previousItem)
    }

    @Test
    fun `reversed order runs to the playlist's first entry and stops there`() {
        var q = assertNotNull(PlayQueue.fromStart(account, queue(PlaylistOrder.REVERSE)))
        val played = mutableListOf(q.current.key)
        while (true) q = q.next()?.also { played += it.current.key } ?: break
        assertEquals(listOf("e5", "e4", "e2", "e1"), played)
        assertNull(q.next())
        // And back again to the start of the reversed list, not beyond.
        while (true) q = q.previous() ?: break
        assertEquals("e5", q.current.key)
    }

    @Test
    fun `next and previous move by position, so both copies of a video play`() {
        var q = assertNotNull(PlayQueue.fromStart(account, queue()))
        val ids = mutableListOf(q.item.id)
        while (true) q = q.next()?.also { ids += it.item.id } ?: break
        assertEquals(listOf(Ids.MOVIE, Ids.EP1, Ids.MOVIE, Ids.EP2), ids)
    }

    @Test
    fun `an entry that cannot be played or is not shown starts nothing`() {
        assertNull(PlayQueue.startingAt(account, queue(), "e3"))
        assertNull(PlayQueue.startingAt(account, queue(), "missing"))
        assertNull(PlayQueue.fromStart(account, listOf(QueueEntry("s", series))))
        assertNull(PlayQueue.shuffled(account, emptyList()))
    }

    @Test
    fun `shuffle plays every playable entry exactly once`() {
        val q = assertNotNull(PlayQueue.shuffled(account, queue(), Random(42)))
        assertEquals(listOf("e1", "e2", "e4", "e5"), q.entries.map { it.key }.sorted())
        assertEquals(0, q.index)
        assertFalse(q.hasPrevious)
    }

    @Test
    fun `a queue only belongs to the account it was built for`() {
        val q = assertNotNull(PlayQueue.fromStart(account, queue()))
        assertTrue(q.belongsTo(testSession()))
        assertFalse(q.belongsTo(null))
        val other = app.chilifin.shared.auth.Session(
            app.chilifin.shared.store.StoredServer("server-1", "Test server", "http://jellyfin.test:8096"),
            app.chilifin.shared.store.StoredUser("11111111-1111-1111-1111-111111111112", "other"),
            FakeApiClient(),
        )
        assertFalse(q.belongsTo(other))
    }

    @Test
    fun `a confirmed change of one video reaches every copy in the queue`() {
        val q = assertNotNull(PlayQueue.fromStart(account, queue())).updateItem(Ids.MOVIE) { it.copy(played = true) }
        assertEquals(listOf(true, false, true, false), q.entries.map { it.item.played })
    }

    @Test
    fun `an invalid queue cannot be built`() {
        assertFailsWith<IllegalArgumentException> { PlayQueue(account, emptyList(), 0) }
        assertFailsWith<IllegalArgumentException> { PlayQueue(account, listOf(QueueEntry("a", movie)), 1) }
        assertFailsWith<IllegalArgumentException> { PlayQueue(account, listOf(QueueEntry("s", series)), 0) }
    }

    @Test
    fun `series queues position at the current episode, preserve kind and move by index`() {
        val ep3 = MediaItem(Ids.EP3, "Episode 3", ItemKind.EPISODE, seriesId = Ids.SERIES, parentIndexNumber = 2, indexNumber = 1)
        val online = assertNotNull(
            PlayQueue.series(account, listOf(movie, ep1, ep2, ep3), Ids.EP2.uppercase(), offline = false),
        )
        assertEquals(PlayQueueKind.SERIES, online.kind)
        assertTrue(online.isSeries)
        assertFalse(online.isPlaylist)
        assertFalse(online.isOffline)
        assertEquals(listOf(Ids.EP1, Ids.EP2, Ids.EP3), online.entries.map { it.item.id })
        assertEquals(1, online.index)
        assertEquals(ep1, online.previousItem)
        assertEquals(ep3, online.nextItem)

        val jumped = assertNotNull(online.select(2))
        assertEquals(PlayQueueKind.SERIES, jumped.kind)
        assertEquals(Ids.EP3, jumped.item.id)
        assertEquals(ep2, jumped.previousItem)
        assertNull(jumped.nextItem)
        assertNull(jumped.next())
        assertNull(jumped.select(2), "selecting the current index is a no-op")
        assertNull(jumped.select(3), "out of bounds")
        assertNull(jumped.select(-1))

        val first = assertNotNull(PlayQueue.series(account, listOf(ep1, ep2, ep3), Ids.EP1, offline = false))
        assertEquals(0, first.index)
        assertNull(first.previousItem)
        assertNull(first.previous())
        assertEquals(ep2, first.nextItem)

        val single = assertNotNull(PlayQueue.series(account, listOf(ep1), Ids.EP1, offline = false))
        assertNull(single.previousItem)
        assertNull(single.nextItem)

        val offline = assertNotNull(PlayQueue.series(account, listOf(ep1, ep2), Ids.EP1, offline = true))
        assertEquals(PlayQueueKind.OFFLINE_SERIES, offline.kind)
        assertTrue(offline.isOffline)
        assertTrue(offline.isSeries)
        assertEquals(PlayQueueKind.OFFLINE_SERIES, offline.next()?.kind)

        assertNull(PlayQueue.series(account, listOf(ep1, ep2), Ids.EP3))
        assertNull(PlayQueue.series(account, listOf(movie, series), Ids.MOVIE))
    }
}
