package com.github.damontecres.wholphin.util.profile

import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.util.Size
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowMediaCodecList

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [30])
class DecoderResolutionTest {
    private val mime = MediaFormat.MIMETYPE_VIDEO_HEVC

    private fun addDecoder(
        software: Boolean,
        width: Int,
        height: Int,
    ) {
        val format =
            MediaFormat.createVideoFormat(mime, 64, 64).apply {
                setInteger(MediaFormat.KEY_MAX_WIDTH, width)
                setInteger(MediaFormat.KEY_MAX_HEIGHT, height)
            }
        val capabilities =
            MediaCodecInfoBuilder.CodecCapabilitiesBuilder
                .newBuilder()
                .setMediaFormat(format)
                .setColorFormats(intArrayOf(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible))
                .build()
        ShadowMediaCodecList.addCodec(
            MediaCodecInfoBuilder
                .newBuilder()
                .setName(if (software) "c2.android.hevc.decoder" else "c2.vendor.hevc.decoder")
                .setIsSoftwareOnly(software)
                .setIsHardwareAccelerated(!software)
                .setCapabilities(capabilities)
                .build(),
        )
    }

    private fun resolution() = MediaCodecCapabilitiesTest(RuntimeEnvironment.getApplication()).getMaxResolution(mime)

    @Test
    fun largerSoftwareLimitDoesNotRaiseTheHardwareLimit() {
        addDecoder(software = true, width = 2048, height = 2048)
        addDecoder(software = false, width = 1920, height = 1088)
        assertEquals(Size(1920, 1088), resolution())
    }

    @Test
    fun fireTvHevcProfileKeepsTheHardwareHeightLimit() {
        // AFTKRT vendor limits, Android 11. The software decoder advertises a square frame.
        addDecoder(software = false, width = 3840, height = 2176)
        addDecoder(software = true, width = 4096, height = 4096)
        assertEquals(Size(3840, 2176), resolution())
    }

    @Test
    fun softwareDecoderStillWorksWithoutHardwareSupport() {
        addDecoder(software = true, width = 2048, height = 2048)
        assertEquals(Size(2048, 2048), resolution())
    }

    @Test
    fun absentDecoderDoesNotAdvertiseAResolution() {
        assertEquals(Size(0, 0), resolution())
    }
}
