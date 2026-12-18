package app.chilifin.desktop.ui

import androidx.compose.runtime.staticCompositionLocalOf
import app.chilifin.player.PlayerPolicy
import app.chilifin.shared.theme.PlayerTheme
import java.util.Locale

/**
 * All UI texts of the PC app. English is the default, German is used when the system language
 * is German (or with `--lang=de`). The wording follows the phone UI (strings_handy.xml).
 */
sealed class Strings(lang: UiLanguage) {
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
    /** UI language as an ISO 639-1 code, used for language names of tracks. */
    val code = lang.text("en", "de")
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

object EnglishStrings : Strings(UiLanguage.ENGLISH) {
    override fun latestIn(library: String) = "New in $library"
    override fun minutesLeft(min: Int) = "$min min left"
    override fun durationMinutes(min: Int) = "$min min"
    override fun durationHoursMinutes(h: Int, min: Int) = if (min == 0) "$h h" else "$h h $min min"
    override fun seasonEpisode(season: Int, episode: Int) = "S$season · E$episode"
    override fun episodeShort(episode: Int) = "E$episode"
    override fun seasons(n: Int) = if (n == 1) "1 season" else "$n seasons"
    override fun items(n: Int) = if (n == 1) "1 item" else "$n items"
    override fun librarySortBy(sort: String) = "Sort by $sort"
    override fun libraryWatchedStatus(status: String) = "Status · $status"

    override fun signInTo(server: String) = "Sign in to $server"

    override fun colorThemeName(theme: PlayerTheme) = when (theme) {
        PlayerTheme.PURPLE -> "Purple"
        PlayerTheme.BLUE -> "Blue"
        PlayerTheme.GREEN -> "Green"
        PlayerTheme.ORANGE -> "Orange"
        PlayerTheme.BOLD_BLUE -> "Bold Blue"
        PlayerTheme.OLED_BLACK -> "OLED Black"
        PlayerTheme.RED -> "Red"
        PlayerTheme.BROWN -> "Brown"
        PlayerTheme.TURQUOISE -> "Turquoise"
    }
    override fun episodeLimit(count: Int) = if (count == 0) "Never" else "After $count episodes"
    override fun delayValue(seconds: Int) = if (seconds == 0) "Immediately" else "$seconds s"
    override fun segmentName(key: String) = when (key) {
        "skip" -> "Intro"
        "outro" -> "Credits"
        "recap" -> "Recap"
        "preview" -> "Preview"
        "commercial" -> "Commercials"
        else -> key
    }
    override fun segmentMode(mode: String) = when (mode) {
        "ask" -> "Show skip button"
        "auto" -> "Skip automatically"
        "off" -> "Ignore"
        else -> mode
    }
    override fun subtitleModeName(mode: String) = when (mode) {
        "auto" -> "As in your Jellyfin profile"
        "default" -> "Default tracks"
        "smart" -> "When the audio is in another language"
        "off" -> "Never"
        "forced" -> "Only forced"
        "always" -> "Always"
        else -> mode
    }
    override fun shortcutAction(action: String) = when (action) {
        "toggle" -> "Play/pause"
        "back" -> "Skip back"
        "forward" -> "Skip forward"
        "mute" -> "Mute"
        "fullscreen" -> "Fullscreen"
        "skip" -> "Skip intro or credits"
        "next" -> "Next episode"
        "previous" -> "Previous episode"
        else -> action
    }

    override fun nothingFound(term: String) = "Nothing found for “$term”"

    override fun playEpisode(season: Int, episode: Int) = "Play S$season · E$episode"
    override fun resumeEpisode(season: Int, episode: Int) = "Resume S$season · E$episode"

    override fun nextEpisodeIn(seconds: Int) = "Next episode in $seconds s"
    override fun upcomingVideo(seconds: Int?) = if (seconds == null) "Next video" else "Next video in $seconds s"
    override fun rewind(seconds: Int) = "Back $seconds s (← / J)"
    override fun forward(seconds: Int) = "Forward $seconds s (→ / L)"
    override fun keyboardHelp(skipBackSeconds: Int, skipForwardSeconds: Int, shortcuts: String): String {
        val k = keys(shortcuts)
        return "Space/${k[0]} play/pause · ←/${k[1]} −$skipBackSeconds s · →/${k[2]} +$skipForwardSeconds s · ${k[6]} next video · " +
            "${k[7]} previous video · ${k[5]} skip segment · PgUp/PgDn chapters · ↑/↓ volume · ${k[3]} mute · ${k[4]} fullscreen · Ctrl+M minimize · Esc back"
    }
    override fun day(date: java.time.LocalDate, withYear: Boolean): String =
        date.format(java.time.format.DateTimeFormatter.ofPattern(if (withYear) "EEEE, MMMM d, yyyy" else "EEEE, MMMM d", Locale.ENGLISH))
    override fun atTime(time: String) = time
}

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

/** German if the language is German, otherwise English. */
fun stringsFor(language: String = Locale.getDefault().language): Strings =
    if (language.lowercase().startsWith("de")) GermanStrings else EnglishStrings

val LocalStrings = staticCompositionLocalOf<Strings> { EnglishStrings }
