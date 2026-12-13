package com.github.damontecres.wholphin.ui.playback

import android.os.SystemClock
import androidx.media3.common.Player
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.preferences.AppChoicePreference
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.updatePlaybackPreferences
import com.github.damontecres.wholphin.ui.seekBack
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * ChiliFin: "skip back on resume" only after a pause of at least [minPause].
 *
 * Wholphin skips back on every resume, so a short pause makes playback jump back a few seconds.
 * This listener remembers when the player was paused; the places that resume playback ask
 * [amountNow] *before* resuming, because resuming clears the pause time.
 */
object ResumeSkipBack : Player.Listener {
    /** Choices of [MinPausePreference], in the order of its display values */
    val MIN_PAUSE_OPTIONS: List<Duration> =
        listOf(Duration.ZERO, 5.seconds, 10.seconds, 30.seconds, 1.minutes, 5.minutes)

    val MinPausePreference =
        AppChoicePreference<AppPreferences, Duration>(
            title = R.string.skip_back_on_resume_min_pause,
            defaultValue = Duration.ZERO,
            getter = { it.playbackPreferences.skipBackOnResumeMinPauseMs.milliseconds },
            setter = { prefs, value ->
                prefs.updatePlaybackPreferences { skipBackOnResumeMinPauseMs = value.inWholeMilliseconds }
            },
            displayValues = R.array.skip_back_on_resume_min_pause_options,
            indexToValue = { MIN_PAUSE_OPTIONS.getOrElse(it) { Duration.ZERO } },
            valueToIndex = { value -> MIN_PAUSE_OPTIONS.indexOf(value).coerceAtLeast(0) },
        )

    internal var clock: () -> Long = SystemClock::elapsedRealtime

    @Volatile
    private var pausedAtMs: Long? = null

    @Volatile
    var minPause: Duration = Duration.ZERO
        private set

    /**
     * Start tracking a newly created [player], which must be paused for at least [minPause]
     * before skipping back. Called off the main thread, so it only uses the thread-safe
     * [Player.addListener] and does not read the player's state.
     */
    fun attach(
        player: Player,
        minPause: Duration,
    ) {
        this.minPause = minPause
        pausedAtMs = null
        player.addListener(this)
    }

    override fun onPlayWhenReadyChanged(
        playWhenReady: Boolean,
        reason: Int,
    ) {
        if (playWhenReady) {
            pausedAtMs = null
        } else if (pausedAtMs == null) {
            pausedAtMs = clock()
        }
    }

    /**
     * How far to skip back if playback resumed now, or null for not at all.
     * Call before resuming, because resuming resets the pause time.
     */
    fun amountNow(skipBack: Duration?): Duration? {
        if (skipBack == null) return null
        if (minPause <= Duration.ZERO) return skipBack
        val pausedAt = pausedAtMs ?: return null
        return if (clock() - pausedAt >= minPause.inWholeMilliseconds) skipBack else null
    }

    /** Resume via [resume] and skip back by [skipBack] if the pause was long enough */
    fun resume(
        player: Player,
        skipBack: Duration?,
        fromMs: Long = player.currentPosition,
        resume: () -> Unit,
    ) {
        val amount = amountNow(skipBack)
        resume()
        amount?.let { player.seekBack(it, fromMs) }
    }
}
