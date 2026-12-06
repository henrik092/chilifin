package com.github.damontecres.wholphin.data.model

import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ChapterInfo
import org.jellyfin.sdk.model.api.TrickplayInfo
import org.junit.Assert
import org.junit.Test
import java.time.LocalDateTime
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

class ChapterTrickplayTest {
    private val itemId = UUID.fromString("c6e6bbea-f2cc-220a-50fc-b1d201fa986b")
    private val ownSource = "c6e6bbeaf2cc220a50fcb1d201fa986b"

    // Values of a real episode on the server: 142 thumbnails, 10 s apart, 10x10 tiles per sheet
    private fun info(width: Int = 320) =
        TrickplayInfo(
            width = width,
            height = width * 9 / 16,
            tileWidth = 10,
            tileHeight = 10,
            thumbnailCount = 142,
            interval = 10_000,
            bandwidth = 12715,
        )

    private fun dto(
        trickplay: Map<String, Map<String, TrickplayInfo>>? = mapOf(ownSource to mapOf("320" to info())),
        chapters: List<ChapterInfo> = emptyList(),
    ) = BaseItemDto(
        id = itemId,
        type = BaseItemKind.EPISODE,
        trickplay = trickplay,
        chapters = chapters,
    )

    @Test
    fun `Position maps to sheet and tile`() {
        // Chapter "Credits" at 22m 5s = thumbnail 132 = second sheet, tile 32
        val result = ChapterTrickplay.forPosition(dto(), 1325.seconds)!!
        Assert.assertEquals(1, result.sheetIndex)
        Assert.assertEquals(32, result.tileIndex)
        Assert.assertEquals(itemId, result.mediaSourceId)
        Assert.assertEquals(320, result.info.width)

        val start = ChapterTrickplay.forPosition(dto(), 0.seconds)!!
        Assert.assertEquals(0, start.sheetIndex)
        Assert.assertEquals(0, start.tileIndex)
    }

    @Test
    fun `Position after the last thumbnail uses the last one`() {
        val result = ChapterTrickplay.forPosition(dto(), 5000.seconds)!!
        Assert.assertEquals(1, result.sheetIndex)
        Assert.assertEquals(41, result.tileIndex)
    }

    @Test
    fun `Prefers own media source and smallest width`() {
        val other = "00000000000000000000000000000001"
        val result =
            ChapterTrickplay.forPosition(
                dto(
                    trickplay =
                        mapOf(
                            other to mapOf("320" to info()),
                            ownSource to mapOf("640" to info(640), "320" to info(320)),
                        ),
                ),
                0.seconds,
            )!!
        Assert.assertEquals(itemId, result.mediaSourceId)
        Assert.assertEquals(320, result.info.width)
    }

    @Test
    fun `No trickplay gives null`() {
        Assert.assertNull(ChapterTrickplay.forPosition(dto(trickplay = null), 0.seconds))
        Assert.assertNull(ChapterTrickplay.forPosition(dto(trickplay = emptyMap()), 0.seconds))
        Assert.assertNull(ChapterTrickplay.forPosition(dto(trickplay = mapOf(ownSource to emptyMap())), 0.seconds))
    }

    @Test
    fun `Chapters use trickplay only without own image`() {
        val chapters =
            Chapter.fromDto(
                dto(
                    chapters =
                        listOf(
                            ChapterInfo(startPositionTicks = 0, name = "Prologue", imageDateModified = LocalDateTime.MIN),
                            ChapterInfo(
                                startPositionTicks = 550_000_000,
                                name = "Intro",
                                imageTag = "tag",
                                imageDateModified = LocalDateTime.MIN,
                            ),
                        ),
                ),
            )
        Assert.assertNotNull(chapters[0].trickplay)
        Assert.assertNull(chapters[1].trickplay)
    }
}
