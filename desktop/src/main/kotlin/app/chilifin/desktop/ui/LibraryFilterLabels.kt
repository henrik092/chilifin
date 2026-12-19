package app.chilifin.desktop.ui

import app.chilifin.player.browse.LibraryRules

/**
 * Texts of the library sort and filter controls. Kept apart from [Strings] like [BrowseLabels];
 * the language follows [Strings]. The wording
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

private class CatalogLibraryFilterLabels(private val lang: UiLanguage) : LibraryFilterLabels(lang) {
    override fun filtersActive(count: Int) = lang.format("Filters ({0})", count)
    override fun sort(key: String) = when (key) {
        LibraryRules.NAME -> lang.text("Name")
        LibraryRules.DATE_ADDED -> lang.text("Date added")
        LibraryRules.RATING -> lang.text("Rating")
        LibraryRules.RELEASE -> lang.text("Release")
        LibraryRules.RUNTIME -> lang.text("Runtime")
        LibraryRules.LAST_PLAYED -> lang.text("Last played")
        LibraryRules.PLAYS -> lang.text("Plays")
        LibraryRules.LAST_EPISODE_ADDED -> lang.text("Last episode added")
        else -> key
    }
    override fun kind(key: String) = when (key) {
        "Movie" -> lang.text("Movies")
        "Series" -> lang.text("Series")
        "Episode" -> lang.text("Episodes")
        "BoxSet" -> lang.text("Collections")
        "Video" -> lang.text("Videos")
        "MusicVideo" -> lang.text("Music videos")
        "MusicAlbum" -> lang.text("Albums")
        "Audio" -> lang.text("Tracks")
        "Playlist" -> lang.text("Playlists")
        "Person" -> lang.text("People")
        else -> key
    }
}

private val localizedLibraryFilterLabels = Localized<LibraryFilterLabels> { lang ->
    if (lang === UiLanguage.GERMAN) GermanLibraryFilterLabels else CatalogLibraryFilterLabels(lang)
}
val EnglishLibraryFilterLabels: LibraryFilterLabels get() = localizedLibraryFilterLabels(UiLanguage.ENGLISH)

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
    get() = localizedLibraryFilterLabels(lang)
