package app.chilifin.shared.playback

import app.chilifin.shared.auth.ProfileLanguages
import app.chilifin.player.NextUpTiming
import app.chilifin.player.PlayerPolicy
import app.chilifin.shared.store.PlaybackSettings

/**
 * The account player settings the player works with: synced overrides first, then this
 * device's earlier choices, then [PlayerPolicy.defaults]. Every layer is validated per field, so
 * one bad value never hides the others. Built fresh from the current values; never uploaded.
 */
data class PlayerPrefs(
    val back: Int,
    val forward: Int,
    val resumeBack: Int,
    val minPause: Int,
    val autoplay: Boolean,
    val still: Int,
    val delay: Int,
    val intro: Int,
    /** Mode per segment key ([SEGMENT_KEYS]): [ASK], [AUTO] or [OFF]. */
    val segmentModes: Map<String, String>,
    val audio: String,
    val subtitle: String,
    val subtitles: String,
    val shortcuts: String,
    /** When the next title is offered: [NextUpTiming.END], [NextUpTiming.CREDITS] or [NextUpTiming.NEVER]. */
    val nextWhen: String = NextUpTiming.END,
    val profileLanguages: ProfileLanguages = ProfileLanguages(),
    /** "" (none) or the second audio language, for files that lack [audio]. */
    val audioFallback: String = "",
) {
    /** The mode for a Jellyfin segment type name such as "Intro" or "OUTRO"; unknown types are ignored. */
    fun modeFor(segmentType: String): String =
        PlayerPolicy.segmentKey(segmentType)?.let { segmentModes[it] } ?: OFF

    /** The letter bound to [action] ("toggle", "back", ...), or null if the action is unknown. */
    fun letterFor(action: String): Char? =
        PlayerPolicy.shortcutActions.indexOf(action).takeIf { it >= 0 }?.let { shortcuts.getOrNull(it) }

    companion object {
        const val ASK = "ask"
        const val AUTO = "auto"
        const val OFF = "off"

        /** Segment keys in the order the settings page lists them. */
        val SEGMENT_KEYS = listOf("skip", "outro", "recap", "preview", "commercial")

        /** All fields that live in the account profile. */
        val SYNC_KEYS = PlayerPolicy.defaults.keys

        /** The value that applies for [key] without any synced or device choice. */
        fun default(key: String): String = PlayerPolicy.defaults.getValue(key)

        /**
         * Merges [overrides] (synced, explicit account choices) over [fallback] (this device's
         * earlier choices) over the defaults. Invalid values are skipped field by field.
         */
        fun effective(overrides: Map<String, String>, fallback: Map<String, String> = emptyMap()): PlayerPrefs {
            fun value(key: String): String =
                overrides[key]?.takeIf { PlayerPolicy.valid(key, it) }
                    ?: fallback[key]?.takeIf { PlayerPolicy.valid(key, it) }
                    ?: default(key)
            fun int(key: String) = value(key).toInt()
            return PlayerPrefs(
                back = int("back"),
                forward = int("forward"),
                resumeBack = int("resumeBack"),
                minPause = int("minPause"),
                autoplay = value("autoplay") == "true",
                still = int("still"),
                delay = int("delay"),
                intro = int("intro"),
                segmentModes = SEGMENT_KEYS.associateWith(::value),
                audio = value("audio"),
                subtitle = value("subtitle"),
                subtitles = value("subtitles"),
                shortcuts = value("shortcuts"),
                nextWhen = value(NextUpTiming.KEY),
                audioFallback = value("audioFallback"),
            )
        }
    }
}

/**
 * This device's choices from before account sync, as fallback values. They stay in effect for
 * every account on this device until that account makes its own explicit choice, and they are
 * never uploaded by themselves.
 */
fun PlaybackSettings.syncFallback(): Map<String, String> {
    val n = normalized()
    return mapOf(
        "back" to n.skipBackSeconds.toString(),
        "forward" to n.skipForwardSeconds.toString(),
        "autoplay" to n.autoPlayNext.toString(),
        "still" to n.stillWatchingEpisodes.toString(),
        "intro" to n.skipButtonSeconds.toString(),
    )
}
