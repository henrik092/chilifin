package com.github.damontecres.wholphin.ui.playback

import androidx.annotation.OptIn
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.github.damontecres.wholphin.preferences.PlaybackPreferences
import com.github.damontecres.wholphin.preferences.manualSkip
import com.github.damontecres.wholphin.preferences.skipBackOnResume
import com.github.damontecres.wholphin.ui.seekBack
import com.google.common.util.concurrent.ListenableFuture
import timber.log.Timber
import kotlin.time.Duration.Companion.milliseconds

@OptIn(UnstableApi::class)
class MediaSessionPlayer(
    player: Player,
    private val playbackPreferences: () -> PlaybackPreferences,
    private val controller: ControllerViewState,
) : ForwardingSimpleBasePlayer(player) {
    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        if (seekCommand == Player.COMMAND_SEEK_BACK || seekCommand == Player.COMMAND_SEEK_FORWARD) {
            val anchor = controller.position(player)
            val prefs = playbackPreferences()
            val target = when (seekCommand) {
                Player.COMMAND_SEEK_BACK -> (anchor - prefs.skipBackMs.milliseconds.manualSkip().inWholeMilliseconds).coerceAtLeast(0L)
                Player.COMMAND_SEEK_FORWARD -> (anchor + prefs.skipForwardMs.milliseconds.manualSkip().inWholeMilliseconds).coerceAtMost(
                    player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE,
                )
                else -> null
            }
            if (target != null) return super.handleSeek(mediaItemIndex, target, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
        }
        return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        Timber.v("handleSetPlayWhenReady: playWhenReady=$playWhenReady")
        if (playWhenReady) {
            // ChiliFin: only after a long enough pause
            ResumeSkipBack.amountNow(playbackPreferences().skipBackOnResume)?.let {
                player.seekBack(it, controller.position(player))
            }
        }
        return super.handleSetPlayWhenReady(playWhenReady)
    }
}
