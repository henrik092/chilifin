package app.chilifin.desktop.player

import app.chilifin.desktop.ui.Strings
import app.chilifin.shared.playback.StreamTrack
import app.chilifin.player.PlayerPolicy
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

fun languageName(code: String?, uiLanguage: String): String? {
    val c = code?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != "und" } ?: return null
    val two = PlayerPolicy.language(c).takeIf { it.length == 2 } ?: return c
    val locale = Locale.forLanguageTag(uiLanguage)
    val name = Locale.of(two).getDisplayLanguage(locale)
    return name.takeIf { it.isNotBlank() && it != two }?.replaceFirstChar { it.titlecase(locale) } ?: c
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
