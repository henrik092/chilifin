package app.chilifin.desktop.ui

import app.chilifin.player.browse.LibraryRules

/**
 * Texts of the library sort and filter controls. Kept apart from [Strings] like [BrowseLabels];
 * the language follows [Strings] (German for [GermanStrings], English otherwise). The wording
 * follows the web client's filter bar.
 */
sealed class LibraryFilterLabels(lang: UiLanguage) {
    val filters = lang.text("Filters", "Filter")
    abstract fun filtersActive(count: Int): String
    val reset = lang.text("Reset", "Zurücksetzen")
    /** The entry that clears one filter. */
    val any = lang.text("Any", "Alle")
    val type = lang.text("Type", "Typ")
    val initial = lang.text("Initial", "Anfangsbuchstabe")
    val genre = lang.text("Genre", "Genre")
    val tag = lang.text("Tag", "Tag")
    val audio = lang.text("Audio", "Audio")
    val subtitles = lang.text("Subtitles", "Untertitel")
    val resolution = lang.text("Resolution", "Auflösung")
    val minimumRating = lang.text("Minimum rating", "Mindestwertung")
    val year = lang.text("Year", "Jahr")
    abstract fun sort(key: String): String
    abstract fun kind(key: String): String
    fun quality(key: String): String = when (key) {
        "4k" -> "4K"
        "hd" -> "HD"
        "sd" -> "SD"
        else -> key
    }
    fun menu(name: String, value: String): String = "$name · $value"
}

object EnglishLibraryFilterLabels : LibraryFilterLabels(UiLanguage.ENGLISH) {
    override fun filtersActive(count: Int) = "Filters ($count)"
    override fun sort(key: String) = when (key) {
        LibraryRules.NAME -> "Name"
        LibraryRules.DATE_ADDED -> "Date added"
        LibraryRules.RATING -> "Rating"
        LibraryRules.RELEASE -> "Release"
        LibraryRules.RUNTIME -> "Runtime"
        LibraryRules.LAST_PLAYED -> "Last played"
        LibraryRules.PLAYS -> "Plays"
        LibraryRules.LAST_EPISODE_ADDED -> "Last episode added"
        else -> key
    }
    override fun kind(key: String) = when (key) {
        "Movie" -> "Movies"
        "Series" -> "Series"
        "Episode" -> "Episodes"
        "BoxSet" -> "Collections"
        "Video" -> "Videos"
        "MusicVideo" -> "Music videos"
        "MusicAlbum" -> "Albums"
        "Audio" -> "Tracks"
        "Playlist" -> "Playlists"
        "Person" -> "People"
        else -> key
    }
}

object GermanLibraryFilterLabels : LibraryFilterLabels(UiLanguage.GERMAN) {
    override fun filtersActive(count: Int) = "Filter ($count)"
    override fun sort(key: String) = when (key) {
        LibraryRules.NAME -> "Name"
        LibraryRules.DATE_ADDED -> "Hinzugefügt"
        LibraryRules.RATING -> "Bewertung"
        LibraryRules.RELEASE -> "Premiere"
        LibraryRules.RUNTIME -> "Laufzeit"
        LibraryRules.LAST_PLAYED -> "Zuletzt gespielt"
        LibraryRules.PLAYS -> "Wiedergaben"
        LibraryRules.LAST_EPISODE_ADDED -> "Neueste Folge"
        else -> key
    }
    override fun kind(key: String) = when (key) {
        "Movie" -> "Filme"
        "Series" -> "Serien"
        "Episode" -> "Folgen"
        "BoxSet" -> "Sammlungen"
        "Video" -> "Videos"
        "MusicVideo" -> "Musikvideos"
        "MusicAlbum" -> "Alben"
        "Audio" -> "Musiktitel"
        "Playlist" -> "Playlists"
        "Person" -> "Personen"
        else -> key
    }
}

/** The library filter texts in the language of these [Strings]. */
val Strings.filters: LibraryFilterLabels
    get() = if (this === GermanStrings) GermanLibraryFilterLabels else EnglishLibraryFilterLabels
