package app.chilifin.shared

import app.chilifin.shared.browse.PlayQueueKind
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.playback.seriesEpisodeQueue
import app.chilifin.shared.playback.seriesEpisodes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class EpisodeQueueTest {
    private val ep1 = MediaItem(Ids.EP1, "Episode 1", ItemKind.EPISODE, seriesId = Ids.SERIES, parentIndexNumber = 1, indexNumber = 1)
    private val ep2 = MediaItem(Ids.EP2, "Episode 2", ItemKind.EPISODE, seriesId = Ids.SERIES, parentIndexNumber = 1, indexNumber = 2)
    private val ep3 = MediaItem(Ids.EP3, "Episode 3", ItemKind.EPISODE, seriesId = Ids.SERIES, parentIndexNumber = 1, indexNumber = 3)

    @Test
    fun `series episode queue loads all episodes in one request without missing placeholders`() = runTest {
        val api = FakeApiClient().apply {
            routes["GET /Shows/{seriesId}/Episodes"] = Fixtures.result(
                Fixtures.episode(Ids.EP1, 1),
                Fixtures.episode(Ids.EP2, 2),
                Fixtures.episode(Ids.EP3, 3),
            )
        }
        val session = testSession(api)
        val queue = assertNotNull(seriesEpisodeQueue(session, ep2))
        assertEquals(1, api.calls.size, "one request supplies previous, next and the full episode list")
        val call = api.callsTo("/Shows/{seriesId}/Episodes").single()
        assertEquals(Ids.SERIES, call.pathParameters["seriesId"].toString())
        assertEquals(Ids.USER, call.query["userId"].toString())
        assertEquals(false, call.query["isMissing"])
        assertEquals(true, call.query["enableUserData"])
        assertEquals(PlayQueueKind.SERIES, queue.kind)
        assertEquals(session.key, queue.accountKey)
        assertEquals(1, queue.index)
        assertEquals(listOf(Ids.EP1, Ids.EP2, Ids.EP3), queue.entries.map { it.item.id })
        assertEquals(Ids.EP1, queue.previousItem?.id)
        assertEquals(Ids.EP3, queue.nextItem?.id)
    }

    @Test
    fun `missing series id or absent current episode returns null`() = runTest {
        val api = FakeApiClient().apply {
            routes["GET /Shows/{seriesId}/Episodes"] = Fixtures.result(Fixtures.episode(Ids.EP1, 1))
        }
        val session = testSession(api)
        assertNull(seriesEpisodeQueue(session, ep2.copy(seriesId = null)))
        assertEquals(0, api.calls.size)
        assertNull(seriesEpisodeQueue(session, ep3))
        assertEquals(1, api.calls.size)
    }

    @Test
    fun `cancellation is never swallowed when loading series episodes`() = runTest {
        val api = FakeApiClient().apply {
            routes["GET /Shows/{seriesId}/Episodes"] = { throw CancellationException("closed") }
        }
        assertFailsWith<CancellationException> {
            seriesEpisodes(testSession(api), Ids.SERIES)
        }
    }
}
