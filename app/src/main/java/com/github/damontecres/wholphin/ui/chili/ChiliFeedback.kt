package com.github.damontecres.wholphin.ui.chili

// ChiliFin: own file, not from Wholphin.
// In-app feedback for TV and phone: a screenshot of the current page, a short text and the app
// log go to the own Jellyfin server as a client log document (the same way as Wholphin's crash
// reports and "Send app logs"). tools/feedback-holen.py on the T3 Box collects them.

import android.app.Activity
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.KeyEvent
import android.view.PixelCopy
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.services.ServerReportService
import com.github.damontecres.wholphin.ui.detail.DebugViewModel.Companion.getLogCatLines
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.clientLogApi
import timber.log.Timber
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

/** Opens the feedback dialog and remembers what it was opened over. */
object ChiliFeedback {
    /** What the dialog shows: the screenshot taken before it opened and the page it came from. */
    data class Anfrage(
        val bild: Bitmap?,
        val seite: String?,
    )

    private val offenFlow = MutableStateFlow<Anfrage?>(null)
    val offen: StateFlow<Anfrage?> = offenFlow.asStateFlow()

    /** Describes the current page; set by the TV and the phone UI. */
    @Volatile
    var aktuelleSeite: () -> String? = { null }

    /**
     * Takes a screenshot of [activity] and then opens the dialog. Does nothing while the dialog is
     * already open.
     */
    fun oeffnen(activity: Activity) {
        if (offenFlow.value != null) return
        val seite =
            try {
                aktuelleSeite()?.take(MAX_SEITE)
            } catch (ex: Exception) { // not a coroutine: plain callback
                Timber.w(ex, "ChiliFin feedback: page unknown")
                null
            }
        bildAufnehmen(activity) { bild ->
            if (offenFlow.value == null) offenFlow.value = Anfrage(bild, seite)
        }
    }

    fun schliessen() {
        offenFlow.value = null
    }

    /**
     * TV: the menu key (☰ on the Fire TV remote) opens the dialog. Wholphin does not use this key.
     * Returns true if the key was handled.
     */
    fun tasteBehandeln(
        activity: Activity,
        event: KeyEvent,
    ): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_MENU) return false
        if (offenFlow.value != null) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) oeffnen(activity)
        return true
    }

    /** Screenshot of the window via PixelCopy (works with hardware bitmaps; video stays black). */
    private fun bildAufnehmen(
        activity: Activity,
        fertig: (Bitmap?) -> Unit,
    ) {
        val fenster = activity.window
        val ansicht = fenster?.decorView
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ansicht == null || ansicht.width <= 0 || ansicht.height <= 0) {
            fertig(null)
            return
        }
        val voll = Bitmap.createBitmap(ansicht.width, ansicht.height, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(
                fenster,
                voll,
                { ergebnis ->
                    if (ergebnis == PixelCopy.SUCCESS) {
                        fertig(verkleinern(voll))
                    } else {
                        Timber.w("ChiliFin feedback: screenshot failed (%d)", ergebnis)
                        voll.recycle()
                        fertig(null)
                    }
                },
                Handler(Looper.getMainLooper()),
            )
        } catch (ex: IllegalArgumentException) {
            Timber.w(ex, "ChiliFin feedback: no screenshot")
            voll.recycle()
            fertig(null)
        }
    }

    private fun verkleinern(bild: Bitmap): Bitmap {
        val laengste = max(bild.width, bild.height)
        if (laengste <= MAX_KANTE) return bild
        val faktor = MAX_KANTE.toFloat() / laengste
        val klein =
            Bitmap.createScaledBitmap(
                bild,
                (bild.width * faktor).toInt().coerceAtLeast(1),
                (bild.height * faktor).toInt().coerceAtLeast(1),
                true,
            )
        bild.recycle()
        return klein
    }

    private const val MAX_KANTE = 1280
    private const val MAX_SEITE = 600
}

