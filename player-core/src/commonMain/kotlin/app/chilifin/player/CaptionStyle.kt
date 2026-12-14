package app.chilifin.player

import kotlin.math.roundToInt

/**
 * Look of text subtitles on one device (browser, PC). Never part of the account profile: every
 * player keeps its own choice. The defaults leave each player's own look unchanged: size 100 %,
 * white, regular, and [CaptionEdge.AUTO] / [AUTO_BACKGROUND] mean "whatever the player draws by
 * itself" (the browser's cue box, mpv's outline). Burned-in, image (PGS, VobSub, DVB) and ASS/SSA
 * subtitles keep their own look, see [CaptionKind].
 *
 * The fields follow the Android subtitle settings (font size, color, bold, italic, edge style,
 * background opacity) in a smaller, portable form. Build values from storage with [of], which
 * never throws and turns anything unknown into the default.
 */
data class CaptionStyle(
    /** Text size in percent of the player's normal size, [MIN_SIZE]..[MAX_SIZE]. */
    val size: Int = DEFAULT_SIZE,
    /** Text color as `#rrggbb` (lower case). */
    val color: String = DEFAULT_COLOR,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val edge: CaptionEdge = CaptionEdge.AUTO,
    /** Opacity of a black box behind the text in percent (0..100), or [AUTO_BACKGROUND]. */
    val background: Int = AUTO_BACKGROUND,
) {
    init {
        require(size in MIN_SIZE..MAX_SIZE) { "size $size" }
        require(normalizeColor(color) == color) { "color $color" }
        require(background == AUTO_BACKGROUND || background in 0..100) { "background $background" }
    }

    /** True when nothing differs from the player's own look. */
    val isDefault: Boolean get() = this == CaptionStyle()

    /** [edge] and [background] with AUTO replaced by what [player] draws by itself (previews). */
    fun resolved(player: CaptionPlayer): CaptionStyle = copy(
        edge = if (edge == CaptionEdge.AUTO) player.edge else edge,
        background = if (background == AUTO_BACKGROUND) player.background else background,
    )

    /** CSS values for a `::cue` rule; see [CaptionCss]. */
    fun css(): CaptionCss = CaptionCss(
        size = "$size%",
        color = color,
        weight = if (bold) "bold" else null,
        fontStyle = if (italic) "italic" else null,
        shadow = when (edge) {
            CaptionEdge.AUTO -> null
            CaptionEdge.NONE -> "none"
            CaptionEdge.OUTLINE -> CSS_OUTLINE
            CaptionEdge.SHADOW -> CSS_SHADOW
        },
        background = if (background == AUTO_BACKGROUND) null else "rgba(0, 0, 0, ${fraction(background)})",
    )

    companion object {
        const val DEFAULT_SIZE = 100
        const val MIN_SIZE = 50
        const val MAX_SIZE = 250
        const val DEFAULT_COLOR = "#ffffff"
        const val AUTO_BACKGROUND = -1

        /** Size choices offered in the settings (the browser's earlier choices). */
        val sizes = listOf(75, 100, 125, 150, 200)

        /** Background choices: player default, then opacity in percent. */
        val backgrounds = listOf(AUTO_BACKGROUND, 0, 25, 50, 75, 100)

        /** Color choices for players without a free color picker (Android's list without black). */
        val colors = listOf("#ffffff", "#ffff00", "#c0c0c0", "#00ffff", "#00ff00", "#ff00ff", "#ff0000", "#0000ff", "#808080")

        /** Eight offsets around the glyphs: a hard outline, since `::cue` has no text stroke. */
        internal const val CSS_OUTLINE =
            "-0.06em -0.06em 0 #000, 0 -0.06em 0 #000, 0.06em -0.06em 0 #000, 0.06em 0 0 #000, " +
                "0.06em 0.06em 0 #000, 0 0.06em 0 #000, -0.06em 0.06em 0 #000, -0.06em 0 0 #000"
        internal const val CSS_SHADOW = "0.06em 0.08em 0.12em rgba(0, 0, 0, 0.9)"

        /**
         * Builds a style from stored or foreign values. Numbers may come as numbers or numeric
         * strings; anything else (null, NaN, other types) becomes the default of that field.
         * Sizes are clamped to [MIN_SIZE]..[MAX_SIZE] like the browser did before, 0 counts as
         * unset. Backgrounds are clamped to 0..100; negative values mean the player default.
         */
        fun of(
            size: Any? = null,
            color: Any? = null,
            bold: Any? = null,
            italic: Any? = null,
            edge: Any? = null,
            background: Any? = null,
        ): CaptionStyle = CaptionStyle(
            size = normalizeSize(number(size)),
            color = normalizeColor(color as? String) ?: DEFAULT_COLOR,
            bold = bold == true,
            italic = italic == true,
            edge = CaptionEdge.parse(edge as? String) ?: CaptionEdge.AUTO,
            background = normalizeBackground(number(background)),
        )

        fun normalizeSize(value: Double?): Int =
            value?.takeIf { it.isFinite() && it > 0 }?.roundToInt()?.coerceIn(MIN_SIZE, MAX_SIZE) ?: DEFAULT_SIZE

        fun normalizeBackground(value: Double?): Int = when {
            value == null || !value.isFinite() || value < 0 -> AUTO_BACKGROUND
            else -> value.roundToInt().coerceIn(0, 100)
        }

        /** `#rgb` or `#rrggbb` in any case to `#rrggbb` in lower case, otherwise null. */
        fun normalizeColor(value: String?): String? {
            val hex = value?.trim()?.removePrefix("#")?.lowercase() ?: return null
            if (!value.trim().startsWith("#") || hex.any { it !in '0'..'9' && it !in 'a'..'f' }) return null
            return when (hex.length) {
                3 -> "#" + hex.map { "$it$it" }.joinToString("")
                6 -> "#$hex"
                else -> null
            }
        }

        /** 0xRRGGBB of a normalized color. */
        fun rgb(color: String): Int = (normalizeColor(color) ?: DEFAULT_COLOR).drop(1).toInt(16)

        /** 0..100 as a CSS alpha without floating point noise: 0, 0.05, 0.5, 1. */
        internal fun fraction(percent: Int): String = when (percent) {
            0 -> "0"
            100 -> "1"
            else -> "0." + percent.toString().padStart(2, '0').trimEnd('0')
        }

        private fun number(value: Any?): Double? = when (value) {
            is Number -> value.toDouble()
            is String -> value.trim().toDoubleOrNull()
            else -> null
        }
    }
}

