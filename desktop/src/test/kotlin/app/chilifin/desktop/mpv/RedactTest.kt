package app.chilifin.desktop.mpv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class RedactTest {
    @Test
    fun `query and header forms of the token are hidden`() {
        assertEquals("http://s/Videos/1/stream?api_key=***&static=true", MpvPlayer.redact("http://s/Videos/1/stream?api_key=abc123&static=true"))
        val header = MpvPlayer.redact("Authorization: MediaBrowser Client=\"ChiliFin\", Version=\"0.2.0\", Token=\"abc123\"")
        assertFalse(header.contains("abc123"), header)
    }
}
