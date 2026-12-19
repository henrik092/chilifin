package com.github.damontecres.wholphin.ui.handy

// chillfin: own file for the phone UI (phase 2), not from Wholphin.
// Download for offline (step 2.7): the background work. HandyDownloadWorker loads the queued
// downloads one after another (WorkManager foreground work with a progress notification, so it
// keeps running when the app is left); HandySyncWorker sends progress watched offline to the
// server once it is reachable. URLs and item data come from the Jellyfin SDK; only the raw bytes
// of the video, the subtitles and the images are fetched with the app's OkHttp client.

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.services.hilt.StandardOkHttpClient
import com.github.damontecres.wholphin.ui.chili.uiResources
import com.github.damontecres.wholphin.ui.chili.uiString
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.imageApi
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.api.client.extensions.subtitleApi
import org.jellyfin.sdk.api.client.extensions.timeSyncApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.client.extensions.videosApi
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStreamType
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Error keys stored in [HandyDownload.fehler]; the UI turns them into text. */
object DownloadFehler {
    const val KEIN_PLATZ = "no_space"
    const val ABGEMELDET = "signed_out"
    const val NICHT_ERLAUBT = "not_allowed"
    const val NETZ = "network"
    const val HTTP = "http_"
    const val UNBEKANNT = "unknown"

    /** The server's conversion ended before the end of the title ("smaller"). */
    const val UNVOLLSTAENDIG = "incomplete"

    /** A "smaller" download was stopped too often ([MAX_ABBRUECHE_KLEINER]). */
    const val ABGEBROCHEN = "interrupted"

    /** The selected media version is no longer available on the server. */
    const val VERSION_NICHT_VERFUEGBAR = "version_unavailable"
}

/** The download was deleted while it was running. */
private class Entfernt : Exception()

/** The converted file is shorter than the title: counts like a network error (try again). */
private class Unvollstaendig(
    text: String,
) : IOException(text)

/** The part file does not fit the server's file any more: load from the start. */
private class NeuStarten(
    text: String,
) : Exception(text)

private class HttpFehler(
    val code: Int,
) : IOException("HTTP $code")

