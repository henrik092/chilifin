package com.github.damontecres.wholphin.ui.handy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HandyScrollTest {
    @Test
    fun `adds fillWidth to Jellyfin image url with tag`() {
        val url = "https://jellyfin.example.org/Items/abc/Images/Primary?tag=deadbeef"
        assertEquals(
            "https://jellyfin.example.org/Items/abc/Images/Primary?tag=deadbeef&fillWidth=200",
            mitBildBreite(url, 200),
        )
    }

    @Test
    fun `adds fillWidth to Jellyfin image url without query`() {
        val url = "https://jellyfin.example.org/Items/abc/Images/Primary"
        assertEquals(
            "https://jellyfin.example.org/Items/abc/Images/Primary?fillWidth=300",
            mitBildBreite(url, 300),
        )
    }

    @Test
    fun `keeps Jellyfin url unchanged when a size parameter is already present`() {
        val withFill = "http://host/Items/abc/Images/Primary?fillWidth=480&tag=x"
        val withMax = "http://host/Items/abc/Images/Primary?tag=x&MaxWidth=300"
        assertEquals(withFill, mitBildBreite(withFill, 200))
        assertEquals(withMax, mitBildBreite(withMax, 200))
    }

    @Test
    fun `keeps non-Jellyfin urls unchanged`() {
        val tmdb = "https://image.tmdb.org/t/p/w500/poster.jpg"
        assertEquals(tmdb, mitBildBreite(tmdb, 300))
        assertNull(mitBildBreite(null, 300))
        assertEquals("", mitBildBreite("", 300))
    }

    @Test
    fun `preserves fragment when appending fillWidth`() {
        val url = "http://host/Items/abc/Images/Primary?tag=1#top"
        assertEquals("http://host/Items/abc/Images/Primary?tag=1&fillWidth=200#top", mitBildBreite(url, 200))
    }
}
