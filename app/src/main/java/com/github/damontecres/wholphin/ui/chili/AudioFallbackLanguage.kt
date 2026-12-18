package com.github.damontecres.wholphin.ui.chili

// ChiliFin's own file, not from Wholphin.
// The account's second audio language (PlayerPolicy field "audioFallback"): the players use it for
// files that lack the preferred audio language. It exists only in the account profile, so Room
// and Wholphin's per-user preferences stay as they are. The picker reuses Wholphin's language
// list types; "none" is a language entry with an empty code.

import app.chilifin.player.PlayerPolicy
import app.chilifin.player.TrackPolicy
import com.github.damontecres.wholphin.ui.preferences.user.PreferredLanguage
import com.github.damontecres.wholphin.ui.preferences.user.PreferredLanguageType

object AudioFallbackLanguage {
    const val KEY = "audioFallback"

    /** The valid wire value in [profile], "" for none. */
    fun wire(profile: Map<String, String>): String = profile[KEY]?.takeIf { PlayerPolicy.valid(KEY, it) }.orEmpty()

    /** Only a language can be missing from a file; the other audio choices are their own fallback. */
    fun applies(
        profile: PlaybackProfile,
        audio: PreferredLanguage,
    ): Boolean = profile.active && audio.selected is PreferredLanguageType.Language

    /**
     * The picker state. [audio] is the state of the preferred audio language picker, which has the
     * server's language list; [none] is the label of the "none" entry.
     */
    fun choice(
        audio: PreferredLanguage,
        profile: Map<String, String>,
        none: String,
    ): PreferredLanguage {
        val empty = PreferredLanguageType.Language("", none)
        val languages = audio.options.filterIsInstance<PreferredLanguageType.Language>()
        val wire = wire(profile)
        val selected =
            when {
                wire.isEmpty() -> empty
                // A code the server does not list (set on another device) is shown as it is.
                else -> languages.firstOrNull { TrackPolicy.sameLanguage(it.iso, wire) } ?: PreferredLanguageType.Language(wire, wire)
            }
        return PreferredLanguage(selected, listOf(empty, PreferredLanguageType.Divider) + languages)
    }

    /** The profile change for a clicked entry, null for entries that are no choice. */
    fun change(option: PreferredLanguageType): Map<String, String>? {
        val iso = (option as? PreferredLanguageType.Language)?.iso ?: return null
        val wire = if (iso.isEmpty()) "" else PlayerPolicy.language(iso)
        return mapOf(KEY to wire).takeIf { PlayerPolicy.valid(KEY, wire) }
    }
}
