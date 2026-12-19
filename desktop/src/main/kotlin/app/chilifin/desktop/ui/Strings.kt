package app.chilifin.desktop.ui

import androidx.compose.runtime.staticCompositionLocalOf
import app.chilifin.player.PlayerPolicy
import app.chilifin.shared.theme.PlayerTheme
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Desktop labels use the shared catalog, with built-in English and German defaults. */
sealed class Strings(internal val lang: UiLanguage) {
    val home = lang.text("Home", "Start")
    val search = lang.text("Search", "Suche")
    val library = lang.text("Library", "Bibliothek")
    val account = lang.text("Account", "Konto")
    val back = lang.text("Back", "Zurück")
    val tryAgain = lang.text("Try again", "Nochmal versuchen")
    val cancel = lang.text("Cancel", "Abbrechen")
    val play = lang.text("Play", "Abspielen")
    val resume = lang.text("Resume", "Fortsetzen")
    val playFromStart = lang.text("Play from start", "Von vorn")
    val all = lang.text("All", "Alle")
    val nothingHere = lang.text("Nothing here.", "Hier ist nichts.")
    val moveUp = lang.text("Move up in playlist", "In der Playlist nach oben")
    val moveDown = lang.text("Move down in playlist", "In der Playlist nach unten")
    val hideNext = lang.text("Remove series from Next up", "Serie aus „Als Nächstes“ entfernen")
    val clearResume = lang.text("Remove from Continue watching", "Aus „Weiterschauen“ entfernen")
    val removalFailed = lang.text(
        "Could not confirm removal. The playback position may already have been reset.",
        "Entfernen konnte nicht bestätigt werden. Die Wiedergabeposition wurde möglicherweise schon zurückgesetzt.",
    )
    val resetPosition = lang.text("This also resets the playback position.", "Dabei wird die Wiedergabeposition zurückgesetzt.")
    val wholeSeries = lang.text("All episodes of this series", "Alle Folgen dieser Serie")
    val wholeSeason = lang.text("All episodes of this season", "Alle Folgen dieser Staffel")
    val fileInfo = lang.text("Media information", "Medieninformationen")
    val continueWatching = lang.text("Continue watching", "Weiterschauen")
    val nextUp = lang.text("Next up", "Als Nächstes")
    abstract fun latestIn(library: String): String
    abstract fun minutesLeft(min: Int): String
    abstract fun durationMinutes(min: Int): String
    abstract fun durationHoursMinutes(h: Int, min: Int): String
    abstract fun seasonEpisode(season: Int, episode: Int): String
    abstract fun episodeShort(episode: Int): String
    abstract fun seasons(n: Int): String
    abstract fun items(n: Int): String
    val watched = lang.text("Watched", "Gesehen")

    // Library controls and favorite actions
    val libraryAscending = lang.text("↑ Ascending", "↑ Aufsteigend")
    val libraryDescending = lang.text("↓ Descending", "↓ Absteigend")
    val libraryUnwatched = lang.text("Unwatched", "Ungesehen")
    val libraryFavorites = lang.text("Favorites only", "Nur Favoriten")
    abstract fun librarySortBy(sort: String): String
    abstract fun libraryWatchedStatus(status: String): String
    val addFavorite = lang.text("Add to favorites", "Zu Favoriten hinzufügen")
    val removeFavorite = lang.text("Remove from favorites", "Aus Favoriten entfernen")
    val savingFavorite = lang.text("Saving favorite…", "Favorit wird gespeichert…")
    val errorFavorite = lang.text(
        "Couldn't confirm the favorite change",
        "Favoritenänderung konnte nicht bestätigt werden",
    )

