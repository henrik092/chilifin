package com.github.damontecres.wholphin.ui.playback

import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import io.mockk.every
import io.mockk.mockk
import io.mockk.verifyOrder
import org.junit.Before
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

/** ChiliFin: remote skips land on the next keyframe in skip direction, other seeks stay exact */
class QuickSkipTest {
    private val player = mockk<ExoPlayer>(relaxed = true)

    @Before
    fun setup() {
        every { player.currentPosition } returns 100_000L
        every { player.duration } returns 1_000_000L
    }

    @Test
    fun `Forward skip uses next keyframe and resets afterwards`() {
        player.quickSkip(30.seconds)
        verifyOrder {
            player.setSeekParameters(SeekParameters.NEXT_SYNC)
            player.seekTo(130_000L)
            player.setSeekParameters(SeekParameters.DEFAULT)
        }
    }

    @Test
    fun `rewind during a freeze starts from the picture even when the clock is ahead`() {
        every { player.currentPosition } returns 135_000L
        player.quickSkip(-(10.seconds), fromMs = 120_000L)
        verifyOrder {
            player.setSeekParameters(SeekParameters.PREVIOUS_SYNC)
            player.seekTo(110_000L)
            player.setSeekParameters(SeekParameters.DEFAULT)
        }
    }

    @Test
    fun `Back skip uses previous keyframe and resets afterwards`() {
        player.quickSkip(-(10.seconds))
        verifyOrder {
            player.setSeekParameters(SeekParameters.PREVIOUS_SYNC)
            player.seekTo(90_000L)
            player.setSeekParameters(SeekParameters.DEFAULT)
        }
    }
}
