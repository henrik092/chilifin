package com.github.damontecres.wholphin.test

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import com.github.damontecres.wholphin.data.model.TrackIndex
import com.github.damontecres.wholphin.preferences.PlayerBackend
import com.github.damontecres.wholphin.ui.playback.TrackSelectionUtils
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.junit.Assert
import org.junit.Test
import java.nio.file.Paths
import kotlin.io.path.readText

class TestTrackSelection {
    /**
     * Builds the tracks for the `embedded_subs.json` for the given backend
     *
     * Note: This is manual based on observation & code review of the playback for that file
     */
    private fun buildEmbeddedTracks(backend: PlayerBackend): Tracks {
        if (backend == PlayerBackend.MPV) {
            return buildMpvTracks()
        }
        return buildTracks(
            videoId = "1",
            audioIds = listOf("2", "3", "4"),
            subtitleIds = listOf("5", "6", "7"),
        )
    }

    /**
     * Builds the tracks for the `no_embedded_subs.json` for the given backend
     *
     * Note: This is manual based on observation & code review of the playback for that file
     */
    private fun buildNoEmbeddedTracks(backend: PlayerBackend): Tracks {
        if (backend == PlayerBackend.MPV) {
            return buildMpvTracks(externalSubtitleId = "7:e:4")
        }
        return buildTracks(
            videoId = "0:1",
            audioIds = listOf("0:2", "0:3", "0:4"),
            subtitleIds = listOf("0:5", "0:6", "0:7", "1:e:0"),
        )
    }

    /**
     * Builds the tracks for the `external_subs.json` for the given backend.
     *
     * Must supply the desired subtitle index because ExoPlayer uses it.
     *
     * Note: This is manual based on observation & code review of the playback for that file
     */
    private fun buildExternalTracks(
        backend: PlayerBackend,
        selectedIndex: Int,
    ): Tracks {
        if (backend == PlayerBackend.MPV) {
            return buildTracks(
                videoId = "1:1",
                audioIds = listOf("0:1"),
                subtitleIds = listOf("2:1", "3:e:2"),
            )
        }
        return buildTracks(
            videoId = "0:2",
            audioIds = listOf("0:1"),
            subtitleIds = listOf("0:3", "1:e:$selectedIndex"),
        )
    }

    private fun buildMissingIdTracks(backend: PlayerBackend): Tracks {
        if (backend == PlayerBackend.MPV) {
            return buildMpvTracks()
        }
        return buildTracks(
            videoId = "0:1",
            audioIds = listOf("0:3", "0:4", "0:5"),
            subtitleIds = listOf("0:6", "0:7", "0:8"),
        )
    }

    private fun buildDifferentOrderedTracks(backend: PlayerBackend): Tracks {
        if (backend == PlayerBackend.MPV) {
            return buildMpvTracks()
        }
        return buildTracks(
            videoId = "0:1",
            audioIds = listOf("0:2", "0:4", "0:3"),
            subtitleIds = listOf("0:5", "0:6", "0:7", "0:8", "1:e:8"),
        )
    }

    private fun buildMpvTracks(externalSubtitleId: String? = null): Tracks =
        buildTracks(
            videoId = "0:1",
            audioIds = listOf("1:1", "2:2", "3:3"),
            subtitleIds = listOf("4:1", "5:2", "6:3") + listOfNotNull(externalSubtitleId),
        )

    private fun buildTracks(
        videoId: String,
        audioIds: List<String>,
        subtitleIds: List<String>,
    ): Tracks {
        val groups =
            listOf(singleFormatGroup(videoId, "video/default")) +
                audioIds.map { singleFormatGroup(it, "audio/default") } +
                subtitleIds.map { singleFormatGroup(it, "text/default") }
        return Tracks(groups)
    }

    private fun singleFormatGroup(
        id: String,
        sampleMimeType: String,
    ): Tracks.Group {
        val format =
            Format
                .Builder()
                .setId(id)
                .setSampleMimeType(sampleMimeType)
                .build()
        return Tracks.Group(TrackGroup(format), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(false))
    }