@HiltWorker
class HandyDownloadWorker
    @AssistedInject
    constructor(
        @Assisted private val context: Context,
        @Assisted params: WorkerParameters,
        private val downloads: HandyDownloads,
        @StandardOkHttpClient okHttpClient: OkHttpClient,
        private val clientInfo: ClientInfo,
        private val deviceInfo: DeviceInfo,
    ) : CoroutineWorker(context, params) {
        // Converting on the server can take a moment before the first bytes arrive.
        private val client =
            okHttpClient
                .newBuilder()
                .readTimeout(90, TimeUnit.SECONDS)
                .build()

        private data class DownloadNotification(
            val title: String,
            val remaining: String?,
            val percent: Int?,
        )

        private var shown: DownloadNotification? = null

        override suspend fun doWork(): Result =
            // A replaced worker may still be putting its download back into the queue; wait for it.
            downloads.arbeitsSperre.withLock {
                kanalAnlegen(context)
                vordergrund(null)
                downloads.laufendeZuruecksetzen()
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val naechster = downloads.naechster() ?: break
                    if (!einen(naechster)) {
                        // Network error: WorkManager tries again later (with backoff)
                        return@withLock Result.retry()
                    }
                }
                Result.success()
            }

        /** Starts the foreground service with the notification. May be refused in the background. */
        private suspend fun vordergrund(
            d: HandyDownload?,
            progressOnly: Boolean = false,
        ) {
            try {
                val rest = downloads.alle.value.values.count { it.zustand == DownloadZustand.WARTET }
                val notification =
                    DownloadNotification(
                        d?.let { anzeigeTitel(it) } ?: context.uiString(R.string.handy_download_notification_title),
                        if (rest > 0) context.uiResources.getQuantityString(R.plurals.handy_download_more_queued, rest, rest) else null,
                        d?.anteil()?.let { (it * 100).toInt() },
                    )
                // Always start each title, and retry a refused update on the next sample.
                if (progressOnly && notification == shown) return
                setForeground(foregroundInfo(notification))
                shown = notification
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                // Android 12+ refuses a foreground service started from the background. The work
                // still runs (WorkManager's normal time limit); a stopped original resumes later.
                shown = null
                Timber.w(ex, "chillfin: download notification not shown")
            }
        }

        private fun foregroundInfo(state: DownloadNotification): ForegroundInfo {
            val builder =
                NotificationCompat
                    .Builder(context, KANAL)
                    .setSmallIcon(android.R.drawable.stat_sys_download)
                    .setContentTitle(state.title)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setSilent(true)
                    .setProgress(100, state.percent ?: 0, state.percent == null)
                    .setContentIntent(appOeffnen(context))
            state.remaining?.let { builder.setContentText(it) }
            val notification = builder.build()
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ForegroundInfo(MELDUNG_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                ForegroundInfo(MELDUNG_ID, notification)
            }
        }

        private fun anzeigeTitel(d: HandyDownload): String =
            if (d.serienName != null && d.staffelNummer != null && d.folgenNummer != null) {
                context.uiString(R.string.handy_download_notification_episode, d.serienName, d.staffelNummer, d.folgenNummer)
            } else {
                d.titel
            }

        /**
         * Loads one download completely. Returns false on a network error (the worker then retries
         * later); true otherwise, also when this download failed for good or was deleted.
         */
        private suspend fun einen(start: HandyDownload): Boolean {
            val id = start.itemId
            var d = downloads.aendern(start) { it.mit(DownloadEreignis.Gestartet) } ?: return true
            vordergrund(d)
            try {
                val (api, token) =
                    withContext(Dispatchers.IO) { downloads.apiFuer(d.serverId, d.userId) }
                        ?: throw ZustandFehler(DownloadFehler.ABGEMELDET)
                val item = api.userLibraryApi.getItem(itemId = id, userId = d.userId).content
                val requestedSource = d.mediaSourceId?.trim()?.takeIf { it.isNotEmpty() }
                val quelle = downloadQuelle(item, requestedSource)
                if (d.art == DownloadArt.ORIGINAL && item.canDownload == false) throw ZustandFehler(DownloadFehler.NICHT_ERLAUBT)
                if (requestedSource != null && quelle == null) throw ZustandFehler(DownloadFehler.VERSION_NICHT_VERFUEGBAR)
                val originalId =
                    if (d.art == DownloadArt.ORIGINAL) {
                        originalDownloadId(item, quelle, requestedSource)
                            ?: throw ZustandFehler(DownloadFehler.VERSION_NICHT_VERFUEGBAR)
                    } else {
                        null
                    }
                val auth =
                    AuthorizationHeaderBuilder.buildHeader(
                        clientName = clientInfo.name,
                        clientVersion = clientInfo.version,
                        deviceId = deviceInfo.id,
                        deviceName = deviceInfo.name,
                        accessToken = token,
                    )
                downloads.ordner(d).mkdirs()
                platzPruefen()

                // Images first, so the Downloads tab shows them while the video is loading.
                if (d.bild == null) {
                    d = bilderLaden(api, auth, item, d)
                }
                // Subtitles (small) before the video
                val untertitel = quelle?.let { untertitelLaden(api, auth, item, it, d) } ?: emptyList()
                // Track facts of this version, so offline playback chooses tracks as streaming does.
                val spurInfo = quelle?.let { OfflineSpurWahl.info(it, d.art, d.tonSpur) }
                d = downloads.aendern(d) { it.copy(untertitel = untertitel, spurInfo = spurInfo) } ?: throw Entfernt()

                val name =
                    if (d.art == DownloadArt.ORIGINAL) "video." + dateiEndung(quelle?.container) else "video.$KLEINER_CONTAINER"
                val sitzung = UUID.randomUUID().toString().replace("-", "")
                val url =
                    if (d.art == DownloadArt.ORIGINAL) {
                        api.libraryApi.getDownloadUrl(originalId!!)
                    } else {
                        Timber.i("chillfin: download %s: converting, play session %s", id, sitzung)
                        api.videosApi.getVideoStreamByContainerUrl(
                            itemId = id,
                            container = KLEINER_CONTAINER,
                            static = false,
                            mediaSourceId = quelle?.id ?: requestedSource,
                            // Own device id for the conversion, so starting playback on this phone
                            // (same device) does not end the server's conversion job of the download.
                            deviceId = deviceInfo.id + "-download",
                            playSessionId = sitzung,
                            videoCodec = "h264",
                            audioCodec = "aac",
                            videoBitRate = KLEINER_VIDEO_BITRATE,
                            audioBitRate = KLEINER_AUDIO_BITRATE,
                            audioChannels = 2,
                            maxWidth = KLEINER_MAX_BREITE,
                            maxHeight = KLEINER_MAX_HOEHE,
                            audioStreamIndex = gueltigeTonSpur(quelle, d.tonSpur),
                        )
                    }
                val teil = downloads.datei(d, "$name.part")
                val gesamt =
                    try {
                        videoLaden(url, auth, teil, d)
                    } catch (ex: NeuStarten) {
                        Timber.w("chillfin: download %s: %s, loading from the start", id, ex.message)
                        withContext(Dispatchers.IO) { teil.delete() }
                        videoLaden(url, auth, teil, d.copy(gesamtBytes = null, stand = null))
                    }
                if (d.art == DownloadArt.KLEINER) {
                    // The server ends the converted stream normally also when its conversion
                    // stopped early; only the file's own duration shows that.
                    val dauer = withContext(Dispatchers.IO) { tsDauer(teil) }
                    val laufzeitMs = downloadLaufzeitMs(item, quelle) ?: d.laufzeitMs
                    Timber.i("chillfin: download %s: converted file %s ms, runtime %s ms", id, dauer, laufzeitMs)
                    if (!kleinerVollstaendig(dauer, laufzeitMs)) {
                        throw Unvollstaendig("converted file has $dauer of $laufzeitMs ms")
                    }
                }
                val ziel = downloads.datei(d, name)
                if (!teil.renameTo(ziel)) throw IOException("rename failed")
                downloads.aendern(d) {
                    it
                        .copy(datei = name, geladenBytes = ziel.length(), gesamtBytes = gesamt ?: ziel.length())
                        .mit(DownloadEreignis.Fertig)
                } ?: throw Entfernt()
                Timber.i("chillfin: download %s done (%s, %d bytes)", id, d.art, ziel.length())
                // Take over the server's position now, so offline playback right after the
                // download starts where the user stopped, not only after the next app start.
                downloads.syncAnstossen()
                return true
            } catch (ex: Entfernt) {
                Timber.i("chillfin: download %s deleted while running", id)
                withContext(NonCancellable + Dispatchers.IO) { downloads.ordner(d).deleteRecursively() }
                return true
            } catch (ex: CancellationException) {
                // Stopped by WorkManager (network gone, setting changed): back into the queue.
                withContext(NonCancellable) { unterbrochen(d) }
                throw ex
            } catch (ex: ZustandFehler) {
                Timber.w("chillfin: download %s failed: %s", id, ex.schluessel)
                downloads.aendern(d) { it.mit(DownloadEreignis.Fehler(ex.schluessel)) }
                // A converted part cannot be continued; it would only take the space that is missing.
                if (d.art == DownloadArt.KLEINER) withContext(NonCancellable) { kleinerVerwerfen(d) }
                return true
            } catch (ex: HttpFehler) {
                Timber.w("chillfin: download %s: server answered %d", id, ex.code)
                downloads.aendern(d) { it.mit(DownloadEreignis.Fehler(DownloadFehler.HTTP + ex.code)) }
                return true
            } catch (ex: InvalidStatusException) {
                Timber.w("chillfin: download %s: server answered %d", id, ex.status)
                downloads.aendern(d) {
                    it.mit(DownloadEreignis.Fehler(if (ex.status == 401) DownloadFehler.ABGEMELDET else DownloadFehler.HTTP + ex.status))
                }
                return true
            } catch (ex: Exception) {
                if (keinPlatz(ex)) {
                    Timber.w(ex, "chillfin: download %s: storage full", id)
                    downloads.aendern(d) { it.mit(DownloadEreignis.Fehler(DownloadFehler.KEIN_PLATZ)) }
                    if (d.art == DownloadArt.KLEINER) withContext(NonCancellable) { kleinerVerwerfen(d) }
                    return true
                }
                if (!currentCoroutineContext().isActive) {
                    // The cancelled call ends with an IOException: this is a stop, not a network error.
                    withContext(NonCancellable) { unterbrochen(d) }
                    throw CancellationException("stopped").apply { initCause(ex) }
                }
                if (ex is IOException || ex is ApiClientException) {
                    val nachher =
                        downloads.aendern(d) {
                            val versuche = it.versuche + 1
                            if (versuche >= MAX_VERSUCHE) {
                                val schluessel = if (ex is Unvollstaendig) DownloadFehler.UNVOLLSTAENDIG else DownloadFehler.NETZ
                                it.copy(versuche = versuche).mit(DownloadEreignis.Fehler(schluessel))
                            } else {
                                it.copy(versuche = versuche).mit(DownloadEreignis.Unterbrochen)
                            }
                        }
                    Timber.w(ex, "chillfin: download %s: network error (attempt %d)", id, nachher?.versuche)
                    if (d.art == DownloadArt.KLEINER) withContext(NonCancellable) { kleinerVerwerfen(d) }
                    return nachher?.zustand != DownloadZustand.WARTET
                }
                Timber.e(ex, "chillfin: download %s failed", id)
                downloads.aendern(d) { it.mit(DownloadEreignis.Fehler(DownloadFehler.UNBEKANNT)) }
                return true
            }
        }

        /**
         * Back into the queue. A converted file cannot be continued, so it starts again from zero;
         * after [MAX_ABBRUECHE_KLEINER] interruptions in a row it fails instead of making the server
         * convert it again and again (e.g. when Android keeps stopping the work in the background).
         */
        private suspend fun unterbrochen(original: HandyDownload) {
            val d =
                downloads.aendern(original) { alt ->
                    if (alt.art == DownloadArt.KLEINER && alt.zustand == DownloadZustand.LAEUFT) {
                        val abbrueche = alt.abbrueche + 1
                        if (abbrueche >= MAX_ABBRUECHE_KLEINER) {
                            alt.copy(abbrueche = abbrueche).mit(DownloadEreignis.Fehler(DownloadFehler.ABGEBROCHEN))
                        } else {
                            alt.copy(abbrueche = abbrueche).mit(DownloadEreignis.Unterbrochen)
                        }
                    } else {
                        alt.mit(DownloadEreignis.Unterbrochen)
                    }
                }
            if (d?.art == DownloadArt.KLEINER) kleinerVerwerfen(d)
        }

        /** Stops with "not enough space" before the phone's storage is full. */
        private fun platzPruefen() {
            if (downloads.freiBytes() < PLATZ_MINDESTENS) throw ZustandFehler(DownloadFehler.KEIN_PLATZ)
        }

        /** Duration of a converted MPEG-TS file from its first and last 2 MB; null if not readable. */
        private fun tsDauer(datei: File): Long? =
            try {
                RandomAccessFile(datei, "r").use { f ->
                    val laenge = f.length()
                    val stueck = minOf(laenge, 2L * 1024 * 1024).toInt()
                    val anfang = ByteArray(stueck).also { f.readFully(it) }
                    f.seek(laenge - stueck)
                    val ende = ByteArray(stueck).also { f.readFully(it) }
                    tsDauerMs(anfang, ende)
                }
            } catch (ex: IOException) {
                Timber.w(ex, "chillfin: duration of %s not readable", datei)
                null
            }

        private suspend fun kleinerVerwerfen(d: HandyDownload) {
            withContext(Dispatchers.IO) { downloads.datei(d, "video.$KLEINER_CONTAINER.part").delete() }
            downloads.aendern(d) { it.copy(geladenBytes = 0, gesamtBytes = null) }
        }

        /**
         * Loads [url] into [teil]. Continues an existing part with an HTTP Range request (the server
         * supports it for the original file); if the server answers with the whole file instead,
         * starts again. Returns the total size if the server reported it.
         */
        private suspend fun videoLaden(
            url: String,
            auth: String,
            teil: File,
            d: HandyDownload,
        ): Long? =
            withContext(Dispatchers.IO) {
                val id = d.itemId
                val vorhanden = if (d.art == DownloadArt.ORIGINAL && teil.exists()) teil.length() else 0L
                if (vorhanden == 0L) teil.delete()
                val anfrage =
                    Request
                        .Builder()
                        .url(url)
                        .header("Authorization", auth)
                        .apply {
                            if (vorhanden > 0) {
                                header("Range", "bytes=$vorhanden-")
                                // The server answers with the whole file (200) if it changed meanwhile
                                d.stand?.let { header("If-Range", it) }
                            }
                        }
                        .build()
                val call = client.newCall(anfrage)
                // A blocking read does not react to cancellation; cancelling the call does. The
                // watcher is a child of this block, so it is cancelled as soon as the work is.
                val abbruch =
                    launch(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            awaitCancellation()
                        } finally {
                            call.cancel()
                        }
                    }
                try {
                    call.execute().use { antwort ->
                        if (antwort.code == 416 && vorhanden > 0) {
                            // Nothing after the part: it is complete if it has the whole size
                            // (e.g. the app was killed between the last byte and the rename).
                            val gesamt = contentRangeGesamt(antwort.header("Content-Range")) ?: d.gesamtBytes
                            if (gesamt == vorhanden) return@use gesamt
                            throw NeuStarten("range not satisfiable ($vorhanden of $gesamt)")
                        }
                        if (!antwort.isSuccessful) throw HttpFehler(antwort.code)
                        val fortsetzen = vorhanden > 0 && antwort.code == 206
                        val start = if (fortsetzen) vorhanden else 0L
                        val laenge = antwort.body.contentLength()
                        val gesamt =
                            if (fortsetzen) {
                                val bereich = antwort.header("Content-Range")
                                val gesamt = contentRangeGesamt(bereich)
                                // The part must belong to the same file: same total size, and the
                                // server continues exactly at its end. Otherwise load from the start.
                                if (d.gesamtBytes != null && gesamt != d.gesamtBytes) {
                                    throw NeuStarten("file on the server changed ($gesamt instead of ${d.gesamtBytes} bytes)")
                                }
                                if (bereich?.substringAfter("bytes ", "")?.substringBefore('-')?.trim()?.toLongOrNull() != vorhanden) {
                                    throw NeuStarten("server continues elsewhere ($bereich)")
                                }
                                gesamt
                            } else {
                                laenge.takeIf { it > 0 }
                            }
                        Timber.i(
                            "chillfin: download %s: HTTP %d, from %d, total %s",
                            id,
                            antwort.code,
                            start,
                            gesamt,
                        )
                        // Saved at once: a resume later compares the server's size with this one.
                        val stand = antwort.header("ETag") ?: antwort.header("Last-Modified")
                        // Truncate a replaced file before saving its new validator. After a crash,
                        // old bytes must never be resumed with the validator of the new file.
                        val geladen =
                            FileOutputStream(teil, fortsetzen).use { aus ->
                                downloads.aendern(d) { it.copy(geladenBytes = start, gesamtBytes = gesamt, stand = stand) } ?: throw Entfernt()
                                antwort.body.byteStream().use { ein ->
                                    copyDownload(
                                        input = ein,
                                        output = aus,
                                        start = start,
                                        elapsedMs = SystemClock::elapsedRealtime,
                                        beforeRead = {
                                            currentCoroutineContext().ensureActive()
                                            if (downloads.eintrag(id) == null) throw Entfernt()
                                        },
                                        checkSpace = ::platzPruefen,
                                    ) { bytes, sichern ->
                                        val neu = downloads.aendern(d, sichern = sichern) { it.copy(geladenBytes = bytes) } ?: throw Entfernt()
                                        vordergrund(neu, progressOnly = true)
                                    }
                                }
                            }
                        if (gesamt != null && geladen < gesamt) throw IOException("incomplete: $geladen of $gesamt")
                        gesamt
                    }
                } finally {
                    abbruch.cancel()
                    // A connection can drop between two UI samples. The next state change
                    // persists the actual resumable size together with the retry status.
                    if (d.art == DownloadArt.ORIGINAL) {
                        val bytes = teil.length()
                        withContext(NonCancellable) {
                            downloads.aendern(d, sichern = false) { it.copy(geladenBytes = bytes) }
                        }
                    }
                }
            }

        /** Episode image (or movie poster) and series poster. Missing images are not an error. */
        private suspend fun bilderLaden(
            api: ApiClient,
            auth: String,
            item: BaseItemDto,
            d: HandyDownload,
        ): HandyDownload {
            val bild =
                bildLaden(
                    api.imageApi.getItemImageUrl(itemId = item.id, imageType = ImageType.PRIMARY, fillWidth = 640, quality = 90),
                    auth,
                    downloads.datei(d, "bild.jpg"),
                )
            val poster =
                item.seriesId?.let { serie ->
                    bildLaden(
                        api.imageApi.getItemImageUrl(itemId = serie, imageType = ImageType.PRIMARY, fillWidth = 300, quality = 90),
                        auth,
                        downloads.datei(d, "poster.jpg"),
                    )
                }
            return downloads.aendern(d) {
                it.copy(bild = bild?.let { "bild.jpg" }, poster = poster?.let { "poster.jpg" })
            } ?: throw Entfernt()
        }

        private suspend fun bildLaden(
            url: String,
            auth: String,
            ziel: File,
        ): File? =
            try {
                kleineDateiLaden(url, auth, ziel)
                ziel
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.w(ex, "chillfin: image not loaded")
                null
            }

        /**
         * Subtitles stored as own files (see [untertitelFormat]): for the original only external
         * ones, for "smaller" all text subtitles (the converted file carries none). A missing
         * subtitle is not an error.
         */
        private suspend fun untertitelLaden(
            api: ApiClient,
            auth: String,
            item: BaseItemDto,
            quelle: MediaSourceInfo,
            d: HandyDownload,
        ): List<OfflineUntertitel> {
            val quellId = quelle.id ?: return emptyList()
            return quelle.mediaStreams
                .orEmpty()
                .filter { it.type == MediaStreamType.SUBTITLE }
                .mapNotNull { spur ->
                    val format =
                        untertitelFormat(spur.codec, d.art, spur.isExternal, spur.isTextSubtitleStream) ?: return@mapNotNull null
                    val name = "untertitel-${spur.index}.$format"
                    try {
                        kleineDateiLaden(
                            api.subtitleApi.getSubtitleUrl(
                                routeItemId = item.id,
                                routeMediaSourceId = quellId,
                                routeIndex = spur.index,
                                routeFormat = format,
                            ),
                            auth,
                            downloads.datei(d, name),
                        )
                        OfflineUntertitel(
                            datei = name,
                            mimeTyp = untertitelMimeTyp(format),
                            sprache = spur.language,
                            titel = spur.displayTitle ?: spur.title,
                            standard = spur.isDefault,
                            erzwungen = spur.isForced,
                            index = spur.index,
                            extern = spur.isExternal,
                        )
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        Timber.w(ex, "chillfin: subtitle %d of %s not loaded", spur.index, item.id)
                        null
                    }
                }
        }

        private suspend fun kleineDateiLaden(
            url: String,
            auth: String,
            ziel: File,
        ) = withContext(Dispatchers.IO) {
            val anfrage =
                Request
                    .Builder()
                    .url(url)
                    .header("Authorization", auth)
                    .build()
            client.newCall(anfrage).execute().use { antwort ->
                if (!antwort.isSuccessful) throw HttpFehler(antwort.code)
                val tmp = File(ziel.parentFile, ziel.name + ".tmp")
                tmp.outputStream().use { aus -> antwort.body.byteStream().use { it.copyTo(aus) } }
                if (!tmp.renameTo(ziel)) throw IOException("rename failed")
            }
        }

        private fun keinPlatz(ex: Throwable): Boolean {
            var e: Throwable? = ex
            while (e != null) {
                val text = e.message ?: ""
                if ("ENOSPC" in text || "No space left" in text) return true
                e = e.cause
            }
            return false
        }

        private class ZustandFehler(
            val schluessel: String,
        ) : Exception(schluessel)

        companion object {
            private const val KANAL = "chilifin_downloads"
            private const val MELDUNG_ID = 0x0C411F

            fun kanalAnlegen(context: Context) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
                val manager = context.getSystemService(NotificationManager::class.java) ?: return
                if (manager.getNotificationChannel(KANAL) != null) return
                manager.createNotificationChannel(
                    NotificationChannel(
                        KANAL,
                        context.uiString(R.string.handy_download_channel),
                        NotificationManager.IMPORTANCE_LOW,
                    ),
                )
            }

            private fun appOeffnen(context: Context): PendingIntent? =
                context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                    PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                }
        }
    }

