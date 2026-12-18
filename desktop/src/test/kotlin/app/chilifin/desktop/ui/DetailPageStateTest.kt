package app.chilifin.desktop.ui

import app.chilifin.desktop.ui.screens.StartChoiceState
import app.chilifin.desktop.ui.screens.activeChapterIndex
import app.chilifin.desktop.ui.screens.videoMeta
import app.chilifin.shared.auth.Session
import app.chilifin.shared.browse.PlayedState
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.playback.Chapter
import app.chilifin.shared.store.StoredServer
import app.chilifin.shared.store.StoredUser
import kotlinx.coroutines.runBlocking
import org.jellyfin.sdk.api.client.HttpMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * State a PC detail page keeps for itself (cast, version choice) and which of its requests a
 * refresh repeats, against a fake Jellyfin. Made-up data.
 */
class DetailPageStateTest {
    private val extrasPaths = setOf("/Items/{itemId}/LocalTrailers", "/Items/{itemId}/SpecialFeatures", "/Items/{itemId}/Similar")

    private fun FakeBrowseApi.extrasCalls() = calls.count { it.path in extrasPaths }

    private fun FakeBrowseApi.session(userId: String = TestItems.USER) =
        Session(StoredServer("server-1", "Test server", baseUrl), StoredUser(userId, "tester"), this)

    private fun movieApi() = FakeBrowseApi().apply {
        routes["GET /Items/{itemId}"] = TestItems.movie()
        routes["GET /Items/{itemId}/LocalTrailers"] = "[]"
        routes["GET /Items/{itemId}/SpecialFeatures"] = "[]"
        routes["GET /Items/{itemId}/Similar"] = TestItems.result(TestItems.episode(TestItems.EP1, 1))
    }

    private fun source(id: String) = """
        {"Protocol":"File","Id":"$id","Name":"$id","Type":"Default","IsRemote":false,
         "ReadAtNativeFramerate":false,"IgnoreDts":false,"IgnoreIndex":false,"GenPtsInput":false,
         "SupportsTranscoding":true,"SupportsDirectStream":true,"SupportsDirectPlay":true,
         "IsInfiniteStream":false,"RequiresOpening":false,"RequiresClosing":false,"RequiresLooping":false,
         "SupportsProbing":true,"TranscodingSubProtocol":"http","HasSegments":false,"MediaStreams":[]}
    """.trimIndent()

    private fun versionsApi(vararg ids: String) = FakeBrowseApi().apply {
        routes["GET /Items"] = TestItems.result(
            """{"Name":"Apollo 11","Id":"${TestItems.MOVIE}","Type":"Movie","MediaSources":[${ids.joinToString(",") { source(it) }}]}""",
        )
    }

    @Test
    fun `favorite and watched changes read the title again but not its trailers, extras and similar titles`() = runBlocking {
        val api = movieApi()
        val page = Page.Movie(TestItems.MOVIE, api.browse(), Tab.HOME)
        page.item.refresh()
        page.refreshExtras(playbackTick = 0)
        assertEquals(3, api.extrasCalls())

        // A favorite or watched change: the refresh tick grows, the playback tick stays.
        page.item.refresh()
        page.refreshExtras(playbackTick = 0)
        assertEquals(3, api.extrasCalls(), "unrelated requests are not repeated")
        assertEquals(2, api.callsTo(HttpMethod.GET, "/Items/{itemId}").size, "the user's status is still read again")

        // Back from the player.
        page.refreshExtras(playbackTick = 1)
        assertEquals(6, api.extrasCalls())
        assertTrue(api.writes.isEmpty())
    }

