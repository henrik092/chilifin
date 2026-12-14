@file:OptIn(ExperimentalJsExport::class)

import app.chilifin.player.CaptionEdge
import app.chilifin.player.CaptionKind
import app.chilifin.player.CaptionPlayer
import app.chilifin.player.CaptionStyle

// Browser bridge to CaptionStyle. Values come straight from localStorage, so every input is
// `any` and is cleaned by CaptionStyle.of; nothing here throws.

@JsExport fun captionSizes(): Array<Int> = CaptionStyle.sizes.toTypedArray()
@JsExport fun captionBackgrounds(): Array<Int> = CaptionStyle.backgrounds.toTypedArray()
@JsExport fun captionEdges(): Array<String> = CaptionEdge.entries.map { it.key }.toTypedArray()
@JsExport fun captionColors(): Array<String> = CaptionStyle.colors.toTypedArray()
@JsExport fun captionDefaultColor(): String = CaptionStyle.DEFAULT_COLOR
@JsExport fun captionAutoBackground(): Int = CaptionStyle.AUTO_BACKGROUND

/** Cleaned caption settings, as the settings page shows them. */
@JsExport
class CaptionValues internal constructor(style: CaptionStyle) {
    val size: Int = style.size
    val color: String = style.color
    val bold: Boolean = style.bold
    val italic: Boolean = style.italic
    /** One of [captionEdges]. */
    val edge: String = style.edge.key
    /** 0..100, or [captionAutoBackground] for the browser's own box. */
    val background: Int = style.background
    val isDefault: Boolean = style.isDefault
}

@JsExport
fun captionValues(size: Any?, color: Any?, bold: Any?, italic: Any?, edge: Any?, background: Any?): CaptionValues =
    CaptionValues(CaptionStyle.of(size, color, bold, italic, edge, background))

/**
 * CSS for `::cue`. A null field must not be set at all, so the browser's own cue look stays.
 * With [preview] the browser's own look is filled in, for an element that only imitates a cue.
 */
@JsExport
class CaptionCssValues internal constructor(
    val size: String,
    val color: String,
    val weight: String?,
    val fontStyle: String?,
    val shadow: String?,
    val background: String?,
)

@JsExport
fun captionCss(
    size: Any?,
    color: Any?,
    bold: Any?,
    italic: Any?,
    edge: Any?,
    background: Any?,
    preview: Boolean,
): CaptionCssValues {
    val style = CaptionStyle.of(size, color, bold, italic, edge, background)
    val css = (if (preview) style.resolved(CaptionPlayer.BROWSER) else style).css()
    return CaptionCssValues(css.size, css.color, css.weight, css.fontStyle, css.shadow, css.background)
}

/** "text", "styled" (ASS/SSA), "image" or "burned_in"; only "text" follows the caption style. */
@JsExport
fun captionKind(codec: String?, burnedIn: Boolean): String = CaptionKind.of(codec, burnedIn).name.lowercase()
