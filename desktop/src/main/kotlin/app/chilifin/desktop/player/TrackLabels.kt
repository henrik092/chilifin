package app.chilifin.desktop.player

import app.chilifin.desktop.ui.Strings
import app.chilifin.shared.playback.StreamTrack
import app.chilifin.shared.runCatchingCancellable
import java.util.Locale

/**
 * Menu label of an audio or subtitle track in the UI language, e.g.
 * "Commentary · English · AC3 5.1 · forced". Built here instead of using Jellyfin's DisplayTitle,
 * which the server writes in its own language.
 */
fun trackLabel(t: StreamTrack, s: Strings): String {
    val parts = listOfNotNull(
        t.title,
        languageName(t.language, s.code),
        listOfNotNull(codecName(t.codec), t.channelLayout).joinToString(" ").ifBlank { null },
        s.forced.takeIf { t.isForced },
        s.external.takeIf { t.externalUrl != null },
    ).distinct()
    return parts.joinToString(" · ").ifBlank { "#${t.index}" }
}

/** ISO 639-2 (T and B codes, as Jellyfin reports them) to ISO 639-1. */
private val iso3To1: Map<String, String> by lazy {
    val m = HashMap<String, String>()
    for (code in Locale.getISOLanguages()) {
        runCatchingCancellable { m[Locale.of(code).isO3Language] = code }
    }
    // Bibliographic codes that differ from the terminology codes Java knows.
    mapOf(
        "ger" to "de", "fre" to "fr", "dut" to "nl", "chi" to "zh", "cze" to "cs", "gre" to "el", "per" to "fa",
        "rum" to "ro", "slo" to "sk", "ice" to "is", "mac" to "mk", "alb" to "sq", "arm" to "hy", "baq" to "eu",
        "bur" to "my", "geo" to "ka", "may" to "ms", "wel" to "cy", "tib" to "bo",
    ).forEach { (k, v) -> m[k] = v }
    m
}

fun languageName(code: String?, uiLanguage: String): String? {
    val c = code?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != "und" } ?: return null
    val two = if (c.length == 2) c else iso3To1[c] ?: return c
    val name = Locale.of(two).getDisplayLanguage(Locale.of(uiLanguage))
    return name.takeIf { it.isNotBlank() && it != two }?.replaceFirstChar { it.titlecase(Locale.of(uiLanguage)) } ?: c
}

private fun codecName(codec: String?): String? = when (val c = codec?.lowercase()) {
    null, "" -> null
    "subrip", "srt" -> "SRT"
    "ass", "ssa" -> c.uppercase()
    "pgssub", "hdmv_pgs_subtitle" -> "PGS"
    "dvdsub", "dvd_subtitle" -> "VobSub"
    "mov_text" -> "TX3G"
    "webvtt" -> "WebVTT"
    "ac3" -> "Dolby Digital"
    "eac3" -> "Dolby Digital+"
    "truehd" -> "TrueHD"
    "dts" -> "DTS"
    else -> c.uppercase()
}
