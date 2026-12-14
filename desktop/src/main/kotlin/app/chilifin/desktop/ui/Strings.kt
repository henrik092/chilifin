package app.chilifin.desktop.ui

import androidx.compose.runtime.staticCompositionLocalOf
import app.chilifin.player.PlayerPolicy
import app.chilifin.shared.browse.LibrarySort
import app.chilifin.shared.browse.WatchedFilter
import app.chilifin.shared.theme.PlayerTheme
import java.util.Locale

/**
 * All UI texts of the PC app. English is the default, German is used when the system language
 * is German (or with `--lang=de`). The wording follows the phone UI (strings_handy.xml).
 */
interface Strings {
    val home: String
    val search: String
    val library: String
    val account: String
    val back: String
    val tryAgain: String
    val cancel: String
    val play: String
    val resume: String
    val playFromStart: String
    val all: String
    val nothingHere: String
    val continueWatching: String
    val nextUp: String
    fun latestIn(library: String): String
    fun minutesLeft(min: Int): String
    fun durationMinutes(min: Int): String
    fun durationHoursMinutes(h: Int, min: Int): String
    fun seasonEpisode(season: Int, episode: Int): String
    fun episodeShort(episode: Int): String
    fun seasons(n: Int): String
    fun items(n: Int): String
    val watched: String

    // Library controls and favorite actions
    val libraryName: String
    val libraryDateAdded: String
    val libraryRating: String
    val libraryAscending: String
    val libraryDescending: String
    val libraryUnwatched: String
    val libraryFavorites: String
    fun librarySortBy(sort: String): String
    fun libraryWatchedStatus(status: String): String
    val addFavorite: String
    val removeFavorite: String
    val savingFavorite: String
    val errorFavorite: String

    fun librarySortLabel(sort: LibrarySort): String = when (sort) {
        LibrarySort.NAME -> libraryName
        LibrarySort.DATE_ADDED -> libraryDateAdded
        LibrarySort.RATING -> libraryRating
    }

    fun libraryWatchedLabel(filter: WatchedFilter): String = when (filter) {
        WatchedFilter.ALL -> all
        WatchedFilter.WATCHED -> watched
        WatchedFilter.UNWATCHED -> libraryUnwatched
    }

    // Sign-in
    val welcome: String
    val whichServer: String
    val serverAddress: String
    val serverAddressHint: String
    val connect: String
    val connecting: String
    val serverUnreachable: String
    val signIn: String
    fun signInTo(server: String): String
    val username: String
    val password: String
    val wrongCredentials: String
    val signInWithQuickConnect: String
    val quickConnectHint: String
    val quickConnectDisabled: String
    val waitingForConfirmation: String
    val otherServer: String
    val signInFailed: String

    // Account
    val signedInAs: String
    val server: String
    val signOut: String
    val version: String
    val player: String
    val colorTheme: String
    val colorThemeSync: String
    val colorThemeLocal: String
    val colorThemeUnsaved: String
    fun colorThemeName(theme: PlayerTheme): String
    val autoRenderer: String
    val audioOff: String
    val playbackSettings: String
    val autoPlayNext: String
    val stillWatching: String
    val askAfter: String
    fun episodeLimit(count: Int): String
    val skipBack: String
    val skipForward: String
    val resumeBack: String
    val minPause: String
    val skipDuration: String
    val qualityLimit: String
    val originalQuality: String
    val reserveAssSpace: String
    val cannotSave: String
    val playbackSpeed: String

    // Account player settings (synced) and device settings
    val accountPlayback: String
    val devicePlayback: String
    val settingsSynced: String
    val settingsPending: String
    val settingsLocal: String
    val nextDelay: String
    fun delayValue(seconds: Int): String
    val segmentsHeading: String
    /** Segment key as in PlayerPrefs.SEGMENT_KEYS ("skip" is the intro). */
    fun segmentName(key: String): String
    /** "ask", "auto" or "off". */
    fun segmentMode(mode: String): String
    val audioLanguage: String
    val subtitleLanguage: String
    val subtitleMode: String
    /** "subtitles" field value: "auto", "default", "smart", "off", "forced", "always". */
    fun subtitleModeName(mode: String): String
    val serverProfile: String
    val anyLanguage: String
    val originalLanguage: String
    /** Language choice: "" (server profile), "any", "original" or an ISO code. */
    fun languageChoice(code: String): String = when (code) {
        "" -> serverProfile
        "any" -> anyLanguage
        "original" -> originalLanguage
        else -> Locale.forLanguageTag(code).getDisplayLanguage(Locale.forLanguageTag(this.code))
            .takeIf { it.isNotBlank() && !it.equals(code, ignoreCase = true) }
            ?.replaceFirstChar { it.titlecase(Locale.forLanguageTag(this.code)) }
            ?: code
    }
    val shortcutsHeading: String
    /** Name of a shortcut action ("toggle", "back", ...). */
    fun shortcutAction(action: String): String
    val pressLetter: String
    val changeShortcut: String
    val resetShortcuts: String

