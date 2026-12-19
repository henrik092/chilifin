package app.chilifin.desktop.player

import app.chilifin.desktop.ui.Localized
import app.chilifin.desktop.ui.UiLanguage
import java.text.NumberFormat
import java.util.Locale

/**
 * Texts of the subtitle search in the player, picked with the UI language code of
 * [app.chilifin.desktop.ui.Strings.code]. Kept apart from Strings.kt like [PlayerOptionStrings].
 */
sealed class SubtitleSearchStrings(lang: UiLanguage) {
    /** Entry in the subtitle menu and title of the panel. */
    val findSubtitles = lang.text("Find subtitles", "Untertitel suchen")
    val noPermission = lang.text(
        "This account may not download subtitles",
        "Dieses Konto darf keine Untertitel herunterladen",
    )
    val checkingPermission = lang.text("Checking permissions…", "Rechte werden geprüft …")
    val permissionFailed = lang.text(
        "Could not check whether this account may download subtitles.",
        "Es ließ sich nicht prüfen, ob dieses Konto Untertitel herunterladen darf.",
    )
    val language = lang.text("Language", "Sprache")
    val search = lang.text("Search", "Suchen")
    val searching = lang.text("Searching…", "Suche läuft …")
    val noResults = lang.text(
        "No subtitles found in this language.",
        "Keine Untertitel in dieser Sprache gefunden.",
    )
    val searchFailed = lang.text(
        "The search failed. Check the server's subtitle providers.",
        "Die Suche ist fehlgeschlagen. Untertitelanbieter des Servers prüfen.",
    )
    val chooseHint = lang.text("Choose a subtitle, then download it.", "Untertitel auswählen, dann herunterladen.")
    val download = lang.text("Download", "Herunterladen")
    val downloading = lang.text(
        "Downloading and waiting for the server…",
        "Wird heruntergeladen, warte auf den Server …",
    )
    val downloadFailed = lang.text("The download failed.", "Das Herunterladen ist fehlgeschlagen.")
    val notVisible = lang.text(
        "The server saved the subtitle but has not listed it yet. It appears when the title is opened again.",
        "Der Server hat den Untertitel gespeichert, aber noch nicht aufgeführt. Er erscheint beim nächsten Öffnen des Titels.",
    )
    val titleChanged = lang.text(
        "The subtitle was added to the library. It appears in the menu when the title loads again.",
        "Der Untertitel wurde zur Bibliothek hinzugefügt. Er erscheint im Menü, wenn der Titel neu lädt.",
    )
    abstract fun added(label: String): String
    val close = lang.text("Close", "Schließen")
    val retry = lang.text("Try again", "Erneut versuchen")
    val hashMatch = lang.text("Matches this file", "Passt zu dieser Datei")
    val forced = lang.text("Forced", "Erzwungen")
    val machineTranslated = lang.text("Machine translated", "Maschinell übersetzt")
    abstract fun rating(value: String): String
    abstract fun downloads(count: String): String
    abstract val locale: Locale
}

private class CatalogSubtitleSearchStrings(private val lang: UiLanguage) : SubtitleSearchStrings(lang) {
    override fun added(label: String) = lang.format("Added and switched on: {0}", label)
    override fun rating(value: String) = lang.format("Rating {0}", value)
    override fun downloads(count: String) = lang.format("{0} downloads", count)
    override val locale: Locale = lang.locale
}

private val localizedSubtitleSearchStrings = Localized<SubtitleSearchStrings> { lang ->
    if (lang === UiLanguage.GERMAN) GermanSubtitleSearchStrings else CatalogSubtitleSearchStrings(lang)
}
val EnglishSubtitleSearchStrings: SubtitleSearchStrings get() = localizedSubtitleSearchStrings(UiLanguage.ENGLISH)

object GermanSubtitleSearchStrings : SubtitleSearchStrings(UiLanguage.GERMAN) {
    override fun added(label: String) = "Hinzugefügt und eingeschaltet: $label"
    override fun rating(value: String) = "Bewertung $value"
    override fun downloads(count: String) = "$count Downloads"
    override val locale: Locale = Locale.GERMAN
}

fun subtitleSearchStrings(code: String): SubtitleSearchStrings =
    localizedSubtitleSearchStrings(code)

/** Second line of a result: provider, format, rating and downloads, in the UI language. */
internal fun resultDetails(r: app.chilifin.shared.playback.RemoteSubtitle, t: SubtitleSearchStrings): String {
    val numbers = NumberFormat.getIntegerInstance(t.locale)
    val decimal = NumberFormat.getNumberInstance(t.locale).apply { maximumFractionDigits = 1; minimumFractionDigits = 0 }
    return listOfNotNull(
        r.provider,
        r.format?.uppercase(),
        r.author,
        r.rating?.takeIf { it > 0f }?.let { t.rating(decimal.format(it.toDouble())) },
        r.downloads?.takeIf { it > 0 }?.let { t.downloads(numbers.format(it.toLong())) },
    ).joinToString(" · ")
}

/** Badges of a result: file match, forced, machine translated. */
internal fun resultBadges(r: app.chilifin.shared.playback.RemoteSubtitle, t: SubtitleSearchStrings): List<String> = listOfNotNull(
    t.hashMatch.takeIf { r.hashMatch },
    t.forced.takeIf { r.forced },
    t.machineTranslated.takeIf { r.machineTranslated },
)
