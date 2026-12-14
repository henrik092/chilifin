@file:OptIn(ExperimentalJsExport::class)

import app.chilifin.player.ProfileState

/**
 * Browser bridge to [ProfileState]. Maps cross the boundary as flat arrays
 * `[key0, value0, key1, value1, ...]`, times as JavaScript milliseconds.
 */
@JsExport
class ProfileEngine(cached: String?) {
    private val state = ProfileState.decode(cached)
    val client get() = ProfileState.CLIENT
    val id get() = ProfileState.ID

    /** Sparse validated overrides, flat. */
    fun values(): Array<String> = flatten(state.values())

    val pending: Boolean get() = state.hasPending

    /** Explicit user choices, flat. Returns true if the caller must store [encode] and refresh. */
    fun select(changes: Array<String?>, now: Double): Boolean =
        state.select(pairs(changes).mapNotNull { (k, v) -> v?.let { k to it } }.toMap(), now.toLong())

    /** Server CustomPrefs, flat. Returns the fields to add before POSTing, flat, or null. */
    fun merge(remote: Array<String?>): Array<String>? = state.merge(pairs(remote))?.let(::flatten)

    /** Takes over newer versions another tab stored. */
    fun absorb(cached: String?): Boolean = state.absorb(cached)

    fun encode(): String = state.encode()
}

private fun flatten(map: Map<String, String>): Array<String> =
    map.entries.flatMap { listOf(it.key, it.value) }.toTypedArray()

/** Drops entries whose key is missing or not a string; non-string values become null. */
private fun pairs(flat: Array<String?>): Map<String, String?> {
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
