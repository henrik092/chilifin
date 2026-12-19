package app.chilifin.desktop.offline

import app.chilifin.desktop.ui.Strings
import app.chilifin.desktop.ui.Localized
import app.chilifin.desktop.ui.UiLanguage
import app.chilifin.shared.offline.OfflineError

/** Texts of downloads and offline playback; kept apart from Strings.kt. Wording follows the phone. */
sealed class OfflineStrings(lang: UiLanguage) {
    val missingFile = lang.text(
        "This download is no longer on this PC.",
        "Dieser Download ist nicht mehr auf diesem PC.",
    )
    val downloads = lang.text("Downloads", "Downloads")
    val download = lang.text("Download", "Herunterladen")
    val downloadSeason = lang.text("Download season", "Staffel herunterladen")
    val downloadTitle = lang.text("Download for offline", "Für offline herunterladen")
    val original = lang.text("Original", "Original")
    val originalHint = lang.text(
        "The file as on the server, all audio tracks and subtitles.",
        "Die Datei wie auf dem Server, mit allen Tonspuren und Untertiteln.",
    )
    val smaller = lang.text("Smaller", "Kleiner")
    val converted = lang.text("Converted", "Umgewandelt")
    val smallerHint = lang.text(
        "Converted by the server (H.264, up to 1080p). One audio track; subtitles can be burnt in.",
        "Vom Server umgewandelt (H.264, bis 1080p). Eine Tonspur, Untertitel können eingebrannt werden.",
    )
    val audioTrack = lang.text("Audio", "Ton")
    val burnInSubtitles = lang.text("Burn in subtitles", "Untertitel einbrennen")
    val defaultTrack = lang.text("Default", "Standard")
    val off = lang.text("Off", "Aus")
    val start = lang.text("Download", "Herunterladen")
    val cancel = lang.text("Cancel", "Abbrechen")
    val close = lang.text("Close", "Schließen")
    val loading = lang.text("Loading…", "Laden…")
    val loadFailed = lang.text("Couldn't reach the server.", "Der Server ist nicht erreichbar.")
    val notAllowed = lang.text("Your account is not allowed to download.", "Dein Konto darf nicht herunterladen.")
    val originalNotAllowed = lang.text(
        "The server does not allow the original file.",
        "Der Server erlaubt die Originaldatei nicht.",
    )
    abstract fun notEnoughSpace(free: String): String
    abstract fun freeSpace(free: String): String
    abstract fun episodesMissing(n: Int): String
    val allEpisodesPresent = lang.text(
        "All episodes of this season are downloaded or queued.",
        "Alle Folgen dieser Staffel sind heruntergeladen oder eingereiht.",
    )
    val oneByOne = lang.text(
        "Episodes load one after another. Downloaded episodes stay if you cancel.",
        "Die Folgen laden nacheinander. Fertige Folgen bleiben beim Abbrechen erhalten.",
    )
    val downloaded = lang.text("Downloaded", "Heruntergeladen")
    val otherVersion = lang.text("Another version downloaded", "Andere Fassung heruntergeladen")
    val downloading = lang.text("Downloading", "Wird geladen")
    val queued = lang.text("Queued", "Eingereiht")
    val paused = lang.text("Paused", "Pausiert")
    val failed = lang.text("Failed", "Fehlgeschlagen")
    val waitingForNetwork = lang.text("Waiting for the connection", "Wartet auf die Verbindung")
    abstract fun percent(p: Int): String
    val pause = lang.text("Pause", "Pausieren")
    val resume = lang.text("Resume", "Fortsetzen")
    val retry = lang.text("Try again", "Erneut versuchen")
    val retryNow = lang.text("Try now", "Jetzt versuchen")
    val remove = lang.text("Remove", "Entfernen")
    abstract fun removeQuestion(title: String): String
    val removeHint = lang.text(
        "The file is deleted from this PC. Unsent progress is kept and synced later.",
        "Die Datei wird von diesem PC gelöscht. Nicht gesendeter Fortschritt bleibt und wird später abgeglichen.",
    )
    val removeFailed = lang.text("Couldn't delete the download.", "Der Download konnte nicht gelöscht werden.")
    val play = lang.text("Play", "Abspielen")
    val resumePlay = lang.text("Resume", "Fortsetzen")
    val nothingDownloaded = lang.text(
        "Nothing downloaded yet. Choose Download on a movie or episode.",
        "Noch nichts heruntergeladen. Wähle Herunterladen bei einem Film oder einer Folge.",
    )
    val inProgress = lang.text("In progress", "In Arbeit")
    val movies = lang.text("Movies", "Filme")
    val shows = lang.text("Shows", "Serien")
    abstract fun storedFor(user: String, used: String): String
    abstract fun pendingProgress(n: Int): String
    val syncNow = lang.text("Sync now", "Jetzt abgleichen")
    val syncing = lang.text("Syncing…", "Gleiche ab…")
    val alreadyPresent = lang.text("Already downloaded or queued.", "Schon heruntergeladen oder eingereiht.")
    abstract fun queuedCount(n: Int): String
    val accountChanged = lang.text(
        "The account changed in the meantime.",
        "Das Konto hat sich inzwischen geändert.",
    )
    val storageFailed = lang.text(
        "The download list couldn't be saved.",
        "Die Download-Liste konnte nicht gespeichert werden.",
    )
    val smallerRestarts = lang.text(
        "A paused conversion starts over.",
        "Eine pausierte Umwandlung beginnt von vorn.",
    )
    val seasonCancelled = lang.text(
        "Season download cancelled. Downloaded episodes stay.",
        "Staffel-Download abgebrochen. Fertige Folgen bleiben.",
    )
    abstract fun error(e: OfflineError?): String
}