    @Test
    fun `extras that failed while the connection was down load again on the next refresh`() = runBlocking {
        val api = movieApi().apply { routes["GET /Items/{itemId}/Similar"] = 503 }
        val page = Page.Series(TestItems.SERIES, null, api.browse(), Tab.HOME)
        page.refreshExtras(playbackTick = 0)
        assertTrue(page.extras.value!!.similarFailed)

        api.routes["GET /Items/{itemId}/Similar"] = TestItems.result(TestItems.episode(TestItems.EP1, 1))
        page.refreshExtras(playbackTick = 0)
        assertEquals(6, api.extrasCalls())
        assertFalse(page.extras.value!!.anyFailed)

        page.refreshExtras(playbackTick = 0)
        assertEquals(6, api.extrasCalls(), "complete now, so the next refresh sends nothing")
    }

    @Test
    fun `a confirmed watched change shows on similar titles without reading them again`() = runBlocking {
        val api = movieApi()
        val page = Page.Movie(TestItems.MOVIE, api.browse(), Tab.HOME)
        page.refreshExtras(playbackTick = 0)
        listOf<Page>(page).applyPlayed(TestItems.EP1, PlayedState(played = true, positionTicks = 0, playedPercentage = null))
        assertTrue(page.extras.value!!.similar.single().played)

        page.refreshExtras(playbackTick = 0)
        assertEquals(3, api.extrasCalls())
    }

    @Test
    fun `a watched episode invalidates the similar series on a previous page`() = runBlocking {
        val api = movieApi()
        val page = Page.Movie(TestItems.MOVIE, api.browse(), Tab.HOME)
        page.refreshExtras(0)
        val episode = page.extras.value!!.similar.single()
        page.relatedItemChanged(episode, confirmed = true)
        page.refreshExtras(0)
        assertEquals(3, api.extrasCalls(), "the episode itself was updated locally")
        api.routes["GET /Items/{itemId}/Similar"] = TestItems.result(TestItems.series)
        page.refreshExtras(1)
        page.relatedItemChanged(episode, confirmed = true)
        page.refreshExtras(1)
        assertEquals(9, api.extrasCalls(), "the episode may have completed the series")
        page.relatedItemChanged(page.extras.value!!.similar.single(), confirmed = false)
        page.refreshExtras(1)
        assertEquals(12, api.extrasCalls(), "a lost answer leaves the actual server state unknown")
    }

    @Test
    fun `a load tells whether its answer is shown`() = runBlocking {
        var answer: suspend () -> Int = { 1 }
        val loader = Loader { answer() }
        assertTrue(loader.refresh())
        answer = { error("offline") }
        assertFalse(loader.refresh(), "a failure keeps the old value")
        assertEquals(1, loader.value)
        answer = { loader.updateValue { 3 }; 2 }
        assertFalse(loader.refresh(), "a confirmed edit during the read wins")
        assertEquals(3, loader.value)
        answer = {
            answer = { 5 }
            assertTrue(loader.refresh())
            4
        }
        assertFalse(loader.refresh(), "a late answer must not replace a newer read")
        assertEquals(5, loader.value)
    }

    @Test
    fun `versions load with the page and after playback, and the picked version stays`() = runBlocking {
        val api = versionsApi("hd", "uhd")
        val session = api.session()
        val page = Page.Movie(TestItems.MOVIE, api.browse(), Tab.HOME)
        val state = page.startChoice.of(session) { StartChoiceState(it, page.itemId) }
        state.refresh(playbackTick = 0) { session }
        assertEquals(listOf("hd", "uhd"), state.options.map { it.id })
        state.selection = state.selection.withVersion("uhd")

        state.refresh(playbackTick = 0) { session }
        assertEquals(1, api.callsTo(HttpMethod.GET, "/Items").size, "a favorite or watched change asks nothing")
        assertSame(state, page.startChoice.of(session) { error("made again") }, "back from another page keeps the choice")

        state.refresh(playbackTick = 1) { session }
        assertEquals(2, api.callsTo(HttpMethod.GET, "/Items").size)
        assertEquals("uhd", state.choice?.sourceId)

        state.leavePage()
        api.routes.putAll(versionsApi("hd").routes)
        state.refresh(playbackTick = 1) { session }
        assertEquals(null, state.choice, "Back rechecks the selection even without playback")
        assertEquals(3, api.callsTo(HttpMethod.GET, "/Items").size)
    }

