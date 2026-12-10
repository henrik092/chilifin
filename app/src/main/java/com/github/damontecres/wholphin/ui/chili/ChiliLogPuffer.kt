package com.github.damontecres.wholphin.ui.chili

// ChiliFin: own file, not from Wholphin.
// Keeps the app's last log lines in memory for feedback documents. On newer Android versions
// (checked on Android 16) `logcat` returns nothing to the app itself, so Wholphin's way of reading
// the log ("Send app logs") sends an empty log there.

import android.util.Log
import timber.log.Timber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ChiliLogPuffer : Timber.Tree() {
    private val speicher = ChiliLogSpeicher()

    /** Same threshold as Wholphin's release logger: info and above. */
    override fun isLoggable(
        tag: String?,
        priority: Int,
    ): Boolean = priority >= Log.INFO

    override fun log(
        priority: Int,
        tag: String?,
        message: String,
        t: Throwable?,
    ) {
        val stufe = "VDIWEA".getOrElse(priority - Log.VERBOSE) { '?' }
        speicher.hinzufuegen("$stufe/${tag ?: "ChiliFin"}: $message")
    }

    fun text(): String = speicher.text()
}

/** Limits retained text as well as entry count: one stack trace can contain many long lines. */
internal class ChiliLogSpeicher {
    private val zeilen = ArrayDeque<String>(MAX_ZEILEN)
    private val zeit = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
    private var zeichen = 0

    @Synchronized
    fun hinzufuegen(message: String) {
        // SimpleDateFormat is mutable too, so it must use the same lock as the entries.
        val begrenzt = if (message.length > MAX_EINTRAG) message.take(MAX_EINTRAG) + " [truncated]" else message
        val zeile = "${zeit.format(Date())} $begrenzt"
        while (zeilen.isNotEmpty() && (zeilen.size >= MAX_ZEILEN || zeichen + zeile.length + 1 > MAX_ZEICHEN)) {
            zeichen -= zeilen.removeFirst().length + 1
        }
        zeilen.addLast(zeile)
        zeichen += zeile.length + 1
    }

    @Synchronized
    fun text(): String = zeilen.joinToString("\n")

    companion object {
        private const val MAX_ZEILEN = 600
        internal const val MAX_ZEICHEN = 256_000
        private const val MAX_EINTRAG = 16_000
    }
}
