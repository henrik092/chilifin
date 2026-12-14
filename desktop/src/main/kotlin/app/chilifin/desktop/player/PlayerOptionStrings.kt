package app.chilifin.desktop.player

import org.jellyfin.sdk.model.api.PlayMethod

/**
 * Texts of the player's options menu (chapters, picture, subtitle offset, media info). Kept
 * apart from Strings.kt; picked with the UI language code of [app.chilifin.desktop.ui.Strings.code].
 */
interface PlayerOptionStrings {
    val options: String
    val episodes: String
    val downloadedEpisodes: String
    val chapters: String
    fun chapterNumber(n: Int): String
    val previousChapter: String
    val nextChapter: String
    val picture: String
    val fit: String
    val fill: String
    val subtitleOffset: String
    fun offsetEarlier(step: String): String
    fun offsetLater(step: String): String
    val resetOffset: String
    val mediaInfo: String
    val playback: String
    val video: String
    val decoded: String
    val audio: String
    val subtitles: String
    val burnedIn: String
    val noExtraSubtitles: String
    val off: String
    fun method(method: PlayMethod): String
    val quality: String
    val originalQuality: String
    val retry: String

    /** Player menu entry and settings row of the resolution limit. */
    val resolution: String
    val maxResolution: String
    val noLimit: String

    /** Media info line of the chosen limits, with what is known about them. */
    val limits: String
    val limitNotApplied: String
    val sourceSizeUnknown: String

    /** Decimal separator of the language. */
    val decimal: Char
}

object EnglishPlayerOptionStrings : PlayerOptionStrings {
    override val options = "Player options"
    override val episodes = "Episodes"
    override val downloadedEpisodes = "Downloaded episodes"
    override val chapters = "Chapters"
    override fun chapterNumber(n: Int) = "Chapter $n"
    override val previousChapter = "Previous chapter (PgUp)"
    override val nextChapter = "Next chapter (PgDn)"
    override val picture = "Picture"
    override val fit = "Fit"
    override val fill = "Fill"
    override val subtitleOffset = "Subtitle offset"
    override fun offsetEarlier(step: String) = "Subtitles $step earlier"
    override fun offsetLater(step: String) = "Subtitles $step later"
    override val resetOffset = "Reset offset"
    override val mediaInfo = "Media info"
    override val playback = "Playback"
    override val video = "Video"
    override val decoded = "Decoded"
    override val audio = "Audio"
    override val subtitles = "Subtitles"
    override val burnedIn = "Burned in"
    override val noExtraSubtitles = "No additional subtitles"
    override val off = "Off"
    override fun method(method: PlayMethod) = when (method) {
        PlayMethod.DIRECT_PLAY -> "Direct play"
        PlayMethod.DIRECT_STREAM -> "Direct stream"
        PlayMethod.TRANSCODE -> "Transcoding"
    }
    override val quality = "Quality"
    override val originalQuality = "Original"
    override val retry = "Try again"
    override val resolution = "Resolution"
    override val maxResolution = "Maximum resolution"
    override val noLimit = "No limit"
    override val limits = "Limits"
    override val limitNotApplied = "not applied, original playing"
    override val sourceSizeUnknown = "source size unknown"
    override val decimal = '.'
}

object GermanPlayerOptionStrings : PlayerOptionStrings {
    override val options = "Wiedergabeoptionen"
    override val episodes = "Folgen"
    override val downloadedEpisodes = "Geladene Folgen"
    override val chapters = "Kapitel"
    override fun chapterNumber(n: Int) = "Kapitel $n"
    override val previousChapter = "Vorheriges Kapitel (Bild↑)"
    override val nextChapter = "Nächstes Kapitel (Bild↓)"
    override val picture = "Bild"
    override val fit = "Einpassen"
    override val fill = "Ausfüllen"
    override val subtitleOffset = "Untertitelversatz"
    override fun offsetEarlier(step: String) = "Untertitel $step früher"
    override fun offsetLater(step: String) = "Untertitel $step später"
    override val resetOffset = "Versatz zurücksetzen"
    override val mediaInfo = "Medieninfo"
    override val playback = "Wiedergabe"
    override val video = "Video"
    override val decoded = "Dekodiert"
    override val audio = "Audio"
    override val subtitles = "Untertitel"
    override val burnedIn = "Eingebrannt"
    override val noExtraSubtitles = "Keine weiteren Untertitel"
    override val off = "Aus"
    override fun method(method: PlayMethod) = when (method) {
        PlayMethod.DIRECT_PLAY -> "Direktwiedergabe"
        PlayMethod.DIRECT_STREAM -> "Direktstream"
        PlayMethod.TRANSCODE -> "Transcodierung"
    }
    override val quality = "Qualität"
    override val originalQuality = "Original"
    override val retry = "Erneut versuchen"
    override val resolution = "Auflösung"
    override val maxResolution = "Maximale Auflösung"
    override val noLimit = "Keine Grenze"
    override val limits = "Grenzen"
    override val limitNotApplied = "nicht angewendet, Original läuft"
    override val sourceSizeUnknown = "Quellgröße unbekannt"
    override val decimal = ','
}

fun playerOptionStrings(code: String): PlayerOptionStrings =
    if (code == "de") GermanPlayerOptionStrings else EnglishPlayerOptionStrings
