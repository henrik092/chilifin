package com.github.damontecres.wholphin.ui.playback

import android.os.SystemClock
import androidx.media3.common.Player
import app.chilifin.player.PlayerPolicy
import app.chilifin.player.ResumeTracker
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.preferences.AppChoicePreference
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.updatePlaybackPreferences
import com.github.damontecres.wholphin.ui.seekBack
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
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
        PlayerPolicy.choices("minPause").map { it.seconds }

    val MinPausePreference =
        AppChoicePreference<AppPreferences, Duration>(
            title = R.string.skip_back_on_resume_min_pause,
            defaultValue = PlayerPolicy.defaults.getValue("minPause").toInt().seconds,
            getter = { it.playbackPreferences.skipBackOnResumeMinPauseMs.milliseconds },
            setter = { prefs, value ->
                prefs.updatePlaybackPreferences { skipBackOnResumeMinPauseMs = value.inWholeMilliseconds }
            },
            displayValues = R.array.skip_back_on_resume_min_pause_options,
            indexToValue = { MIN_PAUSE_OPTIONS.getOrElse(it) { Duration.ZERO } },
            valueToIndex = { value -> MIN_PAUSE_OPTIONS.indexOf(value).coerceAtLeast(0) },
        )

    internal var clock: () -> Long = SystemClock::elapsedRealtime

    private val tracker = ResumeTracker()
    private var attached = java.lang.ref.WeakReference<Player>(null)

    @Volatile
    var minPause: Duration = Duration.ZERO
        private set

    /**
     * Start tracking a newly created [player], which must be paused for at least [minPause]
     * before skipping back. Attach and detach on the player's application thread.
     * ExoPlayer checks this for listener removal, including when switching backends.
     */
    @Synchronized
    fun attach(
        player: Player,
        minPause: Duration,
    ) {
        this.minPause = minPause
        attached.get()?.removeListener(this)
        tracker.cancel()
        attached = java.lang.ref.WeakReference(player)
        player.addListener(this)
    }

    @Synchronized
    fun detach(player: Player) {
        if (attached.get() !== player) return
        player.removeListener(this)
        attached.clear()
        tracker.cancel()
    }

    @Synchronized
    fun updateMinimum(player: Player, value: Duration) {
        if (attached.get() === player) minPause = value
    }

    @Synchronized
    override fun onPlayWhenReadyChanged(
        playWhenReady: Boolean,
        reason: Int,
    ) {
        val player = attached.get() ?: return
        val interrupted =
            reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST ||
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ||
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY
        if (playWhenReady || !interrupted) {
            tracker.cancel()
        } else if (!tracker.pending) {
            tracker.paused(clock(), player.currentPosition, player.currentMediaItem?.mediaId.orEmpty())
        }
    }

    /**
     * How far to skip back if playback resumed now, or null for not at all.
     * Call before resuming, because resuming resets the pause time.
     */
    @Synchronized
    fun amountNow(skipBack: Duration?): Duration? {
        val player = attached.get() ?: return null
        return tracker.resumed(
            clock(), player.currentPosition, player.currentMediaItem?.mediaId.orEmpty(),
            skipBack?.inWholeSeconds?.toInt() ?: 0, minPause.inWholeSeconds.toInt(),
        ).takeIf { it > 0 }?.milliseconds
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
