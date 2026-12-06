package com.github.damontecres.wholphin.ui.handy

// chillfin: own test for the phone UI (phase 2), not from Wholphin.

import androidx.media3.common.MimeTypes
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.serializer.DateTimeSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.UUID

class HandyDownloadLogikTest {
    private fun download(
        zustand: DownloadZustand = DownloadZustand.WARTET,
        art: DownloadArt = DownloadArt.ORIGINAL,
        serie: UUID? = null,
        serienName: String? = null,
        staffel: Int? = null,
        folge: Int? = null,
        titel: String = "Titel",
    ) = HandyDownload(
        itemId = UUID.randomUUID(),
        serverId = UUID.randomUUID(),
        userId = UUID.randomUUID(),
        art = art,
        typ = if (serie != null) BaseItemKind.EPISODE else BaseItemKind.MOVIE,
        titel = titel,
        serienId = serie,
        serienName = serienName,
        staffelNummer = staffel,
        folgenNummer = folge,
        zustand = zustand,
    )

    // --- State machine ---

    @Test
    fun `queued download starts, finishes`() {
        val z = DownloadZustand.WARTET.nach(DownloadEreignis.Gestartet)
        assertEquals(DownloadZustand.LAEUFT, z)
        assertEquals(DownloadZustand.FERTIG, z.nach(DownloadEreignis.Fertig))
    }

    @Test
    fun `interrupted running download goes back into the queue`() {
        assertEquals(DownloadZustand.WARTET, DownloadZustand.LAEUFT.nach(DownloadEreignis.Unterbrochen))
    }

    @Test
    fun `failed download can be retried, a finished one not`() {
        assertEquals(DownloadZustand.WARTET, DownloadZustand.FEHLER.nach(DownloadEreignis.Wiederholen))
        assertEquals(DownloadZustand.FERTIG, DownloadZustand.FERTIG.nach(DownloadEreignis.Wiederholen))
    }

    @Test
    fun `events that do not fit change nothing`() {
        assertEquals(DownloadZustand.FERTIG, DownloadZustand.FERTIG.nach(DownloadEreignis.Fehler("x")))
        assertEquals(DownloadZustand.FERTIG, DownloadZustand.FERTIG.nach(DownloadEreignis.Gestartet))
        assertEquals(DownloadZustand.WARTET, DownloadZustand.WARTET.nach(DownloadEreignis.Fertig))
        assertEquals(DownloadZustand.FEHLER, DownloadZustand.FEHLER.nach(DownloadEreignis.Unterbrochen))
    }

    @Test
    fun `error keeps its text, retry clears it and the attempts`() {
        val fehler = download(DownloadZustand.LAEUFT).copy(versuche = 2).mit(DownloadEreignis.Fehler(DownloadFehler.NETZ))
        assertEquals(DownloadZustand.FEHLER, fehler.zustand)
        assertEquals(DownloadFehler.NETZ, fehler.fehler)
        val nochmal = fehler.mit(DownloadEreignis.Wiederholen)
        assertEquals(DownloadZustand.WARTET, nochmal.zustand)
        assertNull(nochmal.fehler)
        assertEquals(0, nochmal.versuche)
    }

    // --- Progress share ---

    @Test
    fun `share uses the server size, else the estimate, and stays below 1 until done`() {
        val d = download(DownloadZustand.LAEUFT).copy(geladenBytes = 50, gesamtBytes = 200, erwartetBytes = 100)
        assertEquals(0.25f, d.anteil()!!, 0.0001f)
        assertEquals(0.5f, d.copy(gesamtBytes = null).anteil()!!, 0.0001f)
        // Conversion delivers more than estimated
        assertEquals(0.99f, d.copy(gesamtBytes = null, geladenBytes = 150).anteil()!!, 0.0001f)
        assertNull(d.copy(gesamtBytes = null, erwartetBytes = 0).anteil())
        assertEquals(1f, d.copy(zustand = DownloadZustand.FERTIG).anteil()!!, 0.0001f)
    }

    // --- Size estimate ---

    @Test
    fun `original size is the file size of the media source`() {
        assertEquals(252_081_266L, groesseOriginal(252_081_266L))
        assertNull(groesseOriginal(null))
        assertNull(groesseOriginal(0))
    }

    @Test
    fun `smaller is about 4 Mbit per second times the runtime`() {
        // 248 s like the measured test episode: 3.992 Mbit/s * 1.04 * 248 s / 8 = 128.7 MB (measured 127.9 MB)
        val groesse = groesseKleiner(248_290L, 12_440_871L)!!
        assertEquals(128_869_000.0, groesse.toDouble(), 500_000.0)
    }