    // Sign-in
    val welcome = lang.text("Welcome to ChiliFin", "Willkommen bei ChiliFin")
    val whichServer = lang.text(
        "Which Jellyfin server do you want to connect to?",
        "Mit welchem Jellyfin-Server möchtest du dich verbinden?",
    )
    val serverAddress = lang.text("Server address", "Serveradresse")
    val serverAddressHint = lang.text("e.g. 192.168.1.10:8096", "z. B. 192.168.1.10:8096")
    val connect = lang.text("Connect", "Verbinden")
    val connecting = lang.text("Connecting …", "Verbinde …")
    val serverUnreachable = lang.text(
        "No Jellyfin server found at this address",
        "Unter dieser Adresse antwortet kein Jellyfin-Server",
    )
    val signIn = lang.text("Sign in", "Anmelden")
    abstract fun signInTo(server: String): String
    val username = lang.text("Username", "Benutzername")
    val password = lang.text("Password", "Passwort")
    val wrongCredentials = lang.text("Wrong username or password", "Benutzername oder Passwort falsch")
    val signInWithQuickConnect = lang.text("Sign in with Quick Connect", "Mit Quick Connect anmelden")
    val quickConnectHint = lang.text(
        "Enter this code in a signed-in Jellyfin app or in the browser under User → Quick Connect.",
        "Gib diesen Code in einer angemeldeten Jellyfin-App oder im Browser unter Benutzer → Quick Connect ein.",
    )
    val quickConnectDisabled = lang.text(
        "Quick Connect is turned off on this server",
        "Quick Connect ist auf diesem Server ausgeschaltet",
    )
    val waitingForConfirmation = lang.text("Waiting for confirmation …", "Warte auf Bestätigung …")
    val otherServer = lang.text("Other server", "Anderer Server")
    val signInFailed = lang.text("Sign-in failed", "Anmeldung fehlgeschlagen")

    // Account
    val signedInAs = lang.text("Signed in as", "Angemeldet als")
    val server = lang.text("Server", "Server")
    val signOut = lang.text("Sign out", "Abmelden")
    val version = lang.text("Version", "Version")
    val player = lang.text("Player", "Player")
    val colorTheme = lang.text("Color theme", "Farbschema")
    val colorThemeSync = lang.text(
        "Syncs across ChiliFin devices using this Jellyfin account.",
        "Gilt auf allen ChiliFin-Geräten mit diesem Jellyfin-Konto.",
    )
    val colorThemeLocal = lang.text(
        "Using the local theme. Sync failed.",
        "Lokales Farbschema aktiv. Synchronisierung fehlgeschlagen.",
    )
    val colorThemeUnsaved = lang.text(
        "Could not save this theme on this device. ChiliFin will retry.",
        "Das Farbschema konnte auf diesem Gerät nicht gespeichert werden. ChiliFin versucht es erneut.",
    )
    abstract fun colorThemeName(theme: PlayerTheme): String
    val autoRenderer = lang.text("Automatic (OpenGL or software)", "Automatisch (OpenGL oder Software)")
    val audioOff = lang.text("Audio off", "Ton aus")
    val playbackSettings = lang.text("Playback", "Wiedergabe")
    val autoPlayNext = lang.text("Play the next episode automatically", "Nächste Folge automatisch abspielen")
    val stillWatching = lang.text("Still watching?", "Schaust du noch?")
    val askAfter = lang.text("Ask “Still watching?”", "„Schaust du noch?“ fragen")
    abstract fun episodeLimit(count: Int): String
    val skipBack = lang.text("Skip back", "Zurückspringen")
    val skipForward = lang.text("Skip forward", "Vorspringen")
    val resumeBack = lang.text("Skip back on resume", "Beim Fortsetzen zurückspringen")
    val minPause = lang.text("Minimum pause", "Mindestdauer der Pause")
    val skipDuration = lang.text("Show the skip button for", "Überspringen-Knopf anzeigen für")
    val qualityLimit = lang.text("Streaming bitrate limit", "Maximale Streaming-Bitrate")
    val originalQuality = lang.text("No limit", "Unbegrenzt")
    val reserveAssSpace = lang.text(
        "Keep controls below the picture for ASS subtitles",
        "Bei ASS-Untertiteln Bedienelemente unter dem Bild anzeigen",
    )
    val cannotSave = lang.text(
        "Could not save your settings.",
        "Die Einstellungen konnten nicht gespeichert werden.",
    )
    val playbackSpeed = lang.text("Playback speed", "Geschwindigkeit")

