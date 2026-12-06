@file:UseSerializers(UUIDSerializer::class)

package com.github.damontecres.wholphin.ui.handy

// chillfin: own file for the phone UI (phase 2), not from Wholphin.
// Download for offline (step 2.7): the data of a download and the rules around it, without
// Android, so they can be unit-tested. Reasons for the numbers: docs/decisions.md (2026-12-06).

import androidx.media3.common.MimeTypes
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.serializer.UUIDSerializer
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
)

/** Applies [ereignis] to the download: new state, error text, attempts. */
fun HandyDownload.mit(ereignis: DownloadEreignis): HandyDownload {
    val neu = zustand.nach(ereignis)
    return when (ereignis) {
        DownloadEreignis.Gestartet -> copy(zustand = neu, fehler = null)
        DownloadEreignis.Fertig -> copy(zustand = neu, fehler = null, versuche = 0)
        is DownloadEreignis.Fehler -> copy(zustand = neu, fehler = ereignis.text)
        DownloadEreignis.Unterbrochen -> copy(zustand = neu)
        DownloadEreignis.Wiederholen -> copy(zustand = neu, fehler = null, versuche = 0)
    }
}

/** Network errors in a row before a download counts as failed. */
const val MAX_VERSUCHE = 3

/** Share downloaded, 0..1; null if nothing is known yet. Stays below 1 until the download is done. */
fun HandyDownload.anteil(): Float? {
    if (zustand == DownloadZustand.FERTIG) return 1f
    val gesamt = gesamtBytes?.takeIf { it > 0 } ?: erwartetBytes.takeIf { it > 0 } ?: return null
    return (geladenBytes.toFloat() / gesamt).coerceIn(0f, 0.99f)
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
 * true if "smaller" saves space worth mentioning (at least 10 %). A source already below the target
 * bitrate is only repacked by the server and stays about as big; unknown sizes count as worth it.
 */
fun kleinerLohntSich(
    originalBytes: Long?,
    kleinerBytes: Long?,
): Boolean = originalBytes == null || kleinerBytes == null || kleinerBytes < originalBytes * 0.9

/** Space that must stay free besides the download (the phone needs room for itself). */
const val PLATZ_RESERVE = 500L * 1024 * 1024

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
 * runtime no resume point, from 90 % on "watched" and position 0. Returns position and watched.
 */
fun fortschrittBewerten(
    positionMs: Long,
    laufzeitMs: Long?,
    amEnde: Boolean = false,
): Pair<Long, Boolean> {
    if (amEnde) return 0L to true
    val laufzeit = laufzeitMs?.takeIf { it > 0 } ?: return positionMs.coerceAtLeast(0) to false
    val anteil = positionMs.toDouble() / laufzeit
    return when {
        anteil >= MAX_FORTSETZEN_ANTEIL -> 0L to true
        anteil < MIN_FORTSETZEN_ANTEIL -> 0L to false
        else -> positionMs to false
    }
}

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

/** Downloads sorted for the list: series by name, then season and episode; movies by title. */
fun fuerListe(alle: Collection<HandyDownload>): Pair<List<List<HandyDownload>>, List<HandyDownload>> {
    val (folgen, filme) = alle.partition { it.serienId != null }
    val serien =
        folgen
            .groupBy { it.serienId }
            .values
            .map { liste -> liste.sortedWith(compareBy({ it.staffelNummer ?: Int.MAX_VALUE }, { it.folgenNummer ?: Int.MAX_VALUE }, { it.titel })) }
            .sortedBy { it.first().serienName?.lowercase() ?: "" }
    return serien to filme.sortedBy { it.titel.lowercase() }
}

/**
 * Times of the Jellyfin SDK (`DateTime` = `LocalDateTime`) are local times in the phone's time zone:
 * the SDK converts them from and to the server's UTC with `ZoneId.systemDefault()`. These two turn
 * them into epoch milliseconds and back with the same zone.
 */
fun sdkZeitInMs(
    zeit: LocalDateTime,
    zone: ZoneId = ZoneId.systemDefault(),
): Long = zeit.atZone(zone).toInstant().toEpochMilli()

fun msInSdkZeit(
    ms: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zone)
