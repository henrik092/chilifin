package app.chilifin.desktop.player

import app.chilifin.desktop.ui.Localized
import app.chilifin.desktop.ui.UiLanguage
import org.jellyfin.sdk.model.api.PlayMethod

/**
 * Texts of the player's options menu (chapters, picture, subtitle offset, media info). Kept
 * apart from Strings.kt; picked with the UI language code of [app.chilifin.desktop.ui.Strings.code].
 */
sealed class PlayerOptionStrings(lang: UiLanguage) {
    val options = lang.text("Player options", "Wiedergabeoptionen")
    val episodes = lang.text("Episodes", "Folgen")
    val downloadedEpisodes = lang.text("Downloaded episodes", "Geladene Folgen")
    val chapters = lang.text("Chapters", "Kapitel")
    abstract fun chapterNumber(n: Int): String
    val previousChapter = lang.text("Previous chapter (PgUp)", "Vorheriges Kapitel (Bild↑)")
    val nextChapter = lang.text("Next chapter (PgDn)", "Nächstes Kapitel (Bild↓)")
    val picture = lang.text("Picture", "Bild")
    val fit = lang.text("Fit", "Einpassen")
    val fill = lang.text("Fill", "Ausfüllen")
    val subtitleOffset = lang.text("Subtitle offset", "Untertitelversatz")
    abstract fun offsetEarlier(step: String): String
    abstract fun offsetLater(step: String): String
    val resetOffset = lang.text("Reset offset", "Versatz zurücksetzen")
    val mediaInfo = lang.text("Media info", "Medieninfo")
    val playback = lang.text("Playback", "Wiedergabe")
    val video = lang.text("Video", "Video")
    val decoded = lang.text("Decoded", "Dekodiert")
    val audio = lang.text("Audio", "Audio")
    val subtitles = lang.text("Subtitles", "Untertitel")
    val burnedIn = lang.text("Burned in", "Eingebrannt")
    val noExtraSubtitles = lang.text("No additional subtitles", "Keine weiteren Untertitel")
    val off = lang.text("Off", "Aus")
    abstract fun method(method: PlayMethod): String
    val quality = lang.text("Quality", "Qualität")
    val originalQuality = lang.text("Original", "Original")
    val retry = lang.text("Try again", "Erneut versuchen")

    /** Player menu entry and settings row of the resolution limit. */
    val resolution = lang.text("Resolution", "Auflösung")
    val maxResolution = lang.text("Maximum resolution", "Maximale Auflösung")
    val noLimit = lang.text("No limit", "Keine Grenze")

    /** Media info line of the chosen limits, with what is known about them. */
    val limits = lang.text("Limits", "Grenzen")
    val limitNotApplied = lang.text("not applied, original playing", "nicht angewendet, Original läuft")
    val sourceSizeUnknown = lang.text("source size unknown", "Quellgröße unbekannt")

    /** Decimal separator of the language. */
    abstract val decimal: Char
}

private class CatalogPlayerOptionStrings(private val lang: UiLanguage) : PlayerOptionStrings(lang) {
    override fun chapterNumber(n: Int) = lang.format("Chapter {0}", n)
    override fun offsetEarlier(step: String) = lang.format("Subtitles {0} earlier", step)
    override fun offsetLater(step: String) = lang.format("Subtitles {0} later", step)
    override fun method(method: PlayMethod) = when (method) {
        PlayMethod.DIRECT_PLAY -> lang.text("Direct play")
        PlayMethod.DIRECT_STREAM -> lang.text("Direct stream")
        PlayMethod.TRANSCODE -> lang.text("Transcoding")
    }
    override val decimal = java.text.DecimalFormatSymbols.getInstance(lang.locale).decimalSeparator
}

private val localizedPlayerOptionStrings = Localized<PlayerOptionStrings> { lang ->
    if (lang === UiLanguage.GERMAN) GermanPlayerOptionStrings else CatalogPlayerOptionStrings(lang)
}
val EnglishPlayerOptionStrings: PlayerOptionStrings get() = localizedPlayerOptionStrings(UiLanguage.ENGLISH)

object GermanPlayerOptionStrings : PlayerOptionStrings(UiLanguage.GERMAN) {
    override fun chapterNumber(n: Int) = "Kapitel $n"
    override fun offsetEarlier(step: String) = "Untertitel $step früher"
    override fun offsetLater(step: String) = "Untertitel $step später"
    override fun method(method: PlayMethod) = when (method) {
        PlayMethod.DIRECT_PLAY -> "Direktwiedergabe"
        PlayMethod.DIRECT_STREAM -> "Direktstream"
        PlayMethod.TRANSCODE -> "Transcodierung"
    }
    override val decimal = ','
}

fun playerOptionStrings(code: String): PlayerOptionStrings =
    localizedPlayerOptionStrings(code)
