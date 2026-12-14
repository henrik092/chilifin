@file:UseSerializers(UUIDSerializer::class)

package com.github.damontecres.wholphin.ui.handy

// chillfin: own file for the phone UI (phase 2), not from Wholphin.
// Download for offline (step 2.7): the data of a download and the rules around it, without
// Android, so they can be unit-tested. Reasons for the numbers: docs/decisions.md (2026-12-06).

import androidx.media3.common.MimeTypes
import app.chilifin.player.MediaVersions
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.serializer.UUIDSerializer
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

/** Which version of the file is stored. Henrik's choice per download (decisions.md). */
@Serializable
enum class DownloadArt {
    /** The file as it is on the server, with all audio tracks and embedded subtitles. */
    ORIGINAL,

    /** Converted by the server: H.264 + AAC, about 4 Mbit/s, at most 1080p, one audio track. */
    KLEINER,
}

/** State of one download: queued → running → done, or failed (retry puts it back into the queue). */
@Serializable
enum class DownloadZustand { WARTET, LAEUFT, FERTIG, FEHLER }

/** What can happen to a download. The worker and the UI report these, [nach] decides the new state. */
sealed interface DownloadEreignis {
    data object Gestartet : DownloadEreignis

    data object Fertig : DownloadEreignis

    data class Fehler(
        val text: String,
    ) : DownloadEreignis

    /** Stopped from outside (network lost, setting changed, app killed): back into the queue. */
    data object Unterbrochen : DownloadEreignis

    data object Wiederholen : DownloadEreignis
}

/** The state after [ereignis]. Events that do not fit the current state change nothing. */
fun DownloadZustand.nach(ereignis: DownloadEreignis): DownloadZustand =
    when (ereignis) {
        DownloadEreignis.Gestartet -> if (this == DownloadZustand.WARTET) DownloadZustand.LAEUFT else this
        DownloadEreignis.Fertig -> if (this == DownloadZustand.LAEUFT) DownloadZustand.FERTIG else this
        is DownloadEreignis.Fehler -> if (this == DownloadZustand.LAEUFT || this == DownloadZustand.WARTET) DownloadZustand.FEHLER else this
        DownloadEreignis.Unterbrochen -> if (this == DownloadZustand.LAEUFT) DownloadZustand.WARTET else this
        DownloadEreignis.Wiederholen -> if (this == DownloadZustand.FEHLER) DownloadZustand.WARTET else this
    }

/** A subtitle file stored next to the video (external subtitles, and all text subtitles for "smaller"). */
@Serializable
data class OfflineUntertitel(
    /** File name inside the item's folder. */
    val datei: String,
    val mimeTyp: String,
    val sprache: String? = null,
    val titel: String? = null,
    val standard: Boolean = false,
    val erzwungen: Boolean = false,
    /** Jellyfin's stream index in the downloaded version; older downloads have it only in [datei]. */
    val index: Int? = null,
    /** A separate file on the server; false for embedded text subtitles stored for "smaller". */
    val extern: Boolean? = null,
)

/**
 * One downloaded (or queued) movie or episode with everything the Downloads tab and the offline
 * player need without a server. Stored as JSON in own files, not in Wholphin's Room database.
 * Times are epoch milliseconds.
 */
