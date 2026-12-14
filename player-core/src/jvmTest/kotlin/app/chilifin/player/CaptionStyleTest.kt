package app.chilifin.player

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Run by Android and desktop. The browser checks the same file through the JS exports. */
class CaptionStyleTest {
    private val cases = Json.parseToJsonElement(
        requireNotNull(javaClass.getResourceAsStream("/caption-scenarios.json")).bufferedReader().use { it.readText() },
    ).jsonObject

    /** JSON values as JavaScript would hand them over: numbers, strings, booleans, null. */
    private fun raw(e: JsonElement?): Any? = when {
        e == null || e is JsonNull -> null
        e is JsonPrimitive && e.isString -> e.content
        e is JsonPrimitive -> e.booleanOrNull ?: e.doubleOrNull
        else -> error("unexpected $e")
    }

    private fun styleOf(input: JsonObject) =
        CaptionStyle.of(raw(input["size"]), raw(input["color"]), raw(input["bold"]), raw(input["italic"]), raw(input["edge"]), raw(input["background"]))

    private fun fields(style: CaptionStyle): Map<String, Any> = mapOf(
        "size" to style.size, "color" to style.color, "bold" to style.bold, "italic" to style.italic,
        "edge" to style.edge.key, "background" to style.background,
    )

    private fun JsonElement.plain(): Any? = when {
        this is JsonNull -> null
        this is JsonPrimitive && isString -> content
        this is JsonPrimitive -> booleanOrNull ?: content.toInt()
        else -> error("unexpected $this")
    }

    @Test
    fun `defaults keep the player's own look`() {
        val defaults = cases.getValue("defaults").jsonObject.mapValues { it.value.plain() }
        assertEquals(defaults, fields(CaptionStyle()))
        assertEquals(CaptionStyle(), CaptionStyle.of())
        assertTrue(CaptionStyle().isDefault)
        assertFalse(CaptionStyle(bold = true).isDefault)
        // Nothing is written that would replace the browser's cue box or mpv's outline.
        val css = CaptionStyle().css()
        assertNull(css.weight)
        assertNull(css.fontStyle)
        assertNull(css.shadow)
        assertNull(css.background)
    }

    @Test
    fun `stored values are cleaned and clamped`() {
        for (c in cases.getValue("values").jsonArray.map { it.jsonObject }) {
            val actual = fields(styleOf(c.getValue("input").jsonObject))
            for ((key, value) in c.getValue("expect").jsonObject) assertEquals("$c $key", value.plain(), actual[key])
        }
        // Not representable in JSON.
        assertEquals(CaptionStyle(), CaptionStyle.of(size = Double.NaN, background = Double.POSITIVE_INFINITY))
        assertEquals(CaptionStyle.DEFAULT_SIZE, CaptionStyle.normalizeSize(Double.NEGATIVE_INFINITY))
        assertEquals(CaptionStyle.AUTO_BACKGROUND, CaptionStyle.normalizeBackground(Double.NaN))
        assertEquals(150, CaptionStyle.of(size = 150).size) // Int from Kotlin callers
    }

    @Test
    fun `css mapping including the browser preview`() {
        for (c in cases.getValue("css").jsonArray.map { it.jsonObject }) {
            var style = styleOf(c.getValue("input").jsonObject)
            if (c["preview"]?.jsonPrimitive?.booleanOrNull == true) style = style.resolved(CaptionPlayer.BROWSER)
            val css = style.css()
            val actual = mapOf(
                "size" to css.size, "color" to css.color, "weight" to css.weight, "fontStyle" to css.fontStyle,
                "shadow" to css.shadow, "background" to css.background,
            )
            assertEquals(c.toString(), c.getValue("expect").jsonObject.mapValues { it.value.plain() }, actual)
        }
    }

    @Test
    fun `auto resolves per player and explicit choices win`() {
        assertEquals(CaptionEdge.OUTLINE, CaptionStyle().resolved(CaptionPlayer.MPV).edge)
        assertEquals(0, CaptionStyle().resolved(CaptionPlayer.MPV).background)
        assertEquals(80, CaptionStyle().resolved(CaptionPlayer.BROWSER).background)
        val chosen = CaptionStyle(edge = CaptionEdge.SHADOW, background = 25)
        assertEquals(chosen, chosen.resolved(CaptionPlayer.MPV))
        assertEquals(chosen, chosen.resolved(CaptionPlayer.BROWSER))
    }

    @Test
    fun `which tracks follow the style`() {
        for (c in cases.getValue("kinds").jsonArray.map { it.jsonObject }) {
            val kind = CaptionKind.of(raw(c["codec"]) as String?, c["burnedIn"]?.jsonPrimitive?.booleanOrNull ?: false)
            assertEquals(c.toString(), c.getValue("kind").jsonPrimitive.content, kind.name.lowercase())
        }
        assertTrue(CaptionKind.TEXT.styled)
        assertFalse(CaptionKind.STYLED.styled)
        assertFalse(CaptionKind.IMAGE.styled)
        assertFalse(CaptionKind.BURNED_IN.styled)
    }

    @Test
    fun `invalid styles cannot be built directly and choices are all valid`() {
        assertThrows(IllegalArgumentException::class.java) { CaptionStyle(size = 49) }
        assertThrows(IllegalArgumentException::class.java) { CaptionStyle(size = 251) }
        assertThrows(IllegalArgumentException::class.java) { CaptionStyle(color = "#FFFFFF") }
        assertThrows(IllegalArgumentException::class.java) { CaptionStyle(background = 101) }
        assertThrows(IllegalArgumentException::class.java) { CaptionStyle(background = -2) }
        CaptionStyle.sizes.forEach { CaptionStyle(size = it) }
        CaptionStyle.backgrounds.forEach { CaptionStyle(background = it) }
        CaptionStyle.colors.forEach { CaptionStyle(color = it) }
        assertTrue(CaptionStyle.DEFAULT_SIZE in CaptionStyle.sizes)
        assertTrue(CaptionStyle.DEFAULT_COLOR in CaptionStyle.colors)
        assertTrue(CaptionStyle.AUTO_BACKGROUND in CaptionStyle.backgrounds)
        assertEquals(0xFFCC00, CaptionStyle.rgb("#ffcc00"))
        assertEquals(0xFFFFFF, CaptionStyle.rgb("broken"))
        assertEquals(listOf("0", "0.05", "0.1", "0.5", "0.99", "1"), listOf(0, 5, 10, 50, 99, 100).map(CaptionStyle::fraction))
        assertEquals(CaptionEdge.SHADOW, CaptionEdge.parse("shadow"))
        assertNull(CaptionEdge.parse("Shadow"))
    }
}
