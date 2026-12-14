package app.chilifin.desktop.discover

import app.chilifin.desktop.ui.Strings
import app.chilifin.shared.discover.SeerrAvailability
import app.chilifin.shared.discover.SeerrProblem
import app.chilifin.shared.discover.SeerrRequestOffer
import app.chilifin.shared.discover.SeerrRequestResult
import app.chilifin.shared.discover.SeerrRow

/** Texts of Discover (Seerr); kept apart from Strings.kt. Wording follows the phone (strings_handy_discover.xml). */
interface DiscoverStrings {
    val discover: String
    val discoverHint: String
    val searchSeerr: String
    fun searchSeerrFor(query: String): String
    val searchSeerrPlaceholder: String
    val notInLibrary: String
    val seerrResults: String
    val nothingFoundInSeerr: String
    val backToDiscover: String
    fun row(row: SeerrRow): String
    fun availability(a: SeerrAvailability): String?
    val movie: String
    val series: String

    // Connection and sign-in
    val connecting: String
    val notConfigured: String
    val notConfiguredHint: String
    fun problem(p: SeerrProblem): String
    val tryAgain: String
    val signInTitle: String
    val address: String
    val addressHint: String
    val methodJellyfin: String
    val methodLocal: String
    val methodApiKey: String
    val username: String
    val email: String
    val password: String
    val apiKey: String
    val signIn: String
    val signInOnlyThisSession: String
    fun signedInAs(name: String): String
    val signOut: String
    val fromServer: String
    val openInBrowser: String
    val loadFailed: String

    // Details and requests
    val details: String
    val close: String
    val openInLibrary: String
    val notInYourLibrary: String
    val request: String
    val requestSeasons: String
    val fourK: String
    val seasons: String
    val selectAll: String
    fun season(n: Int): String
    fun episodes(n: Int): String
    fun minutes(n: Int): String
    fun offer(o: SeerrRequestOffer): String
    val confirmTitle: String
    fun confirmText(title: String, user: String, seasons: List<Int>, fourK: Boolean): String
    val send: String
    val sending: String
    fun result(r: SeerrRequestResult): String
    val requestFailed: String
}

object EnglishDiscoverStrings : DiscoverStrings {
    override val discover = "Discover"
    override val discoverHint = "Find new movies and series and request them"
    override val searchSeerr = "Search Seerr"
    override fun searchSeerrFor(query: String) = "Search Seerr for “$query”"
    override val searchSeerrPlaceholder = "Movie or series"
    override val notInLibrary = "Not in your library?"
    override val seerrResults = "From Seerr"
    override val nothingFoundInSeerr = "Seerr found nothing new for this."
    override val backToDiscover = "Back to Discover"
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
    override val movie = "Movie"
    override val series = "Series"
    override val connecting = "Connecting to Seerr …"
    override val notConfigured = "Seerr is not set up"
    override val notConfiguredHint =
        "Your Jellyfin server has no Seerr settings for this account. You can sign in to Seerr here; the sign-in stays only until ChiliFin is closed."
    override fun problem(p: SeerrProblem) = when (p) {
        SeerrProblem.UNREACHABLE -> "Seerr cannot be reached."
        SeerrProblem.SIGN_IN -> "Seerr did not accept the sign-in."
        SeerrProblem.ADDRESS -> "Check the Seerr address."
        SeerrProblem.ANSWER -> "Seerr sent an unexpected answer."
    }
    override val tryAgain = "Try again"
    override val signInTitle = "Sign in to Seerr"
    override val address = "Seerr address"
    override val addressHint = "e.g. http://192.168.1.10:5055"
    override val methodJellyfin = "Jellyfin account"
    override val methodLocal = "Seerr account"
    override val methodApiKey = "API key"
    override val username = "User name"
    override val email = "E-mail or user name"
    override val password = "Password"
    override val apiKey = "API key"
    override val signIn = "Sign in"
    override val signInOnlyThisSession = "Not saved: after a restart, sign in again."
    override fun signedInAs(name: String) = "Seerr: $name"
    override val signOut = "Sign out of Seerr"
    override val fromServer = "set up on the server"
    override val openInBrowser = "Open Seerr"
    override val loadFailed = "Could not load."
    override val details = "Details"
    override val close = "Close"
    override val openInLibrary = "Open in library"
    override val notInYourLibrary = "Not found in your library."
    override val request = "Request"
    override val requestSeasons = "Request seasons"
    override val fourK = "4K"
    override val seasons = "Seasons"
    override val selectAll = "Select all"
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
    override val confirmTitle = "Send request?"
    override fun confirmText(title: String, user: String, seasons: List<Int>, fourK: Boolean) = buildString {
        append("“").append(title).append("”")
        if (seasons.isNotEmpty()) append(", ").append(if (seasons.size == 1) "season " else "seasons ").append(seasons.joinToString(", "))
        if (fourK) append(", in 4K")
        append(". Seerr account: ").append(user).append(". A request can start a download.")
    }
    override val send = "Send request"
    override val sending = "Sending …"
    override fun result(r: SeerrRequestResult) = when (r) {
        SeerrRequestResult.SENT -> "Request sent."
        SeerrRequestResult.OWNER_CHANGED -> "The Seerr account changed. Nothing was sent."
        SeerrRequestResult.NOT_ALLOWED -> "Seerr does not allow this request. Nothing was sent."
        SeerrRequestResult.NOTHING_LEFT -> "Already requested or available. Nothing was sent."
    }
    override val requestFailed = "The request could not be sent."
}

