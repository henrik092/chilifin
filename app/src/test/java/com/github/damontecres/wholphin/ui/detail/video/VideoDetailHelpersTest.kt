package com.github.damontecres.wholphin.ui.detail.video

import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.Chapter
import com.github.damontecres.wholphin.services.ImageUrlService
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.imageApi
import org.jellyfin.sdk.api.operations.ImageApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class VideoDetailHelpersTest {
    private val mockApi = mockk<ApiClient>()
    private val imageUrlService = ImageUrlService(mockApi)
    private val itemId = UUID.randomUUID()

    @Before
    fun setUp() {
        every { mockApi.baseUrl } returns "http://localhost"
        every { mockApi.createUrl(any(), any(), any(), any()) } answers { callOriginal() }
        every { mockApi.imageApi } returns ImageApi(mockApi)
    }

    @Test
    fun `playbackProgressPercent prefers playedPercentage and falls back to ticks ratio`() {
        val explicit =
            BaseItemDto(
                id = itemId,
                type = BaseItemKind.VIDEO,
                runTimeTicks = 1_000L,
                userData =
                    UserItemDataDto(
                        playbackPositionTicks = 250L,
                        playedPercentage = 42.5,
                        playCount = 0,
                        isFavorite = false,
                        played = false,
                        key = "k",
                        itemId = itemId,
                    ),
            )
        assertEquals(42.5, playbackProgressPercent(explicit)!!, 0.001)

        val ticksOnly =
            BaseItemDto(
                id = itemId,
                type = BaseItemKind.VIDEO,
                runTimeTicks = 2_000L,
                userData =
                    UserItemDataDto(
                        playbackPositionTicks = 500L,
                        playedPercentage = null,
                        playCount = 0,
                        isFavorite = false,
                        played = false,
                        key = "k",
                        itemId = itemId,
                    ),
            )
        assertEquals(25.0, playbackProgressPercent(ticksOnly)!!, 0.001)

        val notStarted =
            BaseItemDto(
                id = itemId,
                type = BaseItemKind.VIDEO,
                runTimeTicks = 2_000L,
                userData =
                    UserItemDataDto(
                        playbackPositionTicks = 0L,
                        playedPercentage = null,
                        playCount = 0,
                        isFavorite = false,
                        played = false,
                        key = "k",
                        itemId = itemId,
                    ),
            )
        assertNull(playbackProgressPercent(notStarted))
    }

    @Test
    fun `homeVideoCardImageUrl skips untagged items instead of producing 404 URLs`() {
        val noArt = BaseItem(BaseItemDto(id = itemId, type = BaseItemKind.FOLDER))
        assertNull(homeVideoCardImageUrl(imageUrlService, noArt, ImageType.PRIMARY, fillWidth = 320))
        assertNull(videoBackdropUrl(imageUrlService, noArt))

        val primaryOnly =
            BaseItem(
                BaseItemDto(
                    id = itemId,
                    type = BaseItemKind.VIDEO,
                    imageTags = mapOf(ImageType.PRIMARY to "primary-tag"),
                ),
            )
        val cardUrl = homeVideoCardImageUrl(imageUrlService, primaryOnly, ImageType.PRIMARY, fillWidth = 320)
        assertNotNull(cardUrl)
        assertTrue(cardUrl!!.contains("/Images/Primary"))
        assertTrue(cardUrl.contains("tag=primary-tag"))

        // Backdrop falls back cleanly to Primary when no Backdrop or Thumb exists.
        val backdropFallback = videoBackdropUrl(imageUrlService, primaryOnly)
        assertNotNull(backdropFallback)
        assertTrue(backdropFallback!!.contains("/Images/Primary"))
        assertTrue(backdropFallback.contains("tag=primary-tag"))
    }

    @Test
    fun `videoBackdropUrl prefers Backdrop over Thumb over Primary`() {
        val fullArt =
            BaseItem(
                BaseItemDto(
                    id = itemId,
                    type = BaseItemKind.VIDEO,
                    imageTags =
                        mapOf(
                            ImageType.PRIMARY to "primary-tag",
                            ImageType.THUMB to "thumb-tag",
                        ),
                    backdropImageTags = listOf("backdrop-tag"),
                ),
            )
        val backdrop = videoBackdropUrl(imageUrlService, fullArt)
        assertTrue(backdrop!!.contains("/Images/Backdrop"))
        assertTrue(backdrop.contains("tag=backdrop-tag"))

        val thumbAndPrimary =
            BaseItem(
                BaseItemDto(
                    id = itemId,
                    type = BaseItemKind.VIDEO,
                    imageTags =
                        mapOf(
                            ImageType.PRIMARY to "primary-tag",
                            ImageType.THUMB to "thumb-tag",
                        ),
                ),
            )
        val thumbBackdrop = videoBackdropUrl(imageUrlService, thumbAndPrimary)
        assertTrue(thumbBackdrop!!.contains("/Images/Thumb"))
        assertTrue(thumbBackdrop.contains("tag=thumb-tag"))
    }

    @Test
    fun `formatChapterTimestamp formats short, minute and multi-hour positions`() {
        assertEquals("0:00", formatChapterTimestamp((-5).seconds))
        assertEquals("0:00", formatChapterTimestamp(0.seconds))
        assertEquals("0:09", formatChapterTimestamp(9.seconds))
        assertEquals("12:40", formatChapterTimestamp(12.minutes + 40.seconds))
        assertEquals("1:05:09", formatChapterTimestamp(1.hours + 5.minutes + 9.seconds))
    }

    @Test
    fun `chapterDisplayTitle trims named chapters and formats fallback for blank titles`() {
        val named = Chapter(itemId, "  Highlights  ", 30.seconds, null, 0)
        val blank = Chapter(itemId, "   ", 60.seconds, null, 1)
        val unnamed = Chapter(itemId, null, 90.seconds, null, 2)

        assertEquals("Highlights", chapterDisplayTitle(named, 1) { "Chapter $it" })
        assertEquals("Chapter 2", chapterDisplayTitle(blank, 2) { "Chapter $it" })
        assertEquals("Chapter 3", chapterDisplayTitle(unnamed, 3) { "Chapter $it" })
    }
}