private class CatalogOfflineStrings(private val lang: UiLanguage) : OfflineStrings(lang) {
    override fun notEnoughSpace(free: String) = lang.format("Probably not enough space ({0} free).", free)
    override fun freeSpace(free: String) = lang.format("{0} free", free)
    override fun episodesMissing(n: Int) = if (n == 1) lang.text("1 episode not downloaded yet") else lang.format("{0} episodes not downloaded yet", n)
    override fun percent(p: Int) = "$p %"
    override fun removeQuestion(title: String) = lang.format("Remove the download of “{0}”?", title)
    override fun storedFor(user: String, used: String) = lang.format("Saved on this PC for {0} · {1}", user, used)
    override fun pendingProgress(n: Int) = if (n == 1) lang.text("1 playback state not synced yet") else lang.format("{0} playback states not synced yet", n)
    override fun queuedCount(n: Int) = if (n == 1) lang.text("Download queued") else lang.format("{0} downloads queued", n)
    override fun error(e: OfflineError?) = when (e) {
        OfflineError.NETWORK -> lang.text("Connection lost too often")
        OfflineError.NOT_ALLOWED -> lang.text("Not allowed by the server")
        OfflineError.SIGNED_OUT -> lang.text("Signed out on the server")
        OfflineError.NOT_FOUND -> lang.text("No longer on the server")
        OfflineError.SERVER -> lang.text("The server reported an error")
        OfflineError.NO_SPACE -> lang.text("Not enough storage space")
        OfflineError.INCOMPLETE -> lang.text("The server's conversion ended too early")
        OfflineError.UNSAFE_ADDRESS -> lang.text("The server sent the download elsewhere")
        OfflineError.STORAGE -> lang.text("Couldn't write the file")
        null -> failed
    }
}

private val localizedOfflineStrings = Localized<OfflineStrings> { lang ->
    if (lang === UiLanguage.GERMAN) GermanOfflineStrings else CatalogOfflineStrings(lang)
}
val EnglishOfflineStrings: OfflineStrings get() = localizedOfflineStrings(UiLanguage.ENGLISH)

object GermanOfflineStrings : OfflineStrings(UiLanguage.GERMAN) {
    override fun notEnoughSpace(free: String) = "Vermutlich nicht genug Platz ($free frei)."
    override fun freeSpace(free: String) = "$free frei"
    override fun episodesMissing(n: Int) = if (n == 1) "1 Folge noch nicht heruntergeladen" else "$n Folgen noch nicht heruntergeladen"
    override fun percent(p: Int) = "$p %"
    override fun removeQuestion(title: String) = "Download von „$title“ entfernen?"
    override fun storedFor(user: String, used: String) = "Auf diesem PC gespeichert für $user · $used"
    override fun pendingProgress(n: Int) = if (n == 1) "1 Wiedergabestand noch nicht abgeglichen" else "$n Wiedergabestände noch nicht abgeglichen"
    override fun queuedCount(n: Int) = if (n == 1) "Download eingereiht" else "$n Downloads eingereiht"
    override fun error(e: OfflineError?) = when (e) {
        OfflineError.NETWORK -> "Verbindung zu oft abgebrochen"
        OfflineError.NOT_ALLOWED -> "Vom Server nicht erlaubt"
        OfflineError.SIGNED_OUT -> "Auf dem Server abgemeldet"
        OfflineError.NOT_FOUND -> "Nicht mehr auf dem Server"
        OfflineError.SERVER -> "Der Server hat einen Fehler gemeldet"
        OfflineError.NO_SPACE -> "Nicht genug Speicherplatz"
        OfflineError.INCOMPLETE -> "Die Umwandlung des Servers endete zu früh"
        OfflineError.UNSAFE_ADDRESS -> "Der Server hat den Download umgeleitet"
        OfflineError.STORAGE -> "Die Datei konnte nicht geschrieben werden"
        null -> failed
    }
}

fun offlineStrings(strings: Strings): OfflineStrings = localizedOfflineStrings(strings.lang)