    // Account player settings (synced) and device settings
    val accountPlayback = lang.text("Player (your account)", "Player (dein Konto)")
    val devicePlayback = lang.text("This device", "Dieses Gerät")
    val settingsSynced = lang.text(
        "Saved in your Jellyfin account and used on all your devices.",
        "In deinem Jellyfin-Konto gespeichert und auf allen deinen Geräten genutzt.",
    )
    val settingsPending = lang.text(
        "Saving to your Jellyfin account …",
        "Wird in deinem Jellyfin-Konto gespeichert …",
    )
    val settingsLocal = lang.text(
        "Not synced right now; this device keeps your choice and tries again.",
        "Gerade nicht synchronisiert; dieses Gerät behält deine Wahl und versucht es erneut.",
    )
    val nextDelay = lang.text("Countdown to the next episode", "Countdown bis zur nächsten Folge")
    abstract fun delayValue(seconds: Int): String
    val segmentsHeading = lang.text("Intros, credits and more", "Intros, Abspann und mehr")
    /** Segment key as in PlayerPrefs.SEGMENT_KEYS ("skip" is the intro). */
    abstract fun segmentName(key: String): String
    /** "ask", "auto" or "off". */
    abstract fun segmentMode(mode: String): String
    val audioLanguage = lang.text("Audio language", "Audiosprache")
    val audioFallbackLanguage = lang.text("Second audio language", "Zweite Audiosprache")
    val noLanguage = lang.text("None", "Keine")
    val subtitleLanguage = lang.text("Subtitle language", "Untertitelsprache")
    val subtitleMode = lang.text("Show subtitles", "Untertitel anzeigen")
    /** "subtitles" field value: "auto", "default", "smart", "off", "forced", "always". */
    abstract fun subtitleModeName(mode: String): String
    val serverProfile = lang.text("As in your Jellyfin profile", "Wie im Jellyfin-Profil")
    val anyLanguage = lang.text("Any language", "Beliebige Sprache")
    val originalLanguage = lang.text("Original language or file default", "Originalsprache oder Dateistandard")
    /** Language choice: "" (server profile, or none for "audioFallback"), "any", "original" or an ISO code. */
    fun languageChoice(code: String, field: String = "audio"): String = when (code) {
        "" -> if (field == "audioFallback") noLanguage else serverProfile
        "any" -> anyLanguage
        "original" -> originalLanguage
        else -> Locale.forLanguageTag(code).getDisplayLanguage(Locale.forLanguageTag(this.code))
            .takeIf { it.isNotBlank() && !it.equals(code, ignoreCase = true) }
            ?.replaceFirstChar { it.titlecase(Locale.forLanguageTag(this.code)) }
            ?: code
    }
    val shortcutsHeading = lang.text("Keyboard shortcuts", "Tastenkürzel")
    /** Name of a shortcut action ("toggle", "back", ...). */
    abstract fun shortcutAction(action: String): String
    val pressLetter = lang.text("Press a letter (Esc cancels)", "Buchstaben drücken (Esc bricht ab)")
    val changeShortcut = lang.text("Change", "Ändern")
    val resetShortcuts = lang.text("Reset shortcuts", "Tastenkürzel zurücksetzen")