    @Test
    fun `smaller is not bigger than a source with a lower bitrate`() {
        val niedrig = groesseKleiner(60_000L, 1_000_000L)!!
        // 1 Mbit/s * 1.04 * 60 s / 8
        assertEquals(7_800_000.0, niedrig.toDouble(), 1000.0)
    }

    @Test
    fun `smaller without runtime is unknown`() {
        assertNull(groesseKleiner(null, 5_000_000L))
        assertNull(groesseKleiner(0, 5_000_000L))
        // Unknown source bitrate counts as 4 Mbit/s
        assertEquals(groesseKleiner(60_000L, null), groesseKleiner(60_000L, 50_000_000L))
    }

    // --- Free space ---

    @Test
    fun `enough space needs the download plus the reserve`() {
        val gb = 1024L * 1024 * 1024
        assertTrue(genugPlatz(freiBytes = 3 * gb, erwartetBytes = 2 * gb))
        assertFalse(genugPlatz(freiBytes = 2 * gb, erwartetBytes = 2 * gb))
        assertTrue(genugPlatz(freiBytes = 2 * gb + PLATZ_RESERVE, erwartetBytes = 2 * gb))
        assertFalse(genugPlatz(freiBytes = 2 * gb + PLATZ_RESERVE - 1, erwartetBytes = 2 * gb))
    }

    @Test
    fun `unknown size only checks the reserve`() {
        assertTrue(genugPlatz(freiBytes = PLATZ_RESERVE, erwartetBytes = null))
        assertFalse(genugPlatz(freiBytes = PLATZ_RESERVE - 1, erwartetBytes = null))
    }

    // --- Offline progress like Jellyfin ---

    @Test
    fun `progress below 5 percent is no resume point, from 90 percent it is watched`() {
        val laufzeit = 100_000L
        assertEquals(0L to false, fortschrittBewerten(4_000, laufzeit))
        assertEquals(50_000L to false, fortschrittBewerten(50_000, laufzeit))
        assertEquals(0L to true, fortschrittBewerten(90_000, laufzeit))
        assertEquals(0L to true, fortschrittBewerten(10_000, laufzeit, amEnde = true))
    }

    @Test
    fun `progress without runtime keeps the position`() {
        assertEquals(12_345L to false, fortschrittBewerten(12_345, null))
    }

    // --- Sync rule ---

    @Test
    fun `local change newer than the server is sent`() {
        assertEquals(SyncEntscheidung.SENDEN, syncEntscheidung(lokalAm = 2_000, syncOffen = true, serverAm = 1_000))
        assertEquals(SyncEntscheidung.SENDEN, syncEntscheidung(lokalAm = 2_000, syncOffen = true, serverAm = null))
    }

    @Test
    fun `a newer server position is never overwritten but taken over`() {
        assertEquals(SyncEntscheidung.SERVER_UEBERNEHMEN, syncEntscheidung(lokalAm = 1_000, syncOffen = true, serverAm = 2_000))
        assertEquals(SyncEntscheidung.SERVER_UEBERNEHMEN, syncEntscheidung(lokalAm = 1_000, syncOffen = false, serverAm = 2_000))
    }

    @Test
    fun `nothing to do when both agree`() {
        // After sending, the server stores the local time as its last playback
        assertEquals(SyncEntscheidung.NICHTS, syncEntscheidung(lokalAm = 2_000, syncOffen = false, serverAm = 2_000))
        assertEquals(SyncEntscheidung.NICHTS, syncEntscheidung(lokalAm = 0, syncOffen = false, serverAm = null))
        // Same time and open: send (the server did not get it yet)
        assertEquals(SyncEntscheidung.SENDEN, syncEntscheidung(lokalAm = 2_000, syncOffen = true, serverAm = 2_000))
    }

    @Test
    fun `start position takes the newer of local and server`() {
        assertEquals(30_000L, startPosition(lokalMs = 10_000, lokalGesehen = false, lokalAm = 1_000, serverMs = 30_000, serverAm = 2_000))
        assertEquals(10_000L, startPosition(lokalMs = 10_000, lokalGesehen = false, lokalAm = 3_000, serverMs = 30_000, serverAm = 2_000))
        assertEquals(10_000L, startPosition(lokalMs = 10_000, lokalGesehen = false, lokalAm = 3_000, serverMs = null, serverAm = null))
        assertEquals(0L, startPosition(lokalMs = 0, lokalGesehen = true, lokalAm = 3_000, serverMs = null, serverAm = null))
    }

    // --- Subtitles ---