/**
 * Sends positions and "watched" from offline playback to the server, and takes over newer server
 * positions for downloaded items (rule: [syncEntscheidung]). Runs when a network is there; if the
 * server cannot be reached, WorkManager tries again later.
 */
@HiltWorker
class HandySyncWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val downloads: HandyDownloads,
    ) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            var nochmal = false
            // Retry a refresh across brief network changes, then wait for the next app start.
            // Unsent local progress still gets the full WorkManager backoff.
            val retryRefresh = runAttemptCount < 3
            val apis = mutableMapOf<Pair<UUID, UUID>, ApiClient?>()
            val clocks = mutableMapOf<UUID, ServerClock?>()
            // Also remainders of deleted downloads whose progress is still to be sent
            for (d in downloads.zumAbgleich()) {
                try {
                    val api =
                        apis.getOrPut(d.serverId to d.userId) {
                            withContext(Dispatchers.IO) { downloads.apiFuer(d.serverId, d.userId) }?.first
                        } ?: continue
                    if (d.syncOffen && d.offlineClock != null && !clocks.containsKey(d.serverId)) {
                        clocks[d.serverId] = serverClock(api)
                    }
                    einen(api, d, d.syncTime(clocks[d.serverId]))
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: InvalidStatusException) {
                    // e.g. the item was removed on the server or the user signed out: nothing to send
                    Timber.w("chillfin: progress of %s not synced, server answered %d", d.itemId, ex.status)
                    // A temporary error also delays fresh server positions for clean downloads.
                    if (ex.status in 500..599 || ex.status == 408 || ex.status == 429) {
                        nochmal = nochmal || d.syncOffen || retryRefresh
                    }
                    if (d.rest && ex.status == 404) downloads.restVerwerfen(d)
                } catch (ex: Exception) {
                    Timber.w(ex, "chillfin: progress of %s not synced, trying later", d.itemId)
                    nochmal = nochmal || d.syncOffen || retryRefresh
                }
            }
            return if (nochmal) Result.retry() else Result.success()
        }

        private suspend fun serverClock(api: ApiClient): ServerClock? {
            val before = downloads.offlineClock() ?: return null
            return try {
                val time = withTimeoutOrNull(5_000) { api.timeSyncApi.getUtcTime().content } ?: return null
                val after = downloads.offlineClock() ?: return null
                val elapsed = after.elapsedMs - before.elapsedMs
                if (elapsed !in 0..5_000L || before.boot != after.boot) return null
                // The SDK exposes local time without an offset. During the repeated hour
                // at the end of daylight saving time the sample could be an hour off.
                if (ZoneId.systemDefault().rules.getValidOffsets(time.responseTransmissionTime).size != 1) return null
                // Estimate the response's transit time. A slow or unavailable clock must not
                // block progress sync on older servers.
                ServerClock(after, time.serverTimeMs() + elapsed / 2)
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.w("Jellyfin time unavailable (%s), using the saved timestamp", ex.javaClass.simpleName)
                null
            }
        }

        // A replacement worker may start just after Jellyfin accepts the write. Freeze its
        // timestamp before sending so a second time sample cannot make our own write look newer.
        private suspend fun pendingWrite(
            download: HandyDownload,
            localTime: Long,
        ): HandyDownload? {
            var pending: HandyDownload? = null
            downloads.nachAbgleich(download) {
                if (it.sameProgressAs(download)) {
                    it.copy(fortschrittAm = localTime, offlineClock = null).also { saved -> pending = saved }
                } else {
                    it
                }
            }
            return pending
        }

        private suspend fun einen(
            api: ApiClient,
            d: HandyDownload,
            localTime: Long,
        ) {
            val daten = api.itemsApi.getItemUserData(itemId = d.itemId, userId = d.userId).content
            val serverAm = daten.lastPlayedMs()
            when (syncEntscheidung(localTime, d.syncOffen, serverAm)) {
                SyncEntscheidung.SENDEN -> {
                    val pending = pendingWrite(d, localTime) ?: return
                    if (d.gesehen) {
                        // This query parameter uses the current zone, unlike the SDK's cached DTO serializers.
                        val zeit = msInSdkZeit(localTime)
                        api.playStateApi.markPlayedItem(itemId = d.itemId, userId = d.userId, datePlayed = zeit)
                    } else {
                        // "played" stays as it is on the server (re-watching does not unmark it)
                        api.itemsApi.updateItemUserData(
                            itemId = d.itemId,
                            userId = d.userId,
                            data = offlineProgressUpdate(d.positionMs * TICKS_PRO_MS, localTime),
                        )
                    }
                    Timber.i("chillfin: progress of %s sent (%d ms, watched %s)", d.itemId, d.positionMs, d.gesehen)
                    // A change made meanwhile stays open for the next run. A remainder is done now.
                    downloads.nachAbgleich(pending) {
                        if (it.sameProgressAs(pending)) it.copy(syncOffen = false) else it
                    }
                }

                SyncEntscheidung.SERVER_UEBERNEHMEN -> {
                    Timber.i("chillfin: newer progress of %s taken over from the server", d.itemId)
                    downloads.nachAbgleich(d) {
                        if (it.sameProgressAs(d)) {
                            it.copy(
                                positionMs = daten.playbackPositionTicks / TICKS_PRO_MS,
                                // Jellyfin keeps "played" while a watched item is being rewatched.
                                gesehen = daten.played && daten.playbackPositionTicks == 0L,
                                fortschrittAm = serverAm ?: it.fortschrittAm,
                                syncOffen = false,
                                offlineClock = null,
                            )
                        } else {
                            it
                        }
                    }
                }

                // Both sides agree
                SyncEntscheidung.NICHTS -> {}
            }
        }

        companion object {
            const val TICKS_PRO_MS = 10_000L
        }
    }
