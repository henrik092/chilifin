package app.chilifin.desktop.ui

/**
 * Texts of the favorites page, the watched toggle and the detail rows (trailers, extras, similar
 * titles). Kept apart from [Strings] so these features can grow without touching the big file;
 * the language follows [Strings].
 */
sealed class BrowseLabels(lang: UiLanguage) {
    val customize = lang.text("Customize home", "Startseite anpassen")
    val moveUp = lang.text("Move up", "Nach oben")
    val moveDown = lang.text("Move down", "Nach unten")
    val episodeOptions = lang.text("Episode details, version and tracks", "Folgendetails, Version und Spuren")
    val favorites = lang.text("Favorites", "Favoriten")
    val favoritesEmpty = lang.text(
        "No favorites yet. Mark a title as a favorite on its page.",
        "Noch keine Favoriten. Markiere einen Titel auf seiner Seite als Favorit.",
    )
    val errorFavorites = lang.text("Couldn't load favorites", "Favoriten konnten nicht geladen werden")
    val markWatched = lang.text("Mark as watched", "Als gesehen markieren")
    val markUnwatched = lang.text("Mark as unwatched", "Als ungesehen markieren")
    val savingWatched = lang.text("Saving…", "Wird gespeichert …")
    val errorWatched = lang.text(
        "Couldn't confirm the watched change",
        "Gesehen-Status konnte nicht bestätigt werden",
    )
    val trailersAndExtras = lang.text("Trailers and extras", "Trailer und Extras")
    val trailer = lang.text("Trailer", "Trailer")
    val similar = lang.text("Similar titles", "Ähnliche Titel")
    val errorDetailExtras = lang.text(
        "Some extras couldn't be loaded",
        "Einige Extras konnten nicht geladen werden",
    )
    val folder = lang.text("Folder", "Ordner")
    val errorVideo = lang.text("Couldn't load the video", "Video konnte nicht geladen werden")
}

private class CatalogBrowseLabels(lang: UiLanguage) : BrowseLabels(lang)

private val localizedBrowseLabels = Localized<BrowseLabels> { lang ->
    if (lang === UiLanguage.GERMAN) GermanBrowseLabels else CatalogBrowseLabels(lang)
}
val EnglishBrowseLabels: BrowseLabels get() = localizedBrowseLabels(UiLanguage.ENGLISH)

object GermanBrowseLabels : BrowseLabels(UiLanguage.GERMAN)

/** The browse texts in the language of these [Strings]. */
val Strings.browse: BrowseLabels
    get() = localizedBrowseLabels(lang)