    // Errors
    val errorHome: String
    val errorRow: String
    val errorLibraries: String
    val errorLibrary: String
    val errorMovie: String
    val errorShow: String
    val errorEpisodes: String
    val errorSearch: String

    // Search
    val searchPlaceholder: String
    val searchPrompt: String
    fun nothingFound(term: String): String
    val groupMovies: String
    val groupShows: String
    val groupEpisodes: String
    val groupCollections: String
    val groupVideos: String
    val groupMusicVideos: String

    // Series
    fun playEpisode(season: Int, episode: Int): String
    fun resumeEpisode(season: Int, episode: Int): String
    val noEpisodes: String
    val noDescription: String
    val specials: String

    // Player
    val audio: String
    val subtitles: String
    val subtitlesOff: String
    val forced: String
    val external: String
    /** UI language as an ISO 639-1 code, used for language names of tracks. */
    val code: String
    val skipIntro: String
    val skipRecap: String
    val skipOutro: String
    val skipPreview: String
    val skipCommercial: String
    val nextEpisode: String
    val nextVideo: String
    val previousVideo: String
    fun nextEpisodeIn(seconds: Int): String
    fun upcomingVideo(seconds: Int?): String
    val queue: String
    val fullscreen: String
    val exitFullscreen: String
    val minimize: String
    val mute: String
    val unmute: String
    val pause: String
    fun rewind(seconds: Int): String
    fun forward(seconds: Int): String
    val playbackFailed: String
    /** Key overview with the account's letters ([shortcuts] in PlayerPolicy.shortcutActions order). */
    fun keyboardHelp(skipBackSeconds: Int, skipForwardSeconds: Int, shortcuts: String): String
    fun keyboardHelp(skipBackSeconds: Int, skipForwardSeconds: Int): String =
        keyboardHelp(skipBackSeconds, skipForwardSeconds, DEFAULT_SHORTCUTS)
    val volume: String
    val position: String

    // Server discovery
    val foundInNetwork: String
    val searchingNetwork: String
    val enterAddress: String

    // History
    val history: String
    val historyEmpty: String
    val errorHistory: String
    val today: String
    val yesterday: String
    /** Heading of an older day, e.g. "Saturday, December 5" (with the year when it is not this year). */
    fun day(date: java.time.LocalDate, withYear: Boolean): String
    /** "at 17:37" after a time on the history page. */
    fun atTime(time: String): String
}

object EnglishStrings : Strings {
    override val home = "Home"
    override val search = "Search"
    override val library = "Library"
    override val account = "Account"
    override val back = "Back"
    override val tryAgain = "Try again"
    override val cancel = "Cancel"
    override val play = "Play"
    override val resume = "Resume"
    override val playFromStart = "Play from start"
    override val all = "All"
    override val nothingHere = "Nothing here."
    override val continueWatching = "Continue watching"
    override val nextUp = "Next up"
    override fun latestIn(library: String) = "New in $library"
    override fun minutesLeft(min: Int) = "$min min left"
    override fun durationMinutes(min: Int) = "$min min"
    override fun durationHoursMinutes(h: Int, min: Int) = if (min == 0) "$h h" else "$h h $min min"
    override fun seasonEpisode(season: Int, episode: Int) = "S$season · E$episode"
    override fun episodeShort(episode: Int) = "E$episode"
    override fun seasons(n: Int) = if (n == 1) "1 season" else "$n seasons"
    override fun items(n: Int) = if (n == 1) "1 item" else "$n items"
    override val watched = "Watched"
    override val libraryName = "Name"
    override val libraryDateAdded = "Date added"
    override val libraryRating = "Rating"
    override val libraryAscending = "↑ Ascending"
    override val libraryDescending = "↓ Descending"
    override val libraryUnwatched = "Unwatched"
    override val libraryFavorites = "Favorites only"
    override fun librarySortBy(sort: String) = "Sort by $sort"
    override fun libraryWatchedStatus(status: String) = "Status · $status"
    override val addFavorite = "Add to favorites"
    override val removeFavorite = "Remove from favorites"
    override val savingFavorite = "Saving favorite…"
    override val errorFavorite = "Couldn't confirm the favorite change"

