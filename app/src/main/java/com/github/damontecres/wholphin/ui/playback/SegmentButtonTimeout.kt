package com.github.damontecres.wholphin.ui.playback

import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.WholphinApplication
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.AppSliderPreference
import com.github.damontecres.wholphin.preferences.PlaybackPreferences
import com.github.damontecres.wholphin.preferences.updatePlaybackPreferences
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * ChiliFin: how long the "Skip intro" (credits, recap, ...) button stays on screen before it
 * hides itself. Wholphin uses a fixed 10 seconds; ChiliFin defaults to 5 (Henrik, 2026-12-08).
 */
object SegmentButtonTimeout {
    const val DEFAULT_SECONDS = 5L
    const val MIN_SECONDS = 3L
    const val MAX_SECONDS = 15L

    /** Stored seconds, 0 (not set yet) and out-of-range values mapped into the slider's range */
    fun seconds(prefs: PlaybackPreferences): Long =
        prefs.skipSegmentButtonSeconds
            .takeIf { it > 0 }
            ?.coerceIn(MIN_SECONDS, MAX_SECONDS)
            ?: DEFAULT_SECONDS

    fun duration(prefs: PlaybackPreferences): Duration = seconds(prefs).seconds

    val Preference =
        AppSliderPreference<AppPreferences>(
            title = R.string.skip_segment_button_duration,
            defaultValue = DEFAULT_SECONDS,
            min = MIN_SECONDS,
            max = MAX_SECONDS,
            interval = 1,
            getter = { seconds(it.playbackPreferences) },
            setter = { prefs, value ->
                prefs.updatePlaybackPreferences {
                    skipSegmentButtonSeconds = value.coerceIn(MIN_SECONDS, MAX_SECONDS)
                }
            },
            summarizer = { value ->
                value?.let {
                    WholphinApplication.instance.resources.getQuantityString(
                        R.plurals.seconds,
                        it.toInt(),
                        it.toInt(),
                    )
                }
            },
        )
}
