@file:OptIn(ExperimentalJsExport::class)

import app.chilifin.player.ThemePalette
import app.chilifin.player.ThemeState

@JsExport fun themeClient(): String = ThemeState.CLIENT
@JsExport fun themePreferencesId(): String = ThemeState.ID
@JsExport fun themeDefault(): String = ThemePalette.DEFAULT.name
@JsExport fun themeNames(): Array<String> = ThemePalette.entries.map { it.name }.toTypedArray()

/** `[accent, onAccent, background]` as six hex digits without `#`, or empty for an unknown name. */
@JsExport fun themeColors(name: String): Array<String> =
    ThemePalette.parse(name)?.run { arrayOf(rgb(accent), rgb(onAccent), rgb(background)) } ?: emptyArray()

private fun rgb(argb: Long) = (argb and 0xFFFFFF).toString(16).padStart(6, '0')

/**
 * Browser bridge to [ThemeState]. Field maps cross the boundary as flat arrays
 * `[key0, value0, ...]`, times as JavaScript milliseconds.
 */
@JsExport
class ThemeEngine(theme: String?, pendingAt: Double?, confirmedAt: Double?, observedAt: Double?) {
    private val state = ThemeState(theme, millis(pendingAt), millis(confirmedAt), millis(observedAt))

    val theme: String? get() = state.theme
    val pendingAt: Double? get() = state.pendingAt?.toDouble()

    /** Time of the confirmed own choice; the cache keeps it so a later rollback can be repaired. */
    val confirmedAt: Double? get() = state.confirmedAt?.toDouble()

    /** Time of the remote edit the theme follows; the cache keeps it so older answers cannot replace it. */
    val observedAt: Double? get() = state.observedAt?.toDouble()

    fun select(theme: String, now: Double): Boolean = state.select(theme, millis(now) ?: 0)

    /** Server CustomPrefs, flat. Returns the fields to add before writing, flat, or null. */
    fun merge(remote: Array<String?>): Array<String>? =
        state.merge(themePairs(remote))?.entries?.flatMap { listOf(it.key, it.value) }?.toTypedArray()

    /** Pass the array [merge] returned once the write succeeded. */
    fun confirm(written: Array<String?>): Boolean =
        state.confirm(themePairs(written).mapNotNull { (k, v) -> v?.let { k to it } }.toMap())

    fun absorb(theme: String?, pendingAt: Double?, confirmedAt: Double?, observedAt: Double?): Boolean =
        state.absorb(theme, millis(pendingAt), millis(confirmedAt), millis(observedAt))
}

// JavaScript may hand over NaN, fractions or non-numbers from storage.
private fun millis(value: Double?): Long? {
    val number: Any? = value
    return (number as? Double)?.takeIf { it.isFinite() && it > 0 }?.toLong()
}

/** Drops entries whose key is not a string; non-string values become null. */
private fun themePairs(flat: Array<String?>): Map<String, String?> {
    val out = mutableMapOf<String, String?>()
    var i = 0
    while (i + 1 < flat.size) {
        val key: Any? = flat[i]
        val value: Any? = flat[i + 1]
        if (key is String) out[key] = value as? String
        i += 2
    }
    return out
}
