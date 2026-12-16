package com.github.damontecres.wholphin.ui

// ChiliFin: own file, not from Wholphin. The picture a poster tile shows for an episode in the
// history and in poster grids (PosterArt.kt): series poster, season poster, own still.

import com.github.damontecres.wholphin.data.model.BaseItem
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class PosterArtTest {
    private val seriesId = UUID.randomUUID()
    private val seasonId = UUID.randomUUID()
    private val episodeId = UUID.randomUUID()

    private fun episode(
        seriesTag: String? = null,
        seasonTag: String? = null,
        still: String? = null,
        ratio: Double? = null,
    ) = BaseItemDto(
        id = episodeId,
        type = BaseItemKind.EPISODE,
        seriesId = seriesId,
        seasonId = seasonId,
        seriesPrimaryImageTag = seriesTag,
        // The server writes ids without dashes.
        parentPrimaryImageItemId = seasonTag?.let { seasonId.toString().replace("-", "") },
        parentPrimaryImageTag = seasonTag,
        imageTags = still?.let { mapOf(ImageType.PRIMARY to it) },
        primaryImageAspectRatio = ratio,
    )

    @Test
    fun theSeriesPosterComesFirst() {
        val art = episodePosterArt(episode(seriesTag = "s", seasonTag = "p", still = "e"))

        assertEquals(PosterArt(seriesId, "s", wide = false), art)
    }

    @Test
    fun aRowWithSeriesArtTurnedOffKeepsTheEpisodeStill() {
        val data = episode(seriesTag = "s", seasonTag = "p", still = "e")
        assertEquals(PosterArt(episodeId, "e", wide = true), episodePosterArt(data, useSeries = false))
    }

    @Test
    fun withoutSeriesPosterTheSeasonComesBeforeTheOwnStill() {
        val art = episodePosterArt(episode(seasonTag = "p", still = "e"))

        assertEquals(PosterArt(seasonId, "p", wide = false), art)
    }

    @Test
    fun theOwnStillIsTheLastResortAndLandscape() {
        assertEquals(PosterArt(episodeId, "e", wide = true), episodePosterArt(episode(still = "e")))
        assertEquals(PosterArt(episodeId, "e", wide = true), episodePosterArt(episode(still = "e", ratio = 1.78)))
        assertEquals(PosterArt(episodeId, "e", wide = false), episodePosterArt(episode(still = "e", ratio = 0.67)))
    }

    @Test
    fun anEpisodeWithoutAnyPictureHasNone() {
        assertNull(episodePosterArt(episode()))
    }

    @Test
    fun libraryFoldersAndVideosAreLandscapeWithoutARatio() {
        fun item(
            type: BaseItemKind,
            ratio: Double? = null,
        ) = BaseItemDto(id = UUID.randomUUID(), type = type, primaryImageAspectRatio = ratio)

        val video = BaseItem(item(BaseItemKind.VIDEO))
        assertEquals(AspectRatios.WIDE, video.thumbnailRatio(AspectRatios.TALL))
        assertEquals(AspectRatios.SQUARE, video.thumbnailRatio(AspectRatios.SQUARE))
        assertEquals(AspectRatios.TALL, BaseItem(item(BaseItemKind.MOVIE)).thumbnailRatio(AspectRatios.TALL))
        assertTrue(hasWidePrimary(item(BaseItemKind.COLLECTION_FOLDER)))
        assertTrue(hasWidePrimary(item(BaseItemKind.VIDEO)))
        assertFalse(hasWidePrimary(item(BaseItemKind.MOVIE)))
        assertFalse(hasWidePrimary(item(BaseItemKind.FOLDER)))
        assertTrue(hasWidePrimary(item(BaseItemKind.FOLDER, ratio = 1.78)))
        assertFalse(hasWidePrimary(item(BaseItemKind.VIDEO, ratio = 0.67)))
    }
}