@Serializable
data class HandyDownload(
    val itemId: UUID,
    val serverId: UUID,
    val userId: UUID,
    val art: DownloadArt,
    val typ: BaseItemKind,
    val titel: String,
    val serienId: UUID? = null,
    val serienName: String? = null,
    val staffelId: UUID? = null,
    val staffelNummer: Int? = null,
    val folgenNummer: Int? = null,
    val beschreibung: String? = null,
    val laufzeitMs: Long? = null,
    val jahr: Int? = null,
    val mediaSourceId: String? = null,
    /** Audio track the server converts for [DownloadArt.KLEINER]; null = the file's default. */
    val tonSpur: Int? = null,
    val erwartetBytes: Long = 0,
    val geladenBytes: Long = 0,
    /** Size of the whole file if the server said so (original file); unknown while converting. */
    val gesamtBytes: Long? = null,
    /** ETag or Last-Modified of the original file, sent as If-Range when a part is continued. */
    val stand: String? = null,
    /** File name of the video inside the item's folder. */
    val datei: String? = null,
    /** Image of the episode, or the poster of a movie. */
    val bild: String? = null,
    /** Poster of the series (episodes only). */
    val poster: String? = null,
    val untertitel: List<OfflineUntertitel> = emptyList(),
    val zustand: DownloadZustand = DownloadZustand.WARTET,
    val fehler: String? = null,
    /** Failed attempts in a row because of network errors; after [MAX_VERSUCHE] the download fails. */
    val versuche: Int = 0,
    val erstelltAm: Long = 0,
    // Progress of offline playback, sent to the server later (see syncEntscheidung).
    val positionMs: Long = 0,
    val gesehen: Boolean = false,
    /** When position or "watched" last changed, locally or taken over from the server; 0 = never. */
    val fortschrittAm: Long = 0,
    /** true while a local change has not reached the server yet. */
    val syncOffen: Boolean = false,
    /** Interruptions of a "smaller" download in a row; it cannot resume, see [MAX_ABBRUECHE_KLEINER]. */
    val abbrueche: Int = 0,
    /**
     * true for a remainder: the download was deleted (no files any more) while progress was not
     * sent yet. Kept only until the sync is done; invisible everywhere else (decisions.md).
     */
    val rest: Boolean = false,
    /** Monotonic time of an unsent local change. Absent on older downloads. */
    val offlineClock: OfflineClock? = null,
    /** A fresh folder for each new queue entry. Existing downloads keep the original item folder. */
    val folderId: UUID? = null,
    /** Track facts of the stored version for the offline track choice; absent on older downloads. */
    val spurInfo: OfflineSpurInfo? = null,
)

/** Elapsed real time includes deep sleep, but resets on a reboot. */
@Serializable
data class OfflineClock(val boot: Int, val elapsedMs: Long)

/** Jellyfin time sampled once per server during a sync. */
internal data class ServerClock(val phone: OfflineClock, val serverMs: Long)

/** Compare and send the time of playback, even if the phone clock was wrong or later changed. */
internal fun HandyDownload.syncTime(clock: ServerClock?): Long {
    val saved = offlineClock ?: return fortschrittAm
    if (!syncOffen || clock == null || saved.boot != clock.phone.boot || saved.elapsedMs !in 0..clock.phone.elapsedMs) {
        return fortschrittAm
    }
    val corrected = clock.serverMs - (clock.phone.elapsedMs - saved.elapsedMs)
    // Keep an accurate wall clock rather than introducing jitter from the time request.
    return if (corrected > 0 && kotlin.math.abs(corrected - fortschrittAm) > 5_000) corrected else fortschrittAm
}

/** A pause or seek during a request must stay pending, even if the wall clock repeated. */
internal fun HandyDownload.sameProgressAs(other: HandyDownload): Boolean =
    fortschrittAm == other.fortschrittAm && offlineClock == other.offlineClock &&
        positionMs == other.positionMs && gesehen == other.gesehen && syncOffen == other.syncOffen

/** Applies [ereignis] to the download: new state, error text, attempts. */
fun HandyDownload.mit(ereignis: DownloadEreignis): HandyDownload {
    val neu = zustand.nach(ereignis)
    return when (ereignis) {
        DownloadEreignis.Gestartet -> copy(zustand = neu, fehler = null)
        DownloadEreignis.Fertig -> copy(zustand = neu, fehler = null, versuche = 0, abbrueche = 0)
        is DownloadEreignis.Fehler -> copy(zustand = neu, fehler = ereignis.text)
        DownloadEreignis.Unterbrochen -> copy(zustand = neu)
        DownloadEreignis.Wiederholen -> copy(zustand = neu, fehler = null, versuche = 0, abbrueche = 0)
    }
}

/** Network errors in a row before a download counts as failed. */
const val MAX_VERSUCHE = 3

/**
 * Interruptions in a row before a "smaller" download counts as failed. Each one makes the server
 * convert the whole file again, e.g. when Android keeps stopping the work in the background.
 */
const val MAX_ABBRUECHE_KLEINER = 5

/**
 * true if a new download may take the place of [alt]: nothing there yet, or a failed one. A queued,
 * running or finished download is never replaced (e.g. by an outdated season dialog).
 */
fun darfErsetzen(alt: HandyDownload?): Boolean = alt == null || alt.zustand == DownloadZustand.FEHLER

