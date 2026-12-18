package app.chilifin.desktop.ui

import androidx.compose.ui.input.key.Key
import app.chilifin.desktop.player.PlayerUi
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class BrowseHistoryTest {
    private val overlays = WindowBack()
    private val history = BrowseHistory(overlays)
    private val browse = FakeBrowseApi().browse()
    private val home = Page.Home(browse)
    private val search = Page.Search(browse).apply { query = "River" }
    private val detail = Page.Movie(TestItems.MOVIE, browse, Tab.SEARCH)

    @Test
    fun `tab visits and details are traversed in order and a new destination drops only the forward path`() {
        history.visit(home)
        history.visit(search)
        history.visit(detail)
        history.visit(home)
        assertFalse(history.forward())
        assertTrue(history.back())
        assertSame(detail, history.current)
        assertTrue(history.back())
        assertEquals("River", (history.current as Page.Search).query)
        history.visit(search)
        assertTrue(history.forward())
        assertSame(detail, history.current)
        assertTrue(history.forward())
        assertSame(home, history.current)
        repeat(3) { assertTrue(history.back()) }
        assertFalse(history.back())
        assertTrue(history.forward())
        val account = Page.Account()
        history.visit(account)
        assertFalse(history.forward())
        assertEquals(listOf(home, search, account), history.pages)
        history.back()
        assertSame(search, history.current)
    }

    @Test
    fun `back closes overlays first and forward cannot change the page behind a dialog`() {
        history.visit(home)
        history.visit(detail)
        history.back()
        var dismissed = false
        val dispose = overlays.register { dismissed = true }
        assertFalse(history.forward())
        assertFalse(dismissed)
        assertTrue(history.back())
        assertTrue(dismissed)
        assertSame(home, history.current)
        dispose()
        assertTrue(history.forward())
        assertSame(detail, history.current)
    }

    @Test
    fun `a session change discards both directions`() {
        history.visit(home)
        history.visit(search)
        history.visit(detail)
        history.back()
        history.clear()
        assertNull(history.current)
        assertTrue(history.pages.isEmpty())
        history.visit(Page.Home(browse))
        assertFalse(history.back())
        assertFalse(history.forward())
    }

    @Test
    fun `Forward reopens a local file or URL before sign-in and forgets it on session change`() {
        for (source in listOf("/media/local film.mp4", "https://example.test/stream")) {
            val request = PlayRequest(null, localUrl = source)
            history.play(request)
            history.closePlayer(PlayerUi(title = source))
            assertNull(history.player)
            assertTrue(history.forward())
            assertEquals(request, history.player)
            history.closePlayer(null)
            history.clear()
            assertFalse(history.forward())
        }
    }

    @Test
    fun `Forward resumes the last episode until a new page or session replaces it`() {
        val first = MediaItem("first", "First", ItemKind.EPISODE)
        val next = MediaItem("next", "Next", ItemKind.EPISODE)
        history.visit(home)
        history.visit(detail)
        history.play(PlayRequest(first, startSeconds = 120.0, offline = true))
        history.closePlayer(PlayerUi(item = next, offline = true))
        assertTrue(history.back())
        assertTrue(history.forward())
        assertSame(detail, history.current)
        assertTrue(history.forward())
        assertEquals(PlayRequest(next, offline = true), history.player)
        assertFalse(history.forward())
        history.closePlayer(null)
        history.visit(search)
        assertFalse(history.forward())
        history.play(PlayRequest(first))
        history.closePlayer(null)
        history.clear()
        assertFalse(history.forward())
    }

    @Test
    fun `side buttons and Alt arrows navigate but plain arrows and horizontal scrolling do not`() {
        assertEquals(HistoryDirection.BACK, historyKey(Key.DirectionLeft, alt = true))
        assertEquals(HistoryDirection.FORWARD, historyKey(Key.DirectionRight, alt = true))
        assertNull(historyKey(Key.DirectionLeft, alt = false))
        assertNull(historyKey(Key.DirectionRight, alt = false))
        for (x11 in listOf(true, false)) {
            val first = if (x11) 6 else 4
            for (button in 1 until first) assertNull(historyButton(button, x11))
            assertEquals(HistoryDirection.BACK, historyButton(first, x11))
            assertEquals(HistoryDirection.FORWARD, historyButton(first + 1, x11))
        }
    }
}
