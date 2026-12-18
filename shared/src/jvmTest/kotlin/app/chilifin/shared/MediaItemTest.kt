package app.chilifin.shared

import app.chilifin.shared.model.ImageUrls
import app.chilifin.shared.model.ItemImages
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.model.cardImage
import app.chilifin.shared.model.toMediaItem
import app.chilifin.shared.playback.Chapter
import org.jellyfin.sdk.api.client.util.ApiSerializer
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ImageType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MediaItemTest {
    private fun decode(json: String): BaseItemDto = ApiSerializer.decodeResponseBody(json)

    @Test
    fun `movie maps fields and resume state`() {
        val m = decode(Fixtures.movie).toMediaItem()
        assertEquals("Apollo 11", m.name)
        assertEquals(ItemKind.MOVIE, m.kind)
        assertEquals(2019, m.productionYear)
        assertEquals(listOf("Documentary", "History"), m.genres)
        assertTrue(m.isResumable)
        assertTrue(m.isPlayable)
        assertEquals(56_400_000_000 - 12_000_000_000, m.remainingTicks)
        assertEquals("t1", m.images.thumbTag)
        assertEquals("b1", m.images.backdropTag)
    }

    @Test
    fun `episode maps series and season`() {
        val e = decode(Fixtures.episode(Ids.EP2, 2)).toMediaItem()
        assertEquals(ItemKind.EPISODE, e.kind)
        assertEquals(Ids.SERIES, e.seriesId)
        assertEquals(1, e.parentIndexNumber)
        assertEquals(2, e.indexNumber)
        assertFalse(e.isResumable)
        assertNull(e.remainingTicks)
    }

    @Test
    fun `image urls pick the right owner and type`() {
        val urls = ImageUrls(FakeApiClient())
        val episode = decode(Fixtures.episode(Ids.EP1, 1)).toMediaItem()
        val poster = assertNotNull(urls.poster(episode))
        assertTrue(poster.contains("/Items/${Ids.SERIES}/Images/Primary"), poster)
        val wide = assertNotNull(urls.landscape(episode))
        assertTrue(wide.contains("/Items/${Ids.EP1}/Images/Primary"), wide)
        val backdrop = assertNotNull(urls.backdrop(episode))
        assertTrue(backdrop.contains("/Items/${Ids.SERIES}/Images/Backdrop"), backdrop)
        val movie = decode(Fixtures.movie).toMediaItem()
        assertTrue(urls.landscape(movie)!!.contains("/Images/Thumb"))
        // Image URLs never carry the access token.
        assertFalse(poster.contains("test-token"))
    }

    @Test
    fun `cards show the series poster for episodes, then the season poster, a scene only as fitted fallback`() {
        val episode = decode(Fixtures.episode(Ids.EP1, 1)).toMediaItem()
        val series = assertNotNull(cardImage(episode))
        assertEquals(Ids.SERIES, series.itemId)
        assertEquals(ImageType.PRIMARY, series.type)
        assertFalse(series.wide)

        // Jellyfin's ParentPrimaryImage* fields are mapped and used when the series has no poster.
        val withSeason = decode(
            Fixtures.episode(Ids.EP1, 1).replace(
                "\"SeriesPrimaryImageTag\":\"sp\"",
                "\"ParentPrimaryImageItemId\":\"${Ids.SEASON1}\",\"ParentPrimaryImageTag\":\"s1\"",
            ),
        ).toMediaItem()
        assertEquals(Ids.SEASON1, withSeason.images.parentPrimaryItemId)
        val season = assertNotNull(cardImage(withSeason))
        assertEquals(Ids.SEASON1, season.itemId)
        assertFalse(season.wide)

        val bare = episode.copy(images = ItemImages(primaryTag = "ep1"))
        val scene = assertNotNull(cardImage(bare))
        assertEquals(Ids.EP1, scene.itemId)
        assertTrue(scene.wide)

        val url = assertNotNull(ImageUrls(FakeApiClient()).card(episode))
        assertTrue(url.url.contains("/Items/${Ids.SERIES}/Images/Primary"), url.url)
        assertFalse(url.wide)
    }

    @Test
    fun `cards keep posters of movies and mark wide folder and video pictures`() {
        val movie = decode(Fixtures.movie).toMediaItem()
        val poster = assertNotNull(cardImage(movie))
        assertEquals(ImageType.PRIMARY, poster.type)
        assertFalse(poster.wide)

        fun item(kind: ItemKind, ratio: Double?, images: ItemImages = ItemImages(primaryTag = "p")) =
            MediaItem("66666666-6666-6666-6666-666666666601", "x", kind, primaryAspectRatio = ratio, images = images)
        assertTrue(cardImage(item(ItemKind.FOLDER, 1.78))!!.wide)
        assertTrue(cardImage(item(ItemKind.FOLDER, null))!!.wide)
        assertFalse(cardImage(item(ItemKind.FOLDER, 0.67))!!.wide)
        assertTrue(cardImage(item(ItemKind.VIDEO, 1.78))!!.wide)
        // No poster: the backdrop is the fallback and must be fitted, not cropped.
        val backdropOnly = cardImage(item(ItemKind.MOVIE, null, ItemImages(backdropTag = "b")))!!
        assertEquals(ImageType.BACKDROP, backdropOnly.type)
        assertTrue(backdropOnly.wide)
        // A season without its own poster borrows the series poster.
        val season = item(ItemKind.SEASON, null, ItemImages(seriesPrimaryTag = "sp")).copy(seriesId = Ids.SERIES)
        assertEquals(Ids.SERIES, cardImage(season)!!.itemId)
    }

    @Test
    fun `photo albums map to folders and item chapters map with image urls`() {
        val album = decode(
            """{"Name":"Trip","Id":"66666666-6666-6666-6666-666666666602","Type":"PhotoAlbum","IsFolder":true}""",
        ).toMediaItem()
        assertEquals(ItemKind.FOLDER, album.kind)

        val video = decode(
            """
            {"Name":"Clip","Id":"${Ids.MOVIE}","Type":"Video","RunTimeTicks":36000000000,"MediaType":"Video",
             "Chapters":[
               {"StartPositionTicks":12000000000,"Name":"Part 2","ImageTag":"ct2","ImageDateModified":"2026-12-06T10:00:00Z"},
               {"StartPositionTicks":0,"Name":"Intro","ImageDateModified":"2026-12-06T10:00:00Z"}
             ]}
            """.trimIndent(),
        ).toMediaItem()
        assertEquals(
            listOf(
                Chapter("Intro", 0.0),
                Chapter("Part 2", 1200.0, imageIndex = 0, imageTag = "ct2"),
            ),
            video.chapters,
        )
        val urls = ImageUrls(FakeApiClient())
        assertNull(urls.chapter(video.id, video.chapters[0]))
        val chapterUrl = assertNotNull(urls.chapter(video.id, video.chapters[1], width = 360))
        assertTrue(chapterUrl.contains("/Items/${Ids.MOVIE}/Images/Chapter/0"), chapterUrl)
        assertTrue(chapterUrl.contains("tag=ct2"), chapterUrl)
        assertFalse(chapterUrl.contains("test-token"), chapterUrl)
    }
}
