package com.github.damontecres.wholphin.ui.handy

// chillfin: own file for the phone UI (phase 2), not from Wholphin.
// Download for offline (step 2.7): where downloads are kept and how they are started.
// The list is a JSON file in the app's internal storage (not Wholphin's Room database, so merging
// new Wholphin versions needs no migrations); videos, images and subtitles are in the app's own
// external storage (getExternalFilesDir), which Android removes on uninstall.

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.StatFs
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.github.damontecres.wholphin.data.JellyfinServerDao
import com.github.damontecres.wholphin.services.KeyValueService
import com.github.damontecres.wholphin.services.hilt.IoCoroutineScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.ApiClient
import timber.log.Timber
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Downloads of the phone: list, files, queue. One instance for the app, shared by UI and workers. */
@Singleton
class HandyDownloads
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val workManager: WorkManager,
        private val keyValueService: KeyValueService,
        private val serverDao: JellyfinServerDao,
        private val jellyfin: Jellyfin,
        @param:IoCoroutineScope private val scope: CoroutineScope,
    ) {
        private val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = false
            }
        private val mutex = Mutex()
        private val listenDatei = File(context.filesDir, "chillfin/downloads.json")
        private val _alle = MutableStateFlow<Map<UUID, HandyDownload>>(laden())

        /** All downloads by item id. */
        val alle: StateFlow<Map<UUID, HandyDownload>> = _alle.asStateFlow()

        /** Folder with all downloaded files (app's own storage, removed on uninstall). */
        val wurzel: File
            get() = context.getExternalFilesDir("downloads") ?: File(context.filesDir, "downloads")

        /** "Download over mobile data" (phone settings page). Off by default: only on Wi-Fi. */
        val mobilErlaubt: Flow<Boolean> = keyValueService.get(SCHLUESSEL_MOBIL, false)

        private fun laden(): Map<UUID, HandyDownload> =
            try {
                if (!listenDatei.exists()) {
                    emptyMap()
                } else {
                    json
                        .decodeFromString<List<HandyDownload>>(listenDatei.readText())
                        // A download that was running when the app was killed goes back into the queue.
                        .map { if (it.zustand == DownloadZustand.LAEUFT) it.mit(DownloadEreignis.Unterbrochen) else it }
                        .associateBy { it.itemId }
                }
            } catch (ex: Exception) {
                Timber.e(ex, "chillfin: download list not readable, starting empty")
                emptyMap()
            }

        /** Writes the list (atomically: temporary file, then rename). Called under [mutex]. */
        private fun schreiben(liste: Map<UUID, HandyDownload>) {
            try {
                listenDatei.parentFile?.mkdirs()
                val tmp = File(listenDatei.parentFile, listenDatei.name + ".tmp")
                tmp.writeText(json.encodeToString(liste.values.toList()))
                if (!tmp.renameTo(listenDatei)) {
                    listenDatei.delete()
                    tmp.renameTo(listenDatei)
                }
            } catch (ex: Exception) {
                Timber.e(ex, "chillfin: download list not written")
            }
        }

        fun eintrag(itemId: UUID): HandyDownload? = _alle.value[itemId]

        /** true if the item is downloaded completely and can be played offline. */
        fun fertig(itemId: UUID): Boolean = _alle.value[itemId]?.zustand == DownloadZustand.FERTIG

        /**
         * Changes one download. [sichern] = false only updates memory (progress many times a second);
         * the file is written with the next change that is saved.
         */
        suspend fun aendern(
            itemId: UUID,
            sichern: Boolean = true,
            aenderung: (HandyDownload) -> HandyDownload,
        ): HandyDownload? =
            mutex.withLock {
                val alt = _alle.value[itemId] ?: return@withLock null
                val neu = aenderung(alt)
                val liste = _alle.value + (itemId to neu)
                _alle.value = liste
                if (sichern) schreiben(liste)
                neu
            }

        /** Puts a new download into the queue (or replaces a failed one) and starts the worker. */
        suspend fun hinzufuegen(download: HandyDownload) {
            mutex.withLock {
                val liste = _alle.value + (download.itemId to download)
                _alle.value = liste
                schreiben(liste)
            }
            ordner(download.itemId).mkdirs()
            anstossen(ExistingWorkPolicy.APPEND_OR_REPLACE)
        }

        /** Removes a download with all its files. A running download notices this and stops. */
        suspend fun loeschen(itemId: UUID) {
            mutex.withLock {
                val liste = _alle.value - itemId
                _alle.value = liste
                schreiben(liste)
            }
            ordner(itemId).deleteRecursively()
        }

        suspend fun wiederholen(itemId: UUID) {
            aendern(itemId) { it.mit(DownloadEreignis.Wiederholen) }
            anstossen(ExistingWorkPolicy.APPEND_OR_REPLACE)
        }

        /**
         * Stores the position of offline playback (already judged by [fortschrittBewerten]) and,
         * if it changed, marks it for the server. Runs in its own scope so it also works while the
         * player is being closed. [senden] starts the sync (on pause, stop and end, not every few seconds).
         */
        fun fortschrittMerken(
            itemId: UUID,
            positionMs: Long,
            gesehen: Boolean,
            senden: Boolean,
        ) {
            scope.launch {
                val neu =
                    aendern(itemId) {
                        if (it.positionMs == positionMs && it.gesehen == gesehen) {
                            it
                        } else {
                            it.copy(positionMs = positionMs, gesehen = gesehen, fortschrittAm = System.currentTimeMillis(), syncOffen = true)
                        }
                    }
                if (senden && neu?.syncOffen == true) syncAnstossen()
            }
        }

        suspend fun mobilErlauben(erlaubt: Boolean) {
            keyValueService.save(SCHLUESSEL_MOBIL, erlaubt)
            // The network rule of a queued worker cannot be changed; start it again with the new one.
            if (_alle.value.values.any { it.zustand == DownloadZustand.WARTET || it.zustand == DownloadZustand.LAEUFT }) {
                anstossen(ExistingWorkPolicy.REPLACE)
            }
        }

        fun ordner(itemId: UUID): File = File(wurzel, itemId.toString())

        fun datei(
            itemId: UUID,
            name: String,
        ): File = File(ordner(itemId), name)

        /** Next download in the queue, oldest first. */
        fun naechster(): HandyDownload? =
            _alle.value.values
                .filter { it.zustand == DownloadZustand.WARTET }
                .minByOrNull { it.erstelltAm }

        /** Free space where the downloads are stored. */
        fun freiBytes(): Long =
            try {
                wurzel.mkdirs()
                StatFs(wurzel.path).availableBytes
            } catch (ex: Exception) {
                Timber.w(ex, "chillfin: free space unknown")
                Long.MAX_VALUE
            }

        /** Space used by all downloads (files on disk). */
        fun belegtBytes(): Long = wurzel.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

        /**
         * Starts the download worker. [politik] APPEND_OR_REPLACE when something was added (a running
         * worker finishes first, the next one picks up the rest), KEEP at app start, REPLACE when the
         * network rule changed.
         */
        fun anstossen(politik: ExistingWorkPolicy) {
            scope.launch {
                val mobil = mobilErlaubt.first()
                val anfrage =
                    OneTimeWorkRequestBuilder<HandyDownloadWorker>()
                        .setConstraints(
                            Constraints
                                .Builder()
                                .setRequiredNetworkType(if (mobil) NetworkType.CONNECTED else NetworkType.UNMETERED)
                                .build(),
                        ).setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                        .addTag(ARBEIT_DOWNLOAD)
                        .build()
                workManager.enqueueUniqueWork(ARBEIT_DOWNLOAD, politik, anfrage)
                Timber.i("chillfin: download worker queued (%s, mobile data %s)", politik, mobil)
            }
        }

        /** Sends offline progress to the server as soon as a network is there. */
        fun syncAnstossen() {
            val anfrage =
                OneTimeWorkRequestBuilder<HandySyncWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                    .build()
            workManager.enqueueUniqueWork(ARBEIT_SYNC, ExistingWorkPolicy.REPLACE, anfrage)
        }

        /** At the start of the phone UI: continue queued downloads and sync progress. */
        fun beimStart() {
            if (_alle.value.values.any { it.zustand == DownloadZustand.WARTET }) anstossen(ExistingWorkPolicy.KEEP)
            if (_alle.value.isNotEmpty()) syncAnstossen()
        }

        /**
         * An API client for the server and user of a download, independent of who is signed in right
         * now. Address and access token come from Wholphin's server list (read only).
         */
        fun apiFuer(
            serverId: UUID,
            userId: UUID,
        ): Pair<ApiClient, String>? {
            val server = serverDao.getServer(serverId) ?: return null
            val token = server.users.firstOrNull { it.id == userId }?.accessToken ?: return null
            return jellyfin.createApi(baseUrl = server.server.url, accessToken = token) to token
        }

        companion object {
            const val ARBEIT_DOWNLOAD = "chillfin-downloads"
            const val ARBEIT_SYNC = "chillfin-download-sync"
            private const val SCHLUESSEL_MOBIL = "chillfin_handy_download_mobile"
        }
    }

/** true if Android reports a network with internet at all (false e.g. in airplane mode). */
fun netzVorhanden(context: Context): Boolean =
    try {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    } catch (ex: Exception) {
        Timber.w(ex, "chillfin: could not read the network")
        true
    }
