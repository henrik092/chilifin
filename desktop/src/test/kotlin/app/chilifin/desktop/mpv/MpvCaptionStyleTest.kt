package app.chilifin.desktop.mpv

import app.chilifin.desktop.ui.screens.EnglishCaptionStrings
import app.chilifin.desktop.ui.screens.GermanCaptionStrings
import app.chilifin.desktop.ui.screens.captionStrings
import app.chilifin.player.CaptionEdge
import app.chilifin.player.CaptionKind
import app.chilifin.player.CaptionStyle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Subtitle look reaches mpv as plain properties; mpv's own values come back for "default". */
class MpvCaptionStyleTest {
    /** What libmpv 0.37 (T3 Box) reports before anything is changed. */
    private val mpv037 = mapOf(
        "sub-font-size" to "55.000000", "sub-color" to "#FFFFFFFF", "sub-bold" to "no", "sub-italic" to "no",
        "sub-border-size" to "3.000000", "sub-shadow-offset" to "0.000000", "sub-shadow-color" to "#80F0F0F0",
        "sub-back-color" to "#00000000",
    )

    /** mpv 0.38+: renamed outline options and an explicit border style. */
    private val mpv038 = mpv037 - "sub-border-size" + mapOf(
        "sub-outline-size" to "1.650000", "sub-border-size" to "1.650000", "sub-border-style" to "outline-and-shadow",
        "sub-font-size" to "38.000000",
    )

    private fun base(values: Map<String, String>) = requireNotNull(MpvCaptionBase.read(values::get))

    @Test
    fun `the default style restores exactly what mpv had`() {
        for (values in listOf(mpv037, mpv038)) {
            val b = base(values)
            val props = mpvCaptionProperties(CaptionStyle(), b).toMap()
            assertEquals("%.2f".format(java.util.Locale.ROOT, values.getValue("sub-font-size").toDouble()), props["sub-font-size"])
            for ((name, value) in props - "sub-font-size") assertEquals(values[name], value, name)
        }
    }

    @Test
    fun `property names follow the mpv version`() {
        assertEquals("sub-border-size", base(mpv037).outlineName)
        assertNull(base(mpv037).borderStyle)
        assertEquals("sub-outline-size", base(mpv038).outlineName)
        assertEquals("outline-and-shadow", base(mpv038).borderStyle)
        assertTrue(mpvCaptionProperties(CaptionStyle(background = 50), base(mpv037)).none { it.first == "sub-border-style" })
        assertNull(MpvCaptionBase.read { null }, "closed player")
    }

    @Test
    fun `size, color, bold and italic`() {
        val b = base(mpv037)
        fun props(style: CaptionStyle) = mpvCaptionProperties(style, b).toMap()
        assertEquals("27.50", props(CaptionStyle(size = CaptionStyle.MIN_SIZE))["sub-font-size"])
        assertEquals("137.50", props(CaptionStyle(size = CaptionStyle.MAX_SIZE))["sub-font-size"])
        assertEquals("82.50", props(CaptionStyle(size = 150))["sub-font-size"])
        assertEquals("#FFCC00", props(CaptionStyle(color = "#ffcc00"))["sub-color"])
        assertEquals("yes", props(CaptionStyle(bold = true))["sub-bold"])
        assertEquals("yes", props(CaptionStyle(italic = true))["sub-italic"])
        assertEquals("no", props(CaptionStyle(italic = true))["sub-bold"])
        // ASS and bitmaps must not grow: the size never goes through sub-scale, overrides stay off.
        val names = CaptionEdge.entries.flatMap { e -> mpvCaptionProperties(CaptionStyle(size = 200, edge = e, background = 100), b).map { it.first } }
        assertTrue("sub-scale" !in names && "sub-ass-override" !in names)
    }

