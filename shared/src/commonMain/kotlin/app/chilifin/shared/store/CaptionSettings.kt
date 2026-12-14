package app.chilifin.shared.store

import app.chilifin.player.CaptionEdge
import app.chilifin.player.CaptionStyle
import kotlinx.serialization.Serializable

/**
 * Stored form of [CaptionStyle] in this device's settings (PC: `settings.json`). Kept as plain
 * fields so the file stays readable; [style] cleans whatever was stored, so a hand-edited or
 * damaged value falls back to the player's own look instead of failing.
 */
@Serializable
data class CaptionSettings(
    val size: Int = CaptionStyle.DEFAULT_SIZE,
    val color: String = CaptionStyle.DEFAULT_COLOR,
    val bold: Boolean = false,
    val italic: Boolean = false,
    /** One of [CaptionEdge.key]. */
    val edge: String = CaptionEdge.AUTO.key,
    /** 0..100 or [CaptionStyle.AUTO_BACKGROUND]. */
    val background: Int = CaptionStyle.AUTO_BACKGROUND,
) {
    fun style(): CaptionStyle = CaptionStyle.of(size, color, bold, italic, edge, background)

    fun normalized(): CaptionSettings = from(style())

    companion object {
        fun from(style: CaptionStyle) =
            CaptionSettings(style.size, style.color, style.bold, style.italic, style.edge.key, style.background)
    }
}