    @Test
    fun `test MPV embedded`() {
        val resource = javaClass.classLoader?.getResource("embedded_subs.json")
        Assert.assertNotNull(resource)
        val fileContents = Paths.get(resource!!.toURI()).readText()
        val source = Json.decodeFromString<MediaSourceInfo>(fileContents)
        val tracks = buildEmbeddedTracks(PlayerBackend.MPV)
        Assert.assertEquals(7, source.mediaStreams?.size)

        val trackSelectionParameters = TrackSelectionParameters.Builder().build()

        TrackSelectionUtils
            .createTrackSelections(
                trackSelectionParams = trackSelectionParameters,
                tracks = tracks,
                audioIndex = 1,
                subtitleIndex = 4,
                source = source,
            ).also { result ->
                Assert.assertTrue(result.bothSelected)
                Assert.assertEquals("1:1", result.trackSelectionParameters.getAudioOverride()?.id)
                Assert.assertEquals("4:1", result.trackSelectionParameters.getSubtitleOverride()?.id)
            }

        TrackSelectionUtils
            .createTrackSelections(
                trackSelectionParams = trackSelectionParameters,
                tracks = tracks,
                audioIndex = 2,
                subtitleIndex = 4,
                source = source,
            ).also { result ->
                Assert.assertTrue(result.bothSelected)
                Assert.assertEquals("2:2", result.trackSelectionParameters.getAudioOverride()?.id)
                Assert.assertEquals("4:1", result.trackSelectionParameters.getSubtitleOverride()?.id)
            }

        TrackSelectionUtils
            .createTrackSelections(
                trackSelectionParams = trackSelectionParameters,
                tracks = tracks,
                audioIndex = 1,
                subtitleIndex = TrackIndex.DISABLED,
                source = source,
            ).also { result ->
                Assert.assertTrue(result.bothSelected)
                Assert.assertEquals("1:1", result.trackSelectionParameters.getAudioOverride()?.id)
                Assert.assertEquals(null, result.trackSelectionParameters.getSubtitleOverride()?.id)
            }
    }

    @Test
    fun `test ExoPlayer embedded`() {
        val resource = javaClass.classLoader?.getResource("embedded_subs.json")
        Assert.assertNotNull(resource)
        val fileContents = Paths.get(resource!!.toURI()).readText()
        val source = Json.decodeFromString<MediaSourceInfo>(fileContents)
        val tracks = buildEmbeddedTracks(PlayerBackend.EXO_PLAYER)
        Assert.assertEquals(7, source.mediaStreams?.size)

        val trackSelectionParameters = TrackSelectionParameters.Builder().build()

        TrackSelectionUtils
            .createTrackSelections(
                trackSelectionParams = trackSelectionParameters,
                tracks = tracks,
                audioIndex = 1,
                subtitleIndex = 4,
                source = source,
            ).also { result ->
                Assert.assertTrue(result.bothSelected)
                Assert.assertEquals("2", result.trackSelectionParameters.getAudioOverride()?.id)
                Assert.assertEquals("5", result.trackSelectionParameters.getSubtitleOverride()?.id)
            }

        TrackSelectionUtils
            .createTrackSelections(
                trackSelectionParams = trackSelectionParameters,
                tracks = tracks,
                audioIndex = 2,
                subtitleIndex = 4,
                source = source,
            ).also { result ->
                Assert.assertTrue(result.bothSelected)
                Assert.assertEquals("3", result.trackSelectionParameters.getAudioOverride()?.id)
                Assert.assertEquals("5", result.trackSelectionParameters.getSubtitleOverride()?.id)
            }

        TrackSelectionUtils
            .createTrackSelections(
                trackSelectionParams = trackSelectionParameters,
                tracks = tracks,
                audioIndex = 2,
                subtitleIndex = 6,
                source = source,
            ).also { result ->
                Assert.assertTrue(result.bothSelected)
                Assert.assertEquals("3", result.trackSelectionParameters.getAudioOverride()?.id)
                Assert.assertEquals("7", result.trackSelectionParameters.getSubtitleOverride()?.id)
            }

        TrackSelectionUtils
            .createTrackSelections(
                trackSelectionParams = trackSelectionParameters,
                tracks = tracks,
                audioIndex = 1,
                subtitleIndex = TrackIndex.DISABLED,
                source = source,
            ).also { result ->
                Assert.assertTrue(result.bothSelected)
                Assert.assertEquals("2", result.trackSelectionParameters.getAudioOverride()?.id)
                Assert.assertEquals(null, result.trackSelectionParameters.getSubtitleOverride()?.id)
            }
    }

