@file:OptIn(ExperimentalJsExport::class)

import app.chilifin.player.browse.HomeRows
import app.chilifin.player.browse.NextUpVisibility
import app.chilifin.player.browse.PlaylistMoves

@JsExport
fun usesVideoThumbnail(type: String?): Boolean = app.chilifin.player.usesVideoThumbnail(type)

@JsExport
fun homeRowOrder(available: Array<String>, saved: Array<String>): Array<String> =
    HomeRows.order(available.toList(), saved.toList()).toTypedArray()

@JsExport
fun moveHomeRow(order: Array<String>, id: String, delta: Int): Array<String> =
    HomeRows.move(order.toList(), id, delta).toTypedArray()

@JsExport
fun toggleHiddenRow(hidden: Array<String>, id: String): Array<String> =
    HomeRows.toggle(hidden.toList(), id).toTypedArray()

@JsExport
fun moveDestination(index: Int, delta: Int, count: Int, original: Boolean, filter: String): Int? =
    PlaylistMoves.destination(index, delta, count, original, filter)

@JsExport
fun uniquePlaylistIds(ids: Array<String?>): Array<String> = PlaylistMoves.uniqueIds(ids.toList()).toTypedArray()

@JsExport
fun nextUpSeriesKey(id: String): String = NextUpVisibility.seriesKey(id)

@JsExport
class NextUpFilter(series: Array<String>, removedAt: Array<String>) {
    private val rules = NextUpVisibility(series.indices.associate { series[it] to removedAt[it] })

    fun visible(seriesId: String, lastPlayed: String?): Boolean = rules.visible(seriesId, lastPlayed)
}
