package com.github.damontecres.wholphin.ui.cards

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import coil3.request.ImageRequest
import coil3.request.bitmapConfig
import coil3.request.transformations
import coil3.size.Size
import com.github.damontecres.wholphin.data.model.Chapter
import com.github.damontecres.wholphin.ui.CoilTrickplayTransformation
import com.github.damontecres.wholphin.ui.LocalImageUrlService
import org.jellyfin.sdk.model.api.ImageType
import kotlin.math.roundToInt

/**
 * ChiliFin: image model for a [ChapterCard].
 *
 * Uses the server's chapter image if it has one. Otherwise, if the item has trickplay images, the
 * trickplay tile at the chapter's start is cut out of its sheet and scaled to [cardHeight].
 * The sheet URL is the one playback prefetches, so in the player it usually comes from the disk
 * cache.
 */
@Composable
fun rememberChapterImageModel(
    chapter: Chapter,
    cardHeight: Dp,
): Any? {
    val context = LocalContext.current
    val density = LocalDensity.current
    val imageUrlService = LocalImageUrlService.current
    return remember(chapter, cardHeight, density) {
        val heightPx = with(density) { cardHeight.roundToPx() }
        val trickplay = chapter.trickplay
        val sheetUrl =
            if (chapter.tag == null && trickplay != null) {
                imageUrlService.getTrickplaySheetUrl(
                    itemId = chapter.itemId,
                    width = trickplay.info.width,
                    sheetIndex = trickplay.sheetIndex,
                    mediaSourceId = trickplay.mediaSourceId,
                )
            } else {
                null
            }
        if (trickplay != null && sheetUrl != null) {
            val info = trickplay.info
            val widthPx = (heightPx * info.width.toFloat() / info.height).roundToInt()
            ImageRequest
                .Builder(context)
                .data(sheetUrl)
                // Decode the whole sheet so the tile can be cut out at full resolution
                .size(Size.ORIGINAL)
                // Sheets are JPEGs without alpha; halves the memory of the decoded sheet
                .bitmapConfig(Bitmap.Config.RGB_565)
                .transformations(
                    CoilTrickplayTransformation(
                        targetWidth = widthPx,
                        targetHeight = heightPx,
                        numRows = info.tileHeight,
                        numColumns = info.tileWidth,
                        imageIndex = trickplay.tileIndex,
                        index = trickplay.sheetIndex,
                    ),
                ).build()
        } else {
            imageUrlService.getItemImageUrl(
                itemId = chapter.itemId,
                imageType = ImageType.CHAPTER,
                tag = chapter.tag,
                imageIndex = chapter.index,
                fillHeight = heightPx,
            )
        }
    }
}
