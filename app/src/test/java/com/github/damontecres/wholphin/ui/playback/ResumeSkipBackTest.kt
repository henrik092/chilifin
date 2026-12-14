package com.github.damontecres.wholphin.ui.playback

import androidx.media3.common.Player
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.After
import org.junit.Assert
import org.junit.Before
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class ResumeSkipBackTest {
    private var now = 1_000_000L
    private val player = mockk<Player>(relaxed = true)
    private val skipBack = 5.seconds

    @Before
    fun setup() {
        ResumeSkipBack.clock = { now }
        every { player.playWhenReady } returns true
        every { player.currentPosition } returns 60_000L
    }

    @After
    fun tearDown() {
        ResumeSkipBack.detach(player)
    }

    @Test
    fun `headphone removal and audio focus loss count as a pause but media end does not`() {
        ResumeSkipBack.attach(player, 1.seconds)
        for (reason in listOf(
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS,
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY,
        )) {
            ResumeSkipBack.onPlayWhenReadyChanged(false, reason)
            now += 1_500
            Assert.assertEquals(skipBack, ResumeSkipBack.amountNow(skipBack))
            play()
        }
        ResumeSkipBack.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
        now += 1_500
        Assert.assertNull(ResumeSkipBack.amountNow(skipBack))
    }

    @Test
    fun `the old player listener is removed before it is released and only once`() {
        ResumeSkipBack.attach(player, Duration.ZERO)
        pause()
        ResumeSkipBack.detach(player)
        Assert.assertNull(ResumeSkipBack.amountNow(skipBack))
        val next = mockk<Player>(relaxed = true)
        ResumeSkipBack.attach(next, Duration.ZERO)
        ResumeSkipBack.detach(player)
        verify(exactly = 1) { player.removeListener(ResumeSkipBack) }
        ResumeSkipBack.detach(next)
    }

    private fun pause() = ResumeSkipBack.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)

    private fun play() = ResumeSkipBack.onPlayWhenReadyChanged(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)

    @Test
    fun `Without minimum pause every resume skips back like Wholphin`() {
        ResumeSkipBack.attach(player, Duration.ZERO)
        pause()
        now += 100
        Assert.assertEquals(skipBack, ResumeSkipBack.amountNow(skipBack))
    }

    @Test
    fun `Short pause does not skip back`() {
        ResumeSkipBack.attach(player, 30.seconds)
        pause()
        now += 2_000
        Assert.assertNull(ResumeSkipBack.amountNow(skipBack))
    }

    @Test
    fun `Long pause skips back`() {
        ResumeSkipBack.attach(player, 30.seconds)
        pause()
        now += 30_000
        Assert.assertEquals(skipBack, ResumeSkipBack.amountNow(skipBack))
    }

    @Test
    fun `Resuming resets the pause time`() {
        ResumeSkipBack.attach(player, 10.seconds)
        pause()
        now += 60_000
        play()
        now += 1_000
        pause()
        now += 1_000
        Assert.assertNull(ResumeSkipBack.amountNow(skipBack))
    }

    @Test
    fun `Disabled skip back stays disabled`() {
        ResumeSkipBack.attach(player, 10.seconds)
        pause()
        now += 60_000
        Assert.assertNull(ResumeSkipBack.amountNow(null))
    }

    @Test
    fun `Resume decides before playing and seeks after`() {
        ResumeSkipBack.attach(player, 10.seconds)
        pause()
        now += 20_000
        // Like ExoPlayer, play() reports the change to listeners right away
        ResumeSkipBack.resume(player, skipBack) { play() }
        verify { player.seekTo(55_000L) }
    }

    @Test
    fun `Every option maps back to its index`() {
        val pref = ResumeSkipBack.MinPausePreference
        ResumeSkipBack.MIN_PAUSE_OPTIONS.forEachIndexed { index, value ->
            Assert.assertEquals(value, pref.indexToValue(index))
            Assert.assertEquals(index, pref.valueToIndex(value))
        }
        // Unknown stored values show as the first option instead of crashing
        Assert.assertEquals(0, pref.valueToIndex(7.seconds))
    }

    @Test
    fun `a seek during a pause and an initial play never rewind`() {
        ResumeSkipBack.attach(player, Duration.ZERO)
        Assert.assertNull(ResumeSkipBack.amountNow(skipBack))
        pause()
        every { player.currentPosition } returns 100_000L
        Assert.assertNull(ResumeSkipBack.amountNow(skipBack))
        play()
        pause()
        Assert.assertEquals(skipBack, ResumeSkipBack.amountNow(skipBack))
        Assert.assertNull(ResumeSkipBack.amountNow(skipBack))
    }
}