/**
 * A remainder belongs to one account: the same item can have a remainder of Henrik's account and a
 * download or remainder of the test account at the same time.
 */
data class RestSchluessel(
    val itemId: UUID,
    val serverId: UUID,
    val userId: UUID,
)

val HandyDownload.restSchluessel: RestSchluessel get() = RestSchluessel(itemId, serverId, userId)

/** true if [andere] belongs to the same account on the same server. */
fun HandyDownload.gleichesKonto(andere: HandyDownload): Boolean = serverId == andere.serverId && userId == andere.userId

/**
 * A new download of an item that still has unsent progress ([rest]) keeps that progress, but only
 * of the same account: progress of another account must never be sent as this one's.
 */
fun HandyDownload.mitFortschrittVon(rest: HandyDownload?): HandyDownload =
    if (rest == null || !gleichesKonto(rest)) {
        this
    } else {
        copy(
            positionMs = rest.positionMs,
            gesehen = rest.gesehen,
            fortschrittAm = rest.fortschrittAm,
            syncOffen = rest.syncOffen,
            offlineClock = rest.offlineClock,
        )
    }

/** What stays of a deleted download with unsent progress: no files, only the progress for the sync. */
fun HandyDownload.alsRest(): HandyDownload =
    copy(
        rest = true,
        datei = null,
        bild = null,
        poster = null,
        untertitel = emptyList(),
        geladenBytes = 0,
        zustand = DownloadZustand.FERTIG,
        fehler = null,
    )

/**
 * Bytes still to load for queued and running downloads (known total or estimate minus what is
 * there). The space warning of the dialog counts them as already taken.
 */
fun ausstehendBytes(alle: Collection<HandyDownload>): Long =
    alle
        .filter { !it.rest && (it.zustand == DownloadZustand.WARTET || it.zustand == DownloadZustand.LAEUFT) }
        .sumOf { ((it.gesamtBytes ?: it.erwartetBytes) - it.geladenBytes).coerceAtLeast(0) }

/** Share downloaded, 0..1; null if nothing is known yet. Stays below 1 until the download is done. */
fun HandyDownload.anteil(): Float? {
    if (zustand == DownloadZustand.FERTIG) return 1f
    val gesamt = gesamtBytes?.takeIf { it > 0 } ?: erwartetBytes.takeIf { it > 0 } ?: return null
    return (geladenBytes.toFloat() / gesamt).coerceIn(0f, 0.99f)
}

/**
 * Fill the same buffer across short network reads. Publish only bytes already written to the
 * part file. The caller saves the final file length on completion or interruption.
 */
internal inline fun copyDownload(
    input: InputStream,
    output: OutputStream,
    start: Long,
    elapsedMs: () -> Long,
    beforeRead: () -> Unit,
    checkSpace: () -> Unit,
    progress: (bytes: Long, save: Boolean) -> Unit,
): Long {
    val buffer = ByteArray(256 * 1024)
    var pending = 0
    var loaded = start
    var lastSave = elapsedMs()
    var lastProgress = lastSave - 500
    var lastSpaceCheck = lastSave - 1_000
    // Drain the tail even on a failed read or cancellation. use preserves the original exception
    // if writing that tail also fails.
    Closeable { if (pending > 0) output.write(buffer, 0, pending) }.use {
        while (true) {
            beforeRead()
            val n = input.read(buffer, pending, buffer.size - pending)
            if (n < 0) break
            pending += n
            loaded += n
            val now = elapsedMs()
            val publish = now - lastProgress >= 500
            val check = now - lastSpaceCheck >= 1_000
            if (pending < buffer.size && !publish && !check) continue
            val count = pending
            pending = 0 // Never repeat a partially failed write on close.
            output.write(buffer, 0, count)
            if (check) {
                lastSpaceCheck = now
                checkSpace()
            }
            if (publish) {
                lastProgress = now
                val save = now - lastSave >= 10_000
                if (save) lastSave = now
                progress(loaded, save)
            }
        }
    }
    return loaded
}

