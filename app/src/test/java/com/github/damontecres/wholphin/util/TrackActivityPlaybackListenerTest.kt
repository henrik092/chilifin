package com.github.damontecres.wholphin.util

// chillfin: regression tests for remote progress reporting, not from Wholphin.

import androidx.media3.common.Player
import com.github.damontecres.wholphin.ui.handy.FernUhr
import com.github.damontecres.wholphin.ui.successResponse
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.api.operations.PlayStateApi
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaybackProgressInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class TrackActivityPlaybackListenerTest {
    private val dispatcher = StandardTestDispatcher()
    private val player = mockk<Player>(relaxed = true)
    private val api = mockk<ApiClient>()
    private val playStateApi = mockk<PlayStateApi>()
    private val itemId = UUID.randomUUID()
    private var currentItem = itemId
    private lateinit var listener: TrackActivityPlaybackListener

    @Before
    fun setUp() {
        WholphinDispatchers.configure(dispatcher)
        every { api.playStateApi } returns playStateApi
        coEvery { playStateApi.reportPlaybackStart(any()) } returns successResponse(Unit)
        coEvery { playStateApi.reportPlaybackProgress(any()) } returns successResponse(Unit)
        coEvery { playStateApi.reportPlaybackStopped(any()) } returns successResponse(Unit)
        listener = TrackActivityPlaybackListener(api, player) { PlaybackItemState(currentItem, PlayMethod.DIRECT_PLAY) }
    }

    @After
    fun tearDown() {
        listener.release()
        dispatcher.scheduler.runCurrent()
        WholphinDispatchers.reset()
    }

    @Test
    fun `paused seek to zero reaches the phone and keeps the next skip relative to zero`() = runTest(dispatcher) {
        every { player.currentPosition } returns 60_000L
        every { player.isPlaying } returns true
        listener.onIsPlayingChanged(true)
        testScheduler.runCurrent()
        every { player.isPlaying } returns false
        listener.onIsPlayingChanged(false)
        testScheduler.runCurrent()
        coVerify(exactly = 1) { playStateApi.reportPlaybackProgress(match { it.positionTicks == 600_000_000L }) }
        clearMocks(playStateApi, answers = false)

        val clock = FernUhr()
        clock.meldung(itemId, 60_000, istPausiert = true, laufzeit = null, jetzt = 0)
        clock.gesucht(0, 1_000)
        clock.meldung(itemId, 60_000, istPausiert = true, laufzeit = null, jetzt = 2_000)
        every { player.currentPosition } returns 0L
        // Exercise the same current-position sampling used by the periodic timer. No seek
        // event is sent: the MPV backend does not emit one while paused.
        listener.onIsPlayingChanged(false)
        testScheduler.runCurrent()

        val report = slot<PlaybackProgressInfo>()
        coVerify(exactly = 1) { playStateApi.reportPlaybackProgress(capture(report)) }
        assertEquals(0L, report.captured.positionTicks)
        assertTrue(report.captured.isPaused == true)
        clock.meldung(itemId, report.captured.positionTicks!! / 10_000, true, null, 6_000)
        clock.meldung(itemId, report.captured.positionTicks!! / 10_000, true, null, 8_000)
        assertEquals(0L, clock.position(8_000))
        clock.gesucht(clock.position(8_000) + 10_000, 8_000)
        assertEquals(10_000L, clock.position(8_000))
    }

    @Test
    fun `startup zero samples do not overwrite a saved resume position`() = runTest(dispatcher) {
        every { player.currentPosition } returns 0L
        every { player.isPlaying } returns true
        listener.onIsPlayingChanged(false)
        testScheduler.runCurrent()
        coVerify(exactly = 0) { playStateApi.reportPlaybackProgress(any()) }

        listener.onIsPlayingChanged(true)
        testScheduler.runCurrent()
        listener.onIsPlayingChanged(false)
        testScheduler.runCurrent()
        coVerify(exactly = 1) { playStateApi.reportPlaybackStart(any()) }
        coVerify(exactly = 0) { playStateApi.reportPlaybackProgress(any()) }
    }

    @Test
    fun `positive progress for one item does not enable startup zeroes for another`() = runTest(dispatcher) {
        every { player.isPlaying } returns true
        listener.onIsPlayingChanged(true)
        testScheduler.runCurrent()
        every { player.currentPosition } returns 60_000L
        listener.onIsPlayingChanged(false)
        testScheduler.runCurrent()
        coVerify(exactly = 1) { playStateApi.reportPlaybackProgress(any()) }

        currentItem = UUID.randomUUID()
        every { player.currentPosition } returns 0L
        listener.onIsPlayingChanged(false)
        testScheduler.runCurrent()
        coVerify(exactly = 0) { playStateApi.reportPlaybackProgress(match { it.itemId == currentItem }) }
    }
}