    override val welcome = "Welcome to ChiliFin"
    override val whichServer = "Which Jellyfin server do you want to connect to?"
    override val serverAddress = "Server address"
    override val serverAddressHint = "e.g. 192.168.1.10:8096"
    override val connect = "Connect"
    override val connecting = "Connecting …"
    override val serverUnreachable = "No Jellyfin server found at this address"
    override val signIn = "Sign in"
    override fun signInTo(server: String) = "Sign in to $server"
    override val username = "Username"
    override val password = "Password"
    override val wrongCredentials = "Wrong username or password"
    override val signInWithQuickConnect = "Sign in with Quick Connect"
    override val quickConnectHint = "Enter this code in a signed-in Jellyfin app or in the browser under User → Quick Connect."
    override val quickConnectDisabled = "Quick Connect is turned off on this server"
    override val waitingForConfirmation = "Waiting for confirmation …"
    override val otherServer = "Other server"
    override val signInFailed = "Sign-in failed"

    override val signedInAs = "Signed in as"
    override val server = "Server"
    override val signOut = "Sign out"
    override val version = "Version"
    override val player = "Player"
    override val colorTheme = "Color theme"
    override val colorThemeSync = "Syncs across ChiliFin devices using this Jellyfin account."
    override val colorThemeLocal = "Using the local theme. Sync failed."
    override val colorThemeUnsaved = "Could not save this theme on this device. ChiliFin will retry."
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
    override val autoRenderer = "Automatic (OpenGL or software)"
    override val audioOff = "Audio off"
    override val playbackSettings = "Playback"
    override val autoPlayNext = "Play the next episode automatically"
    override val stillWatching = "Still watching?"
    override val askAfter = "Ask “Still watching?”"
    override fun episodeLimit(count: Int) = if (count == 0) "Never" else "After $count episodes"
    override val skipBack = "Skip back"
    override val skipForward = "Skip forward"
    override val resumeBack = "Skip back on resume"
    override val minPause = "Minimum pause"
    override val skipDuration = "Show the skip button for"
    override val qualityLimit = "Streaming bitrate limit"
    override val originalQuality = "No limit"
    override val reserveAssSpace = "Keep controls below the picture for ASS subtitles"
    override val cannotSave = "Could not save your settings."
    override val accountPlayback = "Player (your account)"
    override val devicePlayback = "This device"
    override val settingsSynced = "Saved in your Jellyfin account and used on all your devices."
    override val settingsPending = "Saving to your Jellyfin account …"
    override val settingsLocal = "Not synced right now; this device keeps your choice and tries again."
    override val nextDelay = "Countdown to the next episode"
    override fun delayValue(seconds: Int) = if (seconds == 0) "Immediately" else "$seconds s"
    override val segmentsHeading = "Intros, credits and more"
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
    override val audioLanguage = "Audio language"
    override val subtitleLanguage = "Subtitle language"
    override val subtitleMode = "Show subtitles"
    override fun subtitleModeName(mode: String) = when (mode) {
        "auto" -> "As in your Jellyfin profile"
        "default" -> "Default tracks"
        "smart" -> "When the audio is in another language"
        "off" -> "Never"
        "forced" -> "Only forced"
        "always" -> "Always"
        else -> mode
    }
    override val serverProfile = "As in your Jellyfin profile"
    override val anyLanguage = "Any language"
    override val originalLanguage = "Original language or file default"
    override val shortcutsHeading = "Keyboard shortcuts"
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
    override val pressLetter = "Press a letter (Esc cancels)"
    override val changeShortcut = "Change"
    override val resetShortcuts = "Reset shortcuts"
    override val playbackSpeed = "Playback speed"

    override val errorHome = "Couldn't load the home page"
    override val errorRow = "Couldn't load this row"
    override val errorLibraries = "Couldn't load your libraries"
    override val errorLibrary = "Couldn't load this library"
    override val errorMovie = "Couldn't load the movie"
    override val errorShow = "Couldn't load the show"
    override val errorEpisodes = "Couldn't load episodes"
    override val errorSearch = "Search failed"

    override val searchPlaceholder = "Movies, shows, episodes …"
    override val searchPrompt = "What do you want to watch?"
    override fun nothingFound(term: String) = "Nothing found for “$term”"
    override val groupMovies = "Movies"
    override val groupShows = "Shows"
    override val groupEpisodes = "Episodes"
    override val groupCollections = "Collections"
    override val groupVideos = "Videos"
    override val groupMusicVideos = "Music videos"

