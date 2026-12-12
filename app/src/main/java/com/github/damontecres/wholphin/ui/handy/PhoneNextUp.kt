package com.github.damontecres.wholphin.ui.handy

import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.ui.playback.PlaybackViewModel
import com.github.damontecres.wholphin.ui.playback.StillWatching
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.time.Duration.Companion.seconds

/**
 * Observe the player from the start of the session. A screen-off device may not draw
 * another frame to compose the next episode card when the credits start.
 */
internal class PhoneNextUp {
    data class Card(
        val item: BaseItem,
        val mode: StillWatching.NextUpStart,
        val secondsLeft: Long,
    )

    private val current = MutableStateFlow<Card?>(null)
    val card: StateFlow<Card?> = current

    fun dismiss() {
        current.value = null
    }

    suspend fun observe(viewModel: PlaybackViewModel) {
        viewModel.state
            .map { it.playlistIndex to it.nextUp }
            .distinctUntilChanged()
            .collectLatest { (index, item) ->
                dismiss()
                if (item == null) return@collectLatest
                val mode = viewModel.nextUpStart()
                val seconds = viewModel.preferences.appPreferences.playbackPreferences.autoPlayNextDelaySeconds
                current.value = Card(item, mode, seconds)
                if (mode != StillWatching.NextUpStart.AUTO_PLAY) return@collectLatest
                for (remaining in seconds downTo 1L) {
                    delay(1.seconds)
                    val active = current.value ?: return@collectLatest
                    current.value = active.copy(secondsLeft = remaining - 1)
                }
                val state = viewModel.state.value
                if (current.value != null && state.playlistIndex == index && state.nextUp == item) {
                    dismiss()
                    viewModel.playNextUpAutomatically()
                }
            }
    }
}
