package app.chilifin.desktop.ui

import androidx.compose.runtime.mutableStateMapOf
import app.chilifin.shared.browse.DetailExtras
import app.chilifin.shared.browse.PlayedState
import app.chilifin.shared.browse.canMarkPlayed
import app.chilifin.shared.browse.withPlayed
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.runCatchingCancellable

internal enum class WatchedSave { SAVING, FAILED }

/**
 * Explicit "mark as watched / unwatched" clicks of one signed-in account. Nothing here writes on
 * its own: [toggle] runs only from a button.
 *
 * - One write per item at a time. Clicks while it runs are ignored, so a quick double click
 *   sends one request, and all pages showing the item share the same "saving" state.
 * - The target value is sent, not a toggle, so a repeated request cannot flip the mark back.
 * - Pages show the value Jellyfin confirmed ([onConfirmed]); a failure keeps the old value,
 *   shows [WatchedSave.FAILED] and leaves the button usable.
 * - After every write, also an uncertain one, [onSettled] lets the pages reload.
 * - When the account changed in the meantime ([isCurrent] false) the late answer is dropped.
 *
 * State changes run on the UI thread through [onUiThread]; [runInBackground] must not be
 * cancelled with the page that started the write.
 */
internal class WatchedActions(
    /** The browse service of the account this instance belongs to. */
    val owner: Any,
    private val write: suspend (itemId: String, played: Boolean) -> PlayedState,
    private val runInBackground: (suspend () -> Unit) -> Unit,
    private val onUiThread: (() -> Unit) -> Unit,
    private val isCurrent: () -> Boolean,
    private val onConfirmed: (itemId: String, state: PlayedState) -> Unit,
    private val onSettled: (MediaItem, confirmed: Boolean) -> Unit,
) {
    private val saves = mutableStateMapOf<String, WatchedSave>()

    fun state(itemId: String): WatchedSave? = saves[itemId]

    /**
     * Ask Jellyfin to set the opposite of what [item] shows. Returns false when nothing was sent
     * (not markable, or a write for this item still runs).
     */
    fun toggle(item: MediaItem): Boolean {
        if (!item.canMarkPlayed) return false
        if (saves[item.id] == WatchedSave.SAVING) return false
        val id = item.id
        val target = !item.played
        saves[id] = WatchedSave.SAVING
        runInBackground {
            var result: Result<PlayedState>? = null
            try {
                result = runCatchingCancellable { write(id, target) }
            } finally {
                val completed = result
                onUiThread { settle(item, completed) }
            }
        }
        return true
    }

    private fun settle(item: MediaItem, result: Result<PlayedState>?) {
        val id = item.id
        if (!isCurrent()) return
        if (result?.isFailure == true) saves[id] = WatchedSave.FAILED else saves.remove(id)
        result?.getOrNull()?.let { onConfirmed(id, it) }
        onSettled(item, result?.isSuccess == true)
    }
}

/**
 * Applies a confirmed change of one item to every page in the back stack that holds it: movie
 * and series pages, episode lists, the series' "play next" episode and the trailers, extras and
 * similar titles under a detail page (those do not reload for such a change). Only loaders that
 * already show the item are touched, so a first load still in flight is not discarded. Grids,
 * home and history reload through the refresh tick instead.
 */
internal fun List<Page>.updateItem(itemId: String, transform: (MediaItem) -> MediaItem) {
    forEach { page ->
        if (page is Page.Detail) page.extras.updateIf({ it.holds(itemId) }) { it.changeItem(itemId, transform) }
        when (page) {
            is Page.Movie -> page.item.updateIf({ it.id == itemId }, transform)
            is Page.Series -> {
                page.series.updateIf({ it.id == itemId }, transform)
                page.toPlay.updateNullableIf(itemId, transform)
                page.episodes.values.forEach { loader ->
                    loader.updateIf({ list -> list.any { it.id == itemId } }) { list ->
                        list.map { if (it.id == itemId) transform(it) else it }
                    }
                }
            }
            else -> Unit
        }
    }
}

/** Confirmed watched state for [itemId] on every page of the back stack. */
internal fun List<Page>.applyPlayed(itemId: String, state: PlayedState) = updateItem(itemId) { it.withPlayed(state) }

internal fun DetailExtras.holds(itemId: String) =
    trailers.any { it.id == itemId } || extras.any { it.id == itemId } || similar.any { it.id == itemId }

private fun DetailExtras.changeItem(itemId: String, transform: (MediaItem) -> MediaItem): DetailExtras {
    fun List<MediaItem>.change() = map { if (it.id == itemId) transform(it) else it }
    return copy(trailers = trailers.change(), extras = extras.change(), similar = similar.change())
}

private fun <T> Loader<T>.updateIf(matches: (T) -> Boolean, transform: (T) -> T) {
    val current = value ?: return
    if (matches(current)) updateValue(transform)
}

private fun Loader<MediaItem?>.updateNullableIf(itemId: String, transform: (MediaItem) -> MediaItem) {
    val current = value ?: return
    if (current.id == itemId) updateValue { it?.let(transform) }
}
