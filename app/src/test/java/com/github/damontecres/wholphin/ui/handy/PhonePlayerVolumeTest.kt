package com.github.damontecres.wholphin.ui.handy

import android.media.AudioManager
import android.media.AudioManager.STREAM_MUSIC
import androidx.media3.common.Player
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Test

class PhonePlayerVolumeTest {
    private val audio = mockk<AudioManager>()
    private val player = mockk<Player>()
    private val volume = PhoneVolume(player)
    private var index = 0
    private var gain = 1f

    init {
        every { audio.getStreamMaxVolume(STREAM_MUSIC) } returns 15
        every { audio.getStreamVolume(STREAM_MUSIC) } answers { index }
        every { audio.isVolumeFixed } returns false
        every { audio.setStreamVolume(STREAM_MUSIC, any(), 0) } answers { index = secondArg() }
        every { player.volume = any() } answers { gain = firstArg() }
    }

    @Test
    fun eachFivePercentStepChangesPlaybackEvenWhenAndroidHasOnlyFifteenSteps() {
        for (max in listOf(15, 20, 25)) {
            every { audio.getStreamMaxVolume(STREAM_MUSIC) } returns max
            val drag = volume.drag(audio, min = 0, height = 800)
            for (step in (0..21) + (20 downTo -1)) {
                val percent = (step * 5).coerceIn(0, 100)
                assertEquals(PlayerLevel(false, percent), drag(-20f * step))
                assertEquals(percent.toFloat(), index * gain * 100 / max, 0.001f)
            }
            assertEquals(1f, gain)
        }
    }

    @Test
    fun separateSwipesResumeAtTheIntermediateStepAndPickUpHardwareChanges() {
        fun swipe(dy: Float) = volume.drag(audio, min = 0, height = 1600)(dy).percent
        index = 6
        assertEquals(45, swipe(-40f))
        assertEquals(50, swipe(-40f))
        assertEquals(45, swipe(40f))
        assertEquals(40, swipe(40f))
        assertEquals(10, swipe(240f))
        assertEquals(0.75f, gain)
        index = 12
        assertEquals(85, swipe(-40f))
        assertEquals(13, index)
    }

    @Test
    fun fineGrainedSystemVolumeCanReachBothEndpoints() {
        every { audio.getStreamMaxVolume(STREAM_MUSIC) } returns 150
        index = 1
        assertEquals(0, volume.drag(audio, min = 0, height = 800)(20f).percent)
        assertEquals(0, index)
        index = 149
        assertEquals(100, volume.drag(audio, min = 0, height = 800)(-20f).percent)
        assertEquals(150, index)
    }

    @Test
    fun aNonzeroSystemMinimumNeverLeavesThePlayerMuted() {
        index = 6
        val drag = volume.drag(audio, min = 1, height = 800)
        assertEquals(5, drag(800f).percent)
        assertEquals(1, index)
        assertEquals(0.75f, gain)
    }

    @Test
    fun rejectedSystemVolumeChangesDoNotAdjustPlayerGainOrClaimSuccess() {
        index = 6
        every { audio.setStreamVolume(STREAM_MUSIC, any(), 0) } throws SecurityException()
        val drag = volume.drag(audio, min = 0, height = 800)
        assertEquals(40, drag(-20f).percent)
        assertEquals(40, drag(-21f).percent)
        verify(exactly = 1) { audio.setStreamVolume(STREAM_MUSIC, 7, 0) }
        verify(exactly = 0) { player.volume = any() }
    }
}
