package com.github.damontecres.wholphin.ui.playback

// ChiliFin: tests for the pop-out window (PopOut.kt)

import android.util.Rational
import androidx.media3.common.VideoSize
import org.junit.Assert
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28])
class PopOutTest {
    @Test
    fun widescreen_keeps_its_ratio() {
        Assert.assertEquals(Rational(17_778, 10_000), PopOut.seitenverhaeltnis(VideoSize(1920, 1080)))
    }

    @Test
    fun anamorphic_pixels_count() {
        // 720×576 with 64:45 pixels = 16:9 picture
        Assert.assertEquals(Rational(17_778, 10_000), PopOut.seitenverhaeltnis(VideoSize(720, 576, 64f / 45f)))
    }

    @Test
    fun extreme_ratios_are_clamped_to_what_android_accepts() {
        Assert.assertEquals(Rational(239, 100), PopOut.seitenverhaeltnis(VideoSize(4000, 1000)))
        // 9:22 is taller than Android's minimum of 1:2.39; it must be exactly 100/239, not rounded below it
        Assert.assertEquals(Rational(100, 239), PopOut.seitenverhaeltnis(VideoSize(900, 2200)))
        Assert.assertEquals(Rational(100, 239), PopOut.seitenverhaeltnis(VideoSize(1000, 4000)))
    }

    @Test
    fun unknown_size_lets_the_system_decide() {
        Assert.assertNull(PopOut.seitenverhaeltnis(VideoSize.UNKNOWN))
    }
}
