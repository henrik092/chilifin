package com.github.damontecres.wholphin.ui.playback

import app.chilifin.player.EpisodeTimer
import com.github.damontecres.wholphin.data.model.BaseItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/**
 * Observe the player from the start of the session. A screen-off device may not draw
 * another frame to compose the next episode card when the credits start.
 */
internal class EpisodeNextUp {
    data class Card(
        val item: BaseItem,
        val mode: StillWatching.NextUpStart,
        val secondsLeft: Long,
    )

    private val current = MutableStateFlow<Card?>(null)
    private var timer = EpisodeTimer()
    val card: StateFlow<Card?> = current

    fun dismiss() {
        current.value = null
    }

    fun cancelCountdown() {
        if (current.value?.mode != StillWatching.NextUpStart.AUTO_PLAY) return
        timer.cancel()
        current.value = current.value?.copy(mode = StillWatching.NextUpStart.MANUAL, secondsLeft = 0)
    }

    suspend fun observe(viewModel: PlaybackViewModel) {
        var episode: Pair<Int, UUID?>? = null
        viewModel.state
            .map { Triple(it.playlistIndex to it.currentPlayback?.itemId, it.nextUp, it.pausedDuringCredits) }
            .distinctUntilChanged()
            .collectLatest { (title, item, pausedDuringCredits) ->
                dismiss()
                if (episode != title) {
                    timer = EpisodeTimer()
                    episode = title
                } else {
                    timer.hide()
                }
                if (item == null) return@collectLatest
                var elapsed = 0L
                val start = kotlin.time.TimeSource.Monotonic.markNow()
                while (true) {
                    // Follow new settings as long as a countdown is running. A dismissed card or
                    // explicit cancellation cannot be revived by the next synchronization.
                    val mode = viewModel.nextUpStart()
                    val seconds = viewModel.preferences.appPreferences.playbackPreferences.autoPlayNextDelaySeconds
                    val remaining = timer.remaining(mode.wire, seconds.toInt(), elapsed, pausedDuringCredits)
                    val displayMode = when {
                        remaining != null -> StillWatching.NextUpStart.AUTO_PLAY
                        timer.asking -> StillWatching.NextUpStart.ASK
                        else -> StillWatching.NextUpStart.MANUAL
                    }
                    current.value = Card(item, displayMode, remaining?.toLong() ?: 0)
                    if (remaining == null || remaining == 0) break
                    delay(1.seconds)
                    if (current.value?.mode != StillWatching.NextUpStart.AUTO_PLAY) return@collectLatest
                    elapsed = maxOf(elapsed + 1_000L, start.elapsedNow().inWholeMilliseconds)
                }
                val state = viewModel.state.value
                if (current.value?.mode == StillWatching.NextUpStart.AUTO_PLAY &&
                    (state.playlistIndex to state.currentPlayback?.itemId) == title && state.nextUp == item
                ) {
                    dismiss()
                    viewModel.playNextUpAutomatically()
                }
            }
    }
}
