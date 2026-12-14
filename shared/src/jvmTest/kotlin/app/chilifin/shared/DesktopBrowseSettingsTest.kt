package app.chilifin.shared

import app.chilifin.player.browse.HomeRows
import app.chilifin.player.browse.LibraryFilter
import app.chilifin.player.browse.LibraryRules
import app.chilifin.player.browse.LibraryScope
import app.chilifin.shared.browse.LibraryQuery
import app.chilifin.shared.desktop.DesktopBrowseSettings
import app.chilifin.shared.store.AppSettings
import app.chilifin.shared.store.BrowseSettings
import app.chilifin.shared.store.MemorySettingsStore
import app.chilifin.shared.store.SettingsStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class DesktopBrowseSettingsTest {
    private val first = "server:a"
    private val second = "server:b"
    private val movies = LibraryScope.MOVIES

    @Test
    fun `filters and home order survive restart only for that account and library`() = runTest {
        val store = MemorySettingsStore(AppSettings("device"))
        val prefs = DesktopBrowseSettings(store, backgroundScope)
        val query = LibraryQuery(LibraryFilter(sort = LibraryRules.RATING, descending = true, favorite = true, quality = "sd"))
        prefs.select(first, "one", query)
        prefs.home(first, listOf("two", "one"), listOf("next"))
        assertEquals(query, prefs.query(first, "one", movies))
        store.updateSettings { it.copy(volume = 42) }
        prefs.flush()
        val restart = DesktopBrowseSettings(store, backgroundScope)
        assertEquals(query, restart.query(first, "one", movies))
        assertEquals(LibraryQuery(), restart.query(first, "two", movies))
        assertEquals(LibraryQuery(), restart.query("other-server:a", "one", movies))
        assertEquals(BrowseSettings(), restart.current(second))
        assertEquals(listOf("two", "one"), restart.current(first).homeOrder)
        assertEquals(listOf("next"), restart.current(first).hiddenRows)
        assertEquals(42, store.loadSettings()?.volume)
        restart.select(first, "one", LibraryQuery())
        restart.flush()
        assertEquals(emptyMap(), store.loadSettings()!!.browsing.getValue(first).filters)
    }

    @Test
    fun `a newer edit during a failed save survives and rapid choices share a write`() = runTest {
        val memory = MemorySettingsStore(AppSettings("device"))
        var writes = 0
        lateinit var settings: DesktopBrowseSettings
        val store = object : SettingsStore by memory {
            override fun updateSettings(transform: (AppSettings) -> AppSettings) {
                if (++writes == 1) {
                    settings.home(first, listOf("three"), emptyList())
                    settings.home(second, listOf("next"), emptyList())
                    error("temporary write failure")
                }
                memory.updateSettings(transform)
            }
        }
        settings = DesktopBrowseSettings(store, backgroundScope)
        repeat(100) { settings.home(first, listOf("row$it"), emptyList()) }
        settings.flush()
        settings.flush()
        assertEquals(2, writes)
        assertEquals(listOf("three"), memory.loadSettings()!!.browsing[first]!!.homeOrder)
        assertEquals(listOf("next"), memory.loadSettings()!!.browsing[second]!!.homeOrder)
    }

    @Test
    fun `home order ignores stale entries and appends newly accessible libraries`() {
        val current = listOf("resume", "next", "lib", "new")
        val ordered = HomeRows.order(current, listOf("lib", "deleted", "lib", "resume"))
        assertEquals(listOf("lib", "resume", "next", "new"), ordered)
        assertEquals(listOf("lib", "next", "resume", "new"), HomeRows.move(ordered, "next", -1))
        assertEquals(ordered, HomeRows.move(ordered, "new", 1))
        assertEquals(listOf("lib"), HomeRows.toggle(listOf("lib", "next"), "next"))
    }
}
