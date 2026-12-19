package app.chilifin.desktop.ui.screens

import app.chilifin.desktop.ui.Localized
import app.chilifin.desktop.ui.UiLanguage
import app.chilifin.player.CaptionEdge
import app.chilifin.player.CaptionKind
import app.chilifin.player.CaptionStyle

/** Texts of the subtitle appearance settings. */
internal class CaptionStrings(
    val heading: String,
    val sample: String,
    val size: String,
    val color: String,
    val bold: String,
    val italic: String,
    val edge: String,
    val background: String,
    val reset: String,
    val scope: String,
    private val playerDefault: String,
    private val edges: Map<CaptionEdge, String>,
    private val colors: Map<String, String>,
    private val kinds: Map<CaptionKind, String>,
) {
    /** Short note for a subtitle track that keeps its own look (track menus), or null for plain text. */
    fun trackNote(kind: CaptionKind): String? = kinds[kind]

    fun edgeName(edge: CaptionEdge): String = edges.getValue(edge)
    fun colorName(color: String): String = colors[color] ?: color.uppercase()
    fun backgroundName(percent: Int): String =
        if (percent == CaptionStyle.AUTO_BACKGROUND) playerDefault else "$percent %"
}

internal fun captionStrings(language: String): CaptionStrings = localizedCaptionStrings(language)

private val localizedCaptionStrings = Localized { lang ->
    if (lang === UiLanguage.GERMAN) GermanCaptionStrings else catalogCaptionStrings(lang)
}
internal val EnglishCaptionStrings get() = localizedCaptionStrings(UiLanguage.ENGLISH)

private fun catalogCaptionStrings(lang: UiLanguage) = CaptionStrings(
    heading = lang.text("Subtitle appearance"),
    sample = lang.text("This is how subtitles look"),
    size = lang.text("Text size"),
    color = lang.text("Text color"),
    bold = lang.text("Bold"),
    italic = lang.text("Italic"),
    edge = lang.text("Edge"),
    background = lang.text("Background"),
    reset = lang.text("Reset subtitle appearance"),
    scope = lang.text("Applies to text subtitles such as SRT and WebVTT. ASS/SSA subtitles keep their own styling, image subtitles (PGS, VobSub) and subtitles burned into the video by the server cannot be changed."),
    playerDefault = lang.text("Player default"),
    edges = mapOf(
        CaptionEdge.AUTO to lang.text("Player default (outline)"),
        CaptionEdge.NONE to lang.text("None"),
        CaptionEdge.OUTLINE to lang.text("Outline"),
        CaptionEdge.SHADOW to lang.text("Drop shadow"),
    ),
    colors = mapOf(
        "#ffffff" to lang.text("White"), "#ffff00" to lang.text("Yellow"), "#c0c0c0" to lang.text("Light gray"), "#00ffff" to lang.text("Cyan"),
        "#00ff00" to lang.text("Green"), "#ff00ff" to lang.text("Magenta"), "#ff0000" to lang.text("Red"), "#0000ff" to lang.text("Blue"), "#808080" to lang.text("Gray"),
    ),
    kinds = mapOf(CaptionKind.STYLED to lang.text("own style"), CaptionKind.IMAGE to lang.text("image"), CaptionKind.BURNED_IN to lang.text("burned in")),
)

internal val GermanCaptionStrings = CaptionStrings(
    heading = "Untertiteldarstellung",
    sample = "So sehen Untertitel aus",
    size = "Textgröße",
    color = "Textfarbe",
    bold = "Fett",
    italic = "Kursiv",
    edge = "Rand",
    background = "Hintergrund",
    reset = "Untertiteldarstellung zurücksetzen",
    scope = "Gilt für Text-Untertitel wie SRT und WebVTT. ASS/SSA-Untertitel behalten ihre eigene Gestaltung, " +
        "Bild-Untertitel (PGS, VobSub) und vom Server ins Video eingebrannte Untertitel lassen sich nicht ändern.",
    playerDefault = "Player-Standard",
    edges = mapOf(
        CaptionEdge.AUTO to "Player-Standard (Kontur)",
        CaptionEdge.NONE to "Keiner",
        CaptionEdge.OUTLINE to "Kontur",
        CaptionEdge.SHADOW to "Schlagschatten",
    ),
    colors = mapOf(
        "#ffffff" to "Weiß", "#ffff00" to "Gelb", "#c0c0c0" to "Hellgrau", "#00ffff" to "Cyan",
        "#00ff00" to "Grün", "#ff00ff" to "Magenta", "#ff0000" to "Rot", "#0000ff" to "Blau", "#808080" to "Grau",
    ),
    kinds = mapOf(CaptionKind.STYLED to "eigener Stil", CaptionKind.IMAGE to "Bild", CaptionKind.BURNED_IN to "eingebrannt"),
)
