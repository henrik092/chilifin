package com.github.damontecres.wholphin.ui.handy

// ChiliFin: unit tests for generic Jellyfin home video browsing, navigation, artwork fallbacks
// and the slim video detail page on phones.

import androidx.lifecycle.ViewModelStore
import androidx.navigation3.runtime.NavKey
import com.github.damontecres.wholphin.data.filter.FilterVideoType
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.Chapter
import com.github.damontecres.wholphin.data.model.ChapterTrickplay
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.services.ExtrasService
import com.github.damontecres.wholphin.services.MediaManagementService
import com.github.damontecres.wholphin.services.TrailerService
import com.github.damontecres.wholphin.ui.data.VideoSortOptions
import com.github.damontecres.wholphin.ui.successResponse
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.configure
import com.github.damontecres.wholphin.util.reset
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.operations.LibraryApi
import org.jellyfin.sdk.api.operations.UserLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ChapterInfo
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.TrickplayInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class PhoneHomeVideoTest {
    private val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()
    private val libraryId = UUID.fromString("55555555-5555-5555-5555-555555555555")
    private val genreId = UUID.fromString("66666666-6666-6666-6666-666666666666")

    @Before
    fun setUp() {
        WholphinDispatchers.configure(dispatcher)
    }

    @After
    fun tearDown() {
        store.clear()
        WholphinDispatchers.reset()
    }

    // --- home video and folder browsing via LibraryRules -------------------------------------

    @Test
    fun `home video library browses one level with videos, folders and photo albums`() {
        val source = bibliothekQuelle(libraryId, CollectionType.HOMEVIDEOS)
        assertFalse(source.rekursiv)
        assertEquals(VideoSortOptions, source.sortOptionen)
        assertTrue(breiteKacheln(CollectionType.HOMEVIDEOS))

        val unfiltered = source.abfrage(GetItemsFilter())
        assertFalse(unfiltered.rekursiv)
        assertEquals(
            listOf(BaseItemKind.VIDEO, BaseItemKind.FOLDER, BaseItemKind.PHOTO_ALBUM),
            unfiltered.filter.includeItemTypes,
        )
    }

    @Test
    fun `filters in a home video library reach recordings inside folders and photo albums`() {
        val source = bibliothekQuelle(libraryId, CollectionType.HOMEVIDEOS)

        val cases =
            listOf(
                GetItemsFilter(played = false),
                GetItemsFilter(favorite = true),
                GetItemsFilter(favorite = false),
                GetItemsFilter(genres = listOf(genreId)),
                GetItemsFilter(years = listOf(2026)),
                GetItemsFilter(decades = listOf(2020)),
                GetItemsFilter(videoTypes = listOf(FilterVideoType.HD)),
                GetItemsFilter(videoTypes = listOf(FilterVideoType.BLU_RAY)),
                GetItemsFilter(officialRatings = listOf("FSK-12")),
                GetItemsFilter(minCommunityRating = 7.0),
            )
        for (userFilter in cases) {
            val query = source.abfrage(userFilter)
            assertTrue("Expected recursive query for $userFilter", query.rekursiv)
            assertEquals("Expected videos only for $userFilter", listOf(BaseItemKind.VIDEO), query.filter.includeItemTypes)
        }

        // Clearing filters returns to level-by-level browsing with folders and photo albums.
        val cleared = source.abfrage(GetItemsFilter())
        assertFalse(cleared.rekursiv)
        assertEquals(
            listOf(BaseItemKind.VIDEO, BaseItemKind.FOLDER, BaseItemKind.PHOTO_ALBUM),
            cleared.filter.includeItemTypes,
        )
    }

    @Test
    fun `generic folder library lists current level unfiltered and reaches openable items when filtered`() {
        val source = bibliothekQuelle(libraryId, CollectionType.FOLDERS)

        val unfiltered = source.abfrage(GetItemsFilter())
        assertFalse(unfiltered.rekursiv)
        assertNull(unfiltered.filter.includeItemTypes)

        val filtered = source.abfrage(GetItemsFilter(played = false))
        assertTrue(filtered.rekursiv)
        assertEquals(
            listOf(
                BaseItemKind.MOVIE,
                BaseItemKind.SERIES,
                BaseItemKind.EPISODE,
                BaseItemKind.BOX_SET,
                BaseItemKind.VIDEO,
                BaseItemKind.MUSIC_VIDEO,
                BaseItemKind.PLAYLIST,
            ),
            filtered.filter.includeItemTypes,
        )
    }

    // --- navigation --------------------------------------------------------------------------

    @Test
    fun `opening photo albums and folders preserves home video library navigation`() {
        val stack = mutableListOf<NavKey>(HandyZiel.Start)
        val navigator = HandyNavigator(stack, mockk(relaxed = true))
        val albumId = UUID.randomUUID()
        val folderId = UUID.randomUUID()
        val videoId = UUID.randomUUID()

        val album = BaseItem(BaseItemDto(id = albumId, type = BaseItemKind.PHOTO_ALBUM, name = "Mixed album"))
        navigator.oeffnen(album, CollectionType.HOMEVIDEOS)
        val albumDest = stack.last() as HandyZiel.Raster
        assertEquals(albumId, albumDest.id)
        assertEquals("Mixed album", albumDest.name)
        assertEquals(CollectionType.HOMEVIDEOS, albumDest.sammlungsTyp)

        // Photo albums opened without an outer collection type still use home video browsing.
        navigator.oeffnen(BaseItem(BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.PHOTO_ALBUM, name = "Standalone album")))
        assertEquals(CollectionType.HOMEVIDEOS, (stack.last() as HandyZiel.Raster).sammlungsTyp)

        val folder = BaseItem(BaseItemDto(id = folderId, type = BaseItemKind.FOLDER, name = "Trips"))
        navigator.oeffnen(folder, CollectionType.HOMEVIDEOS)
        val folderDest = stack.last() as HandyZiel.Raster
        assertEquals(folderId, folderDest.id)
        assertEquals(CollectionType.HOMEVIDEOS, folderDest.sammlungsTyp)

        val video = BaseItem(BaseItemDto(id = videoId, type = BaseItemKind.VIDEO, name = "Clip"))
        navigator.oeffnen(video, CollectionType.HOMEVIDEOS)
        assertEquals(videoId, (stack.last() as HandyZiel.Film).id)
    }

    @Test
    fun `playing a chapter passes exact position flag without changing default callers`() {
        val stack = mutableListOf<NavKey>(HandyZiel.Start)
        val navigator = HandyNavigator(stack, mockk(relaxed = true))
        val video = BaseItem(BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.VIDEO, name = "Recording"))

        navigator.abspielenMit(video, 90_000L, exact = true)
        val chapterPlay = stack.last() as HandyZiel.Abspielen
        assertEquals(90_000L, chapterPlay.positionMs)
        assertTrue(chapterPlay.exact)

        navigator.abspielenMit(video, 0L)
        val regularPlay = stack.last() as HandyZiel.Abspielen
        assertEquals(0L, regularPlay.positionMs)
        assertFalse(regularPlay.exact)
    }

    // --- artwork selection & fallbacks -------------------------------------------------------

    @Test
    fun `wide image prefers recording thumbnail over backdrop and returns null without image tags`() {
        val id = UUID.randomUUID()
        val withThumb =
            BaseItem(
                BaseItemDto(
                    id = id,
                    type = BaseItemKind.VIDEO,
                    imageTags = mapOf(ImageType.THUMB to "t1", ImageType.PRIMARY to "p1"),
                    backdropImageTags = listOf("b1"),
                ),
            )
        assertEquals(WideImageSpec(id, ImageType.THUMB, "t1"), wideImageSpec(withThumb))

        val withPrimaryAndBackdrop =
            BaseItem(
                BaseItemDto(
                    id = id,
                    type = BaseItemKind.VIDEO,
                    imageTags = mapOf(ImageType.PRIMARY to "p1"),
                    backdropImageTags = listOf("b1"),
                ),
            )
        assertEquals(WideImageSpec(id, ImageType.PRIMARY, "p1"), wideImageSpec(withPrimaryAndBackdrop))

        val withBackdropOnly =
            BaseItem(
                BaseItemDto(
                    id = id,
                    type = BaseItemKind.VIDEO,
                    backdropImageTags = listOf("b1"),
                ),
            )
        assertEquals(WideImageSpec(id, ImageType.BACKDROP, "b1"), wideImageSpec(withBackdropOnly))

        val noImages = BaseItem(BaseItemDto(id = id, type = BaseItemKind.VIDEO))
        assertNull(wideImageSpec(noImages))

        val untaggedAlbum = BaseItem(BaseItemDto(id = id, type = BaseItemKind.PHOTO_ALBUM))
        assertNull(wideImageSpec(untaggedAlbum))

        val taggedFolder =
            BaseItem(
                BaseItemDto(
                    id = id,
                    type = BaseItemKind.FOLDER,
                    imageTags = mapOf(ImageType.PRIMARY to "f1"),
                ),
            )
        assertEquals(WideImageSpec(id, ImageType.PRIMARY, "f1"), wideImageSpec(taggedFolder))
    }

    // --- slim video detail helpers & ViewModel requests --------------------------------------

    @Test
    fun `video chapter helpers detect artwork, active chapter and blank titles`() {
        val id = UUID.randomUUID()
        val trickplay =
            ChapterTrickplay(
                mediaSourceId = id,
                info = TrickplayInfo(width = 320, height = 180, tileWidth = 10, tileHeight = 10, thumbnailCount = 10, interval = 10_000, bandwidth = 0),
                sheetIndex = 0,
                tileIndex = 1,
            )
        val plainChapters =
            listOf(
                Chapter(id, "Intro", 0.seconds, null, 0),
                Chapter(id, "   ", 10.minutes, null, 1),
                Chapter(id, "Outro", 25.minutes, null, 2),
            )
        assertFalse(hasChapterThumbnails(plainChapters))
        assertEquals("Intro", chapterTitleOrNull(plainChapters[0]))
        assertNull(chapterTitleOrNull(plainChapters[1]))
        assertEquals(-1, activeChapterIndex(plainChapters, Duration.ZERO))
        assertEquals(0, activeChapterIndex(plainChapters, 30.seconds))
        assertEquals(1, activeChapterIndex(plainChapters, 15.minutes))
        assertEquals(2, activeChapterIndex(plainChapters, 40.minutes))

        assertTrue(hasChapterThumbnails(listOf(Chapter(id, "Tagged", 0.seconds, "tag", 0))))
        assertTrue(hasChapterThumbnails(listOf(Chapter(id, "Trickplay", 0.seconds, null, 0, trickplay = trickplay))))
    }

    @Test
    fun `video metadata and resolution label handle landscape, vertical and missing dimensions`() {
        fun videoWith(
            width: Int?,
            height: Int?,
        ): BaseItem =
            BaseItem(
                BaseItemDto(
                    id = UUID.randomUUID(),
                    type = BaseItemKind.VIDEO,
                    mediaSources =
                        listOf(
                            localMovieSource.copy(
                                mediaStreams =
                                    listOf(
                                        testMediaStream(0, MediaStreamType.VIDEO).copy(width = width, height = height),
                                    ),
                            ),
                        ),
                ),
            )

        assertEquals("4K", videoResolutionLabel(videoWith(3840, 2160)))
        assertEquals("1080p", videoResolutionLabel(videoWith(1920, 1080)))
        assertEquals("1080p", videoResolutionLabel(videoWith(1080, 1920)))
        assertEquals("720p", videoResolutionLabel(videoWith(1280, 720)))
        assertNull(videoResolutionLabel(videoWith(null, null)))

        assertEquals("Dec 15, 2026 · 1 h 10 min · 1080p", videoMetadataParts("Dec 15, 2026", "1 h 10 min", "1080p"))
        assertEquals("45 min", videoMetadataParts(null, "45 min", null))
    }

    @Test
    fun `standalone video detail loads chapters and tracks without movie side requests`() =
        runTest(dispatcher) {
            val id = UUID.randomUUID()
            val dto =
                BaseItemDto(
                    id = id,
                    type = BaseItemKind.VIDEO,
                    name = "Workshop recording",
                    chapters =
                        listOf(
                            ChapterInfo(startPositionTicks = 0L, name = "Opening", imageDateModified = LocalDateTime.MIN),
                            ChapterInfo(startPositionTicks = 6_000_000_000L, name = "Demo", imageDateModified = LocalDateTime.MIN),
                        ),
                )
            val api = mockk<ApiClient>()
            val userLibrary = mockk<UserLibraryApi>()
            val libraryApi = mockk<LibraryApi>()
            val trailers = mockk<TrailerService>()
            val extras = mockk<ExtrasService>()
            val management = mockk<MediaManagementService>()
            every { api.userLibraryApi } returns userLibrary
            every { api.libraryApi } returns libraryApi
            every { management.deletedItemFlow } returns MutableSharedFlow()
            coEvery { userLibrary.getItem(id) } returns successResponse(dto)

            val model =
                HandyDetailViewModel(
                    context = mockk(),
                    api = api,
                    serverRepository = mockk(relaxed = true),
                    itemPlaybackRepository = mockk { coEvery { getSelectedTracks(any(), any(), any()) } returns null },
                    userPreferencesService = mockk { coEvery { getCurrent() } returns mockk() },
                    favoriteWatchManager = mockk(),
                    trailerService = trailers,
                    extrasService = extras,
                    mediaManagementService = management,
                    id = id,
                    umfang = HandyDetailUmfang.VOLL,
                )
            store.put("video", model)
            advanceUntilIdle()

            assertEquals("Workshop recording", model.zustand.value.item?.name)
            assertEquals(listOf("Opening", "Demo"), model.zustand.value.kapitel.map { it.name })
            assertTrue(model.zustand.value.personen.isEmpty())
            verify { trailers wasNot Called }
            verify { extras wasNot Called }
            verify { libraryApi wasNot Called }
            coVerify(exactly = 1) { userLibrary.getItem(id) }
        }
}
