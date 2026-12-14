package app.chilifin.desktop.offline

import app.chilifin.desktop.ui.Strings
import app.chilifin.shared.offline.OfflineError

/** Texts of downloads and offline playback; kept apart from Strings.kt. Wording follows the phone. */
interface OfflineStrings {
    val missingFile: String
    val downloads: String
    val download: String
    val downloadSeason: String
    val downloadTitle: String
    val original: String
    val originalHint: String
    val smaller: String
    val converted: String
    val smallerHint: String
    val audioTrack: String
    val burnInSubtitles: String
    val defaultTrack: String
    val off: String
    val start: String
    val cancel: String
    val close: String
    val loading: String
    val loadFailed: String
    val notAllowed: String
    val originalNotAllowed: String
    fun notEnoughSpace(free: String): String
    fun freeSpace(free: String): String
    fun episodesMissing(n: Int): String
    val allEpisodesPresent: String
    val oneByOne: String
    val downloaded: String
    val otherVersion: String
    val downloading: String
    val queued: String
    val paused: String
    val failed: String
    val waitingForNetwork: String
    fun percent(p: Int): String
    val pause: String
    val resume: String
    val retry: String
    val retryNow: String
    val remove: String
    fun removeQuestion(title: String): String
    val removeHint: String
    val removeFailed: String
    val play: String
    val resumePlay: String
    val nothingDownloaded: String
    val inProgress: String
    val movies: String
    val shows: String
    fun storedFor(user: String, used: String): String
    fun pendingProgress(n: Int): String
    val syncNow: String
    val syncing: String
    val alreadyPresent: String
    fun queuedCount(n: Int): String
    val accountChanged: String
    val storageFailed: String
    val smallerRestarts: String
    val seasonCancelled: String
    fun error(e: OfflineError?): String
}

object EnglishOfflineStrings : OfflineStrings {
    override val missingFile = "This download is no longer on this PC."
    override val downloads = "Downloads"
    override val download = "Download"
    override val downloadSeason = "Download season"
    override val downloadTitle = "Download for offline"
    override val original = "Original"
    override val originalHint = "The file as on the server, all audio tracks and subtitles."
    override val smaller = "Smaller"
    override val converted = "Converted"
    override val smallerHint = "Converted by the server (H.264, up to 1080p). One audio track; subtitles can be burnt in."
    override val audioTrack = "Audio"
    override val burnInSubtitles = "Burn in subtitles"
    override val defaultTrack = "Default"
    override val off = "Off"
    override val start = "Download"
    override val cancel = "Cancel"
    override val close = "Close"
    override val loading = "Loading…"
    override val loadFailed = "Couldn't reach the server."
    override val notAllowed = "Your account is not allowed to download."
    override val originalNotAllowed = "The server does not allow the original file."
    override fun notEnoughSpace(free: String) = "Probably not enough space ($free free)."
    override fun freeSpace(free: String) = "$free free"
    override fun episodesMissing(n: Int) = if (n == 1) "1 episode not downloaded yet" else "$n episodes not downloaded yet"
    override val allEpisodesPresent = "All episodes of this season are downloaded or queued."
    override val oneByOne = "Episodes load one after another. Downloaded episodes stay if you cancel."
    override val downloaded = "Downloaded"
    override val otherVersion = "Another version downloaded"
    override val downloading = "Downloading"
    override val queued = "Queued"
    override val paused = "Paused"
    override val failed = "Failed"
    override val waitingForNetwork = "Waiting for the connection"
    override fun percent(p: Int) = "$p %"
    override val pause = "Pause"
    override val resume = "Resume"
    override val retry = "Try again"
    override val retryNow = "Try now"
    override val remove = "Remove"
    override fun removeQuestion(title: String) = "Remove the download of “$title”?"
    override val removeHint = "The file is deleted from this PC. Unsent progress is kept and synced later."
    override val removeFailed = "Couldn't delete the download."
    override val play = "Play"
    override val resumePlay = "Resume"
    override val nothingDownloaded = "Nothing downloaded yet. Choose Download on a movie or episode."
    override val inProgress = "In progress"
    override val movies = "Movies"
    override val shows = "Shows"
    override fun storedFor(user: String, used: String) = "Saved on this PC for $user · $used"
    override fun pendingProgress(n: Int) = if (n == 1) "1 playback state not synced yet" else "$n playback states not synced yet"
    override val syncNow = "Sync now"
    override val syncing = "Syncing…"
    override val alreadyPresent = "Already downloaded or queued."
    override fun queuedCount(n: Int) = if (n == 1) "Download queued" else "$n downloads queued"
    override val accountChanged = "The account changed in the meantime."
    override val storageFailed = "The download list couldn't be saved."
    override val smallerRestarts = "A paused conversion starts over."
    override val seasonCancelled = "Season download cancelled. Downloaded episodes stay."
    override fun error(e: OfflineError?) = when (e) {
        OfflineError.NETWORK -> "Connection lost too often"
        OfflineError.NOT_ALLOWED -> "Not allowed by the server"
        OfflineError.SIGNED_OUT -> "Signed out on the server"
        OfflineError.NOT_FOUND -> "No longer on the server"
        OfflineError.SERVER -> "The server reported an error"
        OfflineError.NO_SPACE -> "Not enough storage space"
        OfflineError.INCOMPLETE -> "The server's conversion ended too early"
        OfflineError.UNSAFE_ADDRESS -> "The server sent the download elsewhere"
        OfflineError.STORAGE -> "Couldn't write the file"
        null -> failed
    }
}