    @Test
    fun `test MPV no embedded`() {
        val resource = javaClass.classLoader?.getResource("no_embedded_subs.json")
        Assert.assertNotNull(resource)
        val fileContents = Paths.get(resource!!.toURI()).readText()
        val source = Json.decodeFromString<MediaSourceInfo>(fileContents)
        val tracks = buildNoEmbeddedTracks(PlayerBackend.MPV)
        Assert.assertEquals(5, source.mediaStreams?.size)

        val trackSelectionParameters = TrackSelectionParameters.Builder().build()

        TrackSelectionUtils
            .createTrackSelections(
                trackSelectionParams = trackSelectionParameters,
                tracks = tracks,
                audioIndex = 2,
                subtitleIndex = 0,
                source = source,
            ).also { result ->
                Assert.assertTrue(result.bothSelected)
                Assert.assertEquals("1:1", result.trackSelectionParameters.getAudioOverride()?.id)
                Assert.assertEquals("7:e:4", result.trackSelectionParameters.getSubtitleOverride()?.id)
            }

        TrackSelectionUtils
            .createTrackSelections(
                trackSelectionParams = trackSelectionParameters,
                tracks = tracks,
                audioIndex = 3,
                subtitleIndex = 0,
                source = source,
            ).also { result ->
                Assert.assertTrue(result.bothSelected)
                Assert.assertEquals("2:2", result.trackSelectionParameters.getAudioOverride()?.id)
                Assert.assertEquals("7:e:4", result.trackSelectionParameters.getSubtitleOverride()?.id)
            }
    }

    @Test
    fun `test ExoPlayer no embedded`() {
        val resource = javaClass.classLoader?.getResource("no_embedded_subs.json")
        Assert.assertNotNull(resource)
        val fileContents = Paths.get(resource!!.toURI()).readText()
        val source = Json.decodeFromString<MediaSourceInfo>(fileContents)
        val tracks = buildNoEmbeddedTracks(PlayerBackend.EXO_PLAYER)
        Assert.assertEquals(5, source.mediaStreams?.size)

        val trackSelectionParameters = TrackSelectionParameters.Builder().build()

        TrackSelectionUtils
            .createTrackSelections(
                trackSelectionParams = trackSelectionParameters,
                tracks = tracks,
                audioIndex = 2,
                subtitleIndex = 0,
                source = source,
            ).also { result ->
                Assert.assertTrue(result.bothSelected)
                Assert.assertEquals("0:2", result.trackSelectionParameters.getAudioOverride()?.id)
                Assert.assertEquals("1:e:0", result.trackSelectionParameters.getSubtitleOverride()?.id)
            }
    }

    @Test
    fun `test MPV external`() {
        val resource = javaClass.classLoader?.getResource("external_subs.json")
        Assert.assertNotNull(resource)
        val fileContents = Paths.get(resource!!.toURI()).readText()
        val source = Json.decodeFromString<MediaSourceInfo>(fileContents)
        val tracks = buildExternalTracks(PlayerBackend.MPV, 0)
        Assert.assertEquals(6, source.mediaStreams?.size)

        val trackSelectionParameters = TrackSelectionParameters.Builder().build()

        TrackSelectionUtils
            .createTrackSelections(
                trackSelectionParams = trackSelectionParameters,
                tracks = tracks,
                audioIndex = 3,
                subtitleIndex = 0,
                source = source,
            ).also { result ->
                Assert.assertTrue(result.audioSelected)
                Assert.assertTrue(result.subtitleSelected)
                Assert.assertEquals("0:1", result.trackSelectionParameters.getAudioOverride()?.id)
                Assert.assertEquals("3:e:2", result.trackSelectionParameters.getSubtitleOverride()?.id)
            }

        // Select embedded subtitles
        TrackSelectionUtils
            .createTrackSelections(
                trackSelectionParams = trackSelectionParameters,
                tracks = tracks,
                audioIndex = 3,
                subtitleIndex = 5,
                source = source,
            ).also { result ->
                Assert.assertTrue(result.audioSelected)
                Assert.assertTrue(result.subtitleSelected)
                Assert.assertEquals(
                    "0:1",
                    result.trackSelectionParameters.getAudioOverride()?.id,
                )
                Assert.assertEquals(
                    "2:1",
                    result.trackSelectionParameters.getSubtitleOverride()?.id,
                )
            }
    }