    @Test
    fun `edges and background`() {
        val b = base(mpv038)
        fun props(style: CaptionStyle) = mpvCaptionProperties(style, b).toMap()
        props(CaptionStyle(edge = CaptionEdge.NONE)).let {
            assertEquals("0", it["sub-outline-size"])
            assertEquals("0", it["sub-shadow-offset"])
        }
        props(CaptionStyle(edge = CaptionEdge.OUTLINE)).let {
            assertEquals("1.650000", it["sub-outline-size"])
            assertEquals("0", it["sub-shadow-offset"])
        }
        // An mpv started with --sub-border-size=0 still gets a visible outline when chosen.
        assertEquals("3", mpvCaptionProperties(CaptionStyle(edge = CaptionEdge.OUTLINE), base(mpv037 + ("sub-border-size" to "0.000000"))).toMap()["sub-border-size"])
        props(CaptionStyle(edge = CaptionEdge.SHADOW)).let {
            assertEquals("0", it["sub-outline-size"])
            assertEquals("3", it["sub-shadow-offset"])
            assertEquals("#C0000000", it["sub-shadow-color"])
        }
        props(CaptionStyle(background = 50)).let {
            assertEquals("#80000000", it["sub-back-color"])
            assertEquals("background-box", it["sub-border-style"])
        }
        props(CaptionStyle(background = 0)).let {
            assertEquals("#00000000", it["sub-back-color"])
            assertEquals("outline-and-shadow", it["sub-border-style"])
        }
        assertEquals("#FF000000", props(CaptionStyle(background = 100))["sub-back-color"])
        assertEquals(listOf("#00000000", "#03000000", "#40000000", "#80000000", "#BF000000", "#FF000000"), listOf(0, 1, 25, 50, 75, 100).map(::backColor))
    }

    @Test
    fun `the styler remembers mpv's values, skips repeats and does nothing once closed`() {
        val live = mpv037.toMutableMap()
        val sent = mutableListOf<Pair<String, String>>()
        val styler = MpvCaptionStyler({ live[it] }, { k, v -> sent += k to v; live[k] = v })
        styler.apply(CaptionStyle(size = 200, edge = CaptionEdge.NONE, background = 75))
        assertEquals("110.00", live["sub-font-size"])
        assertEquals("0", live["sub-border-size"])
        sent.clear()
        styler.apply(CaptionStyle(size = 200, edge = CaptionEdge.NONE, background = 75))
        assertEquals(emptyList(), sent)
        styler.apply(CaptionStyle())
        assertEquals("55.00", live["sub-font-size"])
        assertEquals("3.000000", live["sub-border-size"])
        assertEquals("#00000000", live["sub-back-color"])

        val closed = mutableListOf<Pair<String, String>>()
        MpvCaptionStyler({ null }, { k, v -> closed += k to v }).apply(CaptionStyle(bold = true))
        assertEquals(emptyList(), closed)
    }

    @Test
    fun `settings texts exist in both languages for every choice`() {
        assertEquals(GermanCaptionStrings, captionStrings("de"))
        assertEquals(EnglishCaptionStrings, captionStrings("en"))
        for (t in listOf(EnglishCaptionStrings, GermanCaptionStrings)) {
            CaptionEdge.entries.forEach { assertTrue(t.edgeName(it).isNotBlank()) }
            CaptionStyle.colors.forEach { assertTrue(!t.colorName(it).startsWith("#"), it) }
            assertEquals("50 %", t.backgroundName(50))
        }
        assertEquals("Player-Standard", GermanCaptionStrings.backgroundName(CaptionStyle.AUTO_BACKGROUND))
        assertEquals("#123456", EnglishCaptionStrings.colorName("#123456"))
        assertEquals("Kontur", GermanCaptionStrings.edgeName(CaptionEdge.OUTLINE))
        assertNull(GermanCaptionStrings.trackNote(CaptionKind.TEXT))
        assertEquals("eingebrannt", GermanCaptionStrings.trackNote(CaptionKind.of("srt", burnedIn = true)))
        assertEquals("own style", EnglishCaptionStrings.trackNote(CaptionKind.of("ass")))
        assertEquals("image", EnglishCaptionStrings.trackNote(CaptionKind.of("PGSSUB")))
    }
}
