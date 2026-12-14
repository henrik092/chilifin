package app.chilifin.shared

import app.chilifin.player.ProfileState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Pure merge rules shared by Android, desktop and browser. */
class ProfileStateTest {
    private fun restart(state: ProfileState) = ProfileState.decode(state.encode())

    @Test
    fun `a server stamp at the upper bound does not make the next edit undecodable`() {
        val state = ProfileState.empty()
        state.merge(mapOf("skip" to "ask", "skip.changedAt" to "253402300799999"))
        state.select(mapOf("back" to "20"), 10)
        val restored = restart(state)
        assertEquals("20", restored.values()["back"])
        val update = restored.merge(mapOf("skip" to "ask", "skip.changedAt" to "253402300799999"))!!
        assertEquals("253402300799999", update["back.changedAt"])
        assertNull(restored.merge(update + mapOf("skip" to "ask", "skip.changedAt" to "253402300799999")))
    }

    @Test
    fun `an empty account and plain reads never produce writes`() {
        val state = ProfileState.decode(null)
        assertNull(state.merge(null))
        assertNull(state.merge(emptyMap()))
        assertNull(state.merge(mapOf("back" to "15", "back.changedAt" to "10")))
        assertEquals(mapOf("back" to "15"), state.values())
        assertFalse(state.hasPending)
        assertNull(restart(state).merge(mapOf("back" to "15", "back.changedAt" to "10")))
    }

    @Test
    fun `only edited fields are uploaded and invalid choices are ignored`() {
        val state = ProfileState.decode(null)
        assertFalse(state.select(mapOf("back" to "7", "volume" to "5", "skip" to "maybe"), 100))
        assertTrue(state.select(mapOf("back" to "15", "audio" to ""), 100))
        assertTrue(state.select(mapOf("back" to "15"), 200), "a repeated explicit selection must supersede intervening edits")
        val updates = state.merge(mapOf("forward" to "45", "forward.changedAt" to "50", "foreign" to "x"))!!
        assertEquals(setOf("back", "back.changedAt", "audio", "audio.changedAt"), updates.keys)
        assertEquals("15", updates["back"])
        assertEquals("200", updates["back.changedAt"])
        assertEquals("", updates["audio"])
        assertEquals(mapOf("back" to "15", "audio" to "", "forward" to "45"), state.values())
    }

    @Test
    fun `a confirmed write clears only its own field`() {
        val state = ProfileState.decode(null)
        state.select(mapOf("back" to "15"), 100)
        state.select(mapOf("skip" to "auto"), 100)
        val times = state.merge(emptyMap())!!
        state.select(mapOf("skip" to "off"), 100)
        // The server holds the earlier upload; "skip" changed again meanwhile.
        val updates = state.merge(times)!!
        assertEquals(setOf("skip", "skip.changedAt"), updates.keys)
        assertEquals("off", updates["skip"])
        assertEquals(setOf("skip"), state.pendingKeys())
        assertTrue(updates.getValue("skip.changedAt").toLong() > times.getValue("skip.changedAt").toLong())
    }

    @Test
    fun `a newer remote edit wins per field, an older one loses`() {
        val state = ProfileState.decode(null)
        state.select(mapOf("back" to "15", "forward" to "45"), 1_000)
        val updates = state.merge(
            mapOf(
                "back" to "20", "back.changedAt" to "2000",
                "forward" to "60", "forward.changedAt" to "500",
            ),
        )!!
        assertEquals(setOf("forward", "forward.changedAt"), updates.keys)
        assertEquals(mapOf("back" to "20", "forward" to "45"), state.values())
        assertEquals(setOf("forward"), state.pendingKeys())
    }

    @Test
    fun `a newer value this version cannot use retires the edit but keeps a local fallback`() {
        val state = ProfileState.decode(null)
        state.select(mapOf("skip" to "auto"), 1_000)
        assertNull(state.merge(mapOf("skip" to "future-mode", "skip.changedAt" to "2000")))
        assertEquals(mapOf("skip" to "auto"), state.values())
        assertFalse(state.hasPending)
        assertNull(restart(state).merge(mapOf("skip" to "future-mode", "skip.changedAt" to "2000")))
    }

    @Test
    fun `an explicit server reset falls back to the device setting and prevents resurrection`() {
        val state = ProfileState.decode(null)
        state.merge(mapOf("still" to "5", "still.changedAt" to "1"))
        assertEquals(mapOf("still" to "5"), state.values())
        val reset = mapOf("still" to "~", "still.changedAt" to "2")
        assertNull(state.merge(reset))
        assertEquals(emptyMap(), state.values())
        assertEquals(reset, restart(state).merge(mapOf("still" to "5", "still.changedAt" to "1")))
    }

    @Test
    fun `a write dropped by another client is repeated`() {
        val state = ProfileState.decode(null)
        state.select(mapOf("intro" to "8"), 100)
        val first = state.merge(emptyMap())!!
        // Another client's read-modify-write removed our field again.
        assertEquals(first, state.merge(mapOf("foreign" to "x")))
        // Or restored an older value.
        assertEquals(first, state.merge(mapOf("intro" to "5", "intro.changedAt" to "99")))
        assertNull(state.merge(first))
        assertFalse(state.hasPending)
    }

    @Test
    fun `a new choice beats everything seen before even with clock rollback`() {
        val state = ProfileState.decode(null)
        state.merge(mapOf("delay" to "20", "delay.changedAt" to "4102444800000"))
        state.select(mapOf("delay" to "30"), 1_000)
        val updates = state.merge(mapOf("delay" to "20", "delay.changedAt" to "4102444800000"))!!
        assertEquals("4102444800001", updates["delay.changedAt"])
        // A second local edit after the clock went back still supersedes the first upload.
        val restored = restart(state)
        restored.select(mapOf("delay" to "40"), 10)
        assertEquals("4102444800002", restored.merge(updates)!!["delay.changedAt"])
    }