    @Test
    fun `test ExoPlayer external`() {
        val resource = javaClass.classLoader?.getResource("external_subs.json")
        Assert.assertNotNull(resource)
        val fileContents = Paths.get(resource!!.toURI()).readText()
        val source = Json.decodeFromString<MediaSourceInfo>(fileContents)

        buildExternalTracks(PlayerBackend.EXO_PLAYER, 0).also { tracks ->
            Assert.assertEquals(6, source.mediaStreams?.size)

            val trackSelectionParameters = TrackSelectionParameters.Builder().build()

            TrackSelectionUtils
                .createTrackSelections(
                    trackSelectionParams = trackSelectionParameters,
                    tracks = tracks,
                    audioIndex = 3,
                    subtitleIndex = 0,
                    source = source,
                ).also { result ->
                    Assert.assertTrue(result.audioSelected)
                    Assert.assertTrue(result.subtitleSelected)
                    Assert.assertEquals(
                        "0:1",
                        result.trackSelectionParameters.getAudioOverride()?.id,
                    )
                    Assert.assertEquals(
                        "1:e:0",
                        result.trackSelectionParameters.getSubtitleOverride()?.id,
                    )
                }

            // Select embedded subtitles
            TrackSelectionUtils
                .createTrackSelections(
                    trackSelectionParams = trackSelectionParameters,
                    tracks = tracks,
                    audioIndex = 3,
                    subtitleIndex = 5,
                    source = source,
                ).also { result ->
                    Assert.assertTrue(result.audioSelected)
                    Assert.assertTrue(result.subtitleSelected)
                    Assert.assertEquals(
                        "0:1",
                        result.trackSelectionParameters.getAudioOverride()?.id,
                    )
                    Assert.assertEquals(
                        "0:3",
                        result.trackSelectionParameters.getSubtitleOverride()?.id,
                    )
                }
        }

        buildExternalTracks(PlayerBackend.EXO_PLAYER, 2).also { tracks ->
            Assert.assertEquals(6, source.mediaStreams?.size)

            val trackSelectionParameters = TrackSelectionParameters.Builder().build()

            TrackSelectionUtils
                .createTrackSelections(
                    trackSelectionParams = trackSelectionParameters,
                    tracks = tracks,
                    audioIndex = 3,
                    subtitleIndex = 2,
                    source = source,
                ).also { result ->
                    Assert.assertTrue(result.audioSelected)
                    Assert.assertTrue(result.subtitleSelected)
                    Assert.assertEquals(
                        "0:1",
                        result.trackSelectionParameters.getAudioOverride()?.id,
                    )
                    Assert.assertEquals(
                        "1:e:2",
                        result.trackSelectionParameters.getSubtitleOverride()?.id,
                    )
                }
        }
    }

    @Test
    fun `test ExoPlayer missing ids`() {
        val resource = javaClass.classLoader?.getResource("no_embedded_subs.json")
        Assert.assertNotNull(resource)
        val fileContents = Paths.get(resource!!.toURI()).readText()
        val source = Json.decodeFromString<MediaSourceInfo>(fileContents)
        val tracks = buildMissingIdTracks(PlayerBackend.EXO_PLAYER)
        val ids = tracks.groups.flatMap { g -> (0..<g.length).map { g.getTrackFormat(it).id } }
        Assert.assertTrue("0:1" in ids)
        Assert.assertTrue("0:2" !in ids)
        Assert.assertTrue("0:3" in ids)

        Assert.assertEquals(5, source.mediaStreams?.size)

        val trackSelectionParameters = TrackSelectionParameters.Builder().build()

        TrackSelectionUtils
            .createTrackSelections(
                trackSelectionParams = trackSelectionParameters,
                tracks = tracks,
                audioIndex = 3,
                subtitleIndex = TrackIndex.DISABLED,
                source = source,
            ).also { result ->
                Assert.assertTrue(result.bothSelected)
                Assert.assertEquals("0:4", result.trackSelectionParameters.getAudioOverride()?.id)
                Assert.assertEquals(null, result.trackSelectionParameters.getSubtitleOverride()?.id)
            }
    }

