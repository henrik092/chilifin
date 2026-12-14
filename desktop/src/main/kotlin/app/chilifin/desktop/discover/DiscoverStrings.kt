package app.chilifin.desktop.discover

import app.chilifin.desktop.ui.Strings
import app.chilifin.desktop.ui.UiLanguage
import app.chilifin.shared.discover.SeerrAvailability
import app.chilifin.shared.discover.SeerrProblem
import app.chilifin.shared.discover.SeerrRequestOffer
import app.chilifin.shared.discover.SeerrRequestResult
import app.chilifin.shared.discover.SeerrRow

/** Texts of Discover (Seerr); kept apart from Strings.kt. Wording follows the phone (strings_handy_discover.xml). */
sealed class DiscoverStrings(lang: UiLanguage) {
    val discover = lang.text("Discover", "Entdecken")
    val discoverHint = lang.text(
        "Find new movies and series and request them",
        "Neue Filme und Serien finden und anfragen",
    )
    val searchSeerr = lang.text("Search Seerr", "In Seerr suchen")
    abstract fun searchSeerrFor(query: String): String
    val searchSeerrPlaceholder = lang.text("Movie or series", "Film oder Serie")
    val notInLibrary = lang.text("Not in your library?", "Nicht in deiner Mediathek?")
    val seerrResults = lang.text("From Seerr", "Aus Seerr")
    val nothingFoundInSeerr = lang.text(
        "Seerr found nothing new for this.",
        "Seerr hat dazu nichts Neues gefunden.",
    )
    val backToDiscover = lang.text("Back to Discover", "Zurück zu Entdecken")
    abstract fun row(row: SeerrRow): String
    abstract fun availability(a: SeerrAvailability): String?
    val movie = lang.text("Movie", "Film")
    val series = lang.text("Series", "Serie")

    // Connection and sign-in
    val connecting = lang.text("Connecting to Seerr …", "Verbinde mit Seerr …")
    val notConfigured = lang.text("Seerr is not set up", "Seerr ist nicht eingerichtet")
    abstract val notConfiguredHint: String
    abstract fun problem(p: SeerrProblem): String
    val tryAgain = lang.text("Try again", "Erneut versuchen")
    val signInTitle = lang.text("Sign in to Seerr", "Bei Seerr anmelden")
    val address = lang.text("Seerr address", "Seerr-Adresse")
    val addressHint = lang.text("e.g. http://192.168.1.10:5055", "z. B. http://192.168.1.10:5055")
    val methodJellyfin = lang.text("Jellyfin account", "Jellyfin-Konto")
    val methodLocal = lang.text("Seerr account", "Seerr-Konto")
    val methodApiKey = lang.text("API key", "API-Schlüssel")
    val username = lang.text("User name", "Benutzername")
    val email = lang.text("E-mail or user name", "E-Mail oder Benutzername")
    val password = lang.text("Password", "Passwort")
    val apiKey = lang.text("API key", "API-Schlüssel")
    val signIn = lang.text("Sign in", "Anmelden")
    val signInOnlyThisSession = lang.text(
        "Not saved: after a restart, sign in again.",
        "Wird nicht gespeichert: Nach einem Neustart erneut anmelden.",
    )
    abstract fun signedInAs(name: String): String
    val signOut = lang.text("Sign out of Seerr", "Von Seerr abmelden")
    val fromServer = lang.text("set up on the server", "auf dem Server eingerichtet")
    val openInBrowser = lang.text("Open Seerr", "Seerr öffnen")
    val loadFailed = lang.text("Could not load.", "Konnte nicht geladen werden.")

