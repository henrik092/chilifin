package com.github.damontecres.wholphin.ui.handy

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class PhoneVideoReturnTest {
    private val id = UUID.randomUUID()
    private val owner = "server/user"
    private val stream = HandyZiel.Abspielen(id, 12_345, 1, transkodieren = true)
    private val paused = PausedVideo(owner, 100, "Movie", stream = stream)

    @Test
    fun earlyPauseWinsOverResumeAndAnUnreadyBackendKeepsTheRequestedOffset() {
        assertEquals(725L, returnPosition(725L, true, 0))
        assertEquals(7000L, returnPosition(7000L, true, 0))
        assertEquals(0L, returnPosition(0L, true, 12000))
        assertEquals(12000L, returnPosition(0L, false, 12000))
        assertEquals(12000L, returnPosition(androidx.media3.common.C.TIME_UNSET, false, 12000))
        assertEquals(12000L, returnPosition(null, false, 12000))
    }

    @Test
    fun resolvedQueueRetainsDuplicateOccurrences() {
        val target = stream.copy(queueIds = listOf(id, UUID.randomUUID(), id), queueIndex = 2, exact = true)
        val restored = Json.decodeFromString<PausedVideo>(Json.encodeToString(paused.copy(stream = target)))
        assertEquals(target, (restored.target() as HandyZiel.Abspielen).copy(nr = 1))
    }

    @Test
    fun onlyCurrentAccountAndRecentSingleTargetsAreValid() {
        assertTrue(paused.validFor(owner, 101))
        assertFalse(paused.validFor("server/other", 101))
        assertFalse(paused.validFor("other/user", 101))
        assertFalse(paused.validFor(owner, 99))
        assertFalse(paused.validFor(owner, 100 + 12 * 60 * 60 * 1000L))
        assertFalse(paused.copy(stream = null).validFor(owner, 101))
        assertFalse(paused.copy(download = HandyZiel.OfflineAbspielen(id, null, null, 2)).validFor(owner, 101))
    }

    @Test
    fun explicitPlayCreatesAFreshEntryWithExactPositionAndSource() {
        val targets = listOf(
            paused,
            paused.copy(stream = null, download = HandyZiel.OfflineAbspielen(id, null, null, 1, 5678)),
            paused.copy(stream = null, queue = HandyZiel.AbspielenListe(id, 2, true, 1)),
        )
        for (page in targets) {
            val restored = Json.decodeFromString<PausedVideo>(Json.encodeToString(page))
            assertEquals(page, restored)
            when (val target = restored.target()) {
                is HandyZiel.Abspielen -> {
                    assertNotEquals(1L, target.nr)
                    assertEquals(stream, target.copy(nr = 1))
                }
                is HandyZiel.OfflineAbspielen -> assertEquals(page.download, target.copy(nr = 1))
                is HandyZiel.AbspielenListe -> assertEquals(page.queue, target.copy(nr = 1))
                else -> error("Unexpected target")
            }
        }
    }
}