// Settings of "smaller" (Henrik: about 4 Mbit/s, at most 1080p).
const val KLEINER_VIDEO_BITRATE = 3_800_000
const val KLEINER_AUDIO_BITRATE = 192_000
const val KLEINER_GESAMT_BITRATE = KLEINER_VIDEO_BITRATE + KLEINER_AUDIO_BITRATE
const val KLEINER_MAX_BREITE = 1920
const val KLEINER_MAX_HOEHE = 1080

/** MPEG-TS can be written while converting and Media3 can seek in it afterwards (see decisions.md). */
const val KLEINER_CONTAINER = "ts"

/** Overhead of the MPEG-TS container; measured 4.12 instead of 3.99 Mbit/s on 2026-12-06. */
private const val TS_AUFSCHLAG = 1.04

/** Expected size of the original file: what the server reports for the media source. */
fun groesseOriginal(quellGroesse: Long?): Long? = quellGroesse?.takeIf { it > 0 }

/**
 * Expected size of "smaller": bitrate × runtime. The server does not convert to a higher bitrate
 * than the source has, so a source below 4 Mbit/s counts with its own bitrate.
 */
fun groesseKleiner(
    laufzeitMs: Long?,
    quellBitrate: Long?,
): Long? {
    if (laufzeitMs == null || laufzeitMs <= 0) return null
    val ziel = KLEINER_GESAMT_BITRATE.toLong()
    val bitrate = if (quellBitrate != null && quellBitrate in 1 until ziel) quellBitrate else ziel
    return (bitrate * TS_AUFSCHLAG * laufzeitMs / 1000.0 / 8.0).toLong()
}

/**
 * Offer the normal estimate when the predicted saving exceeds 10% or sizes are unknown.
 * MPEG-TS overhead can outweigh the saving, especially for low-bitrate sources.
 */
fun kleinerLohntSich(
    originalBytes: Long?,
    kleinerBytes: Long?,
): Boolean = originalBytes == null || kleinerBytes == null || kleinerBytes < originalBytes * 0.9

/** Space that must stay free besides the download (the phone needs room for itself). */
const val PLATZ_RESERVE = 500L * 1024 * 1024

/**
 * The download worker stops with "not enough space" below this much free space, also when the
 * user chose "Download anyway": a phone with a full storage misbehaves in other apps.
 */
const val PLATZ_MINDESTENS = 200L * 1024 * 1024

/**
 * true if [freiBytes] are enough for a download of [erwartetBytes] plus [reserve]. An unknown size
 * (null) only checks the reserve.
 */
fun genugPlatz(
    freiBytes: Long,
    erwartetBytes: Long?,
    reserve: Long = PLATZ_RESERVE,
): Boolean = freiBytes >= (erwartetBytes ?: 0L).coerceAtLeast(0L) + reserve

// Jellyfin's defaults for "started" and "watched" (server settings MinResumePct and MaxResumePct).
private const val MIN_FORTSETZEN_ANTEIL = 0.05
private const val MAX_FORTSETZEN_ANTEIL = 0.90

/**
 * Turns a position from offline playback into what Jellyfin itself would store: below 5 % of the
 * runtime no resume point, from 90 % on "watched" and position 0. [amEnde] (the player reached the
 * end of the file) counts as watched only if the runtime is unknown or the position is past 90 %.
 * Returns position and watched.
 */
fun fortschrittBewerten(
    positionMs: Long,
    laufzeitMs: Long?,
    amEnde: Boolean = false,
): Pair<Long, Boolean> {
    val laufzeit = laufzeitMs?.takeIf { it > 0 } ?: return if (amEnde) 0L to true else positionMs.coerceAtLeast(0) to false
    val anteil = positionMs.toDouble() / laufzeit
    // The end of the file counts as watched only near the runtime: a file that ends too early
    // (e.g. a conversion that stopped) must not mark the title as watched.
    if (amEnde && anteil >= MAX_FORTSETZEN_ANTEIL) return 0L to true
    return when {
        anteil >= MAX_FORTSETZEN_ANTEIL -> 0L to true
        anteil < MIN_FORTSETZEN_ANTEIL -> 0L to false
        else -> positionMs to false
    }
}

/**
 * The download with a new progress ([positionMs] and [gesehen] from [fortschrittBewerten]), marked
 * for the sync; the same object if nothing changes. A short look (under 5 %) at a watched title
 * changes nothing: Jellyfin itself keeps "played" and the position then.
 */
