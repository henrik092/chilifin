package com.github.damontecres.wholphin.ui.cards

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import coil3.request.ImageRequest
import coil3.request.transformations
import com.github.damontecres.wholphin.data.model.Chapter
import com.github.damontecres.wholphin.data.model.ChapterTrickplay
import com.github.damontecres.wholphin.services.ImageUrlService
import com.github.damontecres.wholphin.ui.CoilTrickplayTransformation
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.TrickplayInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

@Config(application = Application::class, sdk = [34])
@RunWith(RobolectricTestRunner::class)
class ChapterImageModelTest {
    @Test
    fun `a chapter without a tag or trickplay tile has no image request`() {
        val chapter = Chapter(UUID.randomUUID(), "Credits", 30.seconds, null, 2)
        assertNull(chapterImageModel(ApplicationProvider.getApplicationContext(), mockk<ImageUrlService>(), chapter, 180))
    }

    @Test
    fun `untagged chapter requests its trickplay sheet with the chapter tile transformation`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val item = UUID.randomUUID()
        val mediaSource = UUID.randomUUID()
        val sheetUrl = "https://jellyfin.example/Videos/$item/Trickplay/320/1.jpg"
        val imageUrls =
            mockk<ImageUrlService> {
                every { getTrickplaySheetUrl(item, 320, 1, mediaSource) } returns sheetUrl
            }
        val info =
            TrickplayInfo(
                width = 320,
                height = 180,
                tileWidth = 10,
                tileHeight = 10,
                thumbnailCount = 142,
                interval = 10_000,
                bandwidth = 12_715,
            )
        val chapter = Chapter(item, "Credits", 1_325.seconds, null, 2, ChapterTrickplay(mediaSource, info, 1, 32))

        val request = chapterImageModel(context, imageUrls, chapter, heightPx = 180) as ImageRequest
        val tile = request.transformations.single() as CoilTrickplayTransformation

        assertEquals(sheetUrl, request.data)
        assertEquals(1, tile.index)
        assertEquals(32, tile.imageIndex)
        assertEquals(320, tile.targetWidth)
        assertEquals(180, tile.targetHeight)
    }

    @Test
    fun `tagged chapter requests the chapter image`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val item = UUID.randomUUID()
        val chapter = Chapter(item, "Credits", 1_325.seconds, "chapter-tag", 2)
        val chapterUrl = "https://jellyfin.example/Items/$item/Images/Chapter/2"
        val imageUrls =
            mockk<ImageUrlService> {
                every { getItemImageUrl(item, ImageType.CHAPTER, fillHeight = 180, tag = "chapter-tag", imageIndex = 2) } returns chapterUrl
            }

        assertEquals(chapterUrl, chapterImageModel(context, imageUrls, chapter, heightPx = 180))
    }
}
