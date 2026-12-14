package com.github.damontecres.wholphin.ui.handy

import com.github.damontecres.wholphin.ui.playback.EpisodeNextUp
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.ui.playback.PlaybackState
import com.github.damontecres.wholphin.ui.playback.PlaybackViewModel
import com.github.damontecres.wholphin.ui.playback.StillWatching
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PhoneNextUpTest {
    private val state = MutableStateFlow(PlaybackState())
    private val viewModel = mockk<PlaybackViewModel>(relaxUnitFun = true)
    private val nextUp = EpisodeNextUp()

    init {
        every { viewModel.state } returns state
        every { viewModel.preferences.appPreferences.playbackPreferences.autoPlayNextDelaySeconds } returns 3L
        every { viewModel.nextUpStart() } returns StillWatching.NextUpStart.AUTO_PLAY
    }

    @Test
    fun pausingDuringCreditsStopsTheTimerAndLeavesTheCardAvailable() =
        runTest {
            backgroundScope.launch { nextUp.observe(viewModel) }
            val item = mockk<BaseItem>()
            state.value = PlaybackState(nextUp = item)
            advanceTimeBy(1_500)
            state.value = state.value.copy(pausedDuringCredits = true)
            advanceTimeBy(5_000)
            assertEquals(StillWatching.NextUpStart.MANUAL, nextUp.card.value?.mode)
            assertEquals(item, nextUp.card.value?.item)
            verify(exactly = 0) { viewModel.playNextUpAutomatically() }
        }

    @Test
    fun countdownStartsWithoutAnyScreenOrCardAndAdvancesOnlyOnce() =
        runTest {
            backgroundScope.launch { nextUp.observe(viewModel) }
            runCurrent()
            state.value = PlaybackState(nextUp = mockk<BaseItem>())
            advanceTimeBy(2_500)
            assertEquals(1L, nextUp.card.value?.secondsLeft)
            verify(exactly = 0) { viewModel.playNextUpAutomatically() }
            advanceTimeBy(5_000)
            verify(exactly = 1) { viewModel.playNextUpAutomatically() }
        }

    @Test
    fun switchingEpisodesCancelsTheOldTimerAndStillWatchingWaitsForInput() =
        runTest {
            backgroundScope.launch { nextUp.observe(viewModel) }
            state.value = PlaybackState(nextUp = mockk<BaseItem>())
            advanceTimeBy(2_500)
            every { viewModel.nextUpStart() } returns StillWatching.NextUpStart.ASK
            state.value = PlaybackState(nextUp = mockk<BaseItem>(), playlistIndex = 1)
            advanceTimeBy(10_000)
            assertEquals(StillWatching.NextUpStart.ASK, nextUp.card.value?.mode)
            verify(exactly = 0) { viewModel.playNextUpAutomatically() }
        }

    @Test
    fun leavingAndReenteringTheCreditsKeepsAnExplicitCancellationUntilAnotherEpisode() =
        runTest {
            backgroundScope.launch { nextUp.observe(viewModel) }
            val item = mockk<BaseItem>()
            state.value = PlaybackState(nextUp = item)
            advanceTimeBy(1_500)
            nextUp.cancelCountdown()
            state.value = PlaybackState()
            runCurrent()
            assertEquals(null, nextUp.card.value)
            state.value = PlaybackState(nextUp = item)
            advanceTimeBy(5_000)
            assertEquals(StillWatching.NextUpStart.MANUAL, nextUp.card.value?.mode)
            verify(exactly = 0) { viewModel.playNextUpAutomatically() }
            state.value = PlaybackState(nextUp = mockk<BaseItem>(), playlistIndex = 1)
            advanceTimeBy(5_000)
            verify(exactly = 1) { viewModel.playNextUpAutomatically() }
        }

    @Test
    fun changingAutoplayOrCancellingDuringTheCountdownDoesNotRestartIt() =
        runTest {
            backgroundScope.launch { nextUp.observe(viewModel) }
            state.value = PlaybackState(nextUp = mockk<BaseItem>())
            advanceTimeBy(1_500)
            every { viewModel.nextUpStart() } returns StillWatching.NextUpStart.MANUAL
            advanceTimeBy(1_000)
            assertEquals(StillWatching.NextUpStart.MANUAL, nextUp.card.value?.mode)
            every { viewModel.nextUpStart() } returns StillWatching.NextUpStart.AUTO_PLAY
            advanceTimeBy(5_000)
            state.value = PlaybackState(nextUp = mockk<BaseItem>(), playlistIndex = 1)
            advanceTimeBy(1_000)
            nextUp.cancelCountdown()
            advanceTimeBy(5_000)
            assertEquals(StillWatching.NextUpStart.MANUAL, nextUp.card.value?.mode)
            verify(exactly = 0) { viewModel.playNextUpAutomatically() }
        }
}
