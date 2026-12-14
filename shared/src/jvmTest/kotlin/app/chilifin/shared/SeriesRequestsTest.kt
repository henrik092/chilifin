package app.chilifin.shared

import app.chilifin.shared.browse.BrowseService
import app.chilifin.shared.browse.SeriesRequests
import app.chilifin.shared.browse.firstRegularSeason
import app.chilifin.shared.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/**
 * The series page loads the season list, the episodes of one season and the episode for the play
 * button at the same time. Each case runs the page's loading once as before (every loader asks
 * Jellyfin on its own) and once with [SeriesRequests], with 100 ms per request in virtual time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SeriesRequestsTest {
    private val seasonsPath = "/Shows/{seriesId}/Seasons"
    private val episodesPath = "/Shows/{seriesId}/Episodes"
    private val nextUpPath = "/Shows/NextUp"

    private fun api(nextUp: String, seasons: String, episodes: String) = FakeApiClient().apply {
        routes["GET $nextUpPath"] = nextUp
        routes["GET $seasonsPath"] = seasons
        routes["GET $episodesPath"] = episodes
        beforeResponse = { delay(100) }
    }

    private class Lookups(
        val toPlay: suspend () -> MediaItem?,
        val seasons: suspend () -> List<MediaItem>,
        val episodes: suspend (String) -> List<MediaItem>,
    )

    private fun direct(s: BrowseService) =
        Lookups({ s.episodeToPlay(Ids.SERIES) }, { s.seasons(Ids.SERIES) }, { s.episodes(Ids.SERIES, it) })

    private fun shared(s: BrowseService) = SeriesRequests(s, Ids.SERIES).let { r ->
        Lookups({ r.episodeToPlay() }, { r.seasons() }, { r.episodes(it) })
    }

    private data class Round(
        val toPlay: MediaItem?,
        val seasonId: String?,
        val episodes: List<String>?,
        val toPlayDoneAt: Long,
        val calls: Map<String, Int>,
    )

    /**
     * What SeriesScreen does on open: the play button and the season list in parallel, then the
     * episodes of the selected season. Opened from an episode ([initialSeasonId]), the episode list
     * also starts at once and is refreshed again after the season list.
     */
    private suspend fun TestScope.pageRound(api: FakeApiClient, l: Lookups, initialSeasonId: String? = null): Round {
        val start = currentTime
        var toPlayDoneAt = -1L
        var result: Round? = null
        coroutineScope {
            val play = async { l.toPlay().also { toPlayDoneAt = currentTime - start } }
            val early = initialSeasonId?.let { id -> async { l.episodes(id) } }
            val seasons = l.seasons()
            val seasonId = initialSeasonId ?: firstRegularSeason(seasons)?.id
            val episodes = seasonId?.let { l.episodes(it) }
            early?.await()
            result = Round(play.await(), seasonId, episodes?.map { it.id }, toPlayDoneAt, emptyMap())
        }
        return result!!.copy(calls = api.calls.groupingBy { it.path }.eachCount())
    }

    private fun counts(nextUp: Int, seasons: Int, episodes: Int) =
        buildMap { put(nextUpPath, nextUp); if (seasons > 0) put(seasonsPath, seasons); if (episodes > 0) put(episodesPath, episodes) }

    private val threeSeasons = Fixtures.result(
        Fixtures.season(Ids.SPECIALS, 0), Fixtures.season(Ids.SEASON1, 1), Fixtures.season(Ids.SEASON2, 2),
    )
    private val season1 = Fixtures.result(Fixtures.episode(Ids.EP1, 1), Fixtures.episode(Ids.EP2, 2))

    @Test
    fun `series without next up asks for seasons and episodes once and shows the play button sooner`() = runTest {
        // Unwatched and fully watched series look the same here: Jellyfin has no "next up" episode.
        fun a() = api(nextUp = Fixtures.result(), seasons = threeSeasons, episodes = season1)
        val beforeApi = a()
        val before = pageRound(beforeApi, direct(BrowseService(testSession(beforeApi))))
        val afterApi = a()
        val after = pageRound(afterApi, shared(BrowseService(testSession(afterApi))))

        assertEquals(counts(nextUp = 1, seasons = 2, episodes = 2), before.calls)
        assertEquals(counts(nextUp = 1, seasons = 1, episodes = 1), after.calls)
        assertEquals(300, before.toPlayDoneAt)
        assertEquals(200, after.toPlayDoneAt)
        assertEquals(Ids.EP1, before.toPlay?.id)
        assertEquals(before.toPlay, after.toPlay)
        assertEquals(before.seasonId, after.seasonId)
        assertEquals(before.episodes, after.episodes)
        assertEquals(Ids.SEASON1, afterApi.callsTo(episodesPath).single().query["seasonId"].toString())
    }

    @Test
    fun `series with next up keeps its requests and plays the next up episode`() = runTest {
        fun a() = api(
            nextUp = Fixtures.result(Fixtures.episode(Ids.EP3, 1, season = 2, seasonId = Ids.SEASON2)),
            seasons = threeSeasons, episodes = season1,
        )
        val beforeApi = a()
        val before = pageRound(beforeApi, direct(BrowseService(testSession(beforeApi))))
        val afterApi = a()
        val after = pageRound(afterApi, shared(BrowseService(testSession(afterApi))))

        assertEquals(counts(nextUp = 1, seasons = 1, episodes = 1), before.calls)
        assertEquals(before.calls, after.calls)
        assertEquals(100, after.toPlayDoneAt)
        assertEquals(Ids.EP3, after.toPlay?.id)
        assertEquals(before.toPlay, after.toPlay)
        assertEquals(before.episodes, after.episodes)
    }

    @Test
    fun `series with only specials plays the first special with one request each`() = runTest {
        fun a() = api(
            nextUp = Fixtures.result(),
            seasons = Fixtures.result(Fixtures.season(Ids.SPECIALS, 0)),
            episodes = Fixtures.result(Fixtures.episode(Ids.EP1, 1, season = 0, seasonId = Ids.SPECIALS)),
        )
        val beforeApi = a()
        val before = pageRound(beforeApi, direct(BrowseService(testSession(beforeApi))))
        val afterApi = a()
        val after = pageRound(afterApi, shared(BrowseService(testSession(afterApi))))

        assertEquals(counts(nextUp = 1, seasons = 2, episodes = 2), before.calls)
        assertEquals(counts(nextUp = 1, seasons = 1, episodes = 1), after.calls)
        assertEquals(Ids.EP1, after.toPlay?.id)
        assertEquals(before.toPlay, after.toPlay)
        assertEquals(Ids.SPECIALS, after.seasonId)
        assertEquals(Ids.SPECIALS, afterApi.callsTo(episodesPath).single().query["seasonId"].toString())
    }

    @Test
    fun `empty series has nothing to play and asks for its seasons once`() = runTest {
        fun a() = api(nextUp = Fixtures.result(), seasons = Fixtures.result(), episodes = Fixtures.result())
        val beforeApi = a()
        val before = pageRound(beforeApi, direct(BrowseService(testSession(beforeApi))))
        val afterApi = a()
        val after = pageRound(afterApi, shared(BrowseService(testSession(afterApi))))

        assertEquals(counts(nextUp = 1, seasons = 2, episodes = 0), before.calls)
        assertEquals(counts(nextUp = 1, seasons = 1, episodes = 0), after.calls)
        assertNull(before.toPlay)
        assertNull(after.toPlay)
        assertNull(after.seasonId)
    }

    @Test
    fun `opened from an episode the selected season is asked for once`() = runTest {
        fun a() = api(
            nextUp = Fixtures.result(Fixtures.episode(Ids.EP3, 1, season = 2, seasonId = Ids.SEASON2)),
            seasons = threeSeasons,
            episodes = Fixtures.result(Fixtures.episode(Ids.EP3, 1, season = 2, seasonId = Ids.SEASON2)),
        )
        val beforeApi = a()
        val before = pageRound(beforeApi, direct(BrowseService(testSession(beforeApi))), initialSeasonId = Ids.SEASON2)
        val afterApi = a()
        val after = pageRound(afterApi, shared(BrowseService(testSession(afterApi))), initialSeasonId = Ids.SEASON2)

        assertEquals(counts(nextUp = 1, seasons = 1, episodes = 2), before.calls)
        assertEquals(counts(nextUp = 1, seasons = 1, episodes = 1), after.calls)
        assertEquals(before.episodes, after.episodes)
        assertEquals(before.toPlay, after.toPlay)
    }

    @Test
    fun `a new refresh asks Jellyfin again`() = runTest {
        val a = api(nextUp = Fixtures.result(), seasons = threeSeasons, episodes = season1)
        val s = BrowseService(testSession(a))
        pageRound(a, shared(s))
        val second = pageRound(a, shared(s))
        assertEquals(counts(nextUp = 2, seasons = 2, episodes = 2), second.calls)
    }

    @Test
    fun `a waiting caller asks again itself when the shared request fails`() = runTest {
        val a = api(nextUp = Fixtures.result(), seasons = threeSeasons, episodes = season1)
        var failures = 1
        a.beforeResponse = { call ->
            delay(100)
            if (call.path == seasonsPath && failures-- > 0) throw InvalidStatusException(500)
        }
        val r = SeriesRequests(BrowseService(testSession(a)), Ids.SERIES)
        coroutineScope {
            val waiting = async { delay(10); r.seasons() }
            assertFailsWith<InvalidStatusException> { r.seasons() }
            // Like before, the second caller gets its own answer instead of the first one's error.
            assertEquals(3, waiting.await().size)
        }
        assertEquals(2, a.callsTo(seasonsPath).size)
        // The answer is kept for this refresh.
        assertEquals(3, r.seasons().size)
        assertEquals(2, a.callsTo(seasonsPath).size)
    }

    @Test
    fun `a waiting caller takes over when the first caller is cancelled`() = runTest {
        val a = api(nextUp = Fixtures.result(), seasons = threeSeasons, episodes = season1)
        val r = SeriesRequests(BrowseService(testSession(a)), Ids.SERIES)
        coroutineScope {
            val first = launch { r.seasons() }
            val waiting = async { delay(10); r.seasons() }
            delay(50)
            first.cancel()
            assertEquals(3, waiting.await().size)
            assertEquals(150, currentTime)
        }
        assertEquals(2, a.callsTo(seasonsPath).size)
    }

    @Test
    fun `a cancelled waiting caller stays cancelled and the request goes on`() = runTest {
        val a = api(nextUp = Fixtures.result(), seasons = threeSeasons, episodes = season1)
        val r = SeriesRequests(BrowseService(testSession(a)), Ids.SERIES)
        coroutineScope {
            val first = async { r.seasons() }
            val cancelled = CompletableDeferred<Throwable>()
            val waiting = launch {
                delay(10)
                try {
                    r.seasons()
                } catch (e: CancellationException) {
                    cancelled.complete(e)
                    throw e
                }
            }
            delay(50)
            waiting.cancel()
            assertEquals(3, first.await().size)
            assertEquals(true, cancelled.isCompleted)
        }
        assertEquals(1, a.callsTo(seasonsPath).size)
    }
}
