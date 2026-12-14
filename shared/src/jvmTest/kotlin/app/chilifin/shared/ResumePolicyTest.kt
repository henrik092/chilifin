package app.chilifin.shared

import app.chilifin.player.ResumePolicy
import app.chilifin.player.ResumeTracker
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The browser test (browser/src/player/resume.test.ts) runs the same examples through the JS exports. */
class ResumePolicyTest {
    private val cases = Json.parseToJsonElement(
        requireNotNull(javaClass.getResourceAsStream("/resume-scenarios.json")).bufferedReader().use { it.readText() },
    ).jsonObject

    private fun examples(name: String) = cases.getValue(name).jsonArray.map { it.jsonObject }
    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content
    private fun JsonObject.number(name: String) = getValue(name).jsonPrimitive.int
    private fun JsonObject.millis(name: String) = getValue(name).jsonPrimitive.long

    @Test
    fun `rewind follows amount, minimum pause and elapsed time`() {
        for (c in examples("rewind")) {
            assertEquals(
                c.millis("expected"),
                ResumePolicy.rewindMs(c.number("amount"), c.number("minimum"), c.millis("pausedMs")),
                c.text("name"),
            )
        }
    }

    @Test
    fun `the resume target never lies before the start`() {
        for (c in examples("target")) {
            assertEquals(c.millis("expected"), ResumePolicy.targetMs(c.millis("position"), c.millis("rewind")), c.toString())
        }
    }

    @Test
    fun `viewer pauses are used once and dropped by seeks and new titles`() {
        for (sequence in examples("sequences")) {
            val name = sequence.text("name")
            val tracker = ResumeTracker()
            for (step in sequence.getValue("steps").jsonArray.map { it.jsonObject }) {
                when (step.text("op")) {
                    "pause" -> tracker.paused(step.millis("at"), step.millis("position"), step.text("media"))
                    "cancel" -> tracker.cancel()
                    "resume" -> {
                        val position = step.millis("position")
                        val rewind = tracker.resumed(
                            step.millis("at"), position, step.text("media"),
                            sequence.number("amount"), sequence.number("minimum"),
                        )
                        assertEquals(step.millis("expect"), rewind, name)
                        step["target"]?.let { assertEquals(it.jsonPrimitive.long, ResumePolicy.targetMs(position, rewind), name) }
                        assertFalse(tracker.pending, "$name: a resume consumes the pause")
                    }
                    else -> error("unknown op in $name")
                }
            }
        }
    }

    @Test
    fun `pending reflects a recorded viewer pause`() {
        val tracker = ResumeTracker()
        assertFalse(tracker.pending)
        tracker.paused(0, 1_000, "a")
        assertTrue(tracker.pending)
        tracker.cancel()
        assertFalse(tracker.pending)
        tracker.paused(-1, 1_000, "a")
        assertFalse(tracker.pending, "an invalid clock records nothing")
    }

    @Test
    fun `every account choice gives the expected skip`() {
        for (amount in 0..ResumePolicy.MAX_AMOUNT_SECONDS) {
            for (minimum in listOf(0, 5, 10, 30, 60, 300)) {
                val expected = if (amount == 0) 0L else amount * 1_000L
                assertEquals(expected, ResumePolicy.rewindMs(amount, minimum, minimum * 1_000L), "$amount/$minimum")
                // For minimum 0 this is -1 ms: no pause recorded.
                assertEquals(0L, ResumePolicy.rewindMs(amount, minimum, minimum * 1_000L - 1), "$amount/$minimum")
            }
        }
    }
}