    // Errors
    val errorHome = lang.text("Couldn't load the home page", "Startseite konnte nicht geladen werden")
    val errorRow = lang.text("Couldn't load this row", "Diese Reihe konnte nicht geladen werden")
    val errorLibraries = lang.text(
        "Couldn't load your libraries",
        "Deine Bibliotheken konnten nicht geladen werden",
    )
    val errorLibrary = lang.text("Couldn't load this library", "Diese Bibliothek konnte nicht geladen werden")
    val errorMovie = lang.text("Couldn't load the movie", "Film konnte nicht geladen werden")
    val errorShow = lang.text("Couldn't load the show", "Serie konnte nicht geladen werden")
    val errorEpisodes = lang.text("Couldn't load episodes", "Folgen konnten nicht geladen werden")
    val errorSearch = lang.text("Search failed", "Suche fehlgeschlagen")

    // Search
    val searchPlaceholder = lang.text("Movies, shows, episodes …", "Filme, Serien, Folgen …")
    val searchPrompt = lang.text("What do you want to watch?", "Was möchtest du schauen?")
    abstract fun nothingFound(term: String): String
    val groupMovies = lang.text("Movies", "Filme")
    val groupShows = lang.text("Shows", "Serien")
    val groupEpisodes = lang.text("Episodes", "Folgen")
    val groupCollections = lang.text("Collections", "Sammlungen")
    val groupVideos = lang.text("Videos", "Videos")
    val groupMusicVideos = lang.text("Music videos", "Musikvideos")

    // Series
    abstract fun playEpisode(season: Int, episode: Int): String
    abstract fun resumeEpisode(season: Int, episode: Int): String
    val noEpisodes = lang.text("No episodes", "Keine Folgen")
    val noDescription = lang.text("No description available.", "Keine Beschreibung vorhanden.")
    val specials = lang.text("Specials", "Specials")

    // Player
    val audio = lang.text("Audio", "Audio")
    val subtitles = lang.text("Subtitles", "Untertitel")
    val subtitlesOff = lang.text("Off", "Aus")
    val forced = lang.text("forced", "erzwungen")
    val external = lang.text("external", "extern")
    /** UI language as a BCP 47 tag, used for language names of tracks. */
    val code = requireNotNull(lang.storedCode)
    val skipIntro = lang.text("Skip intro", "Intro überspringen")
    val skipRecap = lang.text("Skip recap", "Rückblick überspringen")
    val skipOutro = lang.text("Skip credits", "Abspann überspringen")
    val skipPreview = lang.text("Skip preview", "Vorschau überspringen")
    val skipCommercial = lang.text("Skip commercial", "Werbung überspringen")
    val nextEpisode = lang.text("Next episode", "Nächste Folge")
    val nextVideo = lang.text("Next video (N)", "Nächstes Video (N)")
    val previousVideo = lang.text("Previous video (P)", "Vorheriges Video (P)")
    abstract fun nextEpisodeIn(seconds: Int): String
    abstract fun upcomingVideo(seconds: Int?): String
    val queue = lang.text("Play queue", "Warteschlange")
    val fullscreen = lang.text("Fullscreen (F)", "Vollbild (F)")
    val exitFullscreen = lang.text("Exit fullscreen (Esc)", "Vollbild verlassen (Esc)")
    val minimize = lang.text("Minimize (Ctrl+M)", "Minimieren (Strg+M)")
    val mute = lang.text("Mute (M)", "Ton aus (M)")
    val unmute = lang.text("Unmute (M)", "Ton an (M)")
    val pause = lang.text("Pause", "Pause")
    abstract fun rewind(seconds: Int): String
    abstract fun forward(seconds: Int): String
    val playbackFailed = lang.text("Playback failed", "Wiedergabe fehlgeschlagen")
    /** Key overview with the account's letters ([shortcuts] in PlayerPolicy.shortcutActions order). */
    abstract fun keyboardHelp(skipBackSeconds: Int, skipForwardSeconds: Int, shortcuts: String): String
    fun keyboardHelp(skipBackSeconds: Int, skipForwardSeconds: Int): String =
        keyboardHelp(skipBackSeconds, skipForwardSeconds, DEFAULT_SHORTCUTS)
    val volume = lang.text("Volume (↑/↓)", "Lautstärke (↑/↓)")
    val position = lang.text("Position (←/→, J/L)", "Position (←/→, J/L)")