    // Details and requests
    val details = lang.text("Details", "Details")
    val close = lang.text("Close", "Schließen")
    val openInLibrary = lang.text("Open in library", "In Mediathek öffnen")
    val notInYourLibrary = lang.text("Not found in your library.", "In deiner Mediathek nicht gefunden.")
    val request = lang.text("Request", "Anfragen")
    val requestSeasons = lang.text("Request seasons", "Staffeln anfragen")
    val fourK = lang.text("4K", "4K")
    val seasons = lang.text("Seasons", "Staffeln")
    val selectAll = lang.text("Select all", "Alle auswählen")
    abstract fun season(n: Int): String
    abstract fun episodes(n: Int): String
    abstract fun minutes(n: Int): String
    abstract fun offer(o: SeerrRequestOffer): String
    val confirmTitle = lang.text("Send request?", "Anfrage senden?")
    abstract fun confirmText(title: String, user: String, seasons: List<Int>, fourK: Boolean): String
    val send = lang.text("Send request", "Anfrage senden")
    val sending = lang.text("Sending …", "Wird gesendet …")
    abstract fun result(r: SeerrRequestResult): String
    val requestFailed = lang.text("The request could not be sent.", "Die Anfrage konnte nicht gesendet werden.")
}

object EnglishDiscoverStrings : DiscoverStrings(UiLanguage.ENGLISH) {
    override fun searchSeerrFor(query: String) = "Search Seerr for “$query”"
    override fun row(row: SeerrRow) = when (row) {
        SeerrRow.TRENDING -> "Trending"
        SeerrRow.POPULAR_MOVIES -> "Popular movies"
        SeerrRow.POPULAR_TV -> "Popular series"
        SeerrRow.UPCOMING_MOVIES -> "Upcoming movies"
        SeerrRow.UPCOMING_TV -> "Upcoming series"
    }
    override fun availability(a: SeerrAvailability) = when (a) {
        SeerrAvailability.AVAILABLE -> "Available"
        SeerrAvailability.PARTIALLY_AVAILABLE -> "Partially available"
        SeerrAvailability.PENDING -> "Requested"
        SeerrAvailability.PROCESSING -> "Processing"
        SeerrAvailability.BLOCKLISTED -> "Blocked"
        SeerrAvailability.DELETED -> "Deleted"
        SeerrAvailability.UNKNOWN -> null
    }
    override val notConfiguredHint =
        "Your Jellyfin server has no Seerr settings for this account. You can sign in to Seerr here; the sign-in stays only until ChiliFin is closed."
    override fun problem(p: SeerrProblem) = when (p) {
        SeerrProblem.UNREACHABLE -> "Seerr cannot be reached."
        SeerrProblem.SIGN_IN -> "Seerr did not accept the sign-in."
        SeerrProblem.ADDRESS -> "Check the Seerr address."
        SeerrProblem.ANSWER -> "Seerr sent an unexpected answer."
    }
    override fun signedInAs(name: String) = "Seerr: $name"
    override fun season(n: Int) = "Season $n"
    override fun episodes(n: Int) = if (n == 1) "1 episode" else "$n episodes"
    override fun minutes(n: Int) = "$n min"
    override fun offer(o: SeerrRequestOffer) = when (o) {
        SeerrRequestOffer.REQUEST -> "Request"
        SeerrRequestOffer.REQUESTED -> "Already requested"
        SeerrRequestOffer.AVAILABLE -> "Available"
        SeerrRequestOffer.NOT_ALLOWED -> "You may not request this"
        SeerrRequestOffer.BLOCKED -> "Blocked in Seerr"
    }
    override fun confirmText(title: String, user: String, seasons: List<Int>, fourK: Boolean) = buildString {
        append("“").append(title).append("”")
        if (seasons.isNotEmpty()) append(", ").append(if (seasons.size == 1) "season " else "seasons ").append(seasons.joinToString(", "))
        if (fourK) append(", in 4K")
        append(". Seerr account: ").append(user).append(". A request can start a download.")
    }
    override fun result(r: SeerrRequestResult) = when (r) {
        SeerrRequestResult.SENT -> "Request sent."
        SeerrRequestResult.OWNER_CHANGED -> "The Seerr account changed. Nothing was sent."
        SeerrRequestResult.NOT_ALLOWED -> "Seerr does not allow this request. Nothing was sent."
        SeerrRequestResult.NOTHING_LEFT -> "Already requested or available. Nothing was sent."
    }
}

