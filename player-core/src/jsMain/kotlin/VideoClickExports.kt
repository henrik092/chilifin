@file:OptIn(ExperimentalJsExport::class)

import app.chilifin.player.VideoClicks

/** The DOM reports click on release and can consume a whole gesture to dismiss a menu. */
@JsExport
class VideoGesture {
    private var clicks = VideoClicks()
    private var last: VideoClicks.Result? = null

    val previousDue get() = last?.previousDue ?: false
    val token get() = last?.token?.toDouble() ?: 0.0

    fun click(now: Double, down: Double, continuing: Boolean): String? {
        val result = clicks.click(now.toLong(), down.toLong(), continuing)
        last = result
        return result.action
    }

    fun due(token: Double): Boolean = clicks.due(token.toLong())
    fun reset() {
        clicks = VideoClicks()
        last = null
    }
    fun cancel() = clicks.cancel()
    fun handled(now: Double) = clicks.handled(now.toLong())
}
