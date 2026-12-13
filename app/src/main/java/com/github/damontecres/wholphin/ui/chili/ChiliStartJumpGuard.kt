package com.github.damontecres.wholphin.ui.chili

// ChiliFin: own file, not from Wholphin.
//
// Puts playback back where it was when the player jumps to the start on its own.
//
// Seen on 2026-12-11 in the emulator with transcoded playback: Jellyfin then delivers the subtitles
// as a separate file and extracts them from the MKV the first time they are requested, which can
// take longer than ExoPlayer's 8 s timeout. ExoPlayer retries the subtitle load from the beginning
// and, because the subtitle file is merged with the video, moves the whole playback to 0
// (DISCONTINUITY_REASON_INTERNAL). A resumed episode then ran from 0 instead of the saved position,
// and stopping before 5 % of the runtime made Jellyfin drop the saved position.

import androidx.media3.common.Player
import timber.log.Timber

class ChiliStartJumpGuard(
    private val player: Player,
    private val confirmedPosition: () -> Long? = { null },
) : Player.Listener {
    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        // Unseekable streams (live) restart at 0 after every load error anyway
        if (!player.isCurrentMediaItemSeekable) return
        if (ChiliStartJump.isUnwanted(
                reason = reason,
                oldItemIndex = oldPosition.mediaItemIndex,
                oldPositionMs = oldPosition.positionMs,
                newItemIndex = newPosition.mediaItemIndex,
                newPositionMs = newPosition.positionMs,
            )
        ) {
            Timber.i(
                "Player jumped from %d ms to %d ms on its own, seeking back",
                oldPosition.positionMs,
                newPosition.positionMs,
            )
            player.seekTo(oldPosition.mediaItemIndex, confirmedPosition() ?: oldPosition.positionMs)
        }
    }
}

internal object ChiliStartJump {
    /** Below this the jump is not worth correcting (and a start at 0 is plausible). */
    private const val MIN_OLD_POSITION_MS = 10_000L

    /** The faulty jump lands exactly at the start. */
    private const val MAX_NEW_POSITION_MS = 1_000L

    fun isUnwanted(
        reason: Int,
        oldItemIndex: Int,
        oldPositionMs: Long,
        newItemIndex: Int,
        newPositionMs: Long,
    ): Boolean =
        reason == Player.DISCONTINUITY_REASON_INTERNAL &&
            oldItemIndex == newItemIndex &&
            oldPositionMs >= MIN_OLD_POSITION_MS &&
            newPositionMs in 0..MAX_NEW_POSITION_MS
}
