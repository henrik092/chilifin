package app.chilifin.player

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertEquals
import org.junit.Test

/** Run by both Android and desktop. Browser tests use the same examples through the JS exports. */
class QualityLimitsTest {
    private val cases = Json.parseToJsonElement(
        requireNotNull(javaClass.getResourceAsStream("/quality-scenarios.json")).bufferedReader().use { it.readText() },
    ).jsonObject

    private fun examples(name: String) = cases.getValue(name).jsonArray.map { it.jsonObject }
    private fun JsonObject.textOrNull(name: String) = get(name)?.takeUnless { it is JsonNull }?.jsonPrimitive?.content
    private fun JsonObject.texts(name: String) = getValue(name).jsonArray.map { it.jsonPrimitive.content }

    @Test
    fun resolutionChoicesMatchAndroid() {
        assertEquals(cases.getValue("resolutions").jsonArray.map { it.jsonPrimitive.int }, QualityLimits.resolutions)
        for (c in examples("normalize")) {
            assertEquals(c.toString(), c.getValue("limit").jsonPrimitive.int, QualityLimits.resolution(c.getValue("value").jsonPrimitive.intOrNull))
        }
    }

    @Test
    fun theOriginalIsOnlyPlayedWithinBothLimits() {
        for (c in examples("exceeded")) {
            val result = QualityLimits.limitsExceeded(
                c.getValue("bitrate").jsonPrimitive.longOrNull,
                c.getValue("height").jsonPrimitive.intOrNull,
                c.getValue("maxBitrate").jsonPrimitive.long,
                c.getValue("maxHeight").jsonPrimitive.int,
            )
            assertEquals(c.toString(), c.texts("result"), result)
        }
    }

    @Test
    fun namesOfPicturesAndLimits() {
        for (c in examples("names")) {
            val name = QualityLimits.resolutionName(c.getValue("width").jsonPrimitive.intOrNull, c.getValue("height").jsonPrimitive.intOrNull)
            assertEquals(c.toString(), c.textOrNull("name"), name)
        }
        for ((limit, name) in cases.getValue("limitNames").jsonObject) {
            assertEquals(limit, name.takeUnless { it is JsonNull }?.jsonPrimitive?.content, QualityLimits.limitName(limit.toInt()))
        }
    }

    @Test
    fun onlyKnownTranscodeReasonsPass() {
        for (c in examples("reasons")) {
            val reasons = TranscodeReasons.parse(c.textOrNull("raw"))
            assertEquals(c.toString(), c.texts("reasons"), reasons)
            assertEquals(c.toString(), c.texts("groups"), reasons.map { TranscodeReasons.group(it) })
        }
        assertEquals(null, TranscodeReasons.group("Bogus"))
    }
}
