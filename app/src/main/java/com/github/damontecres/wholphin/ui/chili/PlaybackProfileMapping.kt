package com.github.damontecres.wholphin.ui.chili

// ChiliFin's own file, not from Wholphin.
// Maps the account-wide playback profile (wire format of app.chilifin.player.PlayerPolicy) onto
// Wholphin's per-device preferences and back. The profile is sparse: only fields the user chose
// explicitly on some device are present, everything else keeps the device setting. Applying the
// profile never writes anything; callers use the result for reading only.

import app.chilifin.player.NextUpTiming
import app.chilifin.player.PlayerPolicy
import com.github.damontecres.wholphin.data.model.JellyfinUserPreferences
import com.github.damontecres.wholphin.preferences.AppPreference
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.ShowNextUpWhen
import com.github.damontecres.wholphin.preferences.SkipSegmentBehavior
import com.github.damontecres.wholphin.preferences.SubtitleModePreference
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.preferences.UserProfileSettings
import com.github.damontecres.wholphin.preferences.manualSkip
import com.github.damontecres.wholphin.preferences.updatePlaybackPreferences
import com.github.damontecres.wholphin.ui.playback.ResumeSkipBack
import com.github.damontecres.wholphin.ui.playback.SegmentButtonTimeout
import com.github.damontecres.wholphin.ui.playback.StillWatching
import kotlin.time.Duration.Companion.milliseconds

object PlaybackProfileMapping {
    const val BACK = "back"
    const val FORWARD = "forward"
    const val RESUME = "resumeBack"
    const val PAUSE = "minPause"
    const val AUTOPLAY = "autoplay"
    const val STILL = "still"
    const val DELAY = "delay"
    const val NEXT_WHEN = NextUpTiming.KEY
    const val INTRO = "intro"
    const val SKIP = "skip"
    const val OUTRO = "outro"
    const val RECAP = "recap"
    const val PREVIEW = "preview"
    const val COMMERCIAL = "commercial"
    const val AUDIO = "audio"
    const val SUBTITLE = "subtitle"
    const val SUBTITLES = "subtitles"
    const val SHORTCUTS = "shortcuts"

    /** Fields stored in Wholphin's device preferences (DataStore proto) */
    val deviceKeys = listOf(BACK, FORWARD, RESUME, PAUSE, AUTOPLAY, STILL, DELAY, NEXT_WHEN, INTRO, SKIP, OUTRO, RECAP, PREVIEW, COMMERCIAL)

    /** Fields stored in Wholphin's per-user app preferences on this device (Room) */
    val languageKeys = listOf(AUDIO, SUBTITLE, SUBTITLES)

    /** Which profile field each settings row edits. Identity, the definitions are singletons. */
    private val prefKeys: List<Pair<AppPreference<AppPreferences, *>, String>> by lazy {
        listOf(
            AppPreference.SkipBack to BACK,
            AppPreference.SkipForward to FORWARD,
            AppPreference.SkipBackOnResume to RESUME,
            ResumeSkipBack.MinPausePreference to PAUSE,
            AppPreference.AutoPlayNextUp to AUTOPLAY,
            StillWatching.Preference to STILL,
            AppPreference.AutoPlayNextDelay to DELAY,
            AppPreference.ShowNextUpTiming to NEXT_WHEN,
            SegmentButtonTimeout.Preference to INTRO,
            AppPreference.SkipIntros to SKIP,
            AppPreference.SkipOutros to OUTRO,
            AppPreference.SkipRecaps to RECAP,
            AppPreference.SkipPreviews to PREVIEW,
            AppPreference.SkipCommercials to COMMERCIAL,
        )
    }

    /** The profile field of a settings row, or null if the row stays a device setting */
    fun keyOf(pref: AppPreference<*, *>): String? = prefKeys.firstOrNull { it.first === pref }?.second

    // ------------------------------------------------------------------ device preferences

