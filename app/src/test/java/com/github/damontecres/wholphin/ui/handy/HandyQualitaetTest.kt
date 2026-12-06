package com.github.damontecres.wholphin.ui.handy

// chillfin: own test for the phone UI (phase 2), not from Wholphin.

import com.github.damontecres.wholphin.preferences.AppPreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HandyQualitaetTest {
    private fun netz(
        vorhanden: Boolean = true,
        mobilfunk: Boolean = false,
        wlanOderLan: Boolean = false,
        vpn: Boolean = false,
        unbegrenzt: Boolean = false,
    ) = netzArt(vorhanden, mobilfunk, wlanOderLan, vpn, unbegrenzt)

    @Test
    fun `home Wi-Fi counts as Wi-Fi`() {
        assertEquals(HandyNetz.WLAN, netz(wlanOderLan = true, unbegrenzt = true))
    }

    @Test
    fun `cellular counts as mobile data`() {
        assertEquals(HandyNetz.MOBIL, netz(mobilfunk = true))
    }

    @Test
    fun `cellular stays mobile data even when the carrier reports it unmetered`() {
        assertEquals(HandyNetz.MOBIL, netz(mobilfunk = true, unbegrenzt = true))
    }

    @Test
    fun `no network is treated as mobile data`() {
        assertEquals(HandyNetz.MOBIL, netz(vorhanden = false))
    }

    @Test
    fun `metered Wi-Fi like a phone hotspot counts as mobile data`() {
        assertEquals(HandyNetz.MOBIL, netz(wlanOderLan = true, unbegrenzt = false))
    }

    @Test
    fun `VPN over Wi-Fi counts as Wi-Fi even if the VPN reports itself metered`() {
        assertEquals(HandyNetz.WLAN, netz(vpn = true, wlanOderLan = true, unbegrenzt = false))
    }

    @Test
    fun `VPN over cellular counts as mobile data`() {
        assertEquals(HandyNetz.MOBIL, netz(vpn = true, mobilfunk = true, unbegrenzt = true))
        assertEquals(HandyNetz.MOBIL, netz(vpn = true, unbegrenzt = false))
    }

    @Test
    fun `VPN that inherits unmetered from Wi-Fi counts as Wi-Fi`() {
        assertEquals(HandyNetz.WLAN, netz(vpn = true, unbegrenzt = true))
    }

    @Test
    fun `limit follows the network`() {
        val wlan = 20 * AppPreference.MEGA_BIT
        val mobil = 3 * AppPreference.MEGA_BIT
        assertEquals(wlan, bitrateFuer(HandyNetz.WLAN, wlan, mobil))
        assertEquals(mobil, bitrateFuer(HandyNetz.MOBIL, wlan, mobil))
    }

    @Test
    fun `unlimited sends the highest possible value`() {
        assertEquals(HANDY_BITRATE_OHNE_LIMIT, bitrateFuer(HandyNetz.WLAN, HANDY_UNBEGRENZT, 1))
        assertEquals(HANDY_BITRATE_OHNE_LIMIT, bitrateFuer(HandyNetz.MOBIL, 1, -5))
    }

    @Test
    fun `defaults are Wi-Fi unlimited and 8 Mbit per second on mobile data`() {
        assertEquals(HANDY_BITRATE_OHNE_LIMIT, bitrateFuer(HandyNetz.WLAN, HANDY_STANDARD_WLAN, HANDY_STANDARD_MOBIL))
        assertEquals(8 * AppPreference.MEGA_BIT, bitrateFuer(HandyNetz.MOBIL, HANDY_STANDARD_WLAN, HANDY_STANDARD_MOBIL))
        // The default is one of the choices on the settings page, "unlimited" comes first
        assertTrue(HANDY_STANDARD_MOBIL in handyBitrateWahl)
        assertEquals(HANDY_UNBEGRENZT, handyBitrateWahl.first())
    }

    @Test
    fun `time text`() {
        assertEquals("0:00", zeitText(0))
        assertEquals("0:00", zeitText(-500))
        assertEquals("0:09", zeitText(9_999))
        assertEquals("4:05", zeitText(245_000))
        assertEquals("1:02:03", zeitText(3_723_000))
        assertEquals("10:00:00", zeitText(36_000_000))
    }
}
