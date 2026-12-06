package app.chilifin.shared

import app.chilifin.shared.model.ImageUrls
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.toMediaItem
import org.jellyfin.sdk.api.client.util.ApiSerializer
import org.jellyfin.sdk.model.api.BaseItemDto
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
}