    // Server discovery
    val foundInNetwork = lang.text("Found in your network", "Im Netzwerk gefunden")
    val searchingNetwork = lang.text("Searching the network …", "Suche im Netzwerk …")
    val enterAddress = lang.text("Or enter the address", "Oder Adresse eingeben")

    // History
    val history = lang.text("History", "Verlauf")
    val historyEmpty = lang.text("Nothing watched yet.", "Noch nichts geschaut.")
    val errorHistory = lang.text("Could not load the history", "Der Verlauf konnte nicht geladen werden")
    val today = lang.text("Today", "Heute")
    val yesterday = lang.text("Yesterday", "Gestern")
    /** Heading of an older day, e.g. "Saturday, December 5" (with the year when it is not this year). */
    abstract fun day(date: java.time.LocalDate, withYear: Boolean): String
    /** "at 17:37" after a time on the history page. */
    abstract fun atTime(time: String): String
}

private class CatalogStrings(lang: UiLanguage) : Strings(lang) {
    override fun latestIn(library: String) = lang.format("New in {0}", library)
    override fun minutesLeft(min: Int) = lang.format("{0} min left", min)
    override fun durationMinutes(min: Int) = lang.format("{0} min", min)
    override fun durationHoursMinutes(h: Int, min: Int) = if (min == 0) lang.format("{0} h", h) else lang.format("{0} h {1} min", h, min)
    override fun seasonEpisode(season: Int, episode: Int) = lang.format("S{0} · E{1}", season, episode)
    override fun episodeShort(episode: Int) = lang.format("E{0}", episode)
    override fun seasons(n: Int) = if (n == 1) lang.text("1 season") else lang.format("{0} seasons", n)
    override fun items(n: Int) = if (n == 1) lang.text("1 item") else lang.format("{0} items", n)
    override fun librarySortBy(sort: String) = lang.format("Sort by {0}", sort)
    override fun libraryWatchedStatus(status: String) = lang.format("Status · {0}", status)

    override fun signInTo(server: String) = lang.format("Sign in to {0}", server)

    override fun colorThemeName(theme: PlayerTheme) = when (theme) {
        PlayerTheme.PURPLE -> lang.text("Purple")
        PlayerTheme.BLUE -> lang.text("Blue")
        PlayerTheme.GREEN -> lang.text("Green")
        PlayerTheme.ORANGE -> lang.text("Orange")
        PlayerTheme.BOLD_BLUE -> lang.text("Bold Blue")
        PlayerTheme.OLED_BLACK -> lang.text("OLED Black")
        PlayerTheme.RED -> lang.text("Red")
        PlayerTheme.BROWN -> lang.text("Brown")
        PlayerTheme.TURQUOISE -> lang.text("Turquoise")
    }
    override fun episodeLimit(count: Int) = if (count == 0) lang.text("Never") else lang.format("After {0} episodes", count)
    override fun delayValue(seconds: Int) = if (seconds == 0) lang.text("Immediately") else lang.format("{0} s", seconds)
    override fun segmentName(key: String) = when (key) {
        "skip" -> lang.text("Intro")
        "outro" -> lang.text("Credits")
        "recap" -> lang.text("Recap")
        "preview" -> lang.text("Preview")
        "commercial" -> lang.text("Commercials")
        else -> key
    }
    override fun segmentMode(mode: String) = when (mode) {
        "ask" -> lang.text("Show skip button")
        "auto" -> lang.text("Skip automatically")
        "off" -> lang.text("Ignore")
        else -> mode
    }
    override fun subtitleModeName(mode: String) = when (mode) {
        "auto" -> lang.text("As in your Jellyfin profile")
        "default" -> lang.text("Default tracks")
        "smart" -> lang.text("When the audio is in another language")
        "off" -> lang.text("Never")
        "forced" -> lang.text("Only forced")
        "always" -> lang.text("Always")
        else -> mode
    }
    override fun shortcutAction(action: String) = when (action) {
        "toggle" -> lang.text("Play/pause")
        "back" -> lang.text("Skip back")
        "forward" -> lang.text("Skip forward")
        "mute" -> lang.text("Mute")
        "fullscreen" -> lang.text("Fullscreen")
        "skip" -> lang.text("Skip intro or credits")
        "next" -> lang.text("Next episode")
        "previous" -> lang.text("Previous episode")
        else -> action
    }

