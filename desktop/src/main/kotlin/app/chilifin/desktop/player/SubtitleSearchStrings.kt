package app.chilifin.desktop.player

import java.text.NumberFormat
import java.util.Locale

/**
 * Texts of the subtitle search in the player, picked with the UI language code of
 * [app.chilifin.desktop.ui.Strings.code]. Kept apart from Strings.kt like [PlayerOptionStrings].
 */
interface SubtitleSearchStrings {
    /** Entry in the subtitle menu and title of the panel. */
    val findSubtitles: String
    val noPermission: String
    val checkingPermission: String
    val permissionFailed: String
    val language: String
    val search: String
    val searching: String
    val noResults: String
    val searchFailed: String
    val chooseHint: String
    val download: String
    val downloading: String
    val downloadFailed: String
    val notVisible: String
    val titleChanged: String
    fun added(label: String): String
    val close: String
    val retry: String
    val hashMatch: String
    val forced: String
    val machineTranslated: String
    fun rating(value: String): String
    fun downloads(count: String): String
    val locale: Locale
}

object EnglishSubtitleSearchStrings : SubtitleSearchStrings {
    override val findSubtitles = "Find subtitles"
    override val noPermission = "This account may not download subtitles"
    override val checkingPermission = "Checking permissions…"
    override val permissionFailed = "Could not check whether this account may download subtitles."
    override val language = "Language"
    override val search = "Search"
    override val searching = "Searching…"
    override val noResults = "No subtitles found in this language."
    override val searchFailed = "The search failed. Check the server's subtitle providers."
    override val chooseHint = "Choose a subtitle, then download it."
    override val download = "Download"
    override val downloading = "Downloading and waiting for the server…"
    override val downloadFailed = "The download failed."
    override val notVisible = "The server saved the subtitle but has not listed it yet. It appears when the title is opened again."
    override val titleChanged = "The subtitle was added to the library. It appears in the menu when the title loads again."
    override fun added(label: String) = "Added and switched on: $label"
    override val close = "Close"
    override val retry = "Try again"
    override val hashMatch = "Matches this file"
    override val forced = "Forced"
    override val machineTranslated = "Machine translated"
    override fun rating(value: String) = "Rating $value"
    override fun downloads(count: String) = "$count downloads"
    override val locale: Locale = Locale.ENGLISH
}

object GermanSubtitleSearchStrings : SubtitleSearchStrings {
    override val findSubtitles = "Untertitel suchen"
    override val noPermission = "Dieses Konto darf keine Untertitel herunterladen"
    override val checkingPermission = "Rechte werden geprüft …"
    override val permissionFailed = "Es ließ sich nicht prüfen, ob dieses Konto Untertitel herunterladen darf."
    override val language = "Sprache"
    override val search = "Suchen"
    override val searching = "Suche läuft …"
    override val noResults = "Keine Untertitel in dieser Sprache gefunden."
    override val searchFailed = "Die Suche ist fehlgeschlagen. Untertitelanbieter des Servers prüfen."
    override val chooseHint = "Untertitel auswählen, dann herunterladen."
    override val download = "Herunterladen"
    override val downloading = "Wird heruntergeladen, warte auf den Server …"
    override val downloadFailed = "Das Herunterladen ist fehlgeschlagen."
    override val notVisible = "Der Server hat den Untertitel gespeichert, aber noch nicht aufgeführt. Er erscheint beim nächsten Öffnen des Titels."
    override val titleChanged = "Der Untertitel wurde zur Bibliothek hinzugefügt. Er erscheint im Menü, wenn der Titel neu lädt."
    override fun added(label: String) = "Hinzugefügt und eingeschaltet: $label"
    override val close = "Schließen"
    override val retry = "Erneut versuchen"
    override val hashMatch = "Passt zu dieser Datei"
    override val forced = "Erzwungen"
    override val machineTranslated = "Maschinell übersetzt"
    override fun rating(value: String) = "Bewertung $value"
    override fun downloads(count: String) = "$count Downloads"
    override val locale: Locale = Locale.GERMAN
}

fun subtitleSearchStrings(code: String): SubtitleSearchStrings =
    if (code == "de") GermanSubtitleSearchStrings else EnglishSubtitleSearchStrings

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
