package com.github.damontecres.wholphin.services

// ChiliFin's own file, not from Wholphin.
// Maps Wholphin's per-account preferences and Jellyfin SDK streams onto the shared track rules
// (app.chilifin.player.TrackPolicy), so Android, desktop and web choose tracks the same way.
// StreamChoiceService keeps the higher priorities: a manual choice for the item, then the series
// or season choice. This adapter only covers the account and server profile fallback.

import app.chilifin.player.TrackFacts
import app.chilifin.player.TrackWishes
import com.github.damontecres.wholphin.preferences.SubtitleModePreference
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.preferences.UserProfileSettings
import com.github.damontecres.wholphin.ui.chili.AudioFallbackLanguage
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.SubtitlePlaybackMode
import org.jellyfin.sdk.model.api.UserConfiguration

internal object TrackPolicyAdapter {
    /**
     * The facts the shared rules use. SDK 1.7 has no original-language flag, so it stays unknown
     * and "original" falls back to the file's default track. Signs detection reads the file's
     * title first and the server's display title otherwise, as Wholphin did.
     */
    fun facts(stream: MediaStream): TrackFacts =
        TrackFacts(
            index = stream.index,
            language = stream.language,
            title = stream.title ?: stream.displayTitle,
            isDefault = stream.isDefault,
            isForced = stream.isForced,
            isExternal = stream.isExternal,
            isOriginal = null,
            isHearingImpaired = stream.isHearingImpaired,
            channels = stream.channels,
        )

    /**
     * The account wishes in wire format. [prefs] already contain the account's synced language
     * choices on top of this device's (UserPreferencesService). Without per-account preferences
     * Wholphin used no language and the "default" mode; that stays.
     */
    fun wishes(
        prefs: UserPreferences,
        userConfig: UserConfiguration?,
    ): TrackWishes {
        val local = prefs.userPreferences
        return TrackWishes(
            audio = local?.let { wireLanguage(it.preferredAudioLanguage) } ?: "any",
            subtitle = local?.let { wireLanguage(it.preferredSubtitleLanguage) } ?: "any",
            subtitles = local?.let { wireMode(it.subtitleMode) } ?: "default",
            profileAudio = userConfig?.audioLanguagePreference,
            profileSubtitle = userConfig?.subtitleLanguagePreference,
            profileMode = userConfig?.subtitleMode?.let(::wireMode),
            // Only in the account profile, see AudioFallbackLanguage.
            audioFallback = AudioFallbackLanguage.wire(prefs.playbackProfile),
        )
    }

    private fun wireLanguage(stored: String): String =
        when (stored) {
            UserProfileSettings.USE_USER_PROFILE -> ""
            UserProfileSettings.PREFER_ANY_LANGUAGE -> "any"
            UserProfileSettings.PREFER_ORIGINAL_LANGUAGE -> "original"
            else -> stored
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

    private fun wireMode(mode: SubtitlePlaybackMode): String =
        when (mode) {
            SubtitlePlaybackMode.DEFAULT -> "default"
            SubtitlePlaybackMode.SMART -> "smart"
            SubtitlePlaybackMode.ONLY_FORCED -> "forced"
            SubtitlePlaybackMode.ALWAYS -> "always"
            SubtitlePlaybackMode.NONE -> "off"
        }
}
