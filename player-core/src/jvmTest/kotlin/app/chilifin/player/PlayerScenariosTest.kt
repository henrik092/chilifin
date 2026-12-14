package app.chilifin.player

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Run by both Android and desktop. Browser tests use the same examples through the JS exports. */
class PlayerScenariosTest {
    private val cases = Json.parseToJsonElement(
        requireNotNull(javaClass.getResourceAsStream("/player-scenarios.json")).bufferedReader().use { it.readText() },
    ).jsonObject

    private fun examples(name: String) = cases.getValue(name).jsonArray.map { it.jsonObject }
    private fun entries(name: String) = cases.getValue(name).jsonObject
    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content
    private fun JsonObject.flag(name: String) = get(name)?.jsonPrimitive?.boolean ?: false
    private fun JsonObject.number(name: String) = getValue(name).jsonPrimitive.int

    @Test
    fun `an original download follows the chosen version and its display name`() {
        for (c in examples("versions")) {
            val multiple = c.flag("multiple")
            assertEquals(c["file"]?.jsonPrimitive?.content, MediaVersions.originalId("main", c.text("source"), multiple))
            assertEquals(c["label"]?.jsonPrimitive?.content, MediaVersions.label(c.text("name"), multiple))
        }
        val versions = examples("versions")
        assertTrue(MediaVersions.same(versions[0].text("source").uppercase(), versions[1].text("source")))
        assertFalse(MediaVersions.same("provider-A", "provider-B"))
    }

    @Test
    fun `adding subtitles maps duplicates in order even when the path is hidden`() {
        fun tracks(key: String) = examples(key).map { stream ->
            val sub = stream.text("type") == "Subtitle"
            SourceTrack(stream.number("index"), sub, sub, null, stream.text("language"), null, null, stream.flag("forced"), false)
        }
        val example = entries("subtitleUpdate")
        val update = SubtitlePolicy.refresh(tracks("sourceBefore"), tracks("sourceAfter"), example.text("language"))
        assertEquals(example.number("added"), update.addedIndex)
        assertEquals(
            example.getValue("mapped").jsonObject.entries.associate { (index, current) -> index.toInt() to current.jsonPrimitive.int },
            update.indexMap,
        )
    }

    @Test
    fun `one timeline handles out-of-order overlaps, disabled segments, rewinds and near-end positions`() {
        val windows = examples("windows").map { SegmentWindow(it.text("type"), it.text("start").toDouble(), it.text("end").toDouble()) }
        val preferences = PlayerPolicy.defaults + ("commercial" to "auto")
        val history = SegmentHistory()
        val timeline = SegmentTimeline(windows, history)
        for (frame in examples("segmentTimeline")) {
            val position = frame.text("position").toDouble()
            val expected = frame.text("index").toInt()
            val decision = timeline.at(position, preferences::get)
            assertEquals(frame.toString(), if (frame.flag("auto")) expected else -1, decision.auto)
            assertEquals(frame.toString(), if (frame.flag("auto")) -1 else expected, decision.offer)
            if (decision.auto >= 0) {
                assertTrue(timeline.claim(decision.auto))
                assertFalse(timeline.claim(decision.auto))
            }
        }
        // A quality change can reload the same timestamps in a different order.
        val reordered = SegmentTimeline(windows.reversed(), history)
        assertEquals(-1, reordered.at(12.0, preferences::get).auto)
        assertEquals(4, SegmentTimeline(windows).at(12.0, preferences::get).auto)
    }

    @Test
    fun profileFieldsAndBoundaries() {
        assertEquals(entries("defaults").mapValues { it.value.jsonPrimitive.content }, PlayerPolicy.defaults)
        PlayerPolicy.defaults.forEach { (key, value) ->
            assertTrue(key, PlayerPolicy.valid(key, value))
            PlayerPolicy.choices(key).forEach { assertTrue(key, PlayerPolicy.valid(key, it.toString())) }
        }
        for ((key, invalid) in entries("invalid")) {
            for (value in invalid.jsonArray) assertFalse("$key=$value", PlayerPolicy.valid(key, value.jsonPrimitive.content))
        }
    }

    @Test
    fun chapterKeysSkipDuplicatesAndRestartTheCurrentChapter() {
        for (c in examples("chapters")) {
            val target = ChapterPolicy.target(listOf(70.0, 0.0, 20.0, 20.1, -3.0), c.text("at").toDouble(), c.flag("next"))
            assertEquals(c.toString(), c["target"]?.jsonPrimitive?.content?.toDouble(), target)
        }
        assertNull(ChapterPolicy.target(listOf(0.0), 30.0, false))
    }

    @Test
    fun inputsAndPriority() {
        for (c in examples("keys")) {
            val bindings = c["bindings"]?.jsonPrimitive?.content ?: PlayerPolicy.DEFAULT_SHORTCUTS
            val action = PlayerPolicy.keyAction(c.text("key"), bindings, c.flag("repeat"), c.flag("modified"), c.flag("editing"))
            assertEquals(c.toString(), c["action"]?.jsonPrimitive?.content, action)
        }
        for ((action, item) in entries("rebind")) {
            val c = item.jsonObject
            assertEquals(action, c.text("bindings"), PlayerPolicy.rebind(PlayerPolicy.DEFAULT_SHORTCUTS, action, c.text("letter")))
        }
        for (c in examples("gestures")) {
            assertEquals(c.toString(), c["action"]?.jsonPrimitive?.content, PlayerPolicy.mouseAction(c.number("clicks"), c.flag("pending")))
        }
        for (c in examples("exit")) {
            assertEquals(c.toString(), c.text("target"), PlayerPolicy.exitTarget(c.flag("panel"), c.flag("fullscreen")))
        }
    }

    @Test
    fun nextEpisodeSegmentsAndLanguages() {
        for (c in examples("episodes")) {
            assertEquals(c.toString(), c.text("mode"), PlayerPolicy.nextMode(c.flag("autoplay"), c.number("still"), c.number("played")))
        }
        for ((name, key) in entries("segments")) assertEquals(name, key.jsonPrimitive.content, PlayerPolicy.segmentKey(name))
        assertNull(PlayerPolicy.segmentKey("Unknown"))
        for ((code, language) in entries("languages")) assertEquals(code, language.jsonPrimitive.content, PlayerPolicy.language(code))
        for (code in PlayerPolicy.languageCodes) {
            assertEquals(code, PlayerPolicy.language(PlayerPolicy.iso3(code)))
            assertEquals(code, PlayerPolicy.language(PlayerPolicy.bibliographic(code)))
        }
        assertEquals("ger", PlayerPolicy.bibliographic("deu"))
        assertEquals("fre", PlayerPolicy.bibliographic("fr-CA"))
        assertEquals("mao", PlayerPolicy.bibliographic("mri"))
        assertEquals("fil", PlayerPolicy.bibliographic("fil"))
    }

    @Test
    fun timerUsesElapsedTimeAndNeverRevivesACancelledCountdown() {
        val timer = EpisodeTimer()
        for (row in examples("timer")) {
            val result = timer.remaining(row.text("mode"), row.number("delay"), row.number("at").toLong())
            assertEquals(row["left"]?.jsonPrimitive?.int, result)
        }
    }
}
