package app.chilifin.desktop.ui

/**
 * Texts of the favorites page, the watched toggle and the detail rows (trailers, extras, similar
 * titles). Kept apart from [Strings] so these features can grow without touching the big file;
 * the language follows [Strings] (German for [GermanStrings], English otherwise).
 */
interface BrowseLabels {
    val customize: String
    val moveUp: String
    val moveDown: String
    val episodeOptions: String
    val favorites: String
    val favoritesEmpty: String
    val errorFavorites: String
    val markWatched: String
    val markUnwatched: String
    val savingWatched: String
    val errorWatched: String
    val trailersAndExtras: String
    val trailer: String
    val similar: String
    val errorDetailExtras: String
}

object EnglishBrowseLabels : BrowseLabels {
    override val customize = "Customize home"
    override val moveUp = "Move up"
    override val moveDown = "Move down"
    override val episodeOptions = "Episode details, version and tracks"
    override val favorites = "Favorites"
    override val favoritesEmpty = "No favorites yet. Mark a title as a favorite on its page."
    override val errorFavorites = "Couldn't load favorites"
    override val markWatched = "Mark as watched"
    override val markUnwatched = "Mark as unwatched"
    override val savingWatched = "Saving…"
    override val errorWatched = "Couldn't confirm the watched change"
    override val trailersAndExtras = "Trailers and extras"
    override val trailer = "Trailer"
    override val similar = "Similar titles"
    override val errorDetailExtras = "Some extras couldn't be loaded"
}

object GermanBrowseLabels : BrowseLabels {
    override val customize = "Startseite anpassen"
    override val moveUp = "Nach oben"
    override val moveDown = "Nach unten"
    override val episodeOptions = "Folgendetails, Version und Spuren"
    override val favorites = "Favoriten"
    override val favoritesEmpty = "Noch keine Favoriten. Markiere einen Titel auf seiner Seite als Favorit."
    override val errorFavorites = "Favoriten konnten nicht geladen werden"
    override val markWatched = "Als gesehen markieren"
    override val markUnwatched = "Als ungesehen markieren"
    override val savingWatched = "Wird gespeichert …"
    override val errorWatched = "Gesehen-Status konnte nicht bestätigt werden"
    override val trailersAndExtras = "Trailer und Extras"
    override val trailer = "Trailer"
    override val similar = "Ähnliche Titel"
    override val errorDetailExtras = "Einige Extras konnten nicht geladen werden"
}

/** The browse texts in the language of these [Strings]. */
val Strings.browse: BrowseLabels
    get() = if (this === GermanStrings) GermanBrowseLabels else EnglishBrowseLabels