object GermanDiscoverStrings : DiscoverStrings(UiLanguage.GERMAN) {
    override fun searchSeerrFor(query: String) = "In Seerr nach „$query“ suchen"
    override fun row(row: SeerrRow) = when (row) {
        SeerrRow.TRENDING -> "Im Trend"
        SeerrRow.POPULAR_MOVIES -> "Beliebte Filme"
        SeerrRow.POPULAR_TV -> "Beliebte Serien"
        SeerrRow.UPCOMING_MOVIES -> "Demnächst: Filme"
        SeerrRow.UPCOMING_TV -> "Demnächst: Serien"
    }
    override fun availability(a: SeerrAvailability) = when (a) {
        SeerrAvailability.AVAILABLE -> "Verfügbar"
        SeerrAvailability.PARTIALLY_AVAILABLE -> "Teilweise verfügbar"
        SeerrAvailability.PENDING -> "Angefragt"
        SeerrAvailability.PROCESSING -> "In Bearbeitung"
        SeerrAvailability.BLOCKLISTED -> "Gesperrt"
        SeerrAvailability.DELETED -> "Gelöscht"
        SeerrAvailability.UNKNOWN -> null
    }
    override val notConfiguredHint =
        "Dein Jellyfin-Server hat für dieses Konto keine Seerr-Einstellungen. Du kannst dich hier bei Seerr anmelden; die Anmeldung gilt nur, bis ChiliFin geschlossen wird."
    override fun problem(p: SeerrProblem) = when (p) {
        SeerrProblem.UNREACHABLE -> "Seerr ist nicht erreichbar."
        SeerrProblem.SIGN_IN -> "Seerr hat die Anmeldung nicht angenommen."
        SeerrProblem.ADDRESS -> "Prüfe die Seerr-Adresse."
        SeerrProblem.ANSWER -> "Seerr hat unerwartet geantwortet."
    }
    override fun signedInAs(name: String) = "Seerr: $name"
    override fun season(n: Int) = "Staffel $n"
    override fun episodes(n: Int) = if (n == 1) "1 Folge" else "$n Folgen"
    override fun minutes(n: Int) = "$n Min."
    override fun offer(o: SeerrRequestOffer) = when (o) {
        SeerrRequestOffer.REQUEST -> "Anfragen"
        SeerrRequestOffer.REQUESTED -> "Bereits angefragt"
        SeerrRequestOffer.AVAILABLE -> "Verfügbar"
        SeerrRequestOffer.NOT_ALLOWED -> "Du darfst das nicht anfragen"
        SeerrRequestOffer.BLOCKED -> "In Seerr gesperrt"
    }
    override fun confirmText(title: String, user: String, seasons: List<Int>, fourK: Boolean) = buildString {
        append("„").append(title).append("“")
        if (seasons.isNotEmpty()) append(", ").append(if (seasons.size == 1) "Staffel " else "Staffeln ").append(seasons.joinToString(", "))
        if (fourK) append(", in 4K")
        append(". Seerr-Konto: ").append(user).append(". Eine Anfrage kann einen Download starten.")
    }
    override fun result(r: SeerrRequestResult) = when (r) {
        SeerrRequestResult.SENT -> "Anfrage gesendet."
        SeerrRequestResult.OWNER_CHANGED -> "Das Seerr-Konto hat gewechselt. Es wurde nichts gesendet."
        SeerrRequestResult.NOT_ALLOWED -> "Seerr erlaubt diese Anfrage nicht. Es wurde nichts gesendet."
        SeerrRequestResult.NOTHING_LEFT -> "Bereits angefragt oder verfügbar. Es wurde nichts gesendet."
    }
}

fun discoverStrings(strings: Strings): DiscoverStrings = if (strings.code == "de") GermanDiscoverStrings else EnglishDiscoverStrings