    /** The value the player uses today for [key], in wire format, or null for other keys */
    fun read(
        prefs: AppPreferences,
        key: String,
    ): String? {
        val p = prefs.playbackPreferences
        return when (key) {
            BACK -> p.skipBackMs.milliseconds.manualSkip().inWholeSeconds.toString()
            FORWARD -> p.skipForwardMs.milliseconds.manualSkip().inWholeSeconds.toString()
            RESUME -> p.skipBackOnResumeSeconds.milliseconds.inWholeSeconds.toString()
            PAUSE -> p.skipBackOnResumeMinPauseMs.milliseconds.inWholeSeconds.toString()
            AUTOPLAY -> p.autoPlayNext.toString()
            STILL -> StillWatching.episodes(p).toString()
            DELAY -> p.autoPlayNextDelaySeconds.toString()
            NEXT_WHEN -> nextWhen(p.showNextUpWhen)
            INTRO -> SegmentButtonTimeout.seconds(p).toString()
            SKIP -> segment(p.skipIntros)
            OUTRO -> segment(p.skipOutros)
            RECAP -> segment(p.skipRecaps)
            PREVIEW -> segment(p.skipPreviews)
            COMMERCIAL -> segment(p.skipCommercials)
            else -> null
        }
    }

    /** Device preferences with the account's explicit choices on top. Invalid values are ignored. */
    fun apply(
        prefs: AppPreferences,
        values: Map<String, String>,
    ): AppPreferences {
        val usable = values.filter { (key, value) -> key in deviceKeys && PlayerPolicy.valid(key, value) }
        if (usable.isEmpty()) return prefs
        return prefs.updatePlaybackPreferences {
            for ((key, value) in usable) {
                when (key) {
                    BACK -> value.toLongOrNull()?.let { skipBackMs = it * 1000 }
                    FORWARD -> value.toLongOrNull()?.let { skipForwardMs = it * 1000 }
                    RESUME -> skipBackOnResumeSeconds = value.toLong() * 1000
                    PAUSE -> skipBackOnResumeMinPauseMs = value.toLong() * 1000
                    AUTOPLAY -> autoPlayNext = value == "true"
                    STILL -> value.toIntOrNull()?.let { stillWatchingEpisodes = StillWatching.stored(it) }
                    DELAY -> value.toLongOrNull()?.let { autoPlayNextDelaySeconds = it }
                    NEXT_WHEN -> deviceNextWhen(value)?.let { showNextUpWhen = it }
                    INTRO -> value.toLongOrNull()?.let { skipSegmentButtonSeconds = it }
                    SKIP -> behavior(value)?.let { skipIntros = it }
                    OUTRO -> behavior(value)?.let { skipOutros = it }
                    RECAP -> behavior(value)?.let { skipRecaps = it }
                    PREVIEW -> behavior(value)?.let { skipPreviews = it }
                    COMMERCIAL -> behavior(value)?.let { skipCommercials = it }
                }
            }
        }
    }

    /**
     * The profile change for an explicit edit of [pref], read from [after] (the shown preferences
     * with the edit applied). Null if [pref] is not part of the profile. The field is sent even if
     * the value did not change, an explicit choice of the current value is still a choice.
     */
    fun changes(
        pref: AppPreference<*, *>,
        after: AppPreferences,
    ): Map<String, String>? {
        val key = keyOf(pref) ?: return null
        val value = read(after, key)?.takeIf { PlayerPolicy.valid(key, it) } ?: return emptyMap()
        return mapOf(key to value)
    }

    /** Wholphin's "Show next up" in wire format ([NextUpTiming]), null for an unknown stored value */
    fun nextWhen(value: ShowNextUpWhen): String? =
        when (value) {
            ShowNextUpWhen.END_OF_PLAYBACK -> NextUpTiming.END
            ShowNextUpWhen.DURING_CREDITS -> NextUpTiming.CREDITS
            ShowNextUpWhen.NEXT_UP_NEVER -> NextUpTiming.NEVER
            ShowNextUpWhen.UNRECOGNIZED -> null
        }

    fun defaultNextWhen(): ShowNextUpWhen = checkNotNull(deviceNextWhen(PlayerPolicy.defaults.getValue(NEXT_WHEN)))

    fun defaultSegment(key: String): SkipSegmentBehavior = checkNotNull(behavior(PlayerPolicy.defaults.getValue(key)))

    private fun deviceNextWhen(value: String): ShowNextUpWhen? =
        when (value) {
            NextUpTiming.END -> ShowNextUpWhen.END_OF_PLAYBACK
            NextUpTiming.CREDITS -> ShowNextUpWhen.DURING_CREDITS
            NextUpTiming.NEVER -> ShowNextUpWhen.NEXT_UP_NEVER
            else -> null
        }