/** Builds the feedback document and uploads it to the current Jellyfin server. */
@Singleton
class ChiliFeedbackSender
    @Inject
    constructor(
        private val api: ApiClient,
        private val serverRepository: ServerRepository,
        private val serverReportService: ServerReportService,
    ) {
        /** Returns the file name the server stored the document under. */
        suspend fun senden(
            text: String,
            bild: Bitmap?,
            seite: String?,
        ): String {
            // logcat is empty for the app on newer Android versions; the in-memory lines always work
            val logcat = getLogCatLines().joinToString("\n") { it.text }
            val protokoll =
                if (logcat.isBlank()) ChiliLogPuffer.text() else ChiliLogPuffer.text() + "\n\n--- logcat ---\n" + logcat
            val dokument =
                feedbackDokument(
                    kopf = serverReportService.buildLogHeader(KENNUNG),
                    benutzer = serverRepository.currentUser?.name,
                    seite = seite,
                    text = berichtBereinigen(text, api.accessToken),
                    bildBase64 = bild?.let { jpegBase64(it) },
                    protokoll = berichtBereinigen(protokoll + "\n" + ChiliVideoWatch.diagnostics(), api.accessToken),
                )
            val antwort = api.clientLogApi.logFile(dokument).content
            Timber.i("ChiliFin feedback sent: %s", antwort.fileName)
            return antwort.fileName
        }

        private fun jpegBase64(bild: Bitmap): String {
            val puffer = ByteArrayOutputStream()
            bild.compress(Bitmap.CompressFormat.JPEG, 70, puffer)
            return Base64.encodeToString(puffer.toByteArray(), Base64.NO_WRAP)
        }

        companion object {
            /** First line of every feedback document; the collector looks for it. */
            const val KENNUNG = "ChiliFin feedback"
        }
    }

/** Jellyfin rejects documents over 1 MB; the budget is measured in UTF-8 bytes. */
internal const val MAX_DOKUMENT = 900_000

/**
 * The document format the collector (tools/feedback-holen.py) parses. Sections start with a line
 * "=== name ===". The screenshot is a JPEG in Base64 on one line.
 */
internal fun feedbackDokument(
    kopf: String,
    benutzer: String?,
    seite: String?,
    text: String,
    bildBase64: String?,
    protokoll: String,
): String {
    val kopfText =
        buildString {
            appendLine(kopf)
            appendLine("user=${benutzer ?: "?"}")
            appendLine("page=${seite?.replace('\n', ' ') ?: "?"}")
            appendLine()
            appendLine("=== message ===")
        }
    val logKopf = "=== log ===\n"
    val nachricht = utf8Begrenzen(kopfText + text.trim(), MAX_DOKUMENT - logKopf.length - 2) + "\n\n"
    val bild = bildBase64?.let { "=== screenshot image/jpeg;base64 ===\n$it\n\n" }.orEmpty()
    // Never cut Base64 in the middle: omit an oversized screenshot and keep the message.
    val mitBild = bild.takeIf { (nachricht + it + logKopf).toByteArray(Charsets.UTF_8).size <= MAX_DOKUMENT }.orEmpty()
    val vorne = nachricht + mitBild + logKopf
    val platz = MAX_DOKUMENT - vorne.toByteArray(Charsets.UTF_8).size
    return vorne + utf8Begrenzen(protokoll, platz, ende = true)
}

/** Keeps whole UTF-8 code points within a byte budget; logs keep their most recent text. */
internal fun utf8Begrenzen(
    text: String,
    maxBytes: Int,
    ende: Boolean = false,
): String {
    if (maxBytes <= 0) return ""
    val bytes = text.toByteArray(Charsets.UTF_8)
    if (bytes.size <= maxBytes) return text
    if (ende) {
        var start = bytes.size - maxBytes
        while (start < bytes.size && (bytes[start].toInt() and 0xC0) == 0x80) start++
        return bytes.decodeToString(startIndex = start)
    }
    var end = maxBytes
    while (end > 0 && (bytes[end].toInt() and 0xC0) == 0x80) end--
    return bytes.decodeToString(endIndex = end)
}
