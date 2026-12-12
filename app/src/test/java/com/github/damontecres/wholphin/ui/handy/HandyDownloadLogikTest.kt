package com.github.damontecres.wholphin.ui.handy

// chillfin: own test for the phone UI (phase 2), not from Wholphin.

import androidx.media3.common.MimeTypes
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.github.damontecres.wholphin.ui.successResponse
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.timeSyncApi
import org.jellyfin.sdk.api.operations.ItemsApi
import org.jellyfin.sdk.api.operations.TimeSyncApi
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.jellyfin.sdk.model.api.UtcTimeResponse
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
        assertEquals(0L to true, fortschrittBewerten(95_000, laufzeit, amEnde = true))
    }

    @Test
    fun `end of a file that is too short does not count as watched`() {
        // A converted file that stopped at minute 12 of 24: the player reaches its end at 50 %
        assertEquals(720_000L to false, fortschrittBewerten(720_000, 1_440_000, amEnde = true))
        // Without a runtime the end of the file is all there is
        assertEquals(0L to true, fortschrittBewerten(720_000, null, amEnde = true))
    }

    @Test
    fun `progress is only marked for the sync when it changes`() {
        val d = download(zustand = DownloadZustand.FERTIG).copy(positionMs = 50_000, fortschrittAm = 1)
        assertTrue(d === d.mitFortschritt(50_000, false, 5))
        val neu = d.mitFortschritt(60_000, false, 5)
        assertEquals(60_000L, neu.positionMs)
        assertEquals(5L, neu.fortschrittAm)
        assertTrue(neu.syncOffen)
    }

    @Test
    fun `a short look at a watched title keeps it watched`() {
        val gesehen = download(zustand = DownloadZustand.FERTIG).copy(gesehen = true, fortschrittAm = 1)
        // under 5 %: fortschrittBewerten gives (0, false); Jellyfin keeps "played" then
        assertTrue(gesehen === gesehen.mitFortschritt(0, false, 5))
        // watching on to 50 % is a real resume point again
        assertEquals(50_000L, gesehen.mitFortschritt(50_000, false, 5).positionMs)
    }

    @Test
    fun `progress without runtime keeps the position`() {
        assertEquals(12_345L to false, fortschrittBewerten(12_345, null))
    }

    // --- Queue and remainders (review of step 2.7) ---

    @Test
    fun `only missing or failed downloads may be replaced`() {
        assertTrue(darfErsetzen(null))
        assertTrue(darfErsetzen(download(zustand = DownloadZustand.FEHLER)))
        assertFalse(darfErsetzen(download(zustand = DownloadZustand.WARTET)))
        assertFalse(darfErsetzen(download(zustand = DownloadZustand.LAEUFT)))
        assertFalse(darfErsetzen(download(zustand = DownloadZustand.FERTIG)))
    }

    @Test
    fun `a deleted download keeps its unsent progress as a remainder`() {
        val d =
            download(zustand = DownloadZustand.FERTIG).copy(
                datei = "video.mkv",
                bild = "bild.jpg",
                untertitel = listOf(OfflineUntertitel("untertitel-3.srt", MimeTypes.APPLICATION_SUBRIP)),
                positionMs = 600_000,
                fortschrittAm = 42,
                syncOffen = true,
            )
        val rest = d.alsRest()
        assertTrue(rest.rest)
        assertNull(rest.datei)
        assertNull(rest.bild)
        assertTrue(rest.untertitel.isEmpty())
        assertEquals(600_000L, rest.positionMs)
        assertEquals(42L, rest.fortschrittAm)
        assertTrue(rest.syncOffen)
        // Downloading it again with the same account takes the progress over
        val neu = download().copy(itemId = d.itemId, serverId = d.serverId, userId = d.userId).mitFortschrittVon(rest)
        assertEquals(600_000L, neu.positionMs)
        assertTrue(neu.syncOffen)
        assertFalse(neu.rest)
        assertEquals(DownloadZustand.WARTET, neu.zustand)
    }

    @Test
    fun `a remainder of another account is not taken over`() {
        val rest = download(zustand = DownloadZustand.FERTIG).copy(syncOffen = true, positionMs = 600_000L).alsRest()
        val anderesKonto = download().copy(itemId = rest.itemId, userId = UUID.randomUUID())
        val neu = anderesKonto.mitFortschrittVon(rest)
        assertEquals(anderesKonto, neu)
        assertFalse(neu.syncOffen)
        assertTrue(rest.restSchluessel != anderesKonto.restSchluessel)
        // Another server with the same user id counts as another account too
        assertFalse(download().copy(itemId = rest.itemId, serverId = UUID.randomUUID()).gleichesKonto(rest))
    }

    @Test
    fun `remainder survives a JSON round trip`() {
        val json = Json { ignoreUnknownKeys = true }
        val rest = download(zustand = DownloadZustand.FERTIG).copy(syncOffen = true, positionMs = 1).alsRest()
        assertEquals(rest, json.decodeFromString<HandyDownload>(json.encodeToString(rest)))
        // A list written before this field existed still reads
        val alt = json.decodeFromString<HandyDownload>(json.encodeToString(download()).replace(",\"rest\":false", ""))
        assertFalse(alt.rest)
    }

    @Test
    fun `queued downloads count with what they still need`() {
        val alle =
            listOf(
                download(zustand = DownloadZustand.WARTET).copy(erwartetBytes = 1_000),
                download(zustand = DownloadZustand.LAEUFT).copy(erwartetBytes = 1_000, gesamtBytes = 2_000, geladenBytes = 500),
                download(zustand = DownloadZustand.FERTIG).copy(gesamtBytes = 5_000, geladenBytes = 5_000),
                download(zustand = DownloadZustand.FEHLER).copy(erwartetBytes = 7_000),
            )
        assertEquals(2_500L, ausstehendBytes(alle))
    }

    @Test
    fun `interrupted smaller download counts the interruption, success and retry reset it`() {
        val d = download(zustand = DownloadZustand.LAEUFT, art = DownloadArt.KLEINER).copy(abbrueche = 3)
        assertEquals(0, d.mit(DownloadEreignis.Fertig).abbrueche)
        assertEquals(0, d.copy(zustand = DownloadZustand.FEHLER).mit(DownloadEreignis.Wiederholen).abbrueche)
    }

    @Test
    fun `content range total`() {
        assertEquals(1_000L, contentRangeGesamt("bytes 100-999/1000"))
        assertEquals(1_000L, contentRangeGesamt("bytes */1000"))
        assertNull(contentRangeGesamt("bytes 100-999/*"))
        assertNull(contentRangeGesamt(null))
    }

    // --- Completeness of "smaller" (MPEG-TS duration from the PCR) ---

    /** One TS packet of [pid] with a PCR of [pcr] (90 kHz) in its adaptation field. */
    private fun tsPaket(
        pid: Int,
        pcr: Long,
    ): ByteArray {
        val p = ByteArray(188) { 0xff.toByte() }
        p[0] = 0x47
        p[1] = ((pid shr 8) and 0x1f).toByte()
        p[2] = (pid and 0xff).toByte()
        p[3] = 0x30
        p[4] = 7
        p[5] = 0x10
        p[6] = (pcr shr 25).toByte()
        p[7] = (pcr shr 17).toByte()
        p[8] = (pcr shr 9).toByte()
        p[9] = (pcr shr 1).toByte()
        p[10] = (((pcr and 1) shl 7) or 0x7e).toByte()
        p[11] = 0
        return p
    }

    /** A TS "file" from [vonS] to [bisS] seconds with a PCR packet every second plus a packet without PCR. */
    private fun tsDatei(
        vonS: Long,
        bisS: Long,
        pid: Int = 0x100,
    ): ByteArray {
        // A packet without adaptation field (payload only)
        val ohne = ByteArray(188)
        ohne[0] = 0x47
        ohne[1] = 0x01
        ohne[2] = 0x01
        ohne[3] = 0x10
        return (vonS..bisS).flatMap { s -> tsPaket(pid, s * 90_000).toList() + ohne.toList() }.toByteArray()
    }

    @Test
    fun `duration of a TS file from the first and the last PCR`() {
        val datei = tsDatei(1, 1_441)
        assertEquals(1_440_000L, tsDauerMs(datei, datei))
        // The end of the file read from the middle of a packet still finds its packets
        val ende = datei.copyOfRange(datei.size - 188 * 10 - 77, datei.size)
        assertEquals(1_440_000L, tsDauerMs(datei.copyOfRange(0, 188 * 10), ende))
        // A cut-off last packet is ignored
        assertEquals(1_439_000L, tsDauerMs(datei, datei.copyOfRange(0, datei.size - 300)))
        // No PCR at all
        assertNull(tsDauerMs(ByteArray(188 * 4), ByteArray(188 * 4)))
    }

    @Test
    fun `PCR of another stream at the end is not used, one clock wrap is handled`() {
        val datei = tsDatei(1, 100, pid = 0x100) + tsDatei(5_000, 5_001, pid = 0x101)
        assertEquals(99_000L, tsDauerMs(datei, datei))
        val umlauf = (1L shl 33) / 90_000 // the clock wraps after this many seconds
        val vorher = tsPaket(0x100, (umlauf - 10) * 90_000)
        val nachher = tsPaket(0x100, 20 * 90_000)
        val dauer = tsDauerMs(vorher + vorher, nachher + nachher)!!
        assertTrue(dauer in 29_000L..31_000L)
    }

    @Test
    fun `a converted file must cover the runtime`() {
        val laufzeit = 1_440_000L // 24 min
        assertTrue(kleinerVollstaendig(1_440_000, laufzeit))
        // up to 2 % (here 28.8 s) shorter is fine
        assertTrue(kleinerVollstaendig(1_412_000, laufzeit))
        assertFalse(kleinerVollstaendig(1_400_000, laufzeit))
        // the conversion stopped at minute 12
        assertFalse(kleinerVollstaendig(720_000, laufzeit))
        // short titles: at least 10 s allowed
        assertTrue(kleinerVollstaendig(52_000, 60_000))
        // duration not readable: not complete; runtime unknown: nothing to compare
        assertFalse(kleinerVollstaendig(null, laufzeit))
        assertTrue(kleinerVollstaendig(null, null))
    }

    // --- Sync rule ---

    @Test
    fun `a pending change keeps its age after deletion and a new download but not across boots`() {
        val saved = download(DownloadZustand.FERTIG).mitFortschritt(100_000, false, 1_000_000, OfflineClock(4, 110_000))
        val restored = Json.decodeFromString<HandyDownload>(Json.encodeToString(saved.alsRest()))
        val copy = saved.copy(offlineClock = null).mitFortschrittVon(restored)
        assertTrue(copy.sameProgressAs(saved))
        assertEquals(600_000L, copy.syncTime(ServerClock(OfflineClock(4, 510_000), 1_000_000)))
        assertEquals(1_000_000L, copy.syncTime(ServerClock(OfflineClock(5, 510_000), 1_000_000)))
        assertEquals(1_000_000L, copy.syncTime(ServerClock(OfflineClock(4, 10_000), 2_000_000)))
        assertEquals(1_000_000L, copy.syncTime(null))
        val old = Json.decodeFromString<HandyDownload>(Json.encodeToString(saved.copy(offlineClock = null)))
        assertEquals(1_000_000L, old.syncTime(ServerClock(OfflineClock(4, 510_000), 1_000_000)))
        assertFalse(saved.sameProgressAs(saved.mitFortschritt(110_000, false, 1_000_000, OfflineClock(4, 120_000))))
    }

    @Test
    fun `one server clock fixes fast and slow phone clocks without overwriting newer progress`() =
        runTest {
            val now = 1_700_000_000_000L
            val playedAt = now - 60_000
            val stamp = OfflineClock(4, 100_000)
            val first = download(DownloadZustand.FERTIG).mitFortschritt(200_000, false, playedAt + 600_000, stamp)
            val second = first.copy(itemId = UUID.randomUUID(), fortschrittAm = playedAt - 600_000)
            val downloads = mockk<HandyDownloads>()
            val api = mockk<ApiClient>()
            val items = mockk<ItemsApi>()
            val time = mockk<TimeSyncApi>()
            val stored = mutableListOf<HandyDownload>()
            every { api.itemsApi } returns items
            every { api.timeSyncApi } returns time
            every { downloads.zumAbgleich() } returns listOf(first, second)
            every { downloads.apiFuer(first.serverId, first.userId) } returns (api to "test-token")
            every { downloads.offlineClock() } returns OfflineClock(4, 160_000)
            coEvery { time.getUtcTime() } returns successResponse(UtcTimeResponse(msInSdkZeit(now), msInSdkZeit(now)))
            fun serverData(id: UUID, date: Long) =
                UserItemDataDto(
                    played = false,
                    playbackPositionTicks = 3_000_000_000,
                    playCount = 0,
                    isFavorite = false,
                    key = id.toString(),
                    itemId = id,
                    lastPlayedDate = msInSdkZeit(date),
                )
            coEvery { items.getItemUserData(first.itemId, first.userId) } returns
                successResponse(serverData(first.itemId, now - 10_000).copy(played = true))
            coEvery { items.getItemUserData(second.itemId, second.userId) } returns successResponse(serverData(second.itemId, now - 120_000))
            coEvery { items.updateItemUserData(any(), any(), any()) } returns successResponse(serverData(second.itemId, playedAt))
            coEvery { downloads.nachAbgleich(any(), any()) } coAnswers {
                stored += secondArg<(HandyDownload) -> HandyDownload>()(firstArg())
            }
            val worker = HandySyncWorker(mockk(relaxed = true), mockk(relaxed = true), downloads)
            assertEquals(ListenableWorker.Result.success(), worker.doWork())
            coVerify(exactly = 1) { time.getUtcTime() }
            coVerify(exactly = 0) { items.updateItemUserData(first.itemId, any(), any()) }
            coVerify(exactly = 1) {
                items.updateItemUserData(second.itemId, second.userId, match { it.lastPlayedDate == msInSdkZeit(playedAt) })
            }
            assertEquals(listOf(300_000L, 200_000L, 200_000L), stored.map { it.positionMs })
            assertEquals(listOf(now - 10_000, playedAt, playedAt), stored.map { it.fortschrittAm })
            assertEquals(listOf(false, true, false), stored.map { it.syncOffen })
            assertTrue(stored.all { !it.gesehen && it.offlineClock == null })

            // Simulate cancellation after Jellyfin accepted the request but before local
            // acknowledgement. A new clock sample would otherwise be one millisecond earlier.
            val pending = stored[1]
            val retryClock = ServerClock(OfflineClock(4, 160_000), now - 1)
            assertEquals(playedAt - 1, second.syncTime(retryClock))
            assertEquals(playedAt, pending.syncTime(retryClock))
            every { downloads.zumAbgleich() } returns listOf(pending)
            coEvery { items.getItemUserData(second.itemId, second.userId) } returns
                successResponse(serverData(second.itemId, playedAt).copy(played = true))
            assertEquals(ListenableWorker.Result.success(), worker.doWork())
            coVerify(exactly = 1) { time.getUtcTime() }
            coVerify(exactly = 2) {
                items.updateItemUserData(second.itemId, second.userId, match { it.lastPlayedDate == msInSdkZeit(playedAt) })
            }
            assertEquals(pending.copy(syncOffen = false), stored.last())
        }

    @Test
    fun `clean download retries when Jellyfin is unreachable`() =
        runTest {
            val d = download(DownloadZustand.FERTIG)
            val downloads = mockk<HandyDownloads>()
            val api = mockk<ApiClient>()
            val items = mockk<ItemsApi>()
            every { downloads.zumAbgleich() } returns listOf(d)
            every { downloads.apiFuer(d.serverId, d.userId) } returns (api to "test-token")
            every { api.itemsApi } returns items
            coEvery { items.getItemUserData(d.itemId, d.userId) } throws java.io.IOException("No route")
            val worker = HandySyncWorker(mockk(relaxed = true), mockk(relaxed = true), downloads)

            assertEquals(ListenableWorker.Result.retry(), worker.doWork())
        }

    @Test
    fun `worker skips an older snapshot without a monotonic timestamp`() =
        runTest {
            val pending = download(DownloadZustand.FERTIG).mitFortschritt(100_000, false, 1_000)
            val current = pending.mitFortschritt(200_000, false, 2_000)
            val downloads = mockk<HandyDownloads>()
            val api = mockk<ApiClient>()
            val items = mockk<ItemsApi>(relaxed = true)
            every { downloads.zumAbgleich() } returns listOf(pending)
            every { downloads.apiFuer(pending.serverId, pending.userId) } returns (api to "test-token")
            every { api.itemsApi } returns items
            coEvery { items.getItemUserData(pending.itemId, pending.userId) } returns successResponse(
                UserItemDataDto(
                    played = false,
                    playbackPositionTicks = 0,
                    playCount = 0,
                    isFavorite = false,
                    key = pending.itemId.toString(),
                    itemId = pending.itemId,
                    lastPlayedDate = null,
                ),
            )
            coEvery { downloads.nachAbgleich(any(), any()) } coAnswers {
                assertEquals(current, secondArg<(HandyDownload) -> HandyDownload>()(current))
            }
            val worker = HandySyncWorker(mockk(relaxed = true), mockk(relaxed = true), downloads)

            assertEquals(ListenableWorker.Result.success(), worker.doWork())
            coVerify(exactly = 1) { downloads.nachAbgleich(pending, any()) }
            coVerify(exactly = 0) { items.updateItemUserData(any(), any(), any()) }
        }

    @Test
    fun `opening and closing at the same position does not replace newer server progress`() {
        val playback = OfflinePlaybackProgress(100_000)
        assertFalse(playback.changed(100_000, ended = false, playing = false))
        playback.playbackStartedOrSeeked()
        assertTrue(playback.changed(120_000, ended = false, playing = true))
        assertFalse(playback.changed(120_000, ended = false, playing = false))
        assertTrue(playback.changed(120_000, ended = true, playing = false))
    }

    @Test
    fun `a player clock adjustment after pause cannot overwrite a newer sync but a deliberate seek can`() {
        val playback = OfflinePlaybackProgress(334_417)
        playback.playbackStartedOrSeeked()
        assertTrue(playback.changed(335_180, ended = false, playing = false))
        // While paused the worker took over the new position of 10:00 from Jellyfin.
        assertFalse(playback.changed(335_191, ended = false, playing = false))
        playback.playbackStartedOrSeeked()
        assertTrue(playback.changed(300_000, ended = false, playing = false))
        assertFalse(playback.changed(300_001, ended = false, playing = false))
    }

    @Test
    fun `late player save belongs to the opened download and episode`() {
        val opened = download(DownloadZustand.FERTIG).copy(erstelltAm = 1_000)
        assertTrue(opened.copy(positionMs = 120_000).isPlaybackOf(opened))
        assertFalse(opened.copy(userId = UUID.randomUUID()).isPlaybackOf(opened))
        assertFalse(opened.copy(serverId = UUID.randomUUID()).isPlaybackOf(opened))
        assertFalse(opened.copy(itemId = UUID.randomUUID()).isPlaybackOf(opened))
        assertFalse(opened.copy(erstelltAm = 2_000).isPlaybackOf(opened))
        assertFalse(opened.copy(zustand = DownloadZustand.WARTET).isPlaybackOf(opened))
    }

    @Test
    fun `requeuing the same item isolates its files and rejects writes from the old worker`() {
        val old = download(DownloadZustand.FERTIG)
        val oldJson = Json.encodeToString(old)
        assertFalse(oldJson.contains("folderId"))
        assertEquals(old.itemId, Json.decodeFromString<HandyDownload>(oldJson).storageId)
        val replacement = old.copy(folderId = UUID.randomUUID())
        assertFalse(replacement.sameDownloadAs(old))
        assertFalse(replacement.isPlaybackOf(old))
        assertTrue(replacement.sameDownloadAs(replacement.copy(geladenBytes = 500)))
        assertEquals(replacement, Json.decodeFromString<HandyDownload>(Json.encodeToString(replacement)))
    }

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

    private fun syncWorkerWithHttpError(
        status: Int,
        pending: Boolean,
        attempts: Int = 0,
    ): HandySyncWorker {
        val d = download(DownloadZustand.FERTIG).copy(syncOffen = pending, fortschrittAm = 2_000)
        val api = mockk<ApiClient>()
        val items = mockk<ItemsApi>()
        val downloads = mockk<HandyDownloads>()
        every { api.itemsApi } returns items
        every { downloads.zumAbgleich() } returns listOf(d)
        every { downloads.apiFuer(d.serverId, d.userId) } returns (api to "test-token")
        coEvery { items.getItemUserData(itemId = d.itemId, userId = d.userId) } throws InvalidStatusException(status)
        val params = mockk<WorkerParameters>(relaxed = true)
        every { params.runAttemptCount } returns attempts
        return HandySyncWorker(mockk(relaxed = true), params, downloads)
    }

    @Test
    fun `temporary server errors retry pending offline progress`() =
        runTest {
            for (status in listOf(500, 503)) {
                assertEquals(ListenableWorker.Result.retry(), syncWorkerWithHttpError(status, pending = true).doWork())
            }
        }

    @Test
    fun `permanent HTTP errors do not keep retrying a signed out or removed item`() =
        runTest {
            for (status in listOf(401, 403, 404)) {
                assertEquals(ListenableWorker.Result.success(), syncWorkerWithHttpError(status, pending = true).doWork())
            }
        }

    @Test
    fun `a temporary server error retries a refresh without pending offline progress`() =
        runTest {
            for (status in listOf(408, 429, 503)) {
                assertEquals(ListenableWorker.Result.retry(), syncWorkerWithHttpError(status, pending = false).doWork())
                assertEquals(ListenableWorker.Result.success(), syncWorkerWithHttpError(status, pending = false, attempts = 3).doWork())
                assertEquals(ListenableWorker.Result.retry(), syncWorkerWithHttpError(status, pending = true, attempts = 3).doWork())
            }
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