object GermanOfflineStrings : OfflineStrings {
    override val missingFile = "Dieser Download ist nicht mehr auf diesem PC."
    override val downloads = "Downloads"
    override val download = "Herunterladen"
    override val downloadSeason = "Staffel herunterladen"
    override val downloadTitle = "Für offline herunterladen"
    override val original = "Original"
    override val originalHint = "Die Datei wie auf dem Server, mit allen Tonspuren und Untertiteln."
    override val smaller = "Kleiner"
    override val converted = "Umgewandelt"
    override val smallerHint = "Vom Server umgewandelt (H.264, bis 1080p). Eine Tonspur, Untertitel können eingebrannt werden."
    override val audioTrack = "Ton"
    override val burnInSubtitles = "Untertitel einbrennen"
    override val defaultTrack = "Standard"
    override val off = "Aus"
    override val start = "Herunterladen"
    override val cancel = "Abbrechen"
    override val close = "Schließen"
    override val loading = "Laden…"
    override val loadFailed = "Der Server ist nicht erreichbar."
    override val notAllowed = "Dein Konto darf nicht herunterladen."
    override val originalNotAllowed = "Der Server erlaubt die Originaldatei nicht."
    override fun notEnoughSpace(free: String) = "Vermutlich nicht genug Platz ($free frei)."
    override fun freeSpace(free: String) = "$free frei"
    override fun episodesMissing(n: Int) = if (n == 1) "1 Folge noch nicht heruntergeladen" else "$n Folgen noch nicht heruntergeladen"
    override val allEpisodesPresent = "Alle Folgen dieser Staffel sind heruntergeladen oder eingereiht."
    override val oneByOne = "Die Folgen laden nacheinander. Fertige Folgen bleiben beim Abbrechen erhalten."
    override val downloaded = "Heruntergeladen"
    override val otherVersion = "Andere Fassung heruntergeladen"
    override val downloading = "Wird geladen"
    override val queued = "Eingereiht"
    override val paused = "Pausiert"
    override val failed = "Fehlgeschlagen"
    override val waitingForNetwork = "Wartet auf die Verbindung"
    override fun percent(p: Int) = "$p %"
    override val pause = "Pausieren"
    override val resume = "Fortsetzen"
    override val retry = "Erneut versuchen"
    override val retryNow = "Jetzt versuchen"
    override val remove = "Entfernen"
    override fun removeQuestion(title: String) = "Download von „$title“ entfernen?"
    override val removeHint = "Die Datei wird von diesem PC gelöscht. Nicht gesendeter Fortschritt bleibt und wird später abgeglichen."
    override val removeFailed = "Der Download konnte nicht gelöscht werden."
    override val play = "Abspielen"
    override val resumePlay = "Fortsetzen"
    override val nothingDownloaded = "Noch nichts heruntergeladen. Wähle Herunterladen bei einem Film oder einer Folge."
    override val inProgress = "In Arbeit"
    override val movies = "Filme"
    override val shows = "Serien"
    override fun storedFor(user: String, used: String) = "Auf diesem PC gespeichert für $user · $used"
    override fun pendingProgress(n: Int) = if (n == 1) "1 Wiedergabestand noch nicht abgeglichen" else "$n Wiedergabestände noch nicht abgeglichen"
    override val syncNow = "Jetzt abgleichen"
    override val syncing = "Gleiche ab…"
    override val alreadyPresent = "Schon heruntergeladen oder eingereiht."
    override fun queuedCount(n: Int) = if (n == 1) "Download eingereiht" else "$n Downloads eingereiht"
    override val accountChanged = "Das Konto hat sich inzwischen geändert."
    override val storageFailed = "Die Download-Liste konnte nicht gespeichert werden."
    override val smallerRestarts = "Eine pausierte Umwandlung beginnt von vorn."
    override val seasonCancelled = "Staffel-Download abgebrochen. Fertige Folgen bleiben."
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

/** German if the app's texts are German, otherwise English. */
fun offlineStrings(strings: Strings): OfflineStrings = if (strings.code == "de") GermanOfflineStrings else EnglishOfflineStrings