    override fun playEpisode(season: Int, episode: Int) = "Play S$season · E$episode"
    override fun resumeEpisode(season: Int, episode: Int) = "Resume S$season · E$episode"
    override val noEpisodes = "No episodes"
    override val noDescription = "No description available."
    override val specials = "Specials"

    override val audio = "Audio"
    override val subtitles = "Subtitles"
    override val subtitlesOff = "Off"
    override val forced = "forced"
    override val external = "external"
    override val code = "en"
    override val skipIntro = "Skip intro"
    override val skipRecap = "Skip recap"
    override val skipOutro = "Skip credits"
    override val skipPreview = "Skip preview"
    override val skipCommercial = "Skip commercial"
    override val nextEpisode = "Next episode"
    override val nextVideo = "Next video (N)"
    override val previousVideo = "Previous video (P)"
    override fun nextEpisodeIn(seconds: Int) = "Next episode in $seconds s"
    override fun upcomingVideo(seconds: Int?) = if (seconds == null) "Next video" else "Next video in $seconds s"
    override val queue = "Play queue"
    override val fullscreen = "Fullscreen (F)"
    override val exitFullscreen = "Exit fullscreen (Esc)"
    override val minimize = "Minimize (Ctrl+M)"
    override val mute = "Mute (M)"
    override val unmute = "Unmute (M)"
    override val pause = "Pause"
    override fun rewind(seconds: Int) = "Back $seconds s (← / J)"
    override fun forward(seconds: Int) = "Forward $seconds s (→ / L)"
    override val playbackFailed = "Playback failed"
    override fun keyboardHelp(skipBackSeconds: Int, skipForwardSeconds: Int, shortcuts: String): String {
        val k = keys(shortcuts)
        return "Space/${k[0]} play/pause · ←/${k[1]} −$skipBackSeconds s · →/${k[2]} +$skipForwardSeconds s · ${k[6]} next video · " +
            "${k[7]} previous video · ${k[5]} skip segment · PgUp/PgDn chapters · ↑/↓ volume · ${k[3]} mute · ${k[4]} fullscreen · Ctrl+M minimize · Esc back"
    }
    override val volume = "Volume (↑/↓)"
    override val position = "Position (←/→, J/L)"
    override val foundInNetwork = "Found in your network"
    override val searchingNetwork = "Searching the network …"
    override val enterAddress = "Or enter the address"
    override val history = "History"
    override val historyEmpty = "Nothing watched yet."
    override val errorHistory = "Could not load the history"
    override val today = "Today"
    override val yesterday = "Yesterday"
    override fun day(date: java.time.LocalDate, withYear: Boolean): String =
        date.format(java.time.format.DateTimeFormatter.ofPattern(if (withYear) "EEEE, MMMM d, yyyy" else "EEEE, MMMM d", Locale.ENGLISH))
    override fun atTime(time: String) = time
}

object GermanStrings : Strings {
    override val home = "Start"
    override val search = "Suche"
    override val library = "Bibliothek"
    override val account = "Konto"
    override val back = "Zurück"
    override val tryAgain = "Nochmal versuchen"
    override val cancel = "Abbrechen"
    override val play = "Abspielen"
    override val resume = "Fortsetzen"
    override val playFromStart = "Von vorn"
    override val all = "Alle"
    override val nothingHere = "Hier ist nichts."
    override val continueWatching = "Weiterschauen"
    override val nextUp = "Als Nächstes"
    override fun latestIn(library: String) = "Neu in $library"
    override fun minutesLeft(min: Int) = "noch $min min"
    override fun durationMinutes(min: Int) = "$min min"
    override fun durationHoursMinutes(h: Int, min: Int) = if (min == 0) "$h h" else "$h h $min min"
    override fun seasonEpisode(season: Int, episode: Int) = "S$season · F$episode"
    override fun episodeShort(episode: Int) = "F$episode"
    override fun seasons(n: Int) = if (n == 1) "1 Staffel" else "$n Staffeln"
    override fun items(n: Int) = if (n == 1) "1 Titel" else "$n Titel"
    override val watched = "Gesehen"
    override val libraryName = "Name"
    override val libraryDateAdded = "Hinzugefügt"
    override val libraryRating = "Bewertung"
    override val libraryAscending = "↑ Aufsteigend"
    override val libraryDescending = "↓ Absteigend"
    override val libraryUnwatched = "Ungesehen"
    override val libraryFavorites = "Nur Favoriten"
    override fun librarySortBy(sort: String) = "Sortieren · $sort"
    override fun libraryWatchedStatus(status: String) = "Status · $status"
    override val addFavorite = "Zu Favoriten hinzufügen"
    override val removeFavorite = "Aus Favoriten entfernen"
    override val savingFavorite = "Favorit wird gespeichert…"
    override val errorFavorite = "Favoritenänderung konnte nicht bestätigt werden"