    @Test
    fun `test MPV missing ids`() {
        val resource = javaClass.classLoader?.getResource("no_embedded_subs.json")
        Assert.assertNotNull(resource)
        val fileContents = Paths.get(resource!!.toURI()).readText()
        val source = Json.decodeFromString<MediaSourceInfo>(fileContents)
        val tracks = buildMissingIdTracks(PlayerBackend.MPV)
        val ids = tracks.groups.flatMap { g -> (0..<g.length).map { g.getTrackFormat(it).id } }
        println(ids)

        Assert.assertEquals(5, source.mediaStreams?.size)

        val trackSelectionParameters = TrackSelectionParameters.Builder().build()

        TrackSelectionUtils
            .createTrackSelections(
                trackSelectionParams = trackSelectionParameters,
                tracks = tracks,
                audioIndex = 3,
                subtitleIndex = TrackIndex.DISABLED,
                source = source,
            ).also { result ->
                Assert.assertTrue(result.bothSelected)
                Assert.assertEquals("2:2", result.trackSelectionParameters.getAudioOverride()?.id)
                Assert.assertEquals(null, result.trackSelectionParameters.getSubtitleOverride()?.id)
            }
    }

    @Test
    fun `test ExoPlayer different order`() {
        val source =
            TestTracks
                .Builder()
                .addVideo()
                .addAudio(3)
                .addSubtitle(4)
                .addExternalSubtitle(1)
                .buildMediaSourceInfo()
        val tracks = buildDifferentOrderedTracks(PlayerBackend.EXO_PLAYER)

        Assert.assertEquals(9, source.mediaStreams?.size)

        val trackSelectionParameters = TrackSelectionParameters.Builder().build()

        TrackSelectionUtils
            .createTrackSelections(
                trackSelectionParams = trackSelectionParameters,
                tracks = tracks,
                audioIndex = 1,
                subtitleIndex = 8,
                source = source,
            ).also { result ->
                Assert.assertTrue(result.bothSelected)
                Assert.assertEquals("0:2", result.trackSelectionParameters.getAudioOverride()?.id)
                Assert.assertEquals(
                    "1:e:8",
                    result.trackSelectionParameters.getSubtitleOverride()?.id,
                )
            }

        TrackSelectionUtils
            .createTrackSelections(
                trackSelectionParams = trackSelectionParameters,
                tracks = tracks,
                audioIndex = 3,
                subtitleIndex = 8,
                source = source,
            ).also { result ->
                Assert.assertTrue(result.bothSelected)
                Assert.assertEquals("0:4", result.trackSelectionParameters.getAudioOverride()?.id)
                Assert.assertEquals(
                    "1:e:8",
                    result.trackSelectionParameters.getSubtitleOverride()?.id,
                )
            }
    }
}

internal fun TrackSelectionParameters.getAudioOverride(): Format? {
    this.overrides.forEach { (trackGroup, trackSelectionOverride) ->
        if (trackGroup.type == C.TRACK_TYPE_AUDIO) {
            return trackGroup.getFormat(trackSelectionOverride.trackIndices.first())
        }
    }
    return null
}

internal fun TrackSelectionParameters.getSubtitleOverride(): Format? {
    this.overrides.forEach { (trackGroup, trackSelectionOverride) ->
        if (trackGroup.type == C.TRACK_TYPE_TEXT) {
            return trackGroup.getFormat(trackSelectionOverride.trackIndices.first())
        }
    }
    return null
}