fun HandyDownload.mitFortschritt(
    positionMs: Long,
    gesehen: Boolean,
    jetzt: Long,
    clock: OfflineClock? = null,
): HandyDownload =
    when {
        this.positionMs == positionMs && this.gesehen == gesehen -> this
        this.gesehen && !gesehen && positionMs == 0L -> this
        else -> copy(positionMs = positionMs, gesehen = gesehen, fortschrittAm = jetzt, syncOffen = true, offlineClock = clock)
    }

/** Tracks changes by this player independently of server updates to the download. */
internal class OfflinePlaybackProgress(startPositionMs: Long) {
    private var lastSample = startPositionMs to false
    private var active = false

    fun playbackStartedOrSeeked() {
        active = true
    }

    fun changed(
        positionMs: Long,
        ended: Boolean,
        playing: Boolean,
    ): Boolean {
        // ExoPlayer can adjust currentPosition after the pause callback. Closing that
        // paused player must not turn a clock correction into a new local edit.
        if (!active && !playing && !ended) return false
        active = playing
        val sample = positionMs to ended
        if (sample == lastSample) return false
        lastSample = sample
        return true
    }
}

internal val HandyDownload.storageId: UUID get() = folderId ?: itemId

/** A cancelled worker or a closing player must never modify a replacement download. */
internal fun HandyDownload.sameDownloadAs(other: HandyDownload): Boolean =
    restSchluessel == other.restSchluessel && erstelltAm == other.erstelltAm && storageId == other.storageId

/** A player can outlive the download it opened. */
internal fun HandyDownload.isPlaybackOf(opened: HandyDownload): Boolean =
    sameDownloadAs(opened) && zustand == DownloadZustand.FERTIG

/** What the progress sync does with one download. */
enum class SyncEntscheidung {
    /** Send the local position (or "watched") to the server. */
    SENDEN,

    /** The server has a newer state: take it over locally, send nothing. */
    SERVER_UEBERNEHMEN,

    /** Both sides agree, or there is nothing new. */
    NICHTS,
}

/**
 * The sync rule (decisions.md): last write wins, by time. A local change is only sent if the
 * server's last playback ([serverAm], Jellyfin's LastPlayedDate) is not newer than the local
 * change ([lokalAm]); a newer server position is never overwritten but taken over locally.
 */
fun syncEntscheidung(
    lokalAm: Long,
    syncOffen: Boolean,
    serverAm: Long?,
): SyncEntscheidung =
    when {
        serverAm != null && serverAm > lokalAm -> SyncEntscheidung.SERVER_UEBERNEHMEN
        syncOffen -> SyncEntscheidung.SENDEN
        else -> SyncEntscheidung.NICHTS
    }

/**
 * Where offline playback starts: the newer of the local position and the server's (when the item
 * was opened online and the server's state is known). Watched means from the start.
 */
fun startPosition(
    lokalMs: Long,
    lokalGesehen: Boolean,
    lokalAm: Long,
    serverMs: Long?,
    serverAm: Long?,
): Long =
    if (serverMs != null && serverAm != null && serverAm > lokalAm) {
        serverMs.coerceAtLeast(0)
    } else if (lokalGesehen) {
        0L
    } else {
        lokalMs.coerceAtLeast(0)
    }

/**
 * Format in which a subtitle is fetched as its own file, or null if it is not fetched separately:
 * image subtitles (PGS, VobSub) cannot be converted to text; for the original file only external
 * subtitles are fetched, embedded ones are inside the file anyway.
 */
fun untertitelFormat(
    codec: String?,
    art: DownloadArt,
    extern: Boolean,
    text: Boolean,
): String? {
    if (!text) return null
    if (art == DownloadArt.ORIGINAL && !extern) return null
    return when (codec?.lowercase()) {
        "subrip", "srt" -> "srt"
        "ass" -> "ass"
        "ssa" -> "ssa"
        "webvtt", "vtt" -> "vtt"
        // Everything else (mov_text, ttml, …) the server converts to SRT
        else -> "srt"
    }
}

/** MIME type for Media3 for a subtitle format of [untertitelFormat]. */
fun untertitelMimeTyp(format: String): String =
    when (format) {
        "ass", "ssa" -> MimeTypes.TEXT_SSA
        "vtt" -> MimeTypes.TEXT_VTT
        else -> MimeTypes.APPLICATION_SUBRIP
    }

