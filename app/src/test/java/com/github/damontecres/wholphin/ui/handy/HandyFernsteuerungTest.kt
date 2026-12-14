package com.github.damontecres.wholphin.ui.handy

// chillfin: own test for the phone UI (phase 2), not from Wholphin.

import app.chilifin.shared.remote.RemoteTarget
import app.chilifin.shared.remote.remoteSessionOf
import app.chilifin.shared.remote.remoteTargetName
import app.chilifin.shared.remote.remoteTargets
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.SessionInfoDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.util.UUID

class HandyFernsteuerungTest {
    private val benutzer = UUID.fromString("00000000-0000-0000-0000-0000000000ff")
    private val zeit = LocalDateTime.of(2026, 12, 6, 20, 0)

    private fun sitzung(
        id: String,
        geraet: String?,
        client: String = "chillfin",
        name: String = "Fire TV",
        steuerbar: Boolean = true,
        medien: List<MediaType> = listOf(MediaType.VIDEO),
        aktiv: LocalDateTime = zeit,
    ) = SessionInfoDto(
        id = id,
        deviceId = geraet,
        client = client,
        deviceName = name,
        userId = benutzer,
        playableMediaTypes = medien,
        lastActivityDate = aktiv,
        lastPlaybackCheckIn = aktiv,
        isActive = true,
        supportsMediaControl = steuerbar,
        supportsRemoteControl = steuerbar,
        hasCustomDeviceName = false,
        supportedCommands = emptyList(),
    )

    @Test
    fun `name joins client and device`() {
        assertEquals("chillfin – Fire TV", remoteTargetName("chillfin", "Fire TV"))
        assertEquals("Fire TV", remoteTargetName(null, " Fire TV "))
        assertEquals("Jellyfin Web", remoteTargetName("Jellyfin Web", ""))
        assertEquals("?", remoteTargetName(null, null))
    }

    @Test
    fun `own device and devices without remote control are left out`() {
        val ziele =
            remoteTargets(
                listOf(
                    sitzung("1", "tv"),
                    sitzung("2", "handy", name = "Pixel"),
                    sitzung("3", "alt", steuerbar = false),
                    sitzung("4", "musik", medien = listOf(MediaType.AUDIO)),
                    sitzung("5", null),
                    sitzung("6", "same-server").copy(userId = UUID.randomUUID()),
                    sitzung("7", "signed-out").copy(userId = UUID(0, 0)),
                    sitzung("8", "asleep").copy(isActive = false),
                ),
                userId = benutzer,
                ownDeviceId = "handy",
            )
        assertEquals(listOf(RemoteTarget("1", "tv", "chillfin – Fire TV")), ziele)
    }

    @Test
    fun `one entry per app and device name, sorted by name`() {
        val ziele =
            remoteTargets(
                listOf(
                    sitzung("1", "tv", name = "Wohnzimmer neu", aktiv = zeit.minusHours(1)),
                    sitzung("2", "tv", name = "Wohnzimmer neu", aktiv = zeit),
                    sitzung("3", "web", client = "Jellyfin Web", name = "Firefox"),
                ),
                userId = benutzer,
                ownDeviceId = "handy",
            )
        assertEquals(listOf("chillfin – Wohnzimmer neu", "Jellyfin Web – Firefox"), ziele.map { it.name })
        assertEquals(listOf("2", "3"), ziele.map { it.sessionId })
    }

    @Test
    fun `session of a device is its newest controllable one`() {
        val liste =
            listOf(
                sitzung("alt", "tv", aktiv = zeit.minusMinutes(5)),
                sitzung("neu", "tv", aktiv = zeit),
                sitzung("tot", "tv", steuerbar = false, aktiv = zeit.plusMinutes(1)),
            )
        val selected = remoteTargets(liste, benutzer, "handy").single()
        assertEquals("neu", remoteSessionOf(liste, selected, benutzer, "handy")?.id)
        assertNull(remoteSessionOf(liste, selected.copy(deviceId = "anderes"), benutzer, "handy"))
        val other = sitzung("other", "tv", client = "Other app", aktiv = zeit.plusMinutes(2))
        assertEquals(2, remoteTargets(liste + other, benutzer, "handy").size)
        assertEquals("neu", remoteSessionOf(liste + other, selected, benutzer, "handy")?.id)
        assertNull(remoteSessionOf(listOf(other), selected, benutzer, "handy"))
        assertNull(remoteSessionOf(liste, selected, UUID.randomUUID(), "handy"))
    }

    @Test
    fun `clock runs on while playing and stands while paused`() {
        val uhr = FernUhr()
        uhr.meldung(UUID.randomUUID(), 60_000, istPausiert = false, laufzeit = 1_440_000, jetzt = 1_000)
        assertEquals(62_500, uhr.position(3_500))
        uhr.pausiertGesetzt(true, 4_000)
        assertEquals(63_000, uhr.position(10_000))
        assertTrue(uhr.istPausiert())
    }

    @Test
    fun `clock never runs past the end`() {
        val uhr = FernUhr()
        uhr.meldung(UUID.randomUUID(), 59_000, istPausiert = false, laufzeit = 60_000, jetzt = 0)
        assertEquals(60_000, uhr.position(5_000))
    }

    @Test
    fun `an unchanged report does not reset the running clock`() {
        val uhr = FernUhr()
        val id = UUID.randomUUID()
        uhr.meldung(id, 10_000, istPausiert = false, laufzeit = null, jetzt = 0)
        uhr.meldung(id, 10_000, istPausiert = false, laufzeit = null, jetzt = 2_000)
        assertEquals(14_000, uhr.position(4_000))
    }

