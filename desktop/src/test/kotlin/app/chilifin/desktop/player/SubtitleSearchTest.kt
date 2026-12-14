@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package app.chilifin.desktop.player

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import app.chilifin.desktop.ui.ChillTheme
import app.chilifin.desktop.ui.EnglishStrings
import app.chilifin.desktop.ui.GermanStrings
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.playback.DownloadedSubtitle
import app.chilifin.shared.playback.PlaybackPlan
import app.chilifin.shared.playback.RemoteSubtitle
import app.chilifin.shared.playback.RemoteSubtitleSource
import app.chilifin.shared.playback.StreamTrack
import app.chilifin.shared.playback.SubtitleNotVisibleException
import app.chilifin.shared.theme.PlayerTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.jellyfin.sdk.model.api.PlayMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SubtitleSearchTest {
    private val item = MediaItem(id = "33333333-3333-3333-3333-333333333301", name = "Apollo 11", kind = ItemKind.MOVIE)
    private val other = MediaItem(id = "33333333-3333-3333-3333-333333333302", name = "Apollo 13", kind = ItemKind.MOVIE)

    private fun plan(of: MediaItem = item, source: String = "src1") = PlaybackPlan(
        item = of, url = "http://jellyfin.test/stream", playMethod = PlayMethod.DIRECT_PLAY, mediaSourceId = source,
        playSessionId = "s", audioTracks = emptyList(), subtitleTracks = emptyList(), audioIndex = null, subtitleIndex = null,
        startSeconds = 0.0, durationSeconds = 100.0, httpHeaders = emptyMap(),
    )

    private fun result(id: String) = RemoteSubtitle(id, "Name $id", "Open Subtitles", "ger", "srt", null, null, 8f, 12, id == "a", false, false)

    private val newTrack = StreamTrack(7, null, "ger", "srt", null, false, false, null, "http://jellyfin.test/sub")

    /** A source whose answers the test hands out; records every call. */
    private class FakeSource : RemoteSubtitleSource {
        val calls = mutableListOf<String>()
        var permission = CompletableDeferred<Boolean>()
        var searches = mutableListOf<CompletableDeferred<List<RemoteSubtitle>>>()
        var downloads = mutableListOf<CompletableDeferred<DownloadedSubtitle>>()
        val downloadCancelled = CompletableDeferred<Unit>()

        override suspend fun canManage(): Boolean { calls += "permission"; return permission.await() }
        override suspend fun search(plan: PlaybackPlan, language: String): List<RemoteSubtitle> {
            calls += "search:$language:${plan.item.id}"
            return CompletableDeferred<List<RemoteSubtitle>>().also { searches += it }.await()
        }
        override suspend fun download(plan: PlaybackPlan, subtitle: RemoteSubtitle): DownloadedSubtitle {
            calls += "download:${subtitle.id}"
            val d = CompletableDeferred<DownloadedSubtitle>().also { downloads += it }
            try {
                return d.await()
            } catch (e: kotlinx.coroutines.CancellationException) {
                downloadCancelled.complete(Unit)
                throw e
            }
        }
    }

    /** Runs [block] with a search on a single-threaded scope, like the player's UI scope. */
    private fun withSearch(
        source: FakeSource? = FakeSource(),
        adopt: (PlaybackPlan, DownloadedSubtitle) -> Boolean = { _, _ -> true },
        block: suspend (SubtitleSearch, FakeSource?) -> Unit,
    ) = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            block(SubtitleSearch(scope, source, adopt), source)
        } finally {
            scope.cancel()
        }
    }

    private suspend fun settle() = repeat(5) { yield() }

    @Test
    fun `local playback never offers the search and sends nothing`() = withSearch(source = null) { search, _ ->
        assertFalse(search.available(plan()))
        search.checkPermission()
        search.open(plan(), "de")
        search.search()
        settle()
        assertFalse(search.ui.value.open)
        assertEquals(SubtitlePermission.UNKNOWN, search.ui.value.permission)
    }

    @Test
    fun `opening only checks the permission, the search waits for the viewer`() = withSearch { search, source ->
        source!!
        search.open(plan(), "de")
        settle()
        assertEquals(listOf("permission"), source.calls)
        assertEquals("ger", search.ui.value.language)
        assertEquals(SubtitlePermission.CHECKING, search.ui.value.permission)
        assertFalse(search.ui.value.canSearch)
        source.permission.complete(true)
        settle()
        assertTrue(search.ui.value.canSearch)
        assertEquals(listOf("permission"), source.calls, "nothing is searched by itself")
        // Reopening does not ask again.
        search.close()
        search.open(plan(), "en")
        settle()
        assertEquals(listOf("permission"), source.calls)
        assertEquals("ger", search.ui.value.language, "the language of the first opening stays")
    }

    @Test
    fun `a denied account cannot search or download`() = withSearch { search, source ->
        source!!.permission.complete(false)
        search.open(plan(), "de")
        settle()
        assertEquals(SubtitlePermission.DENIED, search.ui.value.permission)
        search.search()
        settle()
        assertEquals(listOf("permission"), source.calls)
    }

    @Test
    fun `a failed permission check can be tried again`() = withSearch { search, source ->
        source!!.permission.completeExceptionally(IllegalStateException("offline"))
        search.open(plan(), "de")
        settle()
        assertEquals(SubtitlePermission.FAILED, search.ui.value.permission)
        assertEquals(SubtitleSearchProblem.PERMISSION_FAILED, search.ui.value.problem)
        source.permission = CompletableDeferred(true)
        search.checkPermission()
        settle()
        assertEquals(SubtitlePermission.ALLOWED, search.ui.value.permission)
        assertNull(search.ui.value.problem)
    }

    @Test
    fun `download needs an explicit choice and switches the subtitle on`() {
        val adopted = mutableListOf<Pair<PlaybackPlan, DownloadedSubtitle>>()
        val started = plan()
        withSearch(adopt = { p, d -> adopted += p to d; true }) { search, source ->
            source!!.permission.complete(true)
            search.open(started, "de")
            settle()
            search.search()
            settle()
            assertEquals(SubtitleSearchPhase.SEARCHING, search.ui.value.phase)
            source.searches.single().complete(listOf(result("a"), result("b")))
            settle()
            assertEquals(SubtitleSearchPhase.RESULTS, search.ui.value.phase)
            assertNull(search.ui.value.selectedId, "nothing is chosen for the viewer")
            assertFalse(search.ui.value.canDownload)
            search.download()
            settle()
            assertTrue(source.downloads.isEmpty())
            search.select("missing")
            assertNull(search.ui.value.selectedId)
            search.select("b")
            assertTrue(search.ui.value.canDownload)
            search.download()
            settle()
            assertEquals(SubtitleSearchPhase.DOWNLOADING, search.ui.value.phase)
            assertFalse(search.ui.value.canSearch)
            search.setLanguage("en")
            assertEquals("ger", search.ui.value.language, "the language stays while downloading")
            val done = DownloadedSubtitle(started.copy(subtitleTracks = listOf(newTrack)), newTrack, emptyMap())
            source.downloads.single().complete(done)
            settle()
            assertEquals(SubtitleSearchPhase.DONE, search.ui.value.phase)
            assertEquals(newTrack, search.ui.value.added)
            assertSame(started, adopted.single().first, "adopted against the plan it started from")
            assertEquals(listOf("permission", "search:ger:${item.id}", "download:b"), source.calls)
            // A second download in the still open panel starts from the plan the player switched to.
            search.search()
            settle()
            source.searches.last().complete(listOf(result("a")))
            settle()
            search.select("a")
            search.download()
            settle()
            source.downloads.last().complete(done)
            settle()
            assertSame(done.plan, adopted.last().first)
        }
    }

    @Test
    fun `closing stops a search but not a download the viewer started`() = withSearch { search, source ->
        source!!.permission.complete(true)
        search.open(plan(), "de")
        settle()
        search.search()
        settle()
        search.close()
        settle()
        assertEquals(SubtitleSearchPhase.IDLE, search.ui.value.phase)
        search.open(plan(), "de")
        search.search()
        settle()
        source.searches.last().complete(listOf(result("a")))
        settle()
        search.select("a")
        search.download()
        settle()
        search.close()
        settle()
        assertFalse(source.downloadCancelled.isCompleted)
        source.downloads.single().complete(DownloadedSubtitle(plan(), newTrack, emptyMap()))
        settle()
        assertEquals(SubtitleSearchPhase.DONE, search.ui.value.phase)
        assertFalse(search.ui.value.open)
    }

    @Test
    fun `a pending quality and audio change follow the same cut when a subtitle appears`() {
        val audio = newTrack.copy(index = 1, codec = "aac", externalUrl = null, isExternal = false)
        val current = plan().copy(audioTracks = listOf(audio, audio.copy(index = 2, language = "jpn")))
        val updated = current.copy(audioTracks = current.audioTracks.map { it.copy(index = it.index + 1) })
        val result = DownloadedSubtitle(updated, newTrack, mapOf(1 to 2, 2 to 3))
        val selected = StartChoice("src1", 2, null)
        val next = StartChoice("src1", 3, 7)
        assertEquals(next, current.afterSubtitleDownload(result, selected))
        assertEquals(next, updated.afterSubtitleDownload(result, next))
        assertEquals(null, plan(source = "another").afterSubtitleDownload(result, selected))
        assertEquals(null, plan(other).afterSubtitleDownload(result, selected))
    }

    @Test
    fun `another title stops the download and forgets the results`() {
        var adoptions = 0
        withSearch(adopt = { _, _ -> adoptions++; true }) { search, source ->
            source!!.permission.complete(true)
            search.open(plan(), "de")
            settle()
            search.search()
            settle()
            source.searches.single().complete(listOf(result("a")))
            settle()
            search.select("a")
            search.download()
            settle()
            // A reload of the same version keeps everything.
            search.follow(plan().copy(playSessionId = "s2"))
            settle()
            assertEquals(SubtitleSearchPhase.DOWNLOADING, search.ui.value.phase)
            search.follow(plan(other))
            settle()
            assertTrue(source.downloadCancelled.isCompleted)
            assertEquals(SubtitleSearchPhase.IDLE, search.ui.value.phase)
            assertTrue(search.ui.value.results.isEmpty())
            assertEquals(SubtitlePermission.ALLOWED, search.ui.value.permission, "the account did not change")
            assertEquals(0, adoptions)
        }
    }

    @Test
    fun `a plan that changed meanwhile and a missing subtitle are reported`() {
        withSearch(adopt = { _, _ -> false }) { search, source ->
            source!!.permission.complete(true)
            search.open(plan(), "de")
            settle()
            search.search()
            settle()
            source.searches.single().complete(listOf(result("a")))
            settle()
            search.select("a")
            search.download()
            settle()
            source.downloads[0].complete(DownloadedSubtitle(plan(), newTrack, emptyMap()))
            settle()
            assertEquals(SubtitleSearchProblem.TITLE_CHANGED, search.ui.value.problem)
            assertEquals(SubtitleSearchPhase.RESULTS, search.ui.value.phase)
            search.select("a")
            search.download()
            settle()
            source.downloads[1].completeExceptionally(SubtitleNotVisibleException())
            settle()
            assertEquals(SubtitleSearchProblem.NOT_VISIBLE, search.ui.value.problem)
            search.select("a")
            search.download()
            settle()
            source.downloads[2].completeExceptionally(IllegalStateException("403"))
            settle()
            assertEquals(SubtitleSearchProblem.DOWNLOAD_FAILED, search.ui.value.problem)
        }
    }

    @Test
    fun `a failed search can be repeated and a new language clears the results`() = withSearch { search, source ->
        source!!.permission.complete(true)
        search.open(plan(), "fr")
        settle()
        assertEquals("fre", search.ui.value.language)
        search.search()
        settle()
        source.searches[0].completeExceptionally(IllegalStateException("provider down"))
        settle()
        assertEquals(SubtitleSearchProblem.SEARCH_FAILED, search.ui.value.problem)
        assertTrue(search.ui.value.canSearch)
        search.search()
        settle()
        source.searches[1].complete(listOf(result("a")))
        settle()
        search.select("a")
        search.setLanguage("de")
        assertEquals("ger", search.ui.value.language)
        assertTrue(search.ui.value.results.isEmpty())
        assertNull(search.ui.value.selectedId)
        assertEquals(SubtitleSearchPhase.IDLE, search.ui.value.phase)
    }

    @Test
    fun `dispose stops everything`() = withSearch { search, source ->
        source!!.permission.complete(true)
        search.open(plan(), "de")
        settle()
        search.search()
        settle()
        source.searches.single().complete(listOf(result("a")))
        settle()
        search.select("a")
        search.download()
        settle()
        search.dispose()
        settle()
        assertTrue(source.downloadCancelled.isCompleted)
        assertFalse(search.available(plan()))
        search.open(plan(), "de")
        assertFalse(search.ui.value.open)
    }

    private fun layout(ui: SubtitleSearchUi, width: Int = 800, height: Int = 600, german: Boolean = true): Map<String, Rect> {
        val bounds = linkedMapOf<String, Rect>()
        val noop = SubtitleSearchActions({}, {}, {}, {}, {}, {})
        val scene = ImageComposeScene(width = width, height = height) {
            ChillTheme(PlayerTheme.TURQUOISE) {
                SubtitleSearchCard(ui, if (german) GermanStrings else EnglishStrings, noop) { key, rect -> bounds[key] = rect }
            }
        }
        try {
            scene.render().use { }
            scene.render().use { }
        } finally {
            scene.close()
        }
        return bounds
    }

    @Test
    fun `many results scroll inside the card and the download stays in view at 800 x 600`() {
        val many = (0 until 30).map { result("r$it") }
        val ui = SubtitleSearchUi(
            open = true, permission = SubtitlePermission.ALLOWED, language = "ger",
            phase = SubtitleSearchPhase.RESULTS, results = many, selectedId = "r3",
        )
        for (german in listOf(true, false)) {
            val b = layout(ui, german = german)
            val card = assertNotNull(b[SubtitleSearchKeys.CARD])
            assertTrue(card.top >= 0f && card.bottom <= 600f && card.left >= 0f && card.right <= 800f, "card outside the window: $card")
            val download = assertNotNull(b[SubtitleSearchKeys.DOWNLOAD])
            assertTrue(download.bottom <= card.bottom && download.top >= card.top, "download not visible: $download in $card")
            val search = assertNotNull(b[SubtitleSearchKeys.SEARCH])
            assertTrue(search.right <= card.right && search.width > 40f, "search button squeezed: $search")
            assertTrue(b.getValue(SubtitleSearchKeys.result(0)).top < download.top)
            // Bounds are clipped to the scrolling list: the last result is out of view, not below the card.
            val last = b.getValue(SubtitleSearchKeys.result(29))
            assertTrue(last.height < 1f && last.bottom <= card.bottom, "the list scrolls instead of growing the card: $last")
        }
    }

    @Test
    fun `the card fits a small window without results`() {
        val ui = SubtitleSearchUi(open = true, permission = SubtitlePermission.ALLOWED, language = "ger")
        val b = layout(ui, width = 360, height = 300)
        val card = b.getValue(SubtitleSearchKeys.CARD)
        assertTrue(card.right <= 360f && card.bottom <= 300f)
        assertNull(b[SubtitleSearchKeys.DOWNLOAD], "no download without results")
    }

    /** The actions [keys] trigger on the card in [ui], pressed one after the other. */
    private fun pressed(ui: SubtitleSearchUi, keys: List<Key>): List<String> {
        val log = mutableListOf<String>()
        val actions = SubtitleSearchActions(
            { log += "close" }, { log += "retry" }, { log += "language:$it" }, { log += "search" }, { log += "select:$it" }, { log += "download" },
        )
        val scene = ImageComposeScene(width = 800, height = 600) {
            ChillTheme(PlayerTheme.TURQUOISE) { SubtitleSearchCard(ui, GermanStrings, actions) }
        }
        try {
            repeat(3) { scene.render().use { } }
            for (k in keys) {
                scene.sendKeyEvent(KeyEvent(k, KeyEventType.KeyDown))
                scene.sendKeyEvent(KeyEvent(k, KeyEventType.KeyUp))
                repeat(2) { scene.render().use { } }
            }
        } finally {
            scene.close()
        }
        return log
    }

    @Test
    fun `the keyboard reaches every step and Esc always closes`() {
        val allowed = SubtitleSearchUi(open = true, permission = SubtitlePermission.ALLOWED, language = "ger")
        val three = listOf(result("a"), result("b"), result("c"))
        val listed = allowed.copy(phase = SubtitleSearchPhase.RESULTS, results = three)
        assertEquals(listOf("search"), pressed(allowed, listOf(Key.Enter)), "Search has the focus first")
        assertEquals(listOf("close"), pressed(allowed, listOf(Key.DirectionUp, Key.Enter)))
        assertEquals(listOf("select:a"), pressed(listed, listOf(Key.Enter)), "then the first result")
        assertEquals(listOf("select:b"), pressed(listed, listOf(Key.DirectionDown, Key.Enter)))
        assertEquals(listOf("select:c"), pressed(listed, listOf(Key.DirectionDown, Key.DirectionDown, Key.DirectionDown, Key.Enter)), "no download without a choice")
        val chosen = listed.copy(selectedId = "b")
        assertEquals(listOf("select:b"), pressed(chosen, listOf(Key.Enter)), "reopened: the chosen result")
        assertEquals(listOf("download"), pressed(chosen, listOf(Key.DirectionDown, Key.DirectionDown, Key.Enter)))
        val busy = chosen.copy(phase = SubtitleSearchPhase.DOWNLOADING)
        val done = allowed.copy(phase = SubtitleSearchPhase.DONE, added = newTrack)
        val denied = SubtitleSearchUi(open = true, permission = SubtitlePermission.DENIED)
        for (ui in listOf(allowed, listed, chosen, busy, done, denied)) {
            assertEquals(listOf("close"), pressed(ui, listOf(Key.Escape)), "Esc in ${ui.phase} ${ui.permission}")
            assertEquals(listOf("close"), pressed(ui, listOf(Key.Backspace)), "Backspace in ${ui.phase} ${ui.permission}")
        }
        assertEquals(listOf("close"), pressed(busy, listOf(Key.Enter)), "busy: Close has the focus")
        assertEquals(listOf("close"), pressed(done, listOf(Key.Enter)))
    }
}
