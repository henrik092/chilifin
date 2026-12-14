package app.chilifin.player

/**
 * The account color themes of every ChiliFin client. The names are the wire format in the
 * Jellyfin display preferences ([ThemeState.CLIENT]). All except TURQUOISE also identify
 * Wholphin TV palettes. Phone, desktop and browser use bright accents on dark surfaces,
 * including for the TV themes whose primary color is itself a dark button background.
 *
 * Colors are ARGB. The order is the native pickers' order; the TV picker stores the index.
 */
enum class ThemePalette(
    val accent: Long,
    val accentDark: Long,
    val onAccent: Long,
    val background: Long,
) {
    PURPLE(0xFFD2BCFF, 0xFFB796FF, 0xFF280C4E, 0xFF15121C),
    BLUE(0xFFAAC7FF, 0xFF85AFFA, 0xFF071E40, 0xFF111318),
    GREEN(0xFF98D5A4, 0xFF6EBB81, 0xFF072813, 0xFF101510),
    ORANGE(0xFFFFB657, 0xFFE99C38, 0xFF301800, 0xFF1C1715),
    BOLD_BLUE(0xFF659FFF, 0xFF468AF5, 0xFF001532, 0xFF0A1017),
    OLED_BLACK(0xFFF9F4FF, 0xFFBDBDBD, 0xFF121212, 0xFF000000),
    RED(0xFFFF9289, 0xFFF77770, 0xFF340904, 0xFF1A1110),
    BROWN(0xFFDAA47B, 0xFFBE8C66, 0xFF271507, 0xFF19120D),
    TURQUOISE(0xFF2DD4BF, 0xFF14B8A6, 0xFF04201C, 0xFF0D0F12),
    ;

    companion object {
        // Opaque so a bright video frame cannot wash out the played portion of a slider.
        const val TRACK = 0xFF464C55

        /** Shown before the account has a choice. The TV keeps its device palette instead. */
        val DEFAULT = TURQUOISE

        fun parse(name: String?): ThemePalette? = entries.find { it.name == name }
    }
}
