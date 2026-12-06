package com.github.damontecres.wholphin.services

// chillfin: own test for remote control (plan step 2.6), not from Wholphin.

import com.github.damontecres.wholphin.ui.nav.Destination
import org.jellyfin.sdk.model.api.PlayCommand
import org.jellyfin.sdk.model.api.PlayRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.UUID

class FernsteuerungEmpfaengerTest {
    private val a = UUID.fromString("00000000-0000-0000-0000-00000000000a")
    private val b = UUID.fromString("00000000-0000-0000-0000-00000000000b")
    private val c = UUID.fromString("00000000-0000-0000-0000-00000000000c")
    private val benutzer = UUID.fromString("00000000-0000-0000-0000-0000000000ff")

    private fun anfrage(
        ids: List<UUID>?,
        befehl: PlayCommand = PlayCommand.PLAY_NOW,
        ticks: Long? = null,
        startIndex: Int? = null,
    ) = PlayRequest(
        itemIds = ids,
        startPositionTicks = ticks,
        playCommand = befehl,
        controllingUserId = benutzer,
        startIndex = startIndex,
    )

    @Test
    fun `play now starts the item at the given position`() {
        assertEquals(FernStart(a, 754_000L, zufall = false), fernStartAus(anfrage(listOf(a), ticks = 7_540_000_000L)))
    }

    @Test
    fun `no position starts from the beginning`() {
        assertEquals(FernStart(a, 0L, zufall = false), fernStartAus(anfrage(listOf(a))))
    }

    @Test
    fun `negative position counts as the beginning`() {
        assertEquals(0L, fernStartAus(anfrage(listOf(a), ticks = -5))?.positionMs)
    }

    @Test
    fun `several items start at StartIndex`() {
        assertEquals(c, fernStartAus(anfrage(listOf(a, b, c), startIndex = 2))?.itemId)
        assertEquals(a, fernStartAus(anfrage(listOf(a, b, c)))?.itemId)
    }

    @Test
    fun `StartIndex outside the list is clamped`() {
        assertEquals(c, fernStartAus(anfrage(listOf(a, b, c), startIndex = 7))?.itemId)
        assertEquals(a, fernStartAus(anfrage(listOf(a, b, c), startIndex = -1))?.itemId)
    }

    @Test
    fun `shuffle starts with shuffle on`() {
        assertEquals(true, fernStartAus(anfrage(listOf(a), befehl = PlayCommand.PLAY_SHUFFLE))?.zufall)
    }

    @Test
    fun `queue commands are not supported`() {
        assertNull(fernStartAus(anfrage(listOf(a), befehl = PlayCommand.PLAY_NEXT)))
        assertNull(fernStartAus(anfrage(listOf(a), befehl = PlayCommand.PLAY_LAST)))
        assertNull(fernStartAus(anfrage(listOf(a), befehl = PlayCommand.PLAY_INSTANT_MIX)))
    }

    @Test
    fun `no items means nothing to start`() {
        assertNull(fernStartAus(anfrage(null)))
        assertNull(fernStartAus(anfrage(emptyList())))
    }

    @Test
    fun `remote start opens the player at the requested position, moved by its number`() {
        assertEquals(
            Destination.Playback(a, 754_001L, shuffle = true),
            fernZiel(FernStart(a, 754_000L, zufall = true), nr = 1),
        )
    }

    @Test
    fun `two remote starts of the same title at the same position get different pages`() {
        val start = FernStart(a, 0L, zufall = false)
        val erste = fernZiel(start, nr = 1)
        val zweite = fernZiel(start, nr = 2)
        assertNotEquals(erste, zweite)
        // Also different from the page the TV itself opens for the title (no offset).
        assertNotEquals(Destination.Playback(a, 0L), erste)
    }

    @Test
    fun `the number stays below one second`() {
        val start = FernStart(a, 0L, zufall = false)
        assertEquals(999L, fernZiel(start, nr = 5_000).positionMs)
        assertEquals(1L, fernZiel(start, nr = 0).positionMs)
    }
}