    override val welcome = "Willkommen bei ChiliFin"
    override val whichServer = "Mit welchem Jellyfin-Server möchtest du dich verbinden?"
    override val serverAddress = "Serveradresse"
    override val serverAddressHint = "z. B. 192.168.1.10:8096"
    override val connect = "Verbinden"
    override val connecting = "Verbinde …"
    override val serverUnreachable = "Unter dieser Adresse antwortet kein Jellyfin-Server"
    override val signIn = "Anmelden"
    override fun signInTo(server: String) = "Bei $server anmelden"
    override val username = "Benutzername"
    override val password = "Passwort"
    override val wrongCredentials = "Benutzername oder Passwort falsch"
    override val signInWithQuickConnect = "Mit Quick Connect anmelden"
    override val quickConnectHint = "Gib diesen Code in einer angemeldeten Jellyfin-App oder im Browser unter Benutzer → Quick Connect ein."
    override val quickConnectDisabled = "Quick Connect ist auf diesem Server ausgeschaltet"
    override val waitingForConfirmation = "Warte auf Bestätigung …"
    override val otherServer = "Anderer Server"
    override val signInFailed = "Anmeldung fehlgeschlagen"

    override val signedInAs = "Angemeldet als"
    override val server = "Server"
    override val signOut = "Abmelden"
    override val version = "Version"
    override val player = "Player"
    override val colorTheme = "Farbschema"
    override val colorThemeSync = "Gilt auf allen ChiliFin-Geräten mit diesem Jellyfin-Konto."
    override val colorThemeLocal = "Lokales Farbschema aktiv. Synchronisierung fehlgeschlagen."
    override val colorThemeUnsaved = "Das Farbschema konnte auf diesem Gerät nicht gespeichert werden. ChiliFin versucht es erneut."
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
    override val autoRenderer = "Automatisch (OpenGL oder Software)"
    override val audioOff = "Ton aus"
    override val playbackSettings = "Wiedergabe"
    override val autoPlayNext = "Nächste Folge automatisch abspielen"
    override val stillWatching = "Schaust du noch?"
    override val askAfter = "„Schaust du noch?“ fragen"
    override fun episodeLimit(count: Int) = if (count == 0) "Nie" else "Nach $count Folgen"
    override val skipBack = "Zurückspringen"
    override val skipForward = "Vorspringen"
    override val resumeBack = "Beim Fortsetzen zurückspringen"
    override val minPause = "Mindestdauer der Pause"
    override val skipDuration = "Überspringen-Knopf anzeigen für"
    override val qualityLimit = "Maximale Streaming-Bitrate"
    override val originalQuality = "Unbegrenzt"
    override val reserveAssSpace = "Bei ASS-Untertiteln Bedienelemente unter dem Bild anzeigen"
    override val cannotSave = "Die Einstellungen konnten nicht gespeichert werden."
    override val accountPlayback = "Player (dein Konto)"
    override val devicePlayback = "Dieses Gerät"
    override val settingsSynced = "In deinem Jellyfin-Konto gespeichert und auf allen deinen Geräten genutzt."
    override val settingsPending = "Wird in deinem Jellyfin-Konto gespeichert …"
    override val settingsLocal = "Gerade nicht synchronisiert; dieses Gerät behält deine Wahl und versucht es erneut."
    override val nextDelay = "Countdown bis zur nächsten Folge"
    override fun delayValue(seconds: Int) = if (seconds == 0) "Sofort" else "$seconds s"
    override val segmentsHeading = "Intros, Abspann und mehr"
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
    override val audioLanguage = "Audiosprache"
    override val subtitleLanguage = "Untertitelsprache"
    override val subtitleMode = "Untertitel anzeigen"
    override fun subtitleModeName(mode: String) = when (mode) {
        "auto" -> "Wie im Jellyfin-Profil"
        "default" -> "Standardspuren"
        "smart" -> "Wenn der Ton eine andere Sprache hat"
        "off" -> "Nie"
        "forced" -> "Nur erzwungene"
        "always" -> "Immer"
        else -> mode
    }
    override val serverProfile = "Wie im Jellyfin-Profil"
    override val anyLanguage = "Beliebige Sprache"
    override val originalLanguage = "Originalsprache oder Dateistandard"
    override val shortcutsHeading = "Tastenkürzel"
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
    override val pressLetter = "Buchstaben drücken (Esc bricht ab)"
    override val changeShortcut = "Ändern"
    override val resetShortcuts = "Tastenkürzel zurücksetzen"
    override val playbackSpeed = "Geschwindigkeit"