    @Test
    fun `a new report far from the estimate is taken over`() {
        val uhr = FernUhr()
        val id = UUID.randomUUID()
        uhr.meldung(id, 10_000, istPausiert = false, laufzeit = null, jetzt = 0)
        uhr.meldung(id, 100_000, istPausiert = false, laufzeit = null, jetzt = 2_000)
        assertEquals(100_000, uhr.position(2_000))
    }

    @Test
    fun `a small difference while playing does not jump back`() {
        val uhr = FernUhr()
        val id = UUID.randomUUID()
        uhr.meldung(id, 10_000, istPausiert = false, laufzeit = null, jetzt = 0)
        uhr.meldung(id, 14_000, istPausiert = false, laufzeit = null, jetzt = 6_000)
        assertEquals(16_000, uhr.position(6_000))
    }

    @Test
    fun `after an own seek an old report is ignored`() {
        val uhr = FernUhr()
        val id = UUID.randomUUID()
        uhr.meldung(id, 10_000, istPausiert = false, laufzeit = null, jetzt = 0)
        uhr.gesucht(300_000, 1_000)
        // The TV's periodic report from before the seek arrives afterwards.
        uhr.meldung(id, 15_000, istPausiert = false, laufzeit = null, jetzt = 2_000)
        assertEquals(301_000, uhr.position(2_000))
        // After the lock a report counts again.
        uhr.meldung(id, 20_000, istPausiert = false, laufzeit = null, jetzt = 8_000)
        assertEquals(20_000, uhr.position(8_000))
    }

    @Test
    fun `after an own pause a report that still says playing is ignored`() {
        val uhr = FernUhr()
        val id = UUID.randomUUID()
        uhr.meldung(id, 10_000, istPausiert = false, laufzeit = null, jetzt = 0)
        uhr.pausiertGesetzt(true, 1_000)
        uhr.meldung(id, 11_500, istPausiert = false, laufzeit = null, jetzt = 2_000)
        assertTrue(uhr.istPausiert())
        // The TV confirms the pause.
        uhr.meldung(id, 11_000, istPausiert = true, laufzeit = null, jetzt = 3_000)
        assertTrue(uhr.istPausiert())
        assertEquals(11_000, uhr.position(9_000))
    }

    @Test
    fun `an unchanged report cannot undo a ten second skip during the lock`() {
        val uhr = FernUhr()
        val id = UUID.randomUUID()
        uhr.meldung(id, 10_000, istPausiert = true, laufzeit = null, jetzt = 0)
        uhr.gesucht(20_000, 1_000)
        uhr.meldung(id, 10_000, istPausiert = true, laufzeit = null, jetzt = 2_000)
        assertEquals(20_000, uhr.position(2_000))
        // The target confirms the seek; unchanged polls keep the confirmed position.
        uhr.meldung(id, 20_000, istPausiert = true, laufzeit = null, jetzt = 3_000)
        uhr.meldung(id, 20_000, istPausiert = true, laufzeit = null, jetzt = 8_000)
        assertEquals(20_000, uhr.position(8_000))
    }

    @Test
    fun `a failed seek while paused returns to the unchanged server position after the lock`() {
        val uhr = FernUhr()
        val id = UUID.randomUUID()
        uhr.meldung(id, 10_000, istPausiert = true, laufzeit = null, jetzt = 0)
        uhr.gesucht(300_000, 1_000)
        uhr.meldung(id, 10_000, istPausiert = true, laufzeit = null, jetzt = 2_000)
        assertEquals(300_000, uhr.position(2_000))

        uhr.meldung(id, 10_000, istPausiert = true, laufzeit = null, jetzt = 8_000)
        assertEquals(10_000, uhr.position(8_000))
    }

    @Test
    fun `a report ignored during the lock is reconsidered when the lock expires`() {
        val uhr = FernUhr()
        val id = UUID.randomUUID()
        uhr.meldung(id, 10_000, istPausiert = false, laufzeit = null, jetzt = 0)
        uhr.pausiertGesetzt(true, 1_000)
        uhr.meldung(id, 15_000, istPausiert = false, laufzeit = null, jetzt = 2_000)
        assertTrue(uhr.istPausiert())

        uhr.meldung(id, 15_000, istPausiert = false, laufzeit = null, jetzt = 8_000)
        assertFalse(uhr.istPausiert())
        assertEquals(15_000, uhr.position(8_000))
        // Once accepted, polling the same report must not rewind the running clock.
        uhr.meldung(id, 15_000, istPausiert = false, laufzeit = null, jetzt = 10_000)
        assertEquals(19_000, uhr.position(12_000))
    }

    @Test
    fun `a failed resume returns to the unchanged paused server state after the lock`() {
        val uhr = FernUhr()
        val id = UUID.randomUUID()
        uhr.meldung(id, 10_000, istPausiert = true, laufzeit = null, jetzt = 0)
        uhr.pausiertGesetzt(false, 1_000)
        uhr.meldung(id, 10_000, istPausiert = true, laufzeit = null, jetzt = 2_000)
        assertFalse(uhr.istPausiert())

        uhr.meldung(id, 10_000, istPausiert = true, laufzeit = null, jetzt = 8_000)
        assertTrue(uhr.istPausiert())
        assertEquals(10_000, uhr.position(8_000))
    }

    @Test
    fun `a new item resets the clock`() {
        val uhr = FernUhr()
        uhr.meldung(UUID.randomUUID(), 500_000, istPausiert = true, laufzeit = null, jetzt = 0)
        uhr.gesucht(600_000, 100)
        uhr.meldung(UUID.randomUUID(), 0, istPausiert = false, laufzeit = null, jetzt = 1_000)
        assertFalse(uhr.istPausiert())
        assertEquals(1_000, uhr.position(2_000))
    }
}