/** Edge around the text. AUTO keeps the player's own edge. */
enum class CaptionEdge(val key: String) {
    AUTO("auto"),
    NONE("none"),
    OUTLINE("outline"),
    SHADOW("shadow"),
    ;

    companion object {
        fun parse(key: String?): CaptionEdge? = entries.firstOrNull { it.key == key }
    }
}

/** What each player draws by itself when edge and background are AUTO. */
enum class CaptionPlayer(val edge: CaptionEdge, val background: Int) {
    /** Chrome, Firefox and Safari: plain text on a dark box (about 80 %). */
    BROWSER(CaptionEdge.NONE, 80),

    /** mpv: black outline, no box. */
    MPV(CaptionEdge.OUTLINE, 0),
}

/**
 * CSS values for `::cue`. A null field must not be written at all, so the browser's own cue
 * style (for example its background box) stays as it is.
 */
data class CaptionCss(
    val size: String,
    val color: String,
    val weight: String?,
    val fontStyle: String?,
    val shadow: String?,
    val background: String?,
)

/** Whether a subtitle track follows [CaptionStyle]. */
enum class CaptionKind {
    /** Plain text (SRT, WebVTT, mov_text, …): the style applies. */
    TEXT,

    /** ASS/SSA bring their own fonts, colors and positions; kept as they are. */
    STYLED,

    /** Bitmaps (PGS, VobSub, DVB): pictures cannot be restyled. */
    IMAGE,

    /** Drawn into the video by the server; the player only sees the picture. */
    BURNED_IN,
    ;

    val styled: Boolean get() = this == TEXT

    companion object {
        private val styledCodecs = setOf("ass", "ssa")
        private val imageCodecs = setOf(
            "pgs", "pgssub", "hdmv_pgs_subtitle", "dvdsub", "dvd_subtitle", "vobsub", "dvbsub",
            "dvb_subtitle", "xsub", "dvb_teletext",
        )

        /** [codec] as Jellyfin or mpv name it; [burnedIn] when the server encodes the track into the video. */
        fun of(codec: String?, burnedIn: Boolean = false): CaptionKind {
            val c = codec?.trim()?.lowercase().orEmpty()
            return when {
                burnedIn -> BURNED_IN
                c in imageCodecs -> IMAGE
                c in styledCodecs -> STYLED
                else -> TEXT
            }
        }
    }
}
