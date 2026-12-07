package com.github.damontecres.wholphin.data.model

import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.TrickplayInfo
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import java.util.UUID
import kotlin.time.Duration

/**
 * ChiliFin: where a chapter's frame sits in the server's trickplay sheets.
 *
 * Jellyfin only has chapter images if "Extract chapter images" is enabled for the library.
 * Trickplay images are much more common, so chapters without an image show the trickplay
 * tile at their start position instead.
 */
data class ChapterTrickplay(
    val mediaSourceId: UUID?,
    val info: TrickplayInfo,
    /** Index of the sheet image (`/Videos/{id}/Trickplay/{width}/{sheetIndex}.jpg`) */
    val sheetIndex: Int,
    /** Index of the tile within the sheet, row by row */
    val tileIndex: Int,
) {
    companion object {
        /**
         * Find the trickplay tile for [position] in [dto], or null if the item has no trickplay
         * images. Prefers the media source with the item's own ID and the smallest resolution,
         * which is enough for a small card and the cheapest to decode.
         */
        fun forPosition(
            dto: BaseItemDto,
            position: Duration,
        ): ChapterTrickplay? {
            val bySource = dto.trickplay?.filterValues { it.isNotEmpty() } ?: return null
            val ownSourceId = dto.id.toString().replace("-", "")
            val (sourceId, resolutions) =
                bySource.entries.firstOrNull { it.key.equals(ownSourceId, ignoreCase = true) }
                    ?: bySource.entries.firstOrNull()
                    ?: return null
            val info = resolutions.values.minByOrNull { it.width } ?: return null
            if (info.interval <= 0 || info.tileWidth <= 0 || info.tileHeight <= 0 || info.thumbnailCount <= 0) {
                return null
            }
            val thumbnail =
                (position.inWholeMilliseconds / info.interval)
                    .coerceIn(0L, info.thumbnailCount - 1L)
                    .toInt()
            val tilesPerSheet = info.tileWidth * info.tileHeight
            return ChapterTrickplay(
                mediaSourceId = sourceId.toUUIDOrNull(),
                info = info,
                sheetIndex = thumbnail / tilesPerSheet,
                tileIndex = thumbnail % tilesPerSheet,
            )
        }
    }
}
