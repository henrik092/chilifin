package com.github.damontecres.wholphin.ui.chili

// ChiliFin: own file, not from Wholphin.
// Phone checks and on-demand TV updates share the release feed, download and installer URI.

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import com.github.damontecres.wholphin.BuildConfig
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.services.hilt.IoCoroutineScope
import com.github.damontecres.wholphin.services.hilt.StandardOkHttpClient
import com.github.damontecres.wholphin.ui.chili.uiString
import com.github.damontecres.wholphin.ui.showToast
import com.github.damontecres.wholphin.util.WholphinDispatchers
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** A release that is newer than the installed app, with the APK that fits this device. */
data class ChiliRelease(
    val versionCode: Int,
    val versionLabel: String,
    val apkName: String,
    val apkUrl: String,
    /** Expected SHA-256 of the APK in hex, from GitHub's asset digest or SHA256SUMS. */
    val sha256: String?,
    val sha256SummenUrl: String?,
)

@Singleton
class ChiliUpdate
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        @param:StandardOkHttpClient okHttpClient: OkHttpClient,
        @param:IoCoroutineScope private val ioScope: CoroutineScope,
    ) {
        private val releaseClient = okHttpClient.newBuilder().followSslRedirects(false).build()
        private val prefs get() = PreferenceManager.getDefaultSharedPreferences(context)

        /** What the update dialog shows. */
        sealed interface Zustand {
            data object Ruhe : Zustand

            data class Angebot(
                val release: ChiliRelease,
            ) : Zustand

            data class Laedt(
                val release: ChiliRelease,
                val anteil: Float,
            ) : Zustand

            data class Fehler(
                val release: ChiliRelease,
            ) : Zustand
        }

        private val check = Mutex()
        private val zustandFlow = MutableStateFlow<Zustand>(Zustand.Ruhe)
        val zustand: StateFlow<Zustand> = zustandFlow.asStateFlow()

        /** At app start: check at most every 12 hours and offer a version only once. */
        fun automatisch() {
            // A debug build is app.chilifin.debug; the release would be installed next to it.
            if (BuildConfig.DEBUG) return
            checkRelease(automatic = true)
        }

        /** An explicit GitHub check is also available to F-Droid users. */
        fun manuell() = checkRelease(automatic = false)

        private fun checkRelease(automatic: Boolean) {
            ioScope.launch {
                if (!check.tryLock()) {
                    if (!automatic) showToast(context, context.uiString(R.string.chili_update_check_running))
                    return@launch
                }
                try {
                    if (zustandFlow.value != Zustand.Ruhe || (automatic && !automatischFaellig())) return@launch
                    val release = pruefen()
                    if (release != null) {
                        if (!automatic || !uebersprungen(release)) {
                            zustandFlow.compareAndSet(Zustand.Ruhe, Zustand.Angebot(release))
                        }
                    } else if (!automatic) {
                        showToast(context, context.uiString(R.string.chili_update_none, chiliVersionLabel))
                    }
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.w(ex, "ChiliFin update check failed")
                    if (!automatic) showToast(context, context.uiString(R.string.chili_update_check_failed))
                } finally {
                    check.unlock()
                }
            }
        }

        fun installieren() {
            val z = zustandFlow.value
            val release =
                when (z) {
                    is Zustand.Angebot -> z.release
                    is Zustand.Fehler -> z.release
                    else -> return
                }
            if (!zustandFlow.compareAndSet(z, Zustand.Laedt(release, 0f))) return
            ioScope.launch {
                try {
                    val intent = prepareInstall(release, tv = false) { anteil -> zustandFlow.value = Zustand.Laedt(release, anteil) }
                    withContext(WholphinDispatchers.Main) { context.startActivity(intent) }
                    // The offer stays: the first time Android sends the user to "Install unknown
                    // apps" and closes the installer afterwards; then "Install" has to work again.
                    // A successful update restarts the app anyway.
                    zustandFlow.value = Zustand.Angebot(release)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.w(ex, "ChiliFin update failed")
                    zustandFlow.value = Zustand.Fehler(release)
                }
            }
        }

        fun spaeter() {
            val z = zustandFlow.value
            if (z is Zustand.Laedt) return
            when (z) {
                is Zustand.Angebot -> spaeter(z.release)
                is Zustand.Fehler -> spaeter(z.release)
                else -> Unit
            }
            zustandFlow.value = Zustand.Ruhe
        }

        /** Newest release if it is newer than the installed version, otherwise null. */
        suspend fun pruefen(tv: Boolean = false): ChiliRelease? =
            withContext(WholphinDispatchers.IO) {
                val anfrage =
                    Request
                        .Builder()
                        .url(RELEASES_URL)
                        .header("Accept", "application/vnd.github+json")
                        .get()
                        .build()
                readResponse(anfrage) { antwort ->
                    if (!antwort.isSuccessful) throw IOException("GitHub ${antwort.code}")
                    val release = waehleRelease(antwort.body.string(), Build.SUPPORTED_ABIS.toList(), tv)
                    if (tv && release == null) throw IOException("Invalid or incompatible TV release")
                    if (!tv) prefs.edit { putLong(PREF_LETZTE_PRUEFUNG, System.currentTimeMillis()) }
                    release?.takeIf { it.versionCode > BuildConfig.VERSION_CODE }
                }
            }

        /** Let F-Droid manage its installations. A direct sideload keeps GitHub checks. */
        internal fun automatischFaellig(): Boolean {
            val installer =
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
                    } else {
                        @Suppress("DEPRECATION")
                        context.packageManager.getInstallerPackageName(context.packageName)
                    }
                } catch (_: PackageManager.NameNotFoundException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
            if (installer == "org.fdroid.fdroid" || installer == "org.fdroid.basic") return false
            val elapsed = System.currentTimeMillis() - prefs.getLong(PREF_LETZTE_PRUEFUNG, 0)
            return elapsed < 0 || elapsed > PRUEF_ABSTAND_MS
        }

        /** The user said "later" to this version; do not offer it again by itself. */
        private fun spaeter(release: ChiliRelease) = prefs.edit { putInt(PREF_UEBERSPRUNGEN, release.versionCode) }

        private fun uebersprungen(release: ChiliRelease): Boolean = prefs.getInt(PREF_UEBERSPRUNGEN, 0) >= release.versionCode

        /**
         * Downloads the APK into the cache, checks its SHA-256 and prepares an intent for the installer,
         * which asks the user to confirm. [fortschritt] gets values from 0 to 1.
         */
        internal suspend fun prepareInstall(
            release: ChiliRelease,
            tv: Boolean,
            fortschritt: (Float) -> Unit,
        ): Intent = withContext(WholphinDispatchers.IO) {
            val ordner = File(context.cacheDir, if (tv) "updates/tv" else "updates").apply { mkdirs() }
            ordner.listFiles()?.forEach { it.delete() }
            // A cancelled read can finish after a retry. Never write into a previous TV URI.
            val datei = if (tv) File.createTempFile("update-", ".apk", ordner) else File(ordner, release.apkName)
            var verified = false
            try {
                download(release, datei, fortschritt)
                currentCoroutineContext().ensureActive()
                if (tv) verifyTvApk(datei, release.versionCode)
                val uri = FileProvider.getUriForFile(context, context.packageName + ".provider", datei)
                @Suppress("DEPRECATION")
                val intent = Intent(Intent.ACTION_INSTALL_PACKAGE)
                    .setData(uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (tv) {
                    intent.putExtra(Intent.EXTRA_RETURN_RESULT, true)
                } else {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                verified = true
                intent
            } finally {
                if (!verified) datei.delete()
            }
        }

        @Suppress("DEPRECATION")
        private fun verifyTvApk(file: File, code: Int) {
            val pm = context.packageManager
            val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
            val flags = if (modern) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
            val installed = pm.getPackageInfo(context.packageName, flags)
            // Android 9 and 10 only collect archive certificates when GET_SIGNATURES is set.
            // Still compare the current APK signers, including on those versions.
            val archiveFlags = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) flags or PackageManager.GET_SIGNATURES else flags
            val apk = pm.getPackageArchiveInfo(file.absolutePath, archiveFlags) ?: throw SecurityException("Unreadable APK")
            fun PackageInfo.build() = if (modern) longVersionCode else versionCode.toLong()
            fun PackageInfo.signers() = if (modern) signingInfo?.apkContentsSigners else signatures
            val signers = installed.signers()
            if (context.packageName != "app.chilifin" || apk.packageName != context.packageName ||
                apk.build() != code.toLong() || apk.build() <= installed.build() ||
                signers.isNullOrEmpty() || !signers.contentEquals(apk.signers())
            ) {
                throw SecurityException("Unexpected TV package, build or signer")
            }
        }

        private suspend fun download(
            release: ChiliRelease,
            datei: File,
            fortschritt: (Float) -> Unit,
        ) {
            val erwartet = release.sha256 ?: release.sha256SummenUrl?.let { summeAusListe(it, release.apkName) }
            if (erwartet == null || !HEX_SHA256.matches(erwartet)) throw IOException("No checksum for ${release.apkName}")
            val sha = MessageDigest.getInstance("SHA-256")
            val anfrage =
                Request
                    .Builder()
                    .url(release.apkUrl)
                    .get()
                    .build()
            val downloadContext = currentCoroutineContext()
            readResponse(anfrage) { antwort ->
                if (!antwort.isSuccessful) throw IOException("Download ${antwort.code}")
                val gesamt = antwort.body.contentLength()
                var geladen = 0L
                antwort.body.byteStream().use { ein ->
                    datei.outputStream().use { aus ->
                        val puffer = ByteArray(64 * 1024)
                        while (true) {
                            downloadContext.ensureActive()
                            val n = ein.read(puffer)
                            if (n < 0) break
                            aus.write(puffer, 0, n)
                            sha.update(puffer, 0, n)
                            geladen += n
                            if (gesamt > 0) fortschritt((geladen.toFloat() / gesamt).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            val ist = sha.digest().joinToString("") { "%02x".format(it) }
            if (!ist.equals(erwartet, ignoreCase = true)) {
                throw SecurityException("Checksum mismatch")
            }
        }

        // Already on IO. Keep cancellation attached until the body has been consumed and closed.
        private suspend fun <T> readResponse(request: Request, read: (Response) -> T): T =
            suspendCancellableCoroutine { continuation ->
                val call = releaseClient.newCall(request)
                continuation.invokeOnCancellation { call.cancel() }
                try {
                    continuation.resumeWith(Result.success(call.execute().use(read)))
                } catch (e: IOException) {
                    continuation.resumeWith(Result.failure(e))
                }
            }

        private suspend fun summeAusListe(
            url: String,
            name: String,
        ): String? {
            val anfrage =
                Request
                    .Builder()
                    .url(url)
                    .get()
                    .build()
            return readResponse(anfrage) { antwort ->
                if (!antwort.isSuccessful) return@readResponse null
                summeFuer(antwort.body.string(), name)
            }
        }

        companion object {
            const val RELEASES_URL = "https://api.github.com/repos/henrik092/chilifin/releases/latest"
            private const val PREF_LETZTE_PRUEFUNG = "chili_update_last_check"
            private const val PREF_UEBERSPRUNGEN = "chili_update_skipped"
            private const val PRUEF_ABSTAND_MS = 12 * 60 * 60 * 1000L
        }
    }

private val HEX_SHA256 = Regex("[0-9a-fA-F]{64}")
private val TAG_MUSTER = Regex("^chilifin-(\\d+)$")

/**
 * Prefer the device-specific asset from the stable release, then the universal APK.
 */
internal fun waehleRelease(
    json: String,
    abis: List<String>,
    tv: Boolean = false,
): ChiliRelease? {
    val objekt = Json.parseToJsonElement(json).jsonObject
    if (tv && (objekt["draft"] != JsonPrimitive(false) || objekt["prerelease"] != JsonPrimitive(false))) return null
    val tag = objekt["tag_name"]?.jsonPrimitive?.contentOrNull ?: return null
    val code =
        TAG_MUSTER
            .find(tag)
            ?.groupValues
            ?.get(1)
            ?.toIntOrNull() ?: return null
    val assets = objekt["assets"]?.jsonArray?.map { it.jsonObject } ?: return null

    fun name(a: JsonObject) = a["name"]?.jsonPrimitive?.contentOrNull
    val wunsch =
        buildList {
            if (tv) {
                abis.firstOrNull()?.let { add("chilifin-$code-firetv-$it.apk") }
            } else if ("arm64-v8a" in abis) {
                add("chilifin-$code-phone-arm64-v8a.apk")
            }
            add("chilifin-$code-universal.apk")
        }
    val apk = wunsch.firstNotNullOfOrNull { w -> assets.firstOrNull { name(it) == w } } ?: return null
    val url = apk["browser_download_url"]?.jsonPrimitive?.contentOrNull ?: return null
    val digest =
        apk["digest"]
            ?.jsonPrimitive
            ?.contentOrNull
            ?.takeIf { it.startsWith("sha256:") }
            ?.removePrefix("sha256:")
    val summen =
        assets
            .firstOrNull { name(it) == "SHA256SUMS" }
            ?.get("browser_download_url")
            ?.jsonPrimitive
            ?.contentOrNull
    if (tv) {
        val base = "https://github.com/henrik092/chilifin/releases/download/chilifin-$code/"
        if (tag != "chilifin-$code" || url != base + name(apk)) return null
        if (digest == null && summen != base + "SHA256SUMS") return null
        if (digest != null && !HEX_SHA256.matches(digest)) return null
    }
    // A title is only a label. Older releases have just the numeric tag as a reliable source.
    val title = (objekt["name"] as? JsonPrimitive)?.contentOrNull
    val label =
        title
            ?.removePrefix("ChiliFin ")
            ?.takeIf { it.matches(Regex("""\d+\.\d+\.\d+ \(Build $code\)""")) }
            ?: "Build $code"
    return ChiliRelease(code, label, name(apk)!!, url, digest, summen)
}

/** Finds the hash for [name] in a `sha256sum` style list ("<hex>  <name>" per line). */
internal fun summeFuer(
    liste: String,
    name: String,
): String? =
    liste.lineSequence().firstNotNullOfOrNull { zeile ->
        val teile = zeile.trim().split(Regex("\\s+"), limit = 2)
        if (teile.size == 2 && teile[1].removePrefix("*") == name) teile[0] else null
    }
