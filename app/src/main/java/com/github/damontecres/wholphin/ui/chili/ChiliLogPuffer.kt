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
    private const val MAX_ZEILEN = 600
    private val zeilen = ArrayDeque<String>(MAX_ZEILEN)
    private val zeit = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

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
        val zeile = "${zeit.format(Date())} $stufe/${tag ?: "ChiliFin"}: $message"
        synchronized(zeilen) {
            if (zeilen.size >= MAX_ZEILEN) zeilen.removeFirst()
            zeilen.addLast(zeile)
        }
    }

    fun text(): String = synchronized(zeilen) { zeilen.joinToString("\n") }
}