    override fun nothingFound(term: String) = lang.format("Nothing found for “{0}”", term)

    override fun playEpisode(season: Int, episode: Int) = lang.format("Play S{0} · E{1}", season, episode)
    override fun resumeEpisode(season: Int, episode: Int) = lang.format("Resume S{0} · E{1}", season, episode)

    override fun nextEpisodeIn(seconds: Int) = lang.format("Next episode in {0} s", seconds)
    override fun upcomingVideo(seconds: Int?) = if (seconds == null) lang.text("Next video") else lang.format("Next video in {0} s", seconds)
    override fun rewind(seconds: Int) = lang.format("Back {0} s (← / J)", seconds)
    override fun forward(seconds: Int) = lang.format("Forward {0} s (→ / L)", seconds)
    override fun keyboardHelp(skipBackSeconds: Int, skipForwardSeconds: Int, shortcuts: String): String {
        val k = keys(shortcuts)
        return lang.format("Space/{0} play/pause · ←/{1} −{2} s · →/{3} +{4} s · {5} next video · {6} previous video · {7} skip segment · PgUp/PgDn chapters · ↑/↓ volume · {8} mute · {9} fullscreen · Ctrl+M minimize · Esc back", k[0], k[1], skipBackSeconds, k[2], skipForwardSeconds, k[6], k[7], k[5], k[3], k[4])
    }
    private val fullDate = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(lang.locale)
    private val monthDay = if (lang === UiLanguage.ENGLISH) {
        DateTimeFormatter.ofPattern("EEEE, MMMM d", lang.locale)
    } else {
        DateTimeFormatter.ofLocalizedPattern("MMMMEEEEd").withLocale(lang.locale)
    }

    override fun day(date: java.time.LocalDate, withYear: Boolean): String =
        date.format(if (withYear) fullDate else monthDay)
    override fun atTime(time: String) = time
}

private val localizedStrings = Localized<Strings> { lang ->
    if (lang === UiLanguage.GERMAN) GermanStrings else CatalogStrings(lang)
}
val EnglishStrings: Strings get() = localizedStrings(UiLanguage.ENGLISH)

object GermanStrings : Strings(UiLanguage.GERMAN) {
    override fun latestIn(library: String) = "Neu in $library"
    override fun minutesLeft(min: Int) = "noch $min min"
    override fun durationMinutes(min: Int) = "$min min"
    override fun durationHoursMinutes(h: Int, min: Int) = if (min == 0) "$h h" else "$h h $min min"
    override fun seasonEpisode(season: Int, episode: Int) = "S$season · F$episode"
    override fun episodeShort(episode: Int) = "F$episode"
    override fun seasons(n: Int) = if (n == 1) "1 Staffel" else "$n Staffeln"
    override fun items(n: Int) = if (n == 1) "1 Titel" else "$n Titel"
    override fun librarySortBy(sort: String) = "Sortieren · $sort"
    override fun libraryWatchedStatus(status: String) = "Status · $status"

    override fun signInTo(server: String) = "Bei $server anmelden"

