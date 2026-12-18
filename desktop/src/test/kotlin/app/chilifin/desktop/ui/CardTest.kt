package app.chilifin.desktop.ui

import app.chilifin.desktop.ui.components.cardLines
import app.chilifin.desktop.ui.screens.gridCardSubtitle
import app.chilifin.desktop.ui.screens.gridItemIsWide
import app.chilifin.desktop.ui.screens.homeCardIsWide
import app.chilifin.desktop.ui.screens.prefersWideTiles
import app.chilifin.player.browse.LibraryScope
import app.chilifin.shared.browse.HomeRow
import app.chilifin.shared.model.ItemImages
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.LibraryType
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.model.cardImage
import app.chilifin.shared.model.landscapeImage
import org.jellyfin.sdk.model.api.ImageType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CardTest {
    private val seriesId = "44444444-4444-4444-4444-444444444400"

    private fun episode(name: String, series: String? = "Test Show", season: Int? = 1, number: Int? = 3) = MediaItem(
        id = "55555555-5555-5555-5555-555555555501", name = name, kind = ItemKind.EPISODE,
        seriesId = seriesId, seriesName = series, parentIndexNumber = season, indexNumber = number,
        images = ItemImages(primaryTag = "ep", seriesPrimaryTag = "sp"),
    )

    @Test
    fun `episode cards name the series, then season, episode and title once`() {
        assertEquals("Test Show" to "S1 · E3 · Pilot", EnglishStrings.cardLines(episode("Pilot")))
        assertEquals("Test Show" to "S1 · F3 · Pilot", GermanStrings.cardLines(episode("Pilot")))
        // An episode without a title of its own does not repeat the series name.
        assertEquals("Test Show" to "S1 · E3", EnglishStrings.cardLines(episode("Test Show")))
        assertEquals("Test Show" to "E3", EnglishStrings.cardLines(episode("", season = null)))
        assertEquals("Pilot" to "S1 · E3", EnglishStrings.cardLines(episode("Pilot", series = null)))
        val movie = MediaItem("m", "Apollo 11", ItemKind.MOVIE, productionYear = 2019)
        assertEquals("Apollo 11" to "2019", EnglishStrings.cardLines(movie))
    }

    @Test
    fun `only grids of landscape pictures get wide tiles`() {
        fun folder(id: String, ratio: Double?) =
            MediaItem(id, id, ItemKind.FOLDER, primaryAspectRatio = ratio, images = ItemImages(primaryTag = "p"))
        fun video(id: String, ratio: Double?, images: ItemImages = ItemImages(primaryTag = "v")) =
            MediaItem(id, id, ItemKind.VIDEO, primaryAspectRatio = ratio, images = images)
        val poster = MediaItem("m", "m", ItemKind.MOVIE, primaryAspectRatio = 0.67, images = ItemImages(primaryTag = "p"))
        assertTrue(prefersWideTiles(listOf(folder("a", 1.78), folder("b", null), MediaItem("c", "c", ItemKind.FOLDER))))
        assertTrue(prefersWideTiles(listOf(video("v1", 1.78), video("v2", null), video("v3", null, ItemImages()))))
        assertTrue(prefersWideTiles(listOf(folder("a", 1.78), video("v1", null))))
        assertFalse(prefersWideTiles(listOf(folder("a", 1.78), poster)))
        assertFalse(prefersWideTiles(listOf(video("v1", 1.78), poster)))
        // Episodes show their series poster, so an episode grid stays a poster grid.
        assertFalse(prefersWideTiles(listOf(episode("Pilot"))))
        assertFalse(prefersWideTiles(emptyList()))
    }

    @Test
    fun `standalone videos use landscape thumbnails while movies, series and episodes keep posters`() {
        val movie = MediaItem("m", "Apollo 11", ItemKind.MOVIE, primaryAspectRatio = 0.67, images = ItemImages(primaryTag = "p"))
        val series = MediaItem("s", "Show", ItemKind.SERIES, primaryAspectRatio = 0.67, images = ItemImages(primaryTag = "p"))
        val ep = episode("Pilot")
        val video = MediaItem(
            "v",
            "Stream VOD",
            ItemKind.VIDEO,
            images = ItemImages(
                primaryTag = "vp",
                backdropTag = "vb",
                parentBackdropItemId = "folder",
                parentBackdropTag = "fb",
            ),
        )
        val videoWithThumb = video.copy(images = video.images.copy(thumbTag = "vt"))
        val verticalVideo = video.copy(primaryAspectRatio = 0.56)

        // Home latest rows switch only standalone videos and episodes to wide cards.
        assertTrue(homeCardIsWide(HomeRow.Kind.LATEST, video))
        assertTrue(homeCardIsWide(HomeRow.Kind.LATEST, ep))
        assertFalse(homeCardIsWide(HomeRow.Kind.LATEST, movie))
        assertFalse(homeCardIsWide(HomeRow.Kind.LATEST, series))
        assertTrue(homeCardIsWide(HomeRow.Kind.RESUME, movie))

        // Mixed poster grids keep movies/series/episodes as posters while rendering standalone videos wide.
        assertTrue(gridItemIsWide(wideTiles = false, video))
        assertFalse(gridItemIsWide(wideTiles = false, movie))
        assertFalse(gridItemIsWide(wideTiles = false, series))
        assertFalse(gridItemIsWide(wideTiles = false, ep))

        // Standalone videos default to wide primary thumbnails and prefer their own image over folder backdrops.
        val own = assertNotNull(cardImage(video))
        assertEquals("v", own.itemId)
        assertEquals(ImageType.PRIMARY, own.type)
        assertTrue(own.wide)
        assertEquals(own, landscapeImage(video))

        // Explicit thumbs win when present; portrait video primaries stay marked non-wide so cards fit them.
        val thumb = assertNotNull(cardImage(videoWithThumb))
        assertEquals(ImageType.THUMB, thumb.type)
        assertTrue(thumb.wide)
        assertFalse(assertNotNull(cardImage(verticalVideo)).wide)
    }

    @Test
    fun `home-video grids keep wide tiles, propagate folder type and format video and folder subtitles`() {
        val portraitFolder = MediaItem(
            "f",
            "Album",
            ItemKind.FOLDER,
            childCount = 5,
            primaryAspectRatio = 0.67,
            images = ItemImages(primaryTag = "p"),
        )
        val startedVideo = MediaItem(
            "v",
            "Family Trip",
            ItemKind.VIDEO,
            productionYear = 2026,
            runTimeTicks = 36_000_000_000,
            positionTicks = 12_000_000_000,
        )
        val unstartedVideo = startedVideo.copy(positionTicks = 0)

        assertTrue(prefersWideTiles(LibraryScope.HOME_VIDEOS, listOf(portraitFolder)))
        assertFalse(prefersWideTiles(LibraryScope.FOLDER, listOf(portraitFolder)))
        assertTrue(homeCardIsWide(HomeRow.Kind.LATEST, portraitFolder, LibraryType.HOME_VIDEOS))
        assertFalse(homeCardIsWide(HomeRow.Kind.LATEST, portraitFolder, LibraryType.MIXED))

        assertEquals(LibraryType.HOME_VIDEOS, folderLibraryType(ItemKind.FOLDER, LibraryType.HOME_VIDEOS))
        assertEquals(LibraryType.MIXED, folderLibraryType(ItemKind.FOLDER, LibraryType.MIXED))
        assertEquals(LibraryType.MIXED, folderLibraryType(ItemKind.COLLECTION, LibraryType.HOME_VIDEOS))

        assertEquals("2026 · 40 min left", EnglishStrings.gridCardSubtitle(startedVideo, "2026"))
        assertEquals("2026 · 1 h", EnglishStrings.gridCardSubtitle(unstartedVideo, "2026"))
        assertEquals("Folder", EnglishStrings.gridCardSubtitle(portraitFolder, null))
        assertEquals("Ordner", GermanStrings.gridCardSubtitle(portraitFolder, null))
    }
}