/** File extension of the original file from the server's container name ("mov,mp4,m4a" → "mov"). */
fun dateiEndung(container: String?): String =
    container
        ?.split(',')
        ?.firstOrNull()
        ?.trim()
        ?.lowercase()
        ?.takeIf { it.isNotBlank() && it.all { c -> c.isLetterOrDigit() } }
        ?: "bin"

private val episodeOrder =
    compareBy<HandyDownload>({ it.staffelNummer ?: Int.MAX_VALUE }, { it.folgenNummer ?: Int.MAX_VALUE }, { it.titel })

/** Downloads sorted for the list: series by name, then season and episode; movies by title. */
fun fuerListe(alle: Collection<HandyDownload>): Pair<List<List<HandyDownload>>, List<HandyDownload>> {
    // Called on progress updates. Group directly into the result lists and sort only those copies.
    val folgen = mutableMapOf<UUID, MutableList<HandyDownload>>()
    val filme = mutableListOf<HandyDownload>()
    for (d in alle) {
        if (d.serienId == null) {
            filme.add(d)
        } else {
            folgen.getOrPut(d.serienId) { mutableListOf() }.add(d)
        }
    }
    val serien = folgen.values.toMutableList()
    serien.forEach { it.sortWith(episodeOrder) }
    serien.sortBy { it.first().serienName?.lowercase() ?: "" }
    filme.sortBy { it.titel.lowercase() }
    return serien to filme
}

/** Use the offset of the SDK field that supplied the date. The device may have moved. */
fun sdkZeitInMs(
    zeit: LocalDateTime,
    zone: ZoneId,
): Long = zeit.atZone(zone).toInstant().toEpochMilli()

fun msInSdkZeit(
    ms: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zone)

/**
 * true if a "smaller" file of [dauerMs] covers the title's runtime [laufzeitMs]. The server ends the
 * converted stream normally also when its conversion stopped early, so the length of the file is
 * the only proof. Allowed gap: 2 % of the runtime, at least 10 s. Without a known runtime there is
 * nothing to compare (counts as complete); a file whose duration cannot be read does not count.
 */
fun kleinerVollstaendig(
    dauerMs: Long?,
    laufzeitMs: Long?,
): Boolean {
    val laufzeit = laufzeitMs?.takeIf { it > 0 } ?: return true
    val dauer = dauerMs ?: return false
    return dauer >= laufzeit - maxOf(10_000L, laufzeit / 50)
}

private const val TS_PAKET = 188
private const val TS_SYNC = 0x47
private const val PCR_UMLAUF = 1L shl 33

/**
 * Duration of an MPEG-TS file in ms from its program clock (PCR): the first PCR in [anfang] (the
 * start of the file) and the last one of the same stream in [ende] (the end of the file). null if
 * no PCR is found. The 90 kHz clock wraps after about 26.5 hours; one wrap is handled.
 */
fun tsDauerMs(
    anfang: ByteArray,
    ende: ByteArray,
): Long? {
    val erster = tsPcrs(anfang).firstOrNull() ?: return null
    val letzter = tsPcrs(ende).lastOrNull { it.first == erster.first } ?: return null
    val diff = Math.floorMod(letzter.second - erster.second, PCR_UMLAUF)
    return diff / 90
}

/** All PCRs in [daten] as (PID, PCR base in 90 kHz), in file order. [daten] may start mid-packet. */
fun tsPcrs(daten: ByteArray): List<Pair<Int, Long>> {
    val start =
        (0 until minOf(TS_PAKET, daten.size)).firstOrNull { o ->
            (0 until 3).all { k ->
                val i = o + k * TS_PAKET
                i >= daten.size || (daten[i].toInt() and 0xff) == TS_SYNC
            } && o + TS_PAKET < daten.size
        } ?: return emptyList()
    val ergebnis = mutableListOf<Pair<Int, Long>>()
    var p = start
    while (p + TS_PAKET <= daten.size) {
        fun b(i: Int) = daten[p + i].toInt() and 0xff
        if (b(0) == TS_SYNC) {
            val pid = ((b(1) and 0x1f) shl 8) or b(2)
            val anpassung = (b(3) shr 4) and 0x3
            if ((anpassung == 2 || anpassung == 3) && b(4) >= 7 && (b(5) and 0x10) != 0) {
                val basis =
                    (b(6).toLong() shl 25) or (b(7).toLong() shl 17) or (b(8).toLong() shl 9) or (b(9).toLong() shl 1) or
                        (b(10).toLong() shr 7)
                ergebnis += pid to basis
            }
        }
        p += TS_PAKET
    }
    return ergebnis
}