    override fun colorThemeName(theme: PlayerTheme) = when (theme) {
        PlayerTheme.PURPLE -> "Lila"
        PlayerTheme.BLUE -> "Blau"
        PlayerTheme.GREEN -> "Grün"
        PlayerTheme.ORANGE -> "Orange"
        PlayerTheme.BOLD_BLUE -> "Dunkelblau"
        PlayerTheme.OLED_BLACK -> "OLED-Schwarz"
        PlayerTheme.RED -> "Rot"
        PlayerTheme.BROWN -> "Braun"
        PlayerTheme.TURQUOISE -> "Türkis"
    }
    override fun episodeLimit(count: Int) = if (count == 0) "Nie" else "Nach $count Folgen"
    override fun delayValue(seconds: Int) = if (seconds == 0) "Sofort" else "$seconds s"
    override fun segmentName(key: String) = when (key) {
        "skip" -> "Intro"
        "outro" -> "Abspann"
        "recap" -> "Rückblick"
        "preview" -> "Vorschau"
        "commercial" -> "Werbung"
        else -> key
    }
    override fun segmentMode(mode: String) = when (mode) {
        "ask" -> "Überspringen-Knopf zeigen"
        "auto" -> "Automatisch überspringen"
        "off" -> "Ignorieren"
        else -> mode
    }
    override fun subtitleModeName(mode: String) = when (mode) {
        "auto" -> "Wie im Jellyfin-Profil"
        "default" -> "Standardspuren"
        "smart" -> "Wenn der Ton eine andere Sprache hat"
        "off" -> "Nie"
        "forced" -> "Nur erzwungene"
        "always" -> "Immer"
        else -> mode
    }
    override fun shortcutAction(action: String) = when (action) {
        "toggle" -> "Wiedergabe/Pause"
        "back" -> "Zurückspringen"
        "forward" -> "Vorspringen"
        "mute" -> "Ton aus"
        "fullscreen" -> "Vollbild"
        "skip" -> "Intro oder Abspann überspringen"
        "next" -> "Nächste Folge"
        "previous" -> "Vorherige Folge"
        else -> action
    }

    override fun nothingFound(term: String) = "Nichts gefunden für „$term“"

    override fun playEpisode(season: Int, episode: Int) = "S$season · F$episode abspielen"
    override fun resumeEpisode(season: Int, episode: Int) = "S$season · F$episode fortsetzen"

    override fun nextEpisodeIn(seconds: Int) = "Nächste Folge in $seconds s"
    override fun upcomingVideo(seconds: Int?) = if (seconds == null) "Nächstes Video" else "Nächstes Video in $seconds s"
    override fun rewind(seconds: Int) = "$seconds s zurück (← / J)"
    override fun forward(seconds: Int) = "$seconds s vor (→ / L)"
    override fun keyboardHelp(skipBackSeconds: Int, skipForwardSeconds: Int, shortcuts: String): String {
        val k = keys(shortcuts)
        return "Leertaste/${k[0]} Pause · ←/${k[1]} −$skipBackSeconds s · →/${k[2]} +$skipForwardSeconds s · ${k[6]} nächstes Video · " +
            "${k[7]} vorheriges Video · ${k[5]} Abschnitt überspringen · Bild↑/Bild↓ Kapitel · ↑/↓ Lautstärke · ${k[3]} Ton · ${k[4]} Vollbild · Strg+M minimieren · Esc zurück"
    }
    override fun day(date: java.time.LocalDate, withYear: Boolean): String =
        date.format(java.time.format.DateTimeFormatter.ofPattern(if (withYear) "EEEE, d. MMMM yyyy" else "EEEE, d. MMMM", Locale.GERMAN))
    override fun atTime(time: String) = "$time Uhr"
}

private const val DEFAULT_SHORTCUTS = PlayerPolicy.DEFAULT_SHORTCUTS

/** The eight shortcut letters as upper-case labels; a damaged value shows the defaults. */
private fun keys(shortcuts: String): List<String> =
    (shortcuts.takeIf { it.length == DEFAULT_SHORTCUTS.length } ?: DEFAULT_SHORTCUTS).map { it.uppercase() }

fun stringsFor(language: String = Locale.getDefault().toLanguageTag()): Strings = localizedStrings(language)

val LocalStrings = staticCompositionLocalOf<Strings> { EnglishStrings }
