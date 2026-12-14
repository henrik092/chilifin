package app.chilifin.desktop.mpv

import app.chilifin.player.CaptionEdge
import app.chilifin.player.CaptionStyle
import java.util.Locale

/**
 * mpv's own subtitle options as they were before ChiliFin changed any (including `--mpv-...`
 * options from the command line). "Default" and AUTO in [CaptionStyle] restore exactly these.
 * mpv 0.38 renamed `sub-border-*` to `sub-outline-*` and added `sub-border-style`; the names
 * found on this libmpv are kept here. [borderStyle] is null before 0.38, where a visible
 * `sub-back-color` alone draws the box.
 */
data class MpvCaptionBase(
    val fontSize: Double,
    val color: String,
    val bold: String,
    val italic: String,
    val outlineName: String,
    val outlineSize: String,
    val shadowOffset: String,
    val shadowColor: String,
    val backColor: String,
    val borderStyle: String?,
) {
    companion object {
        /** Reads the current values; null when mpv is already closed. */
        fun read(get: (String) -> String?): MpvCaptionBase? {
            val fontSize = get("sub-font-size")?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: return null
            val outlineName = if (get("sub-outline-size") != null) "sub-outline-size" else "sub-border-size"
            return MpvCaptionBase(
                fontSize = fontSize,
                color = get("sub-color") ?: "#FFFFFFFF",
                bold = get("sub-bold") ?: "no",
                italic = get("sub-italic") ?: "no",
                outlineName = outlineName,
                outlineSize = get(outlineName) ?: "3",
                shadowOffset = get("sub-shadow-offset") ?: "0",
                shadowColor = get("sub-shadow-color") ?: "#80000000",
                backColor = get("sub-back-color") ?: "#00000000",
                borderStyle = get("sub-border-style"),
            )
        }
    }
}

/**
 * The mpv properties for [style]. These options only reach plain text subtitles: ASS/SSA keep
 * their own styling (mpv's `sub-ass-override` stays untouched) and image subtitles are bitmaps.
 * Size goes through `sub-font-size`, not `sub-scale`, so ASS signs and bitmaps never grow.
 */
fun mpvCaptionProperties(style: CaptionStyle, base: MpvCaptionBase): List<Pair<String, String>> {
    val out = mutableListOf<Pair<String, String>>()
    out += "sub-font-size" to if (style.size == CaptionStyle.DEFAULT_SIZE) number(base.fontSize) else number(base.fontSize * style.size / 100.0)
    out += "sub-color" to if (style.color == CaptionStyle.DEFAULT_COLOR) base.color else style.color.uppercase(Locale.ROOT)
    out += "sub-bold" to if (style.bold) "yes" else base.bold
    out += "sub-italic" to if (style.italic) "yes" else base.italic
    val outline = base.outlineSize.toDoubleOrNull()?.takeIf { it > 0 }?.let { base.outlineSize } ?: MPV_OUTLINE
    when (style.edge) {
        CaptionEdge.AUTO -> {
            out += base.outlineName to base.outlineSize
            out += "sub-shadow-offset" to base.shadowOffset
            out += "sub-shadow-color" to base.shadowColor
        }
        CaptionEdge.NONE -> {
            out += base.outlineName to "0"
            out += "sub-shadow-offset" to "0"
            out += "sub-shadow-color" to base.shadowColor
        }
        CaptionEdge.OUTLINE -> {
            out += base.outlineName to outline
            out += "sub-shadow-offset" to "0"
            out += "sub-shadow-color" to base.shadowColor
        }
        CaptionEdge.SHADOW -> {
            out += base.outlineName to "0"
            out += "sub-shadow-offset" to MPV_SHADOW
            out += "sub-shadow-color" to MPV_SHADOW_COLOR
        }
    }
    val box = style.background != CaptionStyle.AUTO_BACKGROUND && style.background > 0
    out += "sub-back-color" to if (style.background == CaptionStyle.AUTO_BACKGROUND) base.backColor else backColor(style.background)
    base.borderStyle?.let { out += "sub-border-style" to if (box) "background-box" else it }
    return out
}

/** Black with [percent] opacity as mpv's `#AARRGGBB`. */
internal fun backColor(percent: Int): String =
    "#%02X000000".format(Locale.ROOT, (percent.coerceIn(0, 100) * 255 + 50) / 100)

private fun number(value: Double) = "%.2f".format(Locale.ROOT, value)

private const val MPV_OUTLINE = "3"
private const val MPV_SHADOW = "3"
private const val MPV_SHADOW_COLOR = "#C0000000"

/**
 * Applies [CaptionStyle] to one [MpvPlayer]. Remembers mpv's own values on the first call, so a
 * later call with the default style restores them. Repeating the same style does nothing.
 * Call from one thread (the UI), like the other player controls.
 */
class MpvCaptionStyler(private val get: (String) -> String?, private val set: (String, String) -> Unit) {
    constructor(mpv: MpvPlayer) : this(mpv::getString, mpv::setProperty)

    private var base: MpvCaptionBase? = null
    private var applied: CaptionStyle? = null

    fun apply(style: CaptionStyle) {
        val b = base ?: MpvCaptionBase.read(get)?.also { base = it } ?: return
        if (style == applied) return
        mpvCaptionProperties(style, b).forEach { (name, value) -> set(name, value) }
        applied = style
    }
}
