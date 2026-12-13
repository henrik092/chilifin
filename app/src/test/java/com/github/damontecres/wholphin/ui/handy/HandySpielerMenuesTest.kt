package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own test for the phone player menus (feature parity with the TV), not from Wholphin.

import androidx.compose.ui.layout.ContentScale
import com.github.damontecres.wholphin.preferences.AppPreference
import com.github.damontecres.wholphin.preferences.PlayerBackend
import com.github.damontecres.wholphin.preferences.PrefContentScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class HandySpielerMenuesTest {
    @Test
    fun `speed list is Wholphin's and contains normal speed`() {
        assertEquals(listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f), SPIELER_GESCHWINDIGKEITEN)
    }

    @Test
    fun `speed text drops trailing zeros`() {
        assertEquals("1×", geschwindigkeitText(1f))
        assertEquals("0.25×", geschwindigkeitText(0.25f))
        assertEquals("1.5×", geschwindigkeitText(1.5f))
        assertEquals("2×", geschwindigkeitText(2f))
        assertEquals("1,25×", geschwindigkeitText(1.25f, Locale.GERMAN))
        assertEquals("1.25×", geschwindigkeitText(1.25f, Locale.ENGLISH))
    }

    @Test
    fun `speed follows the TV rule`() {
        assertTrue(geschwindigkeitMoeglich(PlayerBackend.MPV, null))
        assertTrue(geschwindigkeitMoeglich(PlayerBackend.EXO_PLAYER, "c2.android.aac.decoder"))
        assertFalse(geschwindigkeitMoeglich(PlayerBackend.EXO_PLAYER, null))
    }

    @Test
    fun `scale at start and pinch`() {
        assertEquals(ContentScale.FillBounds, startSkalierung(PlayerBackend.MPV, PrefContentScale.CROP))
        assertEquals(ContentScale.Crop, startSkalierung(PlayerBackend.EXO_PLAYER, PrefContentScale.CROP))
        assertEquals(ContentScale.Fit, startSkalierung(PlayerBackend.EXO_PLAYER, PrefContentScale.FIT))
        assertFalse(skalierungWaehlbar(PlayerBackend.MPV))
        assertTrue(skalierungWaehlbar(PlayerBackend.EXO_PLAYER))

        assertEquals(ContentScale.Crop, skalierungNachZoom(1.4f, ContentScale.Fit))
        assertEquals(ContentScale.Fit, skalierungNachZoom(0.6f, ContentScale.Crop))
        assertNull(skalierungNachZoom(1.4f, ContentScale.Crop))
        assertNull(skalierungNachZoom(0.6f, ContentScale.Fit))
        assertNull(skalierungNachZoom(1.05f, ContentScale.Fit))
        assertNull(skalierungNachZoom(1f, ContentScale.FillWidth))
    }

    @Test
    fun `scale choices are Wholphin's`() {
        assertEquals(ContentScale.Fit, SPIELER_SKALIERUNGEN.first().first)
        assertTrue(SPIELER_SKALIERUNGEN.any { it.first == ContentScale.Crop })
    }

    @Test
    fun `subtitle delay text`() {
        assertEquals("0.00 s", verzoegerungText(Duration.ZERO))
        assertEquals("+0.05 s", verzoegerungText(50.milliseconds))
        assertEquals("+0.25 s", verzoegerungText(250.milliseconds))
        assertEquals("−1.05 s", verzoegerungText((-1050).milliseconds))
        assertEquals("+12.00 s", verzoegerungText(12.seconds))
    }

    @Test
    fun `subtitle delay step labels`() {
        assertEquals(listOf(50.milliseconds, 250.milliseconds, 1.seconds), UT_VERZOEGERUNG_SCHRITTE)
        assertEquals("+0.05", schrittText(50.milliseconds, plus = true))
        assertEquals("−0.25", schrittText(250.milliseconds, plus = false))
        assertEquals("+1", schrittText(1.seconds, plus = true))
    }

    @Test
    fun `bitrate choice and what is sent`() {
        assertEquals(HANDY_UNBEGRENZT, bitrateWahlAus(Int.MAX_VALUE.toLong()))
        assertEquals(HANDY_UNBEGRENZT, bitrateWahlAus(-1L))
        assertEquals(8 * AppPreference.MEGA_BIT, bitrateWahlAus(8 * AppPreference.MEGA_BIT))
        assertEquals(HANDY_BITRATE_OHNE_LIMIT, bitrateZumSenden(HANDY_UNBEGRENZT))
        assertEquals(4 * AppPreference.MEGA_BIT, bitrateZumSenden(4 * AppPreference.MEGA_BIT))
        // Every choice offered maps back to itself
        handyBitrateWahl.forEach { assertEquals(it, bitrateWahlAus(bitrateZumSenden(it))) }
    }

    @Test
    fun `previous goes back only at the start of an item`() {
        assertEquals(ZurueckWahl.VORHERIGE, zurueckWahl(1_000, 3_000, hatVorherige = true))
        assertEquals(ZurueckWahl.NEUSTART, zurueckWahl(5_000, 3_000, hatVorherige = true))
        assertEquals(ZurueckWahl.NEUSTART, zurueckWahl(1_000, 3_000, hatVorherige = false))
    }

    @Test
    fun `queue list starts one row above the current item`() {
        assertEquals(0, warteschlangeErsteZeile(0))
        assertEquals(0, warteschlangeErsteZeile(-1))
        assertEquals(4, warteschlangeErsteZeile(5))
    }

    @Test
    fun `queue destination carries id, start, shuffle and limit`() {
        val id = UUID.randomUUID()
        val d = listenZiel(HandyZiel.AbspielenListe(id, 3, zufall = true, nr = 7), 2_000_000L)
        assertEquals(id, d.itemId)
        assertEquals(3, d.startIndex)
        assertTrue(d.shuffle)
        assertEquals(2_000_000L, d.maxBitrate)
    }

    @Test
    fun `skip amounts from preferences`() {
        assertEquals(SpielerSpruenge(30.seconds, 10.seconds, null), spielerSpruenge(30_000, 10_000, 0))
        assertEquals(SpielerSpruenge(10.seconds, 10.seconds, 2.seconds), spielerSpruenge(0, -1, 2_000))
        assertEquals(SpielerSpruenge(60.seconds, 5.seconds, 2.seconds), spielerSpruenge(300_000, 5_000, 2_000))
        assertEquals(SpielerSpruenge(5.seconds, 60.seconds, null), spielerSpruenge(5_000, 65_000, 0))
        assertEquals(30, sprungZahl(30.seconds))
        assertEquals(7, sprungZahl(7_500.milliseconds))
        assertEquals(1, sprungZahl(200.milliseconds))
    }

    @Test
    fun `trickplay tile like Wholphin`() {
        // 10 s interval, 10x10 tiles per image
        assertEquals(TrickplayKachel(0, 0, 0), trickplayKachel(0, 10_000, 10, 10))
        assertEquals(TrickplayKachel(0, 5, 0), trickplayKachel(55_000, 10_000, 10, 10))
        assertEquals(TrickplayKachel(0, 3, 2), trickplayKachel(230_000, 10_000, 10, 10))
        assertEquals(TrickplayKachel(1, 0, 0), trickplayKachel(1_000_000, 10_000, 10, 10))
        assertEquals(TrickplayKachel(0, 0, 0), trickplayKachel(-5, 10_000, 10, 10))
        assertNull(trickplayKachel(1_000, 0, 10, 10))
    }

    @Test
    fun `chapter marks and current chapter`() {
        val kapitel = listOf(0L, 60_000L, 120_000L, 500_000L)
        assertEquals(listOf(0.25f, 0.5f), kapitelAnteile(kapitel, 240_000L))
        assertTrue(kapitelAnteile(kapitel, 0L).isEmpty())
        assertEquals(0, aktuellesKapitel(kapitel, 30_000L))
        assertEquals(1, aktuellesKapitel(kapitel, 60_000L))
        assertEquals(2, aktuellesKapitel(kapitel, 200_000L))
        assertEquals(-1, aktuellesKapitel(listOf(10_000L), 5_000L))
    }
}
