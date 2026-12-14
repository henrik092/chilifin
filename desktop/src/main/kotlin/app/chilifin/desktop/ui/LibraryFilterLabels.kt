package app.chilifin.desktop.ui

import app.chilifin.player.browse.LibraryRules

/**
 * Texts of the library sort and filter controls. Kept apart from [Strings] like [BrowseLabels];
 * the language follows [Strings] (German for [GermanStrings], English otherwise). The wording
 * follows the web client's filter bar.
 */
interface LibraryFilterLabels {
    val filters: String
    fun filtersActive(count: Int): String
    val reset: String
    /** The entry that clears one filter. */
    val any: String
    val type: String
    val initial: String
    val genre: String
    val tag: String
    val audio: String
    val subtitles: String
    val resolution: String
    val minimumRating: String
    val year: String
    fun sort(key: String): String
    fun kind(key: String): String
    fun quality(key: String): String = when (key) {
        "4k" -> "4K"
        "hd" -> "HD"
        "sd" -> "SD"
        else -> key
    }
    fun menu(name: String, value: String): String = "$name · $value"
}

object EnglishLibraryFilterLabels : LibraryFilterLabels {
    override val filters = "Filters"
    override fun filtersActive(count: Int) = "Filters ($count)"
    override val reset = "Reset"
    override val any = "Any"
    override val type = "Type"
    override val initial = "Initial"
    override val genre = "Genre"
    override val tag = "Tag"
    override val audio = "Audio"
    override val subtitles = "Subtitles"
    override val resolution = "Resolution"
    override val minimumRating = "Minimum rating"
    override val year = "Year"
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

object GermanLibraryFilterLabels : LibraryFilterLabels {
    override val filters = "Filter"
    override fun filtersActive(count: Int) = "Filter ($count)"
    override val reset = "Zurücksetzen"
    override val any = "Alle"
    override val type = "Typ"
    override val initial = "Anfangsbuchstabe"
    override val genre = "Genre"
    override val tag = "Tag"
    override val audio = "Audio"
    override val subtitles = "Untertitel"
    override val resolution = "Auflösung"
    override val minimumRating = "Mindestwertung"
    override val year = "Jahr"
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
