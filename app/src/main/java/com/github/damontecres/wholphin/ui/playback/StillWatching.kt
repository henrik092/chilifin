package com.github.damontecres.wholphin.ui.playback

import app.chilifin.player.PlayerPolicy
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.preferences.AppChoicePreference
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.PlaybackPreferences
import com.github.damontecres.wholphin.preferences.updatePlaybackPreferences

/**
 * ChiliFin: ask "Still watching?" instead of starting the next episode after a number of
 * episodes in a row without a key press (Henrik, 2026-12-10).
 *
 * Wholphin only has "Pass out protection", a time since the last key press (default 2 hours).
 * That limit stays and applies too; whichever is reached first stops auto play. The idea and the
 * choices (2, 3 or 5 episodes) come from Jellyfin for Android TV (GPL-2.0,
 * `StillWatchingBehavior` and `InteractionTrackerViewModel`); no code was taken over.
 */
object StillWatching {
    /** Choices of [Preference] in the order of its display values; 0 = off. Shared with all players. */
    val EPISODE_OPTIONS: List<Int> = PlayerPolicy.choices("still")
    val DEFAULT_EPISODES = PlayerPolicy.defaults.getValue("still").toInt()

    /** Stored for "off", because 0 means "not set yet" (= [DEFAULT_EPISODES]) */
    private const val STORED_OFF = -1

    /** The stored proto value for a limit of [episodes], 0 = off */
    fun stored(episodes: Int): Int = if (episodes > 0) episodes else STORED_OFF

    /** What to do when the next episode is up */
    enum class NextUpStart(val wire: String) {
        /** Count down and start it */
        AUTO_PLAY("auto"),

        /** A limit was reached: ask "Still watching?" and start nothing on its own */
        ASK("ask"),

        /** Auto play is turned off: show the next episode, start nothing (Wholphin's behavior) */
        MANUAL("manual"),
    }

    /** Episodes in a row without a key press before asking, 0 = off */
    fun episodes(prefs: PlaybackPreferences): Int =
        when (val stored = prefs.stillWatchingEpisodes) {
            0 -> DEFAULT_EPISODES
            else -> stored.coerceAtLeast(0)
        }

    /**
     * The rule. [autoStartedSinceInteraction] counts the episodes that started on their own
     * since the last key press; together with the current one these are the episodes in a row
     * without a key press. With a limit of 2: episode 1 ends, episode 2 starts on its own,
     * episode 2 ends, "Still watching?" appears.
     */
    fun nextUpStart(
        autoPlayNext: Boolean,
        passOutProtectionMs: Long,
        sinceInteractionMs: Long,
        episodeLimit: Int,
        autoStartedSinceInteraction: Int,
    ): NextUpStart {
        // The episode rule is shared with the other players; pass out protection is Android's own.
        val tooLong = passOutProtectionMs > 0 && sinceInteractionMs >= passOutProtectionMs
        return when (
            PlayerPolicy.nextMode(
                autoplay = autoPlayNext,
                still = episodeLimit,
                unattended = autoStartedSinceInteraction + 1,
                timedOut = tooLong,
            )
        ) {
            "manual" -> NextUpStart.MANUAL
            "ask" -> NextUpStart.ASK
            else -> NextUpStart.AUTO_PLAY
        }
    }

    val Preference =
        AppChoicePreference<AppPreferences, Int>(
            title = R.string.still_watching_setting,
            defaultValue = DEFAULT_EPISODES,
            getter = { episodes(it.playbackPreferences) },
            setter = { prefs, value ->
                prefs.updatePlaybackPreferences {
                    stillWatchingEpisodes = stored(value)
                }
            },
            displayValues = R.array.still_watching_options,
            indexToValue = { EPISODE_OPTIONS.getOrElse(it) { DEFAULT_EPISODES } },
            valueToIndex = { value ->
                EPISODE_OPTIONS.indexOf(value).takeIf { it >= 0 }
                    ?: EPISODE_OPTIONS.indexOf(DEFAULT_EPISODES)
            },
        )
}
