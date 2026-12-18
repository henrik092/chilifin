package app.chilifin.desktop.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.chilifin.desktop.player.PlayerUi

/** A session's visits, including tab changes. Keep the actual pages for scroll and filter state. */
internal class BrowseHistory(private val overlays: WindowBack) {
    private val visits = mutableListOf<Page>()
    private var index = -1
    var current by mutableStateOf<Page?>(null)
        private set

    var player by mutableStateOf<PlayRequest?>(null)
        private set
    private var forwardPlayer: PlayRequest? = null

    // Item updates must reach pages ahead of the cursor too. Tab roots can occur more than once.
    val pages: List<Page> get() = visits.distinct()

    fun clear() {
        visits.clear()
        index = -1
        current = null
        player = null
        forwardPlayer = null
    }

    private fun branch() {
        visits.subList(index + 1, visits.size).clear()
        forwardPlayer = null
    }

    fun visit(page: Page) {
        if (page === current) return
        branch()
        visits.add(page)
        // A tab switch no longer releases all the loaded grids and detail pages.
        if (visits.size > 50) visits.removeAt(0)
        index = visits.lastIndex
        current = page
    }

    // The player covers the current page and can only be the last entry.
    fun play(request: PlayRequest) {
        branch()
        player = request
    }

    fun closePlayer(playing: PlayerUi?) {
        val request = player ?: return
        player = null
        if (request.localUrl != null) {
            forwardPlayer = request
            return
        }
        // Resume the current queue item, even if playback started several episodes ago.
        val item = playing?.item ?: request.item ?: return
        forwardPlayer = PlayRequest(
            item,
            choice = request.choice.takeIf { request.item?.id == item.id },
            offline = request.offline,
            queue = if (playing?.item != null) playing.queue else request.queue,
        )
    }

    fun back(): Boolean {
        if (overlays.dismiss()) return true
        if (index <= 0) return false
        current = visits[--index]
        return true
    }

    fun forward(): Boolean {
        if (overlays.isOpen || player != null) return false
        if (index < visits.lastIndex) current = visits[++index]
        else play(forwardPlayer ?: return false)
        return true
    }
}