/** Total size from an HTTP Content-Range header ("bytes 100-199/1000", or "bytes *" + "/1000" with 416); null if unknown. */
fun contentRangeGesamt(header: String?): Long? =
    header
        ?.substringAfter('/', "")
        ?.trim()
        ?.toLongOrNull()

private const val DOWNLOAD_TICKS_PRO_MS = 10_000L

/**
 * Selected version id for the download button on a detail page. Single-source items return null so
 * they keep the existing default behavior with no extra requirements.
 */
fun gewaehlteDownloadVersionId(
    quellen: List<MediaSourceInfo>,
    gewaehlt: MediaSourceInfo?,
): String? {
    if (quellen.size <= 1) return null
    return (gewaehlt?.id ?: quellen.firstOrNull()?.id)?.trim()?.takeIf { it.isNotEmpty() }
}

/**
 * Finds the media source to download. If [mediaSourceId] is set, only that exact version matches
 * so a vanished cut never silently falls back to another version.
 */
fun downloadQuelle(
    item: BaseItemDto,
    mediaSourceId: String?,
): MediaSourceInfo? {
    val quellen = item.mediaSources.orEmpty()
    val gesucht = mediaSourceId?.trim()?.takeIf { it.isNotEmpty() } ?: return quellen.firstOrNull()
    return quellen.firstOrNull { MediaVersions.same(it.id, gesucht) }
}

/** Runtime of the selected version in ms, falling back to the parent item's runtime. */
fun downloadLaufzeitMs(
    item: BaseItemDto,
    quelle: MediaSourceInfo?,
): Long? = (quelle?.runTimeTicks ?: item.runTimeTicks)?.div(DOWNLOAD_TICKS_PRO_MS)

/**
 * Item UUID to pass to Jellyfin's original download endpoint. Multi-version items download the
 * selected media source's own UUID; single-source items keep the parent [item] id with no UUID
 * requirement on the source id. Returns null when a requested version vanished or cannot be
 * targeted safely.
 */
fun originalDownloadId(
    item: BaseItemDto,
    quelle: MediaSourceInfo?,
    mediaSourceId: String?,
): UUID? {
    val gesucht = mediaSourceId?.trim()?.takeIf { it.isNotEmpty() }
    if (gesucht != null && quelle == null) return null
    return MediaVersions.originalId(item.id.toString(), quelle?.id, item.mediaSources.orEmpty().size > 1)?.toUUIDOrNull()
}

/** Keeps [tonSpur] only if it is an audio stream index of [quelle]; old indices from another version return null. */
fun gueltigeTonSpur(
    quelle: MediaSourceInfo?,
    tonSpur: Int?,
): Int? {
    if (tonSpur == null) return null
    return tonSpur.takeIf { idx ->
        quelle?.mediaStreams.orEmpty().any { it.type == MediaStreamType.AUDIO && it.index == idx }
    }
}

/** true if [quelle] has image subtitles (PGS, VobSub) that cannot be kept in a converted download. */
fun hatBildUntertitel(quelle: MediaSourceInfo?): Boolean =
    quelle?.mediaStreams.orEmpty().any { it.type == MediaStreamType.SUBTITLE && !it.isTextSubtitleStream }

/** Dialog/ViewModel key that changes when a different version is selected on the detail page. */
internal fun downloadDialogSchluessel(
    itemId: UUID,
    mediaSourceId: String?,
): String {
    val quelle = mediaSourceId?.trim()?.takeIf { it.isNotEmpty() } ?: return itemId.toString()
    val normal = quelle.toUUIDOrNull()?.toString() ?: quelle
    return "$itemId-$normal"
}

/** Pure, UI-independent download dialog offer for one item or a season. */
internal data class DownloadAngebot(
    val items: List<BaseItemDto>,
    val mediaSourceId: String?,
    val original: Long?,
    val kleiner: Long?,
    val darfOriginal: Boolean,
    val tonStreams: List<MediaStream>,
    val tonStandard: Int?,
    val bildUntertitel: Boolean,
)

