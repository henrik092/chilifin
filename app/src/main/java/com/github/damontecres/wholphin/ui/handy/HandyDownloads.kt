package com.github.damontecres.wholphin.ui.handy

// chillfin: own file for the phone UI (phase 2), not from Wholphin.
// Download for offline (step 2.7): where downloads are kept and how they are started.
// The list is a JSON file in the app's internal storage (not Wholphin's Room database, so merging
// new Wholphin versions needs no migrations); videos, images and subtitles are in the app's own
// external storage (getExternalFilesDir), which Android removes on uninstall.

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import androidx.core.util.AtomicFile
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.github.damontecres.wholphin.data.JellyfinServerDao
import com.github.damontecres.wholphin.services.KeyValueService
import com.github.damontecres.wholphin.services.hilt.IoCoroutineScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import timber.log.Timber
import java.io.File
import java.io.FileNotFoundException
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
        private val playbackSaves = Mutex()
        private val bootCount by lazy {
            if (Build.VERSION.SDK_INT < 24) return@lazy null
            try {
                Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1).takeIf { it >= 0 }
            } catch (_: SecurityException) {
                null
            }
        }

        internal fun offlineClock(): OfflineClock? = bootCount?.let { OfflineClock(it, SystemClock.elapsedRealtime()) }

        private val listenDatei = File(context.filesDir, "chilifin/downloads.json")

        /** Written with fsync and a rename; a write cut off by a crash leaves the old list. */
        private val atomar = AtomicFile(listenDatei)

        /** false if the list file exists but could not be read: then no folder counts as orphaned. */
        private var geladen = true
        private val _alle = MutableStateFlow<Map<UUID, HandyDownload>>(emptyMap())

        /** Remainders of deleted downloads whose progress was not sent yet ([HandyDownload.rest]). */
        private val _reste = MutableStateFlow<Map<RestSchluessel, HandyDownload>>(emptyMap())

        /** All downloads by item id (without remainders). */
        val alle: StateFlow<Map<UUID, HandyDownload>> = _alle.asStateFlow()

        /**
         * Only one download worker at a time: a worker replaced by WorkManager (REPLACE) may still be
         * cleaning up (its download back into the queue, a "smaller" part deleted) while the new one
         * starts; the new one waits for that.
         */
        val arbeitsSperre = Mutex()

        init {
            val (sichtbar, reste) = laden().partition { !it.rest }
            _alle.value = sichtbar.associateBy { it.itemId }
            _reste.value = reste.associateBy { it.restSchluessel }
            scope.launch { verwaisteEntfernen() }
        }

        /** Folder with all downloaded files (app's own storage, removed on uninstall). */
        val wurzel: File
            get() = context.getExternalFilesDir("downloads") ?: File(context.filesDir, "downloads")

        /** "Download over mobile data" (phone settings page). Off by default: only on Wi-Fi. */
        val mobilErlaubt: Flow<Boolean> = keyValueService.get(SCHLUESSEL_MOBIL, false)

        private fun laden(): List<HandyDownload> {
            // Left over by the first version of the store (temporary file + rename)
            File(listenDatei.parentFile, listenDatei.name + ".tmp").delete()
            val text =
                try {
                    atomar.readFully().decodeToString()
                } catch (ex: FileNotFoundException) {
                    return emptyList()
                } catch (ex: Exception) { // not a coroutine: file read
                    // Marked like a broken list: the next write replaces the real list, and without
                    // the mark a later start would take all old folders for orphans.
                    Timber.e(ex, "chillfin: download list not readable")
                    geladen = false
                    alsKaputtMerken()
                    return emptyList()
                }
            return try {
                json
                    .decodeFromString<List<HandyDownload>>(text)
                    // A download that was running when the app was killed goes back into the queue.
                    .map { if (it.zustand == DownloadZustand.LAEUFT) it.mit(DownloadEreignis.Unterbrochen) else it }
            } catch (ex: Exception) { // not a coroutine: JSON decoding
                // Keep the broken file for a look; the next write would otherwise overwrite it.
                Timber.e(ex, "chillfin: download list broken, kept as .bad, starting empty")
                geladen = false
                alsKaputtMerken()
                emptyList()
            }
        }

        /** Keeps the unreadable list as `.bad`; if even the copy fails, an empty `.bad` as the mark. */
        private fun alsKaputtMerken() {
            val kaputt = File(listenDatei.parentFile, listenDatei.name + ".bad")
            try {
                listenDatei.copyTo(kaputt, overwrite = true)
            } catch (ex: Exception) { // not a coroutine: file copy
                Timber.e(ex, "chillfin: broken download list not copied, leaving an empty mark")
                try {
                    kaputt.createNewFile()
                } catch (ex2: Exception) { // not a coroutine: file create
                    Timber.e(ex2, "chillfin: mark for the broken download list not written")
                }
            }
        }

        /** Writes the list with the remainders (atomically). Called under [mutex]. */
        private fun schreiben() {
            var aus: java.io.FileOutputStream? = null
            try {
                listenDatei.parentFile?.mkdirs()
                aus = atomar.startWrite()
                aus.write(json.encodeToString(_alle.value.values.toList() + _reste.value.values).encodeToByteArray())
                atomar.finishWrite(aus)
            } catch (ex: Exception) { // not a coroutine: file write
                Timber.e(ex, "chillfin: download list not written")
                aus?.let { atomar.failWrite(it) }
            }
        }

        /**
         * Removes folders without a download (left by a crash between the list update and the
         * delete). Only after the list was read successfully and while no broken list is kept
         * (`.bad`): the folders of a lost list stay, also after later downloads wrote a new list.
         */
        private suspend fun verwaisteEntfernen() {
            if (!geladen || File(listenDatei.parentFile, listenDatei.name + ".bad").exists()) return
            mutex.withLock {
                val active = _alle.value.values.mapTo(mutableSetOf()) { it.storageId }
                wurzel.listFiles()?.forEach { ordner ->
                    val id = ordner.name.toUUIDOrNull()
                    if (id == null || id !in active) {
                        Timber.i("chillfin: removing orphaned download folder %s", ordner.name)
                        ordner.deleteRecursively()
                    }
                }
            }
        }

        fun eintrag(itemId: UUID): HandyDownload? = _alle.value[itemId]

        /** true if the item is downloaded completely and its video file is there. */
        fun fertig(itemId: UUID): Boolean {
            val d = _alle.value[itemId] ?: return false
            return d.zustand == DownloadZustand.FERTIG && d.datei != null && datei(d, d.datei).exists()
        }

        /**
         * Changes one download. [sichern] = false only updates memory (progress many times a second);
         * the file is written with the next change that is saved.
         */
        suspend fun aendern(
            original: HandyDownload,
            sichern: Boolean = true,
            aenderung: (HandyDownload) -> HandyDownload,
        ): HandyDownload? =
            mutex.withLock {
                val itemId = original.itemId
                val alt = _alle.value[itemId]?.takeIf { it.sameDownloadAs(original) } ?: return@withLock null
                val neu = aenderung(alt)
                if (neu == alt) return@withLock alt
                _alle.value += (itemId to neu)
                if (sichern) schreiben()
                neu
            }

        /**
         * Puts new downloads into the queue and starts the worker; one write for all. Only where
         * nothing is there yet or a download failed ([darfErsetzen]): queued, running and finished
         * ones stay untouched. Unsent progress of a deleted download ([HandyDownload.rest]) is kept.
         */
        suspend fun hinzufuegen(neue: List<HandyDownload>) {
            val anzahl =
                mutex.withLock {
                    val gueltig =
                        neue.distinctBy { it.itemId }
                            .filter { darfErsetzen(_alle.value[it.itemId]) }
                            .map { it.copy(folderId = UUID.randomUUID()) }
                    if (gueltig.isEmpty()) return@withLock 0
                    // Replacing a failed download discards its part. "Try again" keeps it.
                    gueltig.mapNotNull { _alle.value[it.itemId] }.forEach { ordner(it).deleteRecursively() }
                    gueltig.forEach { ordner(it).mkdirs() }
                    // Only a remainder of the same account is taken over (and then gone).
                    _alle.value += gueltig.associate { it.itemId to it.mitFortschrittVon(_reste.value[it.restSchluessel]) }
                    _reste.value -= gueltig.map { it.restSchluessel }.toSet()
                    schreiben()
                    gueltig.size
                }
            if (anzahl < neue.size) Timber.i("chillfin: %d of %d downloads already there, not queued again", neue.size - anzahl, neue.size)
            if (anzahl > 0) anstossen()
        }

        /**
         * Removes a download with all its files. A running download notices this and stops. If its
         * progress was not sent yet, a remainder without files stays until the sync is done.
         */
        suspend fun loeschen(itemId: UUID) {
            val removed =
                mutex.withLock {
                    val alt = _alle.value[itemId] ?: return
                    _alle.value -= itemId
                    if (alt.syncOffen) _reste.value += (alt.restSchluessel to alt.alsRest())
                    schreiben()
                    alt
                }
            ordner(removed).deleteRecursively()
            if (removed.syncOffen) syncAnstossen()
        }

        suspend fun wiederholen(itemId: UUID) {
            aendern(eintrag(itemId) ?: return) { it.mit(DownloadEreignis.Wiederholen) }
            anstossen()
        }

        /** Downloads and remainders with progress to compare with the server (sync worker). */
        fun zumAbgleich(): List<HandyDownload> = (_alle.value.values + _reste.value.values).filter { it.zustand == DownloadZustand.FERTIG || it.syncOffen }

        /**
         * Changes the progress of a download or a remainder after the sync. A remainder whose
         * progress is on the server now is removed.
         */
        suspend fun nachAbgleich(
            von: HandyDownload,
            aenderung: (HandyDownload) -> HandyDownload,
        ) {
            mutex.withLock {
                if (von.rest) {
                    val schluessel = von.restSchluessel
                    val rest = _reste.value[schluessel]?.takeIf { it.sameDownloadAs(von) } ?: return@withLock
                    val neu = aenderung(rest)
                    if (neu == rest) return@withLock
                    _reste.value = if (neu.syncOffen) _reste.value + (schluessel to neu) else _reste.value - schluessel
                } else {
                    // The download may have been deleted and replaced by one of another account
                    // meanwhile; the sync result belongs only to the account it was sent for.
                    val sichtbar = _alle.value[von.itemId]?.takeIf { it.sameDownloadAs(von) } ?: return@withLock
                    val neu = aenderung(sichtbar)
                    if (neu == sichtbar) return@withLock
                    _alle.value += (von.itemId to neu)
                }
                schreiben()
            }
        }

        /** Drops a remainder whose progress can never be sent (item gone on the server). */
        suspend fun restVerwerfen(rest: HandyDownload) {
            mutex.withLock {
                val schluessel = rest.restSchluessel
                if (_reste.value[schluessel] != rest) return@withLock
                _reste.value -= schluessel
                schreiben()
            }
        }

        /**
         * At the start of a worker: a download still marked as running is left over from a worker
         * that was stopped, back into the queue (the new worker picks it up).
         */
        suspend fun laufendeZuruecksetzen() {
            mutex.withLock {
                val laufend = _alle.value.values.filter { it.zustand == DownloadZustand.LAEUFT }
                if (laufend.isEmpty()) return@withLock
                _alle.value += laufend.associate { it.itemId to it.mit(DownloadEreignis.Unterbrochen) }
                schreiben()
            }
        }

        /**
         * Stores the position of offline playback (already judged by [fortschrittBewerten]) and,
         * if it changed, marks it for the server. Runs in its own scope so it also works while the
         * player is being closed. [senden] starts the sync (on pause, stop and end, not every few seconds).
         */
        fun fortschrittMerken(
            geoeffnet: HandyDownload,
            fortschritt: Pair<Long, Boolean>?,
            senden: Boolean,
        ) {
            if (fortschritt == null && !senden) return
            val jetzt = System.currentTimeMillis()
            val elapsedMs = SystemClock.elapsedRealtime()
            // Acquire the lock in callback order so a periodic save cannot run after the final save.
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                playbackSaves.withLock {
                    withContext(Dispatchers.IO) {
                        val clock = bootCount?.let { OfflineClock(it, elapsedMs) }
                        val neu =
                            aendern(geoeffnet) {
                                if (fortschritt != null && it.isPlaybackOf(geoeffnet)) {
                                    it.mitFortschritt(fortschritt.first, fortschritt.second, jetzt, clock)
                                } else {
                                    it
                                }
                            }
                        if (senden && neu != null && neu.isPlaybackOf(geoeffnet) && neu.syncOffen) syncAnstossen()
                    }
                }
            }
        }

        suspend fun mobilErlauben(erlaubt: Boolean) {
            keyValueService.save(SCHLUESSEL_MOBIL, erlaubt)
            // The network rule of a queued worker cannot be changed; start it again with the new one.
            if (_alle.value.values.any { it.zustand == DownloadZustand.WARTET || it.zustand == DownloadZustand.LAEUFT }) {
                anstossen(ExistingWorkPolicy.REPLACE)
            }
        }

        fun ordner(download: HandyDownload): File = File(wurzel, download.storageId.toString())

        fun datei(
            download: HandyDownload,
            name: String,
        ): File = File(ordner(download), name)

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
            } catch (ex: Exception) { // not a coroutine: StatFs
                Timber.w(ex, "chillfin: free space unknown")
                Long.MAX_VALUE
            }

        /** Space used by all downloads (files on disk). */
        fun belegtBytes(): Long = wurzel.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

        /**
         * Starts the download worker. Without [politik]: while a worker runs, the new work is
         * appended (the running one usually picks the new download up itself); otherwise the
         * waiting work is replaced, so a worker waiting in back-off after network errors starts
         * fresh. REPLACE in any case when the network rule changed.
         */
        fun anstossen(politik: ExistingWorkPolicy? = null) {
            scope.launch {
                val mobil = mobilErlaubt.first()
                val laeuft =
                    try {
                        workManager.getWorkInfosForUniqueWork(ARBEIT_DOWNLOAD).get().any { it.state == WorkInfo.State.RUNNING }
                    } catch (ex: Exception) { // not a coroutine: blocking Future.get, no suspension point
                        Timber.w(ex, "chillfin: state of the download worker unknown")
                        true
                    }
                val politik = politik ?: if (laeuft) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE
                val anfrage =
                    OneTimeWorkRequestBuilder<HandyDownloadWorker>()
                        .setConstraints(
                            Constraints
                                .Builder()
                                .setRequiredNetworkType(if (mobil) NetworkType.CONNECTED else NetworkType.UNMETERED)
                                .build(),
                        // Linear: 30 s, 60 s, 90 s … The attempt count belongs to the work, not to one
                        // download, so exponential back-off grew to hours over several downloads.
                        ).setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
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
            if (_alle.value.values.any { it.zustand == DownloadZustand.WARTET }) anstossen()
            if (_alle.value.isNotEmpty() || _reste.value.isNotEmpty()) syncAnstossen()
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
            const val ARBEIT_DOWNLOAD = "chilifin-downloads"
            const val ARBEIT_SYNC = "chilifin-download-sync"
            private const val SCHLUESSEL_MOBIL = "chilifin_handy_download_mobile"
        }
    }

/** true if Android reports a network with internet at all (false e.g. in airplane mode). */
fun netzVorhanden(context: Context): Boolean =
    try {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    } catch (ex: Exception) { // not a coroutine: system service call
        Timber.w(ex, "chillfin: could not read the network")
        true
    }
