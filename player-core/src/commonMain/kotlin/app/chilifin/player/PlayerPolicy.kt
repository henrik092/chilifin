package app.chilifin.player

/**
 * Rules shared by native players and the web bundle. The strings are the account wire format.
 * An absent field means "keep the local preference", even when the default happens to match.
 */
object PlayerPolicy {
    const val DOUBLE_CLICK_MS = 500
    const val DEFAULT_SHORTCUTS = "kjlmfsnp"

    // A stored shortcut string is positional. Keep this order stable across versions.
    val shortcutActions = listOf("toggle", "back", "forward", "mute", "fullscreen", "skip", "next", "previous")
    val defaults = mapOf(
        "back" to "10", "forward" to "30", "autoplay" to "true", "still" to "3",
        NextUpTiming.KEY to NextUpTiming.END,
        "resumeBack" to "0", "minPause" to "0",
        "delay" to "10", "intro" to "5", "skip" to "ask", "outro" to "ask",
        "recap" to "ask", "preview" to "off", "commercial" to "ask",
        "audio" to "", "subtitle" to "", "subtitles" to "auto", "shortcuts" to DEFAULT_SHORTCUTS,
        // Second audio language, used when "audio" names a language this file does not have.
        "audioFallback" to "",
    )

    private val jumps = (5..60 step 5).toList()
    private val resumeJumps = (0..10).toList()
    private val pauses = listOf(0, 5, 10, 30, 60, 300)
    private val delays = (0..60 step 5).toList()
    private val episodeLimits = listOf(0, 2, 3, 5)
    private val buttonTimes = (3..15).toList()
    private val subtitleModes = setOf("auto", "default", "smart", "off", "forced", "always")

    fun choices(key: String): List<Int> = when (key) {
        "back", "forward" -> jumps
        "resumeBack" -> resumeJumps
        "minPause" -> pauses
        "still" -> episodeLimits
        "delay" -> delays
        "intro" -> buttonTimes
        else -> emptyList()
    }

    /** Reject unknown wire values instead of coercing a future client's choices and writing them back. */
    fun valid(key: String, value: String): Boolean = when (key) {
        "back", "forward", "resumeBack", "minPause", "still", "delay", "intro" ->
            value.length in 1..3 && choices(key).any { it.toString() == value }
        "autoplay" -> value == "true" || value == "false"
        NextUpTiming.KEY -> value in NextUpTiming.choices
        "skip", "outro", "recap", "preview", "commercial" -> value == "ask" || value == "auto" || value == "off"
        "audio", "subtitle" -> value.isEmpty() || value == "any" || (key == "audio" && value == "original") ||
            languageCode(value)
        // "" = none. A keyword is no language: "any" and "original" already are their own fallback.
        "audioFallback" -> value.isEmpty() || (languageCode(value) && value != "any")
        "subtitles" -> value in subtitleModes
        "shortcuts" -> value.length == shortcutActions.size && value.all { it in 'a'..'z' } &&
            value.toSet().size == value.length
        else -> false
    }

    private fun languageCode(value: String) = value.length in 2..3 && value.all { it in 'a'..'z' }

    /** Change one binding atomically. Swap two letters if the requested one was already in use. */
    fun rebind(shortcuts: String, action: String, letter: String): String {
        val original = shortcuts.takeIf { valid("shortcuts", it) } ?: DEFAULT_SHORTCUTS
        val index = shortcutActions.indexOf(action)
        val key = letter.lowercase().singleOrNull() ?: return original
        if (index < 0 || key !in 'a'..'z') return original
        val oldIndex = original.indexOf(key)
        return original.toCharArray().apply {
            if (oldIndex >= 0) this[oldIndex] = original[index]
            this[index] = key
        }.concatToString()
    }

    /** Call after focused native controls have had their turn. Host shortcuts must pass through. */
    fun keyAction(
        key: String,
        shortcuts: String,
        repeat: Boolean = false,
        modified: Boolean = false,
        editing: Boolean = false,
    ): String? {
        if (editing || modified) return null
        val action = when (key) {
            " ", "MediaPlayPause" -> "toggle"
            "ArrowLeft", "MediaRewind" -> "back"
            "ArrowRight", "MediaFastForward" -> "forward"
            "ArrowUp" -> "louder"
            "ArrowDown" -> "quieter"
            "Escape", "Backspace" -> "exit"
            "MediaTrackNext" -> "next"
            "MediaTrackPrevious" -> "previous"
            "PageDown" -> "nextChapter"
            "PageUp" -> "previousChapter"
            else -> {
                if (key.length != 1) return null
                val letters = shortcuts.takeIf { valid("shortcuts", it) } ?: DEFAULT_SHORTCUTS
                shortcutActions.getOrNull(letters.indexOf(key[0].lowercaseChar())) ?: return null
            }
        }
        // Holding a seek or volume key repeats. Never turn one press into multiple toggles or skips.
        return if (!repeat || action == "back" || action == "forward" || action == "louder" || action == "quieter") action else null
    }

    fun nextMode(autoplay: Boolean, still: Int, unattended: Int, timedOut: Boolean = false): String = when {
        !autoplay -> "manual"
        timedOut || (still > 0 && unattended >= still) -> "ask"
        else -> "auto"
    }

    /** A released first click may still become a double-click. A cancelled gesture stays cancelled. */
    fun mouseAction(clicks: Int, pending: Boolean): String? = when {
        clicks == 1 -> "wait"
        clicks == 2 && pending -> "fullscreen"
        else -> null
    }

    fun exitTarget(panel: Boolean, fullscreen: Boolean): String = when {
        panel -> "panel"
        fullscreen -> "fullscreen"
        else -> "player"
    }

    fun segmentKey(type: String): String? = when (val name = type.lowercase()) {
        "intro" -> "skip"
        "outro", "recap", "preview", "commercial" -> name
        else -> null
    }

    val languageCodes: Set<String> get() = Languages.toLong.keys

    /** Use the same language identity for ISO 639-1, 639-2/B, 639-2/T and regional tags. */
    fun language(code: String): String {
        val name = code.trim().lowercase().substringBefore('-').substringBefore('_')
        return Languages.toShort[name] ?: name
    }

    fun iso3(code: String): String = language(code).let { Languages.toLong[it] ?: it }

    /** Jellyfin cultures and subtitle providers use ISO 639-2/B, e.g. ger instead of deu. */
    fun bibliographic(code: String): String = language(code).let { Languages.toBibliographic[it] ?: it }

    /** Subtitle providers accept a single language, never a playback mode or an unknown language tag. */
    fun subtitleSearchCode(code: String?): String? {
        val c = code?.trim()?.lowercase() ?: return null
        if (c.length !in 2..3 || c.any { it !in 'a'..'z' } || c in listOf("und", "mul", "zxx", "any", "off")) return null
        return bibliographic(c).takeIf { it.length == 3 }
    }
}
