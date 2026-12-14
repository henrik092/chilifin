@file:OptIn(ExperimentalJsExport::class)

import app.chilifin.player.PlayerPolicy

// Export only platform-neutral functions and JS primitives. Keep the SDK and UI in the hosts.
@JsExport fun doubleClickMs(): Int = PlayerPolicy.DOUBLE_CLICK_MS
@JsExport fun mouseAction(clicks: Int, pending: Boolean): String? = PlayerPolicy.mouseAction(clicks, pending)
@JsExport fun exitTarget(panel: Boolean, fullscreen: Boolean): String = PlayerPolicy.exitTarget(panel, fullscreen)
@JsExport fun playerFields(): Array<String> = PlayerPolicy.defaults.keys.toTypedArray()
@JsExport fun playerDefault(key: String): String = PlayerPolicy.defaults.getValue(key)
@JsExport fun playerChoices(key: String): Array<Int> = PlayerPolicy.choices(key).toTypedArray()
@JsExport fun validPlayerValue(key: String, value: String): Boolean = PlayerPolicy.valid(key, value)
@JsExport fun shortcutActions(): Array<String> = PlayerPolicy.shortcutActions.toTypedArray()
@JsExport fun rebind(shortcuts: String, action: String, letter: String): String = PlayerPolicy.rebind(shortcuts, action, letter)
@JsExport fun keyAction(key: String, shortcuts: String, repeat: Boolean, modified: Boolean, editing: Boolean): String? =
    PlayerPolicy.keyAction(key, shortcuts, repeat, modified, editing)
@JsExport fun nextMode(autoplay: Boolean, still: Int, unattended: Int): String =
    PlayerPolicy.nextMode(autoplay, still, unattended)
@JsExport fun segmentKey(type: String): String? = PlayerPolicy.segmentKey(type)
@JsExport fun languageCodes(): Array<String> = PlayerPolicy.languageCodes.toTypedArray()
@JsExport fun languageKey(code: String): String = PlayerPolicy.language(code)
@JsExport fun subtitleSearchCode(code: String): String? = PlayerPolicy.subtitleSearchCode(code)

@JsExport
class EpisodeCountdown {
    private val timer = app.chilifin.player.EpisodeTimer()
    val asking: Boolean get() = timer.asking
    fun cancel() = timer.cancel()
    fun hide() = timer.hide()
    fun remaining(mode: String, seconds: Int, nowMs: Double): Int? = timer.remaining(mode, seconds, nowMs.toLong())
}

@JsExport
fun chapterTarget(starts: Array<Double>, positionSeconds: Double, next: Boolean): Double? =
    app.chilifin.player.ChapterPolicy.target(starts.toList(), positionSeconds, next)