    private fun segment(behavior: SkipSegmentBehavior): String? =
        when (behavior) {
            SkipSegmentBehavior.ASK_TO_SKIP -> "ask"
            SkipSegmentBehavior.AUTO_SKIP -> "auto"
            SkipSegmentBehavior.IGNORE -> "off"
            SkipSegmentBehavior.UNRECOGNIZED -> null
        }

    private fun behavior(value: String): SkipSegmentBehavior? =
        when (value) {
            "ask" -> SkipSegmentBehavior.ASK_TO_SKIP
            "auto" -> SkipSegmentBehavior.AUTO_SKIP
            "off" -> SkipSegmentBehavior.IGNORE
            else -> null
        }

    // ------------------------------------------------------------------ languages

    /** The language setting in wire format, or null for other keys */
    fun read(
        prefs: JellyfinUserPreferences,
        key: String,
    ): String? =
        when (key) {
            AUDIO -> wireLanguage(prefs.preferredAudioLanguage)
            SUBTITLE -> wireLanguage(prefs.preferredSubtitleLanguage)
            SUBTITLES -> wireMode(prefs.subtitleMode)
            else -> null
        }

    /** Per-user preferences with the account's explicit language choices on top */
    fun apply(
        prefs: JellyfinUserPreferences,
        values: Map<String, String>,
    ): JellyfinUserPreferences {
        var result = prefs
        values[AUDIO]?.takeIf { PlayerPolicy.valid(AUDIO, it) }?.let {
            result = result.copy(preferredAudioLanguage = deviceLanguage(it))
        }
        values[SUBTITLE]?.takeIf { PlayerPolicy.valid(SUBTITLE, it) }?.let {
            result = result.copy(preferredSubtitleLanguage = deviceLanguage(it))
        }
        values[SUBTITLES]?.takeIf { PlayerPolicy.valid(SUBTITLES, it) }?.let { mode ->
            deviceMode(mode)?.let { result = result.copy(subtitleMode = it) }
        }
        return result
    }

    /**
     * The profile changes between two per-user preference states. [field] is the field the user
     * just chose explicitly, it is sent even when the value did not change.
     */
    fun changes(
        before: JellyfinUserPreferences,
        after: JellyfinUserPreferences,
        field: String? = null,
    ): Map<String, String> =
        languageKeys
            .mapNotNull { key ->
                val value = read(after, key) ?: return@mapNotNull null
                if ((key == field || value != read(before, key)) && PlayerPolicy.valid(key, value)) key to value else null
            }.toMap()

    /** Wire language to Wholphin's stored value. Jellyfin tags streams with ISO 639-2/B (ger). */
    fun deviceLanguage(value: String): String =
        when (value) {
            "" -> UserProfileSettings.USE_USER_PROFILE
            "any" -> UserProfileSettings.PREFER_ANY_LANGUAGE
            "original" -> UserProfileSettings.PREFER_ORIGINAL_LANGUAGE
            else -> PlayerPolicy.bibliographic(value)
        }

    /** Wholphin's stored language to wire format: canonical ISO 639-1 where one exists */
    fun wireLanguage(stored: String): String =
        when (stored) {
            UserProfileSettings.USE_USER_PROFILE -> ""
            UserProfileSettings.PREFER_ANY_LANGUAGE -> "any"
            UserProfileSettings.PREFER_ORIGINAL_LANGUAGE -> "original"
            else -> PlayerPolicy.language(stored)
        }

    private fun wireMode(mode: SubtitleModePreference): String =
        when (mode) {
            SubtitleModePreference.USE_USER_PROFILE -> "auto"
            SubtitleModePreference.DEFAULT -> "default"
            SubtitleModePreference.SMART -> "smart"
            SubtitleModePreference.ONLY_FORCED -> "forced"
            SubtitleModePreference.ALWAYS -> "always"
            SubtitleModePreference.NONE -> "off"
        }

    private fun deviceMode(value: String): SubtitleModePreference? = SubtitleModePreference.entries.firstOrNull { wireMode(it) == value }
}

/**
 * ChiliFin: the preferences the player uses, device settings with the account's explicit
 * playback choices on top. Use this only for reading; never write the result back.
 */
fun UserPreferences.forPlayback(): UserPreferences =
    if (playbackProfile.isEmpty()) this else copy(appPreferences = PlaybackProfileMapping.apply(appPreferences, playbackProfile))