    override val errorHome = "Startseite konnte nicht geladen werden"
    override val errorRow = "Diese Reihe konnte nicht geladen werden"
    override val errorLibraries = "Deine Bibliotheken konnten nicht geladen werden"
    override val errorLibrary = "Diese Bibliothek konnte nicht geladen werden"
    override val errorMovie = "Film konnte nicht geladen werden"
    override val errorShow = "Serie konnte nicht geladen werden"
    override val errorEpisodes = "Folgen konnten nicht geladen werden"
    override val errorSearch = "Suche fehlgeschlagen"

    override val searchPlaceholder = "Filme, Serien, Folgen …"
    override val searchPrompt = "Was möchtest du schauen?"
    override fun nothingFound(term: String) = "Nichts gefunden für „$term“"
    override val groupMovies = "Filme"
    override val groupShows = "Serien"
    override val groupEpisodes = "Folgen"
    override val groupCollections = "Sammlungen"
    override val groupVideos = "Videos"
    override val groupMusicVideos = "Musikvideos"

    override fun playEpisode(season: Int, episode: Int) = "S$season · F$episode abspielen"
    override fun resumeEpisode(season: Int, episode: Int) = "S$season · F$episode fortsetzen"
    override val noEpisodes = "Keine Folgen"
    override val noDescription = "Keine Beschreibung vorhanden."
    override val specials = "Specials"

    override val audio = "Audio"
    override val subtitles = "Untertitel"
    override val subtitlesOff = "Aus"
    override val forced = "erzwungen"
    override val external = "extern"
    override val code = "de"
    override val skipIntro = "Intro überspringen"
    override val skipRecap = "Rückblick überspringen"
    override val skipOutro = "Abspann überspringen"
    override val skipPreview = "Vorschau überspringen"
    override val skipCommercial = "Werbung überspringen"
    override val nextEpisode = "Nächste Folge"
    override val nextVideo = "Nächstes Video (N)"
    override val previousVideo = "Vorheriges Video (P)"
    override fun nextEpisodeIn(seconds: Int) = "Nächste Folge in $seconds s"
    override fun upcomingVideo(seconds: Int?) = if (seconds == null) "Nächstes Video" else "Nächstes Video in $seconds s"
    override val queue = "Warteschlange"
    override val fullscreen = "Vollbild (F)"
    override val exitFullscreen = "Vollbild verlassen (Esc)"
    override val minimize = "Minimieren (Strg+M)"
    override val mute = "Ton aus (M)"
    override val unmute = "Ton an (M)"
    override val pause = "Pause"
    override fun rewind(seconds: Int) = "$seconds s zurück (← / J)"
    override fun forward(seconds: Int) = "$seconds s vor (→ / L)"
    override val playbackFailed = "Wiedergabe fehlgeschlagen"
    override fun keyboardHelp(skipBackSeconds: Int, skipForwardSeconds: Int, shortcuts: String): String {
        val k = keys(shortcuts)
        return "Leertaste/${k[0]} Pause · ←/${k[1]} −$skipBackSeconds s · →/${k[2]} +$skipForwardSeconds s · ${k[6]} nächstes Video · " +
            "${k[7]} vorheriges Video · ${k[5]} Abschnitt überspringen · Bild↑/Bild↓ Kapitel · ↑/↓ Lautstärke · ${k[3]} Ton · ${k[4]} Vollbild · Strg+M minimieren · Esc zurück"
    }
    override val volume = "Lautstärke (↑/↓)"
    override val position = "Position (←/→, J/L)"
    override val foundInNetwork = "Im Netzwerk gefunden"
    override val searchingNetwork = "Suche im Netzwerk …"
    override val enterAddress = "Oder Adresse eingeben"
    override val history = "Verlauf"
    override val historyEmpty = "Noch nichts geschaut."
    override val errorHistory = "Der Verlauf konnte nicht geladen werden"
    override val today = "Heute"
    override val yesterday = "Gestern"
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
