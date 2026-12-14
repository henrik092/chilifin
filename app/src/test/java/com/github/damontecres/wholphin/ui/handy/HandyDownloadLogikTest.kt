package com.github.damontecres.wholphin.ui.handy

// chillfin: own test for the phone UI (phase 2), not from Wholphin.

import android.os.SystemClock
import androidx.media3.common.MimeTypes
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.github.damontecres.wholphin.ui.successResponse
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.imageApi
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.subtitleApi
import org.jellyfin.sdk.api.client.extensions.timeSyncApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.client.extensions.videosApi
import org.jellyfin.sdk.api.operations.ImageApi
import org.jellyfin.sdk.api.operations.ItemsApi
import org.jellyfin.sdk.api.operations.LibraryApi
import org.jellyfin.sdk.api.operations.SubtitleApi
import org.jellyfin.sdk.api.operations.TimeSyncApi
import org.jellyfin.sdk.api.operations.UserLibraryApi
import org.jellyfin.sdk.api.operations.VideosApi
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.MediaProtocol
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaSourceType
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamProtocol
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.jellyfin.sdk.model.api.UtcTimeResponse
import org.jellyfin.sdk.model.serializer.DateTimeSerializer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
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

    // --- Multi-version movies and version-aware downloads ---

    private fun stream(
        index: Int,
        typ: MediaStreamType,
        sprache: String? = null,
        codec: String? = null,
        extern: Boolean = false,
        text: Boolean = typ == MediaStreamType.SUBTITLE,
    ) = MediaStream(
        index = index,
        type = typ,
        language = sprache,
        codec = codec,
        isDefault = false,
        isForced = false,
        isExternal = extern,
        isInterlaced = false,
        isTextSubtitleStream = text,
        supportsExternalStream = extern,
        isHearingImpaired = false,
    )

    private fun mediaSource(
        id: String?,
        container: String = "mkv",
        size: Long? = 1_000_000_000L,
        bitrate: Int? = 8_000_000,
        runTimeTicks: Long? = null,
        defaultAudioIndex: Int? = null,
        streams: List<MediaStream> = emptyList(),
    ) = MediaSourceInfo(
        protocol = MediaProtocol.FILE,
        id = id,
        type = MediaSourceType.DEFAULT,
        container = container,
        size = size,
        bitrate = bitrate,
        runTimeTicks = runTimeTicks,
        defaultAudioStreamIndex = defaultAudioIndex,
        isRemote = false,
        readAtNativeFramerate = false,
        ignoreDts = false,
        ignoreIndex = false,
        genPtsInput = false,
        supportsTranscoding = true,
        supportsDirectStream = true,
        supportsDirectPlay = true,
        isInfiniteStream = false,
        requiresOpening = false,
        requiresClosing = false,
        requiresLooping = false,
        supportsProbing = true,
        mediaStreams = streams,
        transcodingSubProtocol = MediaStreamProtocol.HLS,
        hasSegments = false,
    )

    private fun movieDto(
        id: UUID,
        sources: List<MediaSourceInfo>,
        runTimeTicks: Long? = 72_000_000_000L,
        canDownload: Boolean? = true,
    ) = BaseItemDto(
        id = id,
        type = BaseItemKind.MOVIE,
        name = "Test Movie",
        runTimeTicks = runTimeTicks,
        canDownload = canDownload,
        mediaSources = sources,
    )

    @Test
    fun `detail page version id is null for single sources and tracks the chosen cut for multi-version items`() {
        val main = mediaSource("non-uuid-single")
        assertNull(gewaehlteDownloadVersionId(listOf(main), main))
        assertNull(gewaehlteDownloadVersionId(emptyList(), null))

        val alt = mediaSource(UUID.randomUUID().toString().replace("-", ""))
        assertEquals(alt.id, gewaehlteDownloadVersionId(listOf(main, alt), alt))
        assertEquals(main.id, gewaehlteDownloadVersionId(listOf(main, alt), null))
    }

    @Test
    fun `multi-version offer and queued entries use the selected cut for sizes, runtime, tracks and subtitle warning`() {
        val movieId = UUID.randomUUID()
        val altUuid = UUID.randomUUID()
        val mainId = movieId.toString().replace("-", "")
        val altCompact = altUuid.toString().replace("-", "")
        val mainSource =
            mediaSource(
                id = mainId,
                container = "mkv",
                size = 2_000_000_000L,
                bitrate = 6_000_000,
                runTimeTicks = 72_000_000_000L, // 120 min
                defaultAudioIndex = 1,
                streams =
                    listOf(
                        stream(0, MediaStreamType.VIDEO),
                        stream(1, MediaStreamType.AUDIO, "eng"),
                        stream(2, MediaStreamType.AUDIO, "ger"),
                        stream(3, MediaStreamType.SUBTITLE, "ger", codec = "srt", text = true),
                    ),
            )
        val altSource =
            mediaSource(
                id = altCompact,
                container = "mp4",
                size = 5_000_000_000L,
                bitrate = 12_000_000,
                runTimeTicks = 90_000_000_000L, // 150 min (Director's Cut)
                defaultAudioIndex = 5,
                streams =
                    listOf(
                        stream(0, MediaStreamType.VIDEO),
                        stream(4, MediaStreamType.AUDIO, "eng"),
                        stream(5, MediaStreamType.AUDIO, "ger"),
                        stream(6, MediaStreamType.SUBTITLE, "ger", codec = "pgssub", text = false),
                    ),
            )
        val movie = movieDto(movieId, listOf(mainSource, altSource), runTimeTicks = 72_000_000_000L)

        // Hyphenated UUID matches compact MediaSource id
        val offer = requireNotNull(downloadAngebotFuer(listOf(movie), altUuid.toString()))
        assertEquals(altCompact, offer.mediaSourceId)
        assertEquals(5_000_000_000L, offer.original)
        assertEquals(groesseKleiner(9_000_000L, 12_000_000L), offer.kleiner)
        assertTrue(offer.darfOriginal)
        assertEquals(listOf(4, 5), offer.tonStreams.map { it.index })
        assertEquals(5, offer.tonStandard)
        assertTrue(offer.bildUntertitel)
        assertEquals(altUuid, originalDownloadId(movie, altSource, altUuid.toString()))

        val serverId = UUID.randomUUID()
        val userId = UUID.randomUUID()
        val originalEntry =
            downloadEintraegeFuer(listOf(movie), offer.mediaSourceId, DownloadArt.ORIGINAL, tonSpur = 5, serverId, userId, erstelltAm = 100L)
                .single()
        assertEquals(movieId, originalEntry.itemId)
        assertEquals(altCompact, originalEntry.mediaSourceId)
        assertEquals(5_000_000_000L, originalEntry.erwartetBytes)
        assertEquals(9_000_000L, originalEntry.laufzeitMs)
        assertNull(originalEntry.tonSpur)

        // Stale audio index from the first cut (index 2) is dropped instead of applied to the second cut
        val staleAudioEntry =
            downloadEintraegeFuer(listOf(movie), offer.mediaSourceId, DownloadArt.KLEINER, tonSpur = 2, serverId, userId, erstelltAm = 200L)
                .single()
        assertEquals(movieId, staleAudioEntry.itemId)
        assertEquals(altCompact, staleAudioEntry.mediaSourceId)
        assertEquals(offer.kleiner, staleAudioEntry.erwartetBytes)
        assertNull(staleAudioEntry.tonSpur)

        // Valid audio index of the selected cut is kept
        val validAudioEntry =
            downloadEintraegeFuer(listOf(movie), offer.mediaSourceId, DownloadArt.KLEINER, tonSpur = 4, serverId, userId, erstelltAm = 300L)
                .single()
        assertEquals(4, validAudioEntry.tonSpur)

        // Dialog key changes when switching versions so dialog state resets
        assertNotEquals(
            downloadDialogSchluessel(movieId, mainId),
            downloadDialogSchluessel(movieId, altCompact),
        )
        assertEquals(
            downloadDialogSchluessel(movieId, altUuid.toString()),
            downloadDialogSchluessel(movieId, altCompact),
        )
    }

    @Test
    fun `vanished selected version fails clearly instead of falling back to another cut`() {
        val movieId = UUID.randomUUID()
        val missingAlt = UUID.randomUUID().toString()
        val remaining = mediaSource(id = movieId.toString().replace("-", ""), size = 1_000_000_000L)
        val movie = movieDto(movieId, listOf(remaining))

        assertNull(downloadQuelle(movie, missingAlt))
        assertNull(originalDownloadId(movie, null, missingAlt))
        assertNull(downloadAngebotFuer(listOf(movie), missingAlt))
        assertTrue(
            downloadEintraegeFuer(
                items = listOf(movie),
                mediaSourceId = missingAlt,
                art = DownloadArt.ORIGINAL,
                tonSpur = null,
                serverId = UUID.randomUUID(),
                userId = UUID.randomUUID(),
                erstelltAm = 1L,
            ).isEmpty(),
        )
    }

    @Test
    fun `single-source items have no extra UUID or source-id requirements`() {
        val movieId = UUID.randomUUID()
        val nonUuid = mediaSource(id = "custom-source-1", size = 800_000_000L)
        val single = movieDto(movieId, listOf(nonUuid))
        assertEquals(nonUuid, downloadQuelle(single, null))
        assertEquals(movieId, originalDownloadId(single, nonUuid, null))
        assertEquals(movieId, originalDownloadId(single, nonUuid, "custom-source-1"))
        val offer = requireNotNull(downloadAngebotFuer(listOf(single), null))
        assertTrue(offer.darfOriginal)

        val nullIdSource = mediaSource(id = null, size = 500_000_000L)
        val withNullId = movieDto(movieId, listOf(nullIdSource))
        assertEquals(nullIdSource, downloadQuelle(withNullId, null))
        assertEquals(movieId, originalDownloadId(withNullId, nullIdSource, null))
        assertTrue(requireNotNull(downloadAngebotFuer(listOf(withNullId), null)).darfOriginal)

        // Multi-version cut without a UUID cannot safely use getDownloadUrl
        val badMulti = movieDto(movieId, listOf(mediaSource("not-a-uuid-1"), mediaSource("not-a-uuid-2")))
        assertNull(originalDownloadId(badMulti, badMulti.mediaSources!![1], "not-a-uuid-2"))
        assertFalse(requireNotNull(downloadAngebotFuer(listOf(badMulti), "not-a-uuid-2")).darfOriginal)
    }

    @Test
    fun `season offer keeps episode order and single-source behavior`() {
        val seriesId = UUID.randomUUID()
        val seasonId = UUID.randomUUID()
        val ep1 =
            BaseItemDto(
                id = UUID.randomUUID(),
                type = BaseItemKind.EPISODE,
                name = "Ep 1",
                seriesId = seriesId,
                seriesName = "Show",
                seasonId = seasonId,
                parentIndexNumber = 1,
                indexNumber = 1,
                runTimeTicks = 24_000_000_000L,
                canDownload = true,
                mediaSources = listOf(mediaSource(id = "ep-1-src", size = 300_000_000L, bitrate = 5_000_000)),
            )
        val ep2 =
            BaseItemDto(
                id = UUID.randomUUID(),
                type = BaseItemKind.EPISODE,
                name = "Ep 2",
                seriesId = seriesId,
                seriesName = "Show",
                seasonId = seasonId,
                parentIndexNumber = 1,
                indexNumber = 2,
                runTimeTicks = 24_000_000_000L,
                canDownload = true,
                mediaSources = listOf(mediaSource(id = "ep-2-src", size = 400_000_000L, bitrate = 5_000_000)),
            )
        val offer = requireNotNull(downloadAngebotFuer(listOf(ep1, ep2), null))
        assertEquals(700_000_000L, offer.original)
        assertTrue(offer.darfOriginal)
        assertTrue(offer.tonStreams.isEmpty())
        assertNull(offer.mediaSourceId)
        val entries =
            downloadEintraegeFuer(listOf(ep1, ep2), null, DownloadArt.ORIGINAL, tonSpur = null, UUID.randomUUID(), UUID.randomUUID(), erstelltAm = 500L)
        assertEquals(listOf(ep1.id, ep2.id), entries.map { it.itemId })
        assertEquals(listOf("ep-1-src", "ep-2-src"), entries.map { it.mediaSourceId })
        assertEquals(listOf(500L, 501L), entries.map { it.erstelltAm })
    }

    private data class WorkerRun(
        val result: ListenableWorker.Result,
        val download: HandyDownload,
        val dir: File,
        val httpUrls: List<String>,
    )

    private fun runDownloadWorker(
        initial: HandyDownload,
        itemDto: BaseItemDto,
        httpBodies: Map<String, ByteArray> = emptyMap(),
        configureApi: (LibraryApi, VideosApi, SubtitleApi, ImageApi) -> Unit = { _, _, _, _ -> },
    ): WorkerRun {
        val tempDir = Files.createTempDirectory("chilifin-dl-test").toFile()
        var current = initial
        val downloads = mockk<HandyDownloads>()
        val api = mockk<ApiClient>()
        val userLibrary = mockk<UserLibraryApi>()
        val library = mockk<LibraryApi>()
        val videos = mockk<VideosApi>()
        val subtitle = mockk<SubtitleApi>()
        val image = mockk<ImageApi>()
        every { api.userLibraryApi } returns userLibrary
        every { api.libraryApi } returns library
        every { api.videosApi } returns videos
        every { api.subtitleApi } returns subtitle
        every { api.imageApi } returns image
        coEvery { userLibrary.getItem(itemId = initial.itemId, userId = initial.userId) } returns successResponse(itemDto)
        configureApi(library, videos, subtitle, image)

        every { downloads.arbeitsSperre } returns Mutex()
        every { downloads.alle } returns MutableStateFlow(emptyMap())
        coEvery { downloads.laufendeZuruecksetzen() } returns Unit
        every { downloads.naechster() } answers { current.takeIf { it.zustand == DownloadZustand.WARTET } }
        every { downloads.eintrag(initial.itemId) } answers { current }
        every { downloads.apiFuer(initial.serverId, initial.userId) } returns (api to "test-token")
        every { downloads.freiBytes() } returns 10_000_000_000L
        every { downloads.ordner(any()) } answers { File(tempDir, firstArg<HandyDownload>().storageId.toString()) }
        every { downloads.datei(any(), any()) } answers {
            File(File(tempDir, firstArg<HandyDownload>().storageId.toString()), secondArg())
        }
        every { downloads.syncAnstossen() } returns Unit
        coEvery { downloads.aendern(any(), any(), any()) } coAnswers {
            current = thirdArg<(HandyDownload) -> HandyDownload>()(current)
            current
        }

        val httpUrls = mutableListOf<String>()
        val httpClient =
            OkHttpClient
                .Builder()
                .addInterceptor { chain ->
                    val url = chain.request().url.toString()
                    httpUrls += url
                    val body = httpBodies[url]
                    if (body != null) {
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(body.toResponseBody())
                            .build()
                    } else {
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(404)
                            .message("Not Found")
                            .body(ByteArray(0).toResponseBody())
                            .build()
                    }
                }.build()

        val worker =
            HandyDownloadWorker(
                context = mockk(relaxed = true),
                params = mockk(relaxed = true),
                downloads = downloads,
                okHttpClient = httpClient,
                clientInfo = ClientInfo("ChiliFin", "test"),
                deviceInfo = DeviceInfo("phone-1", "Test Phone"),
            )
        // The JVM Android stub has no elapsedRealtime. The copy tests exercise timer boundaries.
        lateinit var result: ListenableWorker.Result
        mockkStatic(SystemClock::class) {
            every { SystemClock.elapsedRealtime() } returns 1_000L
            result = kotlinx.coroutines.runBlocking { worker.doWork() }
        }
        return WorkerRun(result, current, tempDir, httpUrls)
    }

    @Test
    fun `worker downloads alternate original via its mediaSource UUID and fetches its subtitles while keeping parent itemId`() {
        val movieId = UUID.randomUUID()
        val altUuid = UUID.randomUUID()
        val mainId = movieId.toString().replace("-", "")
        val altId = altUuid.toString().replace("-", "")
        val mainSource =
            mediaSource(
                id = mainId,
                container = "mkv",
                size = 100L,
                streams = listOf(stream(2, MediaStreamType.SUBTITLE, "eng", codec = "srt", extern = true, text = true)),
            )
        val altSource =
            mediaSource(
                id = altId,
                container = "mp4",
                size = 200L,
                streams = listOf(stream(7, MediaStreamType.SUBTITLE, "ger", codec = "srt", extern = true, text = true)),
            )
        val movie = movieDto(movieId, listOf(mainSource, altSource))
        val queued = download(DownloadZustand.WARTET, DownloadArt.ORIGINAL).copy(itemId = movieId, mediaSourceId = altId)
        val altBytes = "alternate-original-cut".toByteArray()
        val subBytes = "1\n00:00:01,000 --> 00:00:02,000\nHallo\n".toByteArray()
        val downloadUrl = "http://jellyfin.test/Items/$altUuid/Download"
        val subUrl = "http://jellyfin.test/Videos/$movieId/$altId/Subtitles/7/Stream.srt"
        val imgUrl = "http://jellyfin.test/Items/$movieId/Images/Primary"

        val run =
            runDownloadWorker(
                initial = queued,
                itemDto = movie,
                httpBodies = mapOf(downloadUrl to altBytes, subUrl to subBytes, imgUrl to byteArrayOf(1, 2, 3)),
            ) { library, _, subtitle, image ->
                every { library.getDownloadUrl(altUuid) } returns downloadUrl
                every {
                    subtitle.getSubtitleUrl(
                        routeItemId = movieId,
                        routeMediaSourceId = altId,
                        routeIndex = 7,
                        routeFormat = "srt",
                    )
                } returns subUrl
                every { image.getItemImageUrl(itemId = movieId, imageType = ImageType.PRIMARY, fillWidth = 640, quality = 90) } returns imgUrl
            }
        try {
            assertEquals(ListenableWorker.Result.success(), run.result)
            assertEquals(DownloadZustand.FERTIG, run.download.zustand)
            assertEquals(movieId, run.download.itemId)
            assertEquals(listOf(imgUrl, subUrl, downloadUrl), run.httpUrls)
            assertEquals("video.mp4", run.download.datei)
            assertEquals(listOf("untertitel-7.srt"), run.download.untertitel.map { it.datei })
            assertArrayEquals(altBytes, File(File(run.dir, run.download.storageId.toString()), "video.mp4").readBytes())
        } finally {
            run.dir.deleteRecursively()
        }
    }

    @Test
    fun `worker fails clearly when selected version vanished without downloading another cut`() {
        val movieId = UUID.randomUUID()
        val vanishedAlt = UUID.randomUUID().toString().replace("-", "")
        val remaining = mediaSource(id = movieId.toString().replace("-", ""), container = "mkv", size = 100L)
        val movie = movieDto(movieId, listOf(remaining))
        val queued = download(DownloadZustand.WARTET, DownloadArt.ORIGINAL).copy(itemId = movieId, mediaSourceId = vanishedAlt)

        // Strict mocks: any call to library/videos/subtitle/image fails immediately.
        val run = runDownloadWorker(initial = queued, itemDto = movie)
        try {
            assertEquals(ListenableWorker.Result.success(), run.result)
            assertEquals(DownloadZustand.FEHLER, run.download.zustand)
            assertEquals(DownloadFehler.VERSION_NICHT_VERFUEGBAR, run.download.fehler)
            assertTrue(run.httpUrls.isEmpty())
        } finally {
            run.dir.deleteRecursively()
        }
    }

    @Test
    fun `worker converts alternate cut with its mediaSourceId and ignores stale audio stream index`() {
        val movieId = UUID.randomUUID()
        val altUuid = UUID.randomUUID()
        val altId = altUuid.toString().replace("-", "")
        val mainSource =
            mediaSource(
                id = movieId.toString().replace("-", ""),
                streams = listOf(stream(1, MediaStreamType.AUDIO, "eng")),
            )
        val altSource =
            mediaSource(
                id = altId,
                runTimeTicks = 100_000L * 10_000L, // 100 s
                streams = listOf(stream(4, MediaStreamType.AUDIO, "ger")),
            )
        val movie = movieDto(movieId, listOf(mainSource, altSource), runTimeTicks = 60_000L * 10_000L)
        val streamUrl = "http://jellyfin.test/Videos/$movieId/stream.ts"
        val imgUrl = "http://jellyfin.test/Items/$movieId/Images/Primary"
        val tsBytes = tsDatei(1, 101)

        // Stale audio index 1 from mainSource must be dropped (audioStreamIndex = null) for altSource
        val staleQueued =
            download(DownloadZustand.WARTET, DownloadArt.KLEINER).copy(
                itemId = movieId,
                mediaSourceId = altId,
                tonSpur = 1,
                laufzeitMs = 100_000L,
            )
        val staleRun =
            runDownloadWorker(
                initial = staleQueued,
                itemDto = movie,
                httpBodies = mapOf(streamUrl to tsBytes, imgUrl to byteArrayOf(1, 2, 3)),
            ) { _, videos, _, image ->
                every {
                    videos.getVideoStreamByContainerUrl(
                        itemId = movieId,
                        container = KLEINER_CONTAINER,
                        static = false,
                        mediaSourceId = altId,
                        deviceId = "phone-1-download",
                        playSessionId = any(),
                        videoCodec = "h264",
                        audioCodec = "aac",
                        videoBitRate = KLEINER_VIDEO_BITRATE,
                        audioBitRate = KLEINER_AUDIO_BITRATE,
                        audioChannels = 2,
                        maxWidth = KLEINER_MAX_BREITE,
                        maxHeight = KLEINER_MAX_HOEHE,
                        audioStreamIndex = null,
                    )
                } returns streamUrl
                every { image.getItemImageUrl(itemId = movieId, imageType = ImageType.PRIMARY, fillWidth = 640, quality = 90) } returns imgUrl
            }
        try {
            assertEquals(ListenableWorker.Result.success(), staleRun.result)
            assertEquals(DownloadZustand.FERTIG, staleRun.download.zustand)
            assertEquals(listOf(imgUrl, streamUrl), staleRun.httpUrls)
        } finally {
            staleRun.dir.deleteRecursively()
        }

        // Valid audio index 4 of altSource is forwarded as audioStreamIndex = 4
        val validQueued = staleQueued.copy(tonSpur = 4)
        val validRun =
            runDownloadWorker(
                initial = validQueued,
                itemDto = movie,
                httpBodies = mapOf(streamUrl to tsBytes, imgUrl to byteArrayOf(1, 2, 3)),
            ) { _, videos, _, image ->
                every {
                    videos.getVideoStreamByContainerUrl(
                        itemId = movieId,
                        container = KLEINER_CONTAINER,
                        static = false,
                        mediaSourceId = altId,
                        deviceId = "phone-1-download",
                        playSessionId = any(),
                        videoCodec = "h264",
                        audioCodec = "aac",
                        videoBitRate = KLEINER_VIDEO_BITRATE,
                        audioBitRate = KLEINER_AUDIO_BITRATE,
                        audioChannels = 2,
                        maxWidth = KLEINER_MAX_BREITE,
                        maxHeight = KLEINER_MAX_HOEHE,
                        audioStreamIndex = 4,
                    )
                } returns streamUrl
                every { image.getItemImageUrl(itemId = movieId, imageType = ImageType.PRIMARY, fillWidth = 640, quality = 90) } returns imgUrl
            }
        try {
            assertEquals(ListenableWorker.Result.success(), validRun.result)
            assertEquals(DownloadZustand.FERTIG, validRun.download.zustand)
            assertEquals(listOf(imgUrl, streamUrl), validRun.httpUrls)
        } finally {
            validRun.dir.deleteRecursively()
        }
    }

    @Test
    fun `worker keeps single-source original download on parent itemId even with non-UUID source id`() {
        val movieId = UUID.randomUUID()
        val single = mediaSource(id = "non-uuid-source", container = "mkv", size = 12L)
        val movie = movieDto(movieId, listOf(single))
        val queued = download(DownloadZustand.WARTET, DownloadArt.ORIGINAL).copy(itemId = movieId, mediaSourceId = "non-uuid-source")
        val downloadUrl = "http://jellyfin.test/Items/$movieId/Download"
        val imgUrl = "http://jellyfin.test/Items/$movieId/Images/Primary"

        val run =
            runDownloadWorker(
                initial = queued,
                itemDto = movie,
                httpBodies = mapOf(downloadUrl to "single-bytes".toByteArray(), imgUrl to byteArrayOf(1)),
            ) { library, _, _, image ->
                every { library.getDownloadUrl(movieId) } returns downloadUrl
                every { image.getItemImageUrl(itemId = movieId, imageType = ImageType.PRIMARY, fillWidth = 640, quality = 90) } returns imgUrl
            }
        try {
            assertEquals(ListenableWorker.Result.success(), run.result)
            assertEquals(DownloadZustand.FERTIG, run.download.zustand)
            assertEquals(listOf(imgUrl, downloadUrl), run.httpUrls)
        } finally {
            run.dir.deleteRecursively()
        }
    }
}