object GermanDiscoverStrings : DiscoverStrings {
    override val discover = "Entdecken"
    override val discoverHint = "Neue Filme und Serien finden und anfragen"
    override val searchSeerr = "In Seerr suchen"
    override fun searchSeerrFor(query: String) = "In Seerr nach „$query“ suchen"
    override val searchSeerrPlaceholder = "Film oder Serie"
    override val notInLibrary = "Nicht in deiner Mediathek?"
    override val seerrResults = "Aus Seerr"
    override val nothingFoundInSeerr = "Seerr hat dazu nichts Neues gefunden."
    override val backToDiscover = "Zurück zu Entdecken"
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
    override val movie = "Film"
    override val series = "Serie"
    override val connecting = "Verbinde mit Seerr …"
    override val notConfigured = "Seerr ist nicht eingerichtet"
    override val notConfiguredHint =
        "Dein Jellyfin-Server hat für dieses Konto keine Seerr-Einstellungen. Du kannst dich hier bei Seerr anmelden; die Anmeldung gilt nur, bis ChiliFin geschlossen wird."
    override fun problem(p: SeerrProblem) = when (p) {
        SeerrProblem.UNREACHABLE -> "Seerr ist nicht erreichbar."
        SeerrProblem.SIGN_IN -> "Seerr hat die Anmeldung nicht angenommen."
        SeerrProblem.ADDRESS -> "Prüfe die Seerr-Adresse."
        SeerrProblem.ANSWER -> "Seerr hat unerwartet geantwortet."
    }
    override val tryAgain = "Erneut versuchen"
    override val signInTitle = "Bei Seerr anmelden"
    override val address = "Seerr-Adresse"
    override val addressHint = "z. B. http://192.168.1.10:5055"
    override val methodJellyfin = "Jellyfin-Konto"
    override val methodLocal = "Seerr-Konto"
    override val methodApiKey = "API-Schlüssel"
    override val username = "Benutzername"
    override val email = "E-Mail oder Benutzername"
    override val password = "Passwort"
    override val apiKey = "API-Schlüssel"
    override val signIn = "Anmelden"
    override val signInOnlyThisSession = "Wird nicht gespeichert: Nach einem Neustart erneut anmelden."
    override fun signedInAs(name: String) = "Seerr: $name"
    override val signOut = "Von Seerr abmelden"
    override val fromServer = "auf dem Server eingerichtet"
    override val openInBrowser = "Seerr öffnen"
    override val loadFailed = "Konnte nicht geladen werden."
    override val details = "Details"
    override val close = "Schließen"
    override val openInLibrary = "In Mediathek öffnen"
    override val notInYourLibrary = "In deiner Mediathek nicht gefunden."
    override val request = "Anfragen"
    override val requestSeasons = "Staffeln anfragen"
    override val fourK = "4K"
    override val seasons = "Staffeln"
    override val selectAll = "Alle auswählen"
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
    override val confirmTitle = "Anfrage senden?"
    override fun confirmText(title: String, user: String, seasons: List<Int>, fourK: Boolean) = buildString {
        append("„").append(title).append("“")
        if (seasons.isNotEmpty()) append(", ").append(if (seasons.size == 1) "Staffel " else "Staffeln ").append(seasons.joinToString(", "))
        if (fourK) append(", in 4K")
        append(". Seerr-Konto: ").append(user).append(". Eine Anfrage kann einen Download starten.")
    }
    override val send = "Anfrage senden"
    override val sending = "Wird gesendet …"
    override fun result(r: SeerrRequestResult) = when (r) {
        SeerrRequestResult.SENT -> "Anfrage gesendet."
        SeerrRequestResult.OWNER_CHANGED -> "Das Seerr-Konto hat gewechselt. Es wurde nichts gesendet."
        SeerrRequestResult.NOT_ALLOWED -> "Seerr erlaubt diese Anfrage nicht. Es wurde nichts gesendet."
        SeerrRequestResult.NOTHING_LEFT -> "Bereits angefragt oder verfügbar. Es wurde nichts gesendet."
    }
    override val requestFailed = "Die Anfrage konnte nicht gesendet werden."
}

fun discoverStrings(strings: Strings): DiscoverStrings = if (strings.code == "de") GermanDiscoverStrings else EnglishDiscoverStrings
