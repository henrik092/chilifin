@file:OptIn(ExperimentalJsExport::class)

import app.chilifin.player.browse.HomeRows

@JsExport
fun homeRowOrder(available: Array<String>, saved: Array<String>): Array<String> =
    HomeRows.order(available.toList(), saved.toList()).toTypedArray()

@JsExport
fun moveHomeRow(order: Array<String>, id: String, delta: Int): Array<String> =
    HomeRows.move(order.toList(), id, delta).toTypedArray()

@JsExport
fun toggleHiddenRow(hidden: Array<String>, id: String): Array<String> =
    HomeRows.toggle(hidden.toList(), id).toTypedArray()