    @Test
    fun `hostile or damaged server data is ignored`() {
        val state = ProfileState.decode(null)
        state.select(mapOf("back" to "15"), 1_000)
        val remote = mapOf(
            "back" to "20;skip=auto", "back.changedAt" to "99999999999999999999",
            "forward" to null, "forward.changedAt" to "-5",
            "still" to "5", "still.changedAt" to "1e12",
            "shortcuts" to "kkkkkkkk",
            "audio" to "x".repeat(10_000),
        )
        val updates = state.merge(remote)!!
        assertEquals(setOf("back", "back.changedAt"), updates.keys)
        assertEquals(mapOf("back" to "15", "still" to "5"), state.values())
        val saturated = ProfileState.decode(null)
        saturated.merge(mapOf("back" to "20", "back.changedAt" to Long.MAX_VALUE.toString()))
        saturated.select(mapOf("back" to "25"), 1)
        assertEquals("1", saturated.merge(mapOf("back" to "20", "back.changedAt" to Long.MAX_VALUE.toString()))!!["back.changedAt"])
    }

    @Test
    fun `an offline repeat after an intervening choice still wins and is confirmed`() {
        val state = ProfileState.empty()
        val remote = mapOf("skip" to "off", "skip.changedAt" to "2000")
        state.select(mapOf("skip" to "auto"), 1000)
        state.select(mapOf("skip" to "auto"), 3000)
        val updates = restart(state).merge(remote)!!
        assertEquals(mapOf("skip" to "auto", "skip.changedAt" to "3000"), updates)
        assertNull(state.merge(updates))
        assertFalse(state.hasPending)
    }

    @Test
    fun `broken future stamps cannot make the next choice impossible to confirm`() {
        for (invalid in listOf("9999999999999999", "999999999999999", Long.MAX_VALUE.toString())) {
            val state = ProfileState.empty()
            val remote = mapOf("back" to "20", "back.changedAt" to invalid)
            state.merge(remote)
            state.select(mapOf("back" to "25"), 10)
            val restored = restart(state)
            val updates = restored.merge(remote)!!
            assertEquals("10", updates["back.changedAt"])
            assertNull(restored.merge(updates))
            assertFalse(restored.hasPending)
        }
    }

    @Test
    fun `a stale POST after confirmation is repaired on the next read even after restart`() {
        val phone = ProfileState.empty()
        val old = mapOf("back" to "10", "back.changedAt" to "100")
        phone.merge(old)
        phone.select(mapOf("back" to "25", "intro" to "6"), 200)
        val chosen = phone.merge(old)!!
        assertNull(phone.merge(chosen))
        val reopened = restart(phone)
        val late = old + mapOf("skip" to "auto", "skip.changedAt" to "201")
        assertEquals(chosen, reopened.merge(late))
        assertEquals(mapOf("back" to "25", "intro" to "6", "skip" to "auto"), reopened.values())
        assertTrue(reopened.hasPending)
        assertNull(reopened.merge(late + chosen))
        assertFalse(reopened.hasPending)
    }

    @Test
    fun `two concurrent edits with the same timestamp converge`() {
        val a = ProfileState.empty()
        val b = ProfileState.empty()
        a.select(mapOf("back" to "25"), 10)
        b.select(mapOf("back" to "10"), 10)
        val fromA = a.merge(emptyMap())!!
        val fromB = b.merge(emptyMap())!!
        assertEquals(fromA, a.merge(fromB))
        assertNull(b.merge(fromA))
        assertEquals(a.values(), b.values())
    }

    @Test
    fun `the cache keeps pending edits and drops anything damaged`() {
        val state = ProfileState.decode(null)
        state.merge(mapOf("forward" to "45", "forward.changedAt" to "5"))
        state.select(mapOf("back" to "15", "audio" to "", "shortcuts" to "jklmfsnp"), 100)
        val restored = restart(state)
        assertEquals(state.encode(), restored.encode())
        assertEquals(setOf("back", "audio", "shortcuts"), restored.pendingKeys())
        assertEquals(mapOf("forward" to "45", "back" to "15", "audio" to "", "shortcuts" to "jklmfsnp"), restored.values())
        for (bad in listOf(null, "", "garbage", "p0;back=15@1", "back=15@1")) {
            assertEquals(emptyMap(), ProfileState.decode(bad).values())
        }
        val mixed = ProfileState.decode("p1;~seen=x;back=7@5;forward=45@abc;skip=auto@0;still=5;bogus=1;still=3;outro=off@9")
        assertEquals(mapOf("still" to "5", "outro" to "off"), mixed.values())
        assertEquals(setOf("outro"), mixed.pendingKeys())
    }

    @Test
    fun `another tab's newer edits are taken over per field`() {
        val tabA = ProfileState.decode(null)
        tabA.select(mapOf("back" to "15", "skip" to "auto"), 100)
        val tabB = restart(tabA)
        tabB.select(mapOf("skip" to "off"), 100)
        tabB.select(mapOf("recap" to "auto"), 100)
        assertTrue(tabA.absorb(tabB.encode()))
        assertEquals(mapOf("back" to "15", "skip" to "off", "recap" to "auto"), tabA.values())
        assertFalse(tabA.absorb(tabB.encode()))
        // An older copy never replaces a newer local edit.
        val old = ProfileState.decode(null).apply { select(mapOf("skip" to "ask"), 1) }
        assertFalse(tabA.absorb(old.encode()))
        assertEquals("off", tabA.values()["skip"])
        assertFalse(tabA.absorb("garbage"))
    }
}
