package com.github.damontecres.wholphin.ui.playback

import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import com.github.damontecres.wholphin.ui.seekBack
import com.github.damontecres.wholphin.ui.seekForward
import kotlin.time.Duration

/**
 * ChiliFin: skip by [amount] the fast way.
 *
 * An exact seek has to decode every frame from the keyframe before the target up to the target
 * before the picture can move on, which is noticeable on the Fire TV Stick. For skips with the
 * remote the exact frame does not matter, so ExoPlayer lands on the next keyframe in the skip
 * direction instead: never less than [amount], at most one keyframe interval more (2 s in
 * typical anime encodes). Other seeks (chapters, resume position, seek bar) stay exact.
 * Other players (MPV) seek as before.
 */
@OptIn(UnstableApi::class)
fun Player.quickSkip(amount: Duration, fromMs: Long = currentPosition) {
    val exoPlayer = this as? ExoPlayer
    exoPlayer?.setSeekParameters(
        if (amount < Duration.ZERO) SeekParameters.PREVIOUS_SYNC else SeekParameters.NEXT_SYNC,
    )
    if (amount < Duration.ZERO) seekBack(-amount, fromMs) else seekForward(amount, fromMs)
    // The seek above is queued with the parameters set before it, so they can be reset right away
    exoPlayer?.setSeekParameters(SeekParameters.DEFAULT)
}