    @Test
    fun `original fetches only external text subtitles`() {
        assertEquals("srt", untertitelFormat("subrip", DownloadArt.ORIGINAL, extern = true, text = true))
        assertNull(untertitelFormat("ass", DownloadArt.ORIGINAL, extern = false, text = true))
        assertNull(untertitelFormat("PGSSUB", DownloadArt.ORIGINAL, extern = true, text = false))
    }

    @Test
    fun `smaller fetches all text subtitles, never image subtitles`() {
        assertEquals("ass", untertitelFormat("ass", DownloadArt.KLEINER, extern = false, text = true))
        assertEquals("vtt", untertitelFormat("webvtt", DownloadArt.KLEINER, extern = true, text = true))
        assertEquals("srt", untertitelFormat("mov_text", DownloadArt.KLEINER, extern = false, text = true))
        assertNull(untertitelFormat("PGSSUB", DownloadArt.KLEINER, extern = false, text = false))
    }

    @Test
    fun `subtitle mime types for Media3`() {
        assertEquals(MimeTypes.APPLICATION_SUBRIP, untertitelMimeTyp("srt"))
        assertEquals(MimeTypes.TEXT_SSA, untertitelMimeTyp("ass"))
        assertEquals(MimeTypes.TEXT_SSA, untertitelMimeTyp("ssa"))
        assertEquals(MimeTypes.TEXT_VTT, untertitelMimeTyp("vtt"))
    }

    @Test
    fun `file extension from the container name`() {
        assertEquals("mkv", dateiEndung("mkv"))
        assertEquals("mov", dateiEndung("mov,mp4,m4a,3gp,3g2,mj2"))
        assertEquals("bin", dateiEndung(null))
        assertEquals("bin", dateiEndung("../x"))
    }

    // --- List and storage ---

    @Test
    fun `list groups episodes by series, sorted by season and episode, movies by title`() {
        val serieA = UUID.randomUUID()
        val serieB = UUID.randomUUID()
        val liste =
            listOf(
                download(serie = serieB, serienName = "Zeta", staffel = 1, folge = 1),
                download(serie = serieA, serienName = "Alpha", staffel = 2, folge = 1),
                download(serie = serieA, serienName = "Alpha", staffel = 1, folge = 3),
                download(titel = "Movie b"),
                download(titel = "movie A"),
            )
        val (serien, filme) = fuerListe(liste)
        assertEquals(listOf("Alpha", "Zeta"), serien.map { it.first().serienName })
        assertEquals(listOf(1 to 3, 2 to 1), serien[0].map { it.staffelNummer to it.folgenNummer })
        assertEquals(listOf("movie A", "Movie b"), filme.map { it.titel })
    }

    @Test
    fun `download survives a JSON round trip`() {
        val json = Json { ignoreUnknownKeys = true }
        val d =
            download(DownloadZustand.FERTIG, DownloadArt.KLEINER, serie = UUID.randomUUID(), serienName = "S", staffel = 1, folge = 2)
                .copy(
                    untertitel = listOf(OfflineUntertitel("untertitel-2.ass", MimeTypes.TEXT_SSA, "eng", "English", standard = true)),
                    positionMs = 1234,
                    syncOffen = true,
                )
        assertEquals(d, json.decodeFromString<HandyDownload>(json.encodeToString(d)))
    }

    @Test
    fun kleinerLohntSichNurBeiEchterErsparnis() {
        // HEVC 1080p episode: 252 MB original, about 129 MB converted
        assertTrue(kleinerLohntSich(252_000_000, 129_000_000))
        // DVD episode at 1.4 Mbit/s: the server only repacks it, about as big
        assertFalse(kleinerLohntSich(209_000_000, 217_000_000))
        assertFalse(kleinerLohntSich(200_000_000, 190_000_000))
        // unknown sizes: offer it normally
        assertTrue(kleinerLohntSich(null, 100))
        assertTrue(kleinerLohntSich(100, null))
    }

    @Test
    fun sdkZeitWieDasSdkSieSendet() {
        // The SDK writes a DateTime as local time of the given zone with offset; the instant must
        // be exactly the epoch milliseconds stored on the phone, also outside UTC.
        val berlin = ZoneId.of("Europe/Berlin")
        val ms = 1_796_581_501_012L // 2026-12-06T18:25:01.012Z
        val zeit = msInSdkZeit(ms, berlin)
        val text = Json.encodeToString(DateTimeSerializer(berlin), zeit)
        assertEquals(ms, OffsetDateTime.parse(text.trim('"')).toInstant().toEpochMilli())
        // and back: what the SDK reads from the server's UTC text
        val gelesen = Json.decodeFromString(DateTimeSerializer(berlin), "\"2026-12-06T18:25:01.012Z\"")
        assertEquals(ms, sdkZeitInMs(gelesen, berlin))
    }
}