    @Test
    fun `versions that could not load are asked for again, a vanished version falls back to automatic`() = runBlocking {
        val api = versionsApi("hd", "uhd").apply { routes["GET /Items"] = 503 }
        val session = api.session()
        val state = StartChoiceState(session, TestItems.MOVIE)
        state.refresh(playbackTick = 0) { session }
        assertTrue(state.options.isEmpty())

        api.routes.putAll(versionsApi("hd", "uhd").routes)
        state.refresh(playbackTick = 0) { session }
        assertEquals(2, state.options.size)
        state.selection = state.selection.withVersion("uhd")

        api.routes.putAll(versionsApi("hd").routes)
        state.refresh(playbackTick = 1) { session }
        assertEquals(null, state.choice, "the removed version is no longer handed to the player")
    }

    @Test
    fun `an answer for an account that left is dropped and asked for again`() = runBlocking {
        val api = versionsApi("hd", "uhd")
        val session = api.session()
        val state = StartChoiceState(session, TestItems.MOVIE)
        state.refresh(playbackTick = 0) { null }
        assertTrue(state.options.isEmpty())

        state.refresh(playbackTick = 0) { session }
        assertEquals(2, state.options.size)
        assertEquals(2, api.callsTo(HttpMethod.GET, "/Items").size)
    }

    @Test
    fun `a detail page keeps its state for one account only`() {
        val api = versionsApi("hd")
        val session = api.session()
        val page = Page.Movie(TestItems.MOVIE, api.browse(), Tab.HOME)
        val first = page.startChoice.of(session) { StartChoiceState(it, page.itemId) }
        assertSame(first, page.startChoice.of(session) { error("made again") })
        val other = page.startChoice.of(api.session(TestItems.OTHER_USER)) { StartChoiceState(it, page.itemId) }
        assertNotSame(first, other, "another account gets its own state")
        assertSame(other, page.startChoice.of(other.session) { error("made again") })
        assertTrue(api.calls.isEmpty(), "making the state sends nothing")
    }

    @Test
    fun `standalone video details map chapters from item response and format exact duration and active chapter`() = runBlocking {
        val api = FakeBrowseApi().apply {
            routes["GET /Items/{itemId}"] = """
                {"Name":"Vacation","Id":"${TestItems.MOVIE}","Type":"Video","ProductionYear":2026,
                 "RunTimeTicks":37230000000,"MediaType":"Video",
                 "UserData":${TestItems.userData(TestItems.MOVIE, position = 6_500_000_000)},
                 "Chapters":[
                   {"StartPositionTicks":0,"Name":"Arrival","ImageTag":"c0","ImageDateModified":"2026-12-06T10:00:00Z"},
                   {"StartPositionTicks":6000000000,"Name":"Beach","ImageDateModified":"2026-12-06T10:00:00Z"}
                 ]}
            """.trimIndent()
        }
        val page = Page.Movie(TestItems.MOVIE, api.browse(), Tab.LIBRARY, kind = ItemKind.VIDEO)
        page.item.refresh()
        val item = page.item.value!!
        assertEquals(ItemKind.VIDEO, item.kind)
        assertEquals(
            listOf(
                Chapter("Arrival", 0.0, imageIndex = 0, imageTag = "c0"),
                Chapter("Beach", 600.0),
            ),
            item.chapters,
        )
        assertEquals("2026 · 1:02:03", EnglishStrings.videoMeta(item))
        assertEquals("", EnglishStrings.videoMeta(MediaItem("v", "Short", ItemKind.VIDEO)))
        assertEquals(1, activeChapterIndex(item))
        assertEquals(-1, activeChapterIndex(item.copy(positionTicks = 0)))
        assertEquals(0, api.extrasCalls(), "loading a video item does not ask for movie extras")
    }
}