/**
 * Builds the version-aware dialog data for [items]. Returns null when a requested [mediaSourceId]
 * is missing from an item, so the dialog fails clearly instead of falling back to another cut.
 */
internal fun downloadAngebotFuer(
    items: List<BaseItemDto>,
    mediaSourceId: String?,
): DownloadAngebot? {
    val gesucht = mediaSourceId?.trim()?.takeIf { it.isNotEmpty() }
    val quellen = items.map { downloadQuelle(it, gesucht) }
    if (gesucht != null && items.isNotEmpty() && quellen.any { it == null }) return null
    val original =
        quellen.mapNotNull { groesseOriginal(it?.size) }.takeIf { it.isNotEmpty() }?.sum()
    val kleiner =
        items
            .zip(quellen)
            .mapNotNull { (item, quelle) ->
                groesseKleiner(downloadLaufzeitMs(item, quelle), quelle?.bitrate?.toLong())
            }.takeIf { it.isNotEmpty() }
            ?.sum()
    val einzelnQuelle = if (items.size == 1) quellen.single() else null
    val tonStreams =
        einzelnQuelle
            ?.mediaStreams
            .orEmpty()
            .filter { it.type == MediaStreamType.AUDIO }
    return DownloadAngebot(
        items = items,
        mediaSourceId = einzelnQuelle?.id ?: gesucht,
        original = original,
        kleiner = kleiner,
        darfOriginal =
            items.zip(quellen).all { (item, quelle) ->
                item.canDownload != false && originalDownloadId(item, quelle, gesucht) != null
            },
        tonStreams = tonStreams.takeIf { it.size > 1 } ?: emptyList(),
        tonStandard = gueltigeTonSpur(einzelnQuelle, einzelnQuelle?.defaultAudioStreamIndex),
        bildUntertitel = quellen.any(::hatBildUntertitel),
    )
}

/**
 * Builds queued [HandyDownload] entries for [items] using the resolved version's size, runtime and
 * validated audio track, while keeping [HandyDownload.itemId] on the parent item for progress sync.
 */
internal fun downloadEintraegeFuer(
    items: List<BaseItemDto>,
    mediaSourceId: String?,
    art: DownloadArt,
    tonSpur: Int?,
    serverId: UUID,
    userId: UUID,
    erstelltAm: Long,
): List<HandyDownload> {
    val gesucht = mediaSourceId?.trim()?.takeIf { it.isNotEmpty() }
    return items.mapIndexedNotNull { nr, item ->
        val quelle = downloadQuelle(item, gesucht)
        if (gesucht != null && quelle == null) return@mapIndexedNotNull null
        if (art == DownloadArt.ORIGINAL && originalDownloadId(item, quelle, gesucht) == null) return@mapIndexedNotNull null
        val laufzeitMs = downloadLaufzeitMs(item, quelle)
        val erwartet =
            if (art == DownloadArt.ORIGINAL) {
                groesseOriginal(quelle?.size)
            } else {
                groesseKleiner(laufzeitMs, quelle?.bitrate?.toLong())
            }
        val episode = item.seriesId != null
        HandyDownload(
            itemId = item.id,
            serverId = serverId,
            userId = userId,
            art = art,
            typ = item.type,
            titel = MediaVersions.title(item.name.orEmpty(), MediaVersions.label(quelle?.name, item.mediaSources.orEmpty().size > 1)),
            serienId = item.seriesId,
            serienName = item.seriesName,
            staffelId = if (episode) item.seasonId else null,
            staffelNummer = if (episode) item.parentIndexNumber else null,
            folgenNummer = if (episode) item.indexNumber else null,
            beschreibung = item.overview,
            laufzeitMs = laufzeitMs,
            jahr = item.productionYear,
            mediaSourceId = quelle?.id ?: gesucht,
            tonSpur = if (art == DownloadArt.KLEINER) gueltigeTonSpur(quelle, tonSpur) else null,
            erwartetBytes = erwartet ?: 0,
            // The queue runs oldest first: keep the episode order of the season.
            erstelltAm = erstelltAm + nr,
        )
    }
}
