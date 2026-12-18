package com.github.damontecres.wholphin.ui.chili

import app.chilifin.player.PlayerPolicy
import com.github.damontecres.wholphin.data.model.JellyfinUserPreferences
import com.github.damontecres.wholphin.preferences.AppPreference
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.AppPreferencesSerializer
import com.github.damontecres.wholphin.preferences.ShowNextUpWhen
import com.github.damontecres.wholphin.preferences.SkipSegmentBehavior
import com.github.damontecres.wholphin.preferences.SubtitleModePreference
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.preferences.UserProfileSettings
import com.github.damontecres.wholphin.preferences.updatePlaybackPreferences
import com.github.damontecres.wholphin.ui.playback.SegmentButtonTimeout
import com.github.damontecres.wholphin.ui.playback.StillWatching
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackProfileMappingTest {
    // A device with its own choices, some of them different from the account defaults.
    private val device =
        AppPreferences.getDefaultInstance().updatePlaybackPreferences {
            skipBackMs = 15_000
            skipForwardMs = 30_000
            autoPlayNext = true
            autoPlayNextDelaySeconds = 15
            skipBackOnResumeSeconds = 3_000
            skipIntros = SkipSegmentBehavior.AUTO_SKIP
            skipPreviews = SkipSegmentBehavior.IGNORE
        }

    @Test
    fun `missing fields keep the device setting`() {
        assertSame(device, PlaybackProfileMapping.apply(device, emptyMap()))
        val shown = PlaybackProfileMapping.apply(device, mapOf("back" to "20", "skip" to "ask"))
        assertEquals(20_000, shown.playbackPreferences.skipBackMs)
        assertEquals(SkipSegmentBehavior.ASK_TO_SKIP, shown.playbackPreferences.skipIntros)
        // Not in the profile: the device's own values, including its delay of 15 (account default 10)
        assertEquals(30_000, shown.playbackPreferences.skipForwardMs)
        assertEquals(15, shown.playbackPreferences.autoPlayNextDelaySeconds)
        assertEquals(3_000, shown.playbackPreferences.skipBackOnResumeSeconds)
        assertEquals(SkipSegmentBehavior.IGNORE, shown.playbackPreferences.skipPreviews)
        // Applying never changes the device object
        assertEquals(15_000, device.playbackPreferences.skipBackMs)
    }

    @Test
    fun `every account field round-trips through the device preferences`() {
        val profile =
            mapOf(
                "resumeBack" to "7", "minPause" to "300",
                "back" to "25", "forward" to "60", "autoplay" to "false", "still" to "0", "delay" to "0",
                "intro" to "12", "skip" to "off", "outro" to "auto", "recap" to "ask", "preview" to "auto",
                "commercial" to "off", "nextWhen" to "credits",
            )
        assertEquals(PlaybackProfileMapping.deviceKeys.toSet(), profile.keys)
        val shown = PlaybackProfileMapping.apply(device, profile)
        for ((key, value) in profile) assertEquals(key, value, PlaybackProfileMapping.read(shown, key))
        // "Still watching" off is stored as -1, because 0 means "not set" (= 3)
        assertEquals(-1, shown.playbackPreferences.stillWatchingEpisodes)
        assertEquals(0, StillWatching.episodes(shown.playbackPreferences))
        assertEquals(12, SegmentButtonTimeout.seconds(shown.playbackPreferences))
    }

    @Test
    fun `invalid or unknown values are ignored instead of coerced`() {
        val shown =
            PlaybackProfileMapping.apply(
                device,
                mapOf("back" to "7", "forward" to "65", "autoplay" to "yes", "still" to "4", "skip" to "later", "theme" to "RED"),
            )
        assertEquals(device, shown)
    }

    @Test
    fun `an edit of an account field becomes an explicit change, also when unchanged`() {
        val after = AppPreference.SkipBack.setter(device, 20)
        assertEquals(mapOf("back" to "20"), PlaybackProfileMapping.changes(AppPreference.SkipBack, after))
        // Choosing the value that is already shown is still an explicit choice for the account
        assertEquals(mapOf("forward" to "30"), PlaybackProfileMapping.changes(AppPreference.SkipForward, device))
        val off = StillWatching.Preference.setter(device, 0)
        assertEquals(mapOf("still" to "0"), PlaybackProfileMapping.changes(StillWatching.Preference, off))
        val intro = AppPreference.SkipIntros.setter(device, SkipSegmentBehavior.IGNORE)
        assertEquals(mapOf("skip" to "off"), PlaybackProfileMapping.changes(AppPreference.SkipIntros, intro))
        // Device-only settings stay on the device
        assertNull(PlaybackProfileMapping.changes(AppPreference.PlaybackDebugInfo, device))
        assertNull(PlaybackProfileMapping.changes(AppPreference.PassOutProtection, device))
        // "Show next up" is an account field since 2026-12-13 ("nextWhen", see NextUpTiming)
        val never = AppPreference.ShowNextUpTiming.setter(device, ShowNextUpWhen.NEXT_UP_NEVER)
        assertEquals(mapOf("nextWhen" to "never"), PlaybackProfileMapping.changes(AppPreference.ShowNextUpTiming, never))
        assertEquals(mapOf("nextWhen" to "end"), PlaybackProfileMapping.changes(AppPreference.ShowNextUpTiming, device))
    }

    @Test
    fun `show next up maps one to one onto nextWhen`() {
        val pairs =
            mapOf(
                ShowNextUpWhen.END_OF_PLAYBACK to "end",
                ShowNextUpWhen.DURING_CREDITS to "credits",
                ShowNextUpWhen.NEXT_UP_NEVER to "never",
            )
        for ((stored, wire) in pairs) {
            assertEquals(wire, PlaybackProfileMapping.nextWhen(stored))
            val shown = PlaybackProfileMapping.apply(device, mapOf("nextWhen" to wire))
            assertEquals(stored, shown.playbackPreferences.showNextUpWhen)
        }
        assertNull(PlaybackProfileMapping.nextWhen(ShowNextUpWhen.UNRECOGNIZED))
        // Unknown wire values from a future client keep the device setting
        assertSame(device, PlaybackProfileMapping.apply(device, mapOf("nextWhen" to "outro")))
    }

    @Test
    fun `settings rows route account fields to the profile and the rest to the device`() {
        val selected = mutableListOf<Map<String, String>>()
        var deviceWrites = 0
        val device: ((AppPreferences) -> AppPreferences) -> Unit = { deviceWrites++ }
        val profile = PlaybackProfile(active = true, onSelect = { selected += it })
        profile.editor(AppPreference.AutoPlayNextDelay, this.device, device)({ AppPreference.AutoPlayNextDelay.setter(it, 30) })
        profile.editor(AppPreference.SkipBackOnResume, this.device, device)({ AppPreference.SkipBackOnResume.setter(it, 5) })
        profile.editor(AppPreference.PlaybackDebugInfo, this.device, device)({ AppPreference.PlaybackDebugInfo.setter(it, true) })
        assertEquals(listOf(mapOf("delay" to "30"), mapOf("resumeBack" to "5")), selected)
        assertEquals(1, deviceWrites)
        // Without a signed-in account everything stays a device setting, as before
        PlaybackProfile().editor(AppPreference.AutoPlayNextDelay, this.device, device)({ AppPreference.AutoPlayNextDelay.setter(it, 30) })
        assertEquals(2, deviceWrites)
        assertEquals(2, selected.size)
    }

    @Test
    fun `only players see the account values`() {
        val user = JellyfinUserPreferences()
        val plain = UserPreferences(device, user)
        assertSame(plain, plain.forPlayback())
        val synced = UserPreferences(device, user, mapOf("forward" to "45"))
        assertEquals(45_000, synced.forPlayback().appPreferences.playbackPreferences.skipForwardMs)
        assertEquals(30_000, synced.appPreferences.playbackPreferences.skipForwardMs)
    }

    @Test
    fun `languages use Jellyfin's codes on the device and canonical codes on the wire`() {
        val local =
            JellyfinUserPreferences(
                preferredAudioLanguage = "jpn",
                preferredSubtitleLanguage = "ger",
                subtitleMode = SubtitleModePreference.SMART,
            )
        assertSame(local, PlaybackProfileMapping.apply(local, mapOf("back" to "20")))
        val shown = PlaybackProfileMapping.apply(local, mapOf("audio" to "de", "subtitles" to "forced"))
        assertEquals("ger", shown.preferredAudioLanguage)
        assertEquals("ger", shown.preferredSubtitleLanguage)
        assertEquals(SubtitleModePreference.ONLY_FORCED, shown.subtitleMode)
        assertEquals("fre", PlaybackProfileMapping.deviceLanguage("fr"))
        assertEquals("eng", PlaybackProfileMapping.deviceLanguage("en"))
        assertEquals("chi", PlaybackProfileMapping.deviceLanguage("zh"))
        assertEquals(UserProfileSettings.USE_USER_PROFILE, PlaybackProfileMapping.deviceLanguage(""))
        assertEquals(UserProfileSettings.PREFER_ANY_LANGUAGE, PlaybackProfileMapping.deviceLanguage("any"))
        assertEquals(UserProfileSettings.PREFER_ORIGINAL_LANGUAGE, PlaybackProfileMapping.deviceLanguage("original"))
        for (stored in listOf("ger", "deu", "de")) assertEquals("de", PlaybackProfileMapping.wireLanguage(stored))
        assertEquals("", PlaybackProfileMapping.wireLanguage(UserProfileSettings.USE_USER_PROFILE))
        assertEquals("any", PlaybackProfileMapping.wireLanguage(UserProfileSettings.PREFER_ANY_LANGUAGE))
        // "original" exists for audio only
        val subtitle = PlaybackProfileMapping.apply(local, mapOf("subtitle" to "original", "subtitles" to "sometimes"))
        assertEquals(local, subtitle)
        val auto = PlaybackProfileMapping.apply(local, mapOf("subtitles" to "auto", "subtitle" to ""))
        assertEquals(SubtitleModePreference.USE_USER_PROFILE, auto.subtitleMode)
        assertEquals(UserProfileSettings.USE_USER_PROFILE, auto.preferredSubtitleLanguage)
    }

    @Test
    fun `language edits send the chosen field and nothing else`() {
        val before = JellyfinUserPreferences(preferredAudioLanguage = "ger")
        val after = before.copy(preferredAudioLanguage = "eng")
        assertEquals(mapOf("audio" to "en"), PlaybackProfileMapping.changes(before, after))
        // Re-choosing the shown value is explicit when the caller names the field
        assertEquals(mapOf("audio" to "de"), PlaybackProfileMapping.changes(before, before, "audio"))
        assertEquals(emptyMap<String, String>(), PlaybackProfileMapping.changes(before, before))
        val mode = before.copy(subtitleMode = SubtitleModePreference.NONE)
        assertEquals(mapOf("subtitles" to "off"), PlaybackProfileMapping.changes(before, mode, "subtitles"))
    }

    @Test
    fun `a fresh installation starts with every shared player default without choosing any field`() {
        val fresh = AppPreferencesSerializer().defaultValue
        val languages = JellyfinUserPreferences()
        val actual =
            PlaybackProfileMapping.deviceKeys.associateWith { PlaybackProfileMapping.read(fresh, it) } +
                PlaybackProfileMapping.languageKeys.associateWith { PlaybackProfileMapping.read(languages, it) } +
                ("shortcuts" to PlayerPolicy.DEFAULT_SHORTCUTS) +
                (AudioFallbackLanguage.KEY to AudioFallbackLanguage.wire(emptyMap()))
        assertEquals(PlayerPolicy.defaults, actual)
    }

    @Test
    fun `Android choices follow the shared number rules`() {
        val back = AppPreference.SkipBack
        assertEquals(PlayerPolicy.choices("back"), (back.min..back.max step back.interval.toLong()).map { it.toInt() })
        val forward = AppPreference.SkipForward
        assertEquals(PlayerPolicy.choices("forward"), (forward.min..forward.max step forward.interval.toLong()).map { it.toInt() })
        val rewind = AppPreference.SkipBackOnResume
        assertEquals(PlayerPolicy.choices("resumeBack"), (rewind.min..rewind.max step rewind.interval.toLong()).map { it.toInt() })
        val delay = AppPreference.AutoPlayNextDelay
        assertEquals(PlayerPolicy.choices("delay"), (delay.min..delay.max step delay.interval.toLong()).map { it.toInt() })
        val intro = SegmentButtonTimeout.Preference
        assertEquals(PlayerPolicy.choices("intro"), (intro.min..intro.max step intro.interval.toLong()).map { it.toInt() })
        assertEquals(PlayerPolicy.choices("still"), StillWatching.EPISODE_OPTIONS)
        assertEquals(PlayerPolicy.defaults["still"], StillWatching.DEFAULT_EPISODES.toString())
        assertEquals(PlayerPolicy.defaults["intro"], SegmentButtonTimeout.DEFAULT_SECONDS.toString())
        assertEquals(PlayerPolicy.defaults["back"], AppPreference.SkipBack.defaultValue.toString())
        assertEquals(PlayerPolicy.defaults["forward"], AppPreference.SkipForward.defaultValue.toString())
        assertTrue(PlaybackProfileMapping.deviceKeys.all { it in PlayerPolicy.defaults })
        assertTrue(PlaybackProfileMapping.languageKeys.all { it in PlayerPolicy.defaults })
    }
}
