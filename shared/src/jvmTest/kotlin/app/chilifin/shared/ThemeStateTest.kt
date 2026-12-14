package app.chilifin.shared

import app.chilifin.player.ThemePalette
import app.chilifin.player.ThemeState
import app.chilifin.shared.theme.PlayerTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The theme rules in player-core, which Android, desktop and the browser share. */
class ThemeStateTest {
    @Test
    fun `the catalog keeps wire names, picker order and colors`() {
        val expected = listOf(
            listOf(0xFFD2BCFF, 0xFFB796FF, 0xFF280C4E, 0xFF15121C),
            listOf(0xFFAAC7FF, 0xFF85AFFA, 0xFF071E40, 0xFF111318),
            listOf(0xFF98D5A4, 0xFF6EBB81, 0xFF072813, 0xFF101510),
            listOf(0xFFFFB657, 0xFFE99C38, 0xFF301800, 0xFF1C1715),
            listOf(0xFF659FFF, 0xFF468AF5, 0xFF001532, 0xFF0A1017),
            listOf(0xFFF9F4FF, 0xFFBDBDBD, 0xFF121212, 0xFF000000),
            listOf(0xFFFF9289, 0xFFF77770, 0xFF340904, 0xFF1A1110),
            listOf(0xFFDAA47B, 0xFFBE8C66, 0xFF271507, 0xFF19120D),
            listOf(0xFF2DD4BF, 0xFF14B8A6, 0xFF04201C, 0xFF0D0F12),
        )
        assertEquals(
            listOf("PURPLE", "BLUE", "GREEN", "ORANGE", "BOLD_BLUE", "OLED_BLACK", "RED", "BROWN", "TURQUOISE"),
            PlayerTheme.entries.map { it.name },
        )
        assertEquals(expected, PlayerTheme.entries.map { listOf(it.accent, it.accentDark, it.onAccent, it.background) })
        assertEquals(0xFF464C55, PlayerTheme.TRACK)
        assertEquals(PlayerTheme.TURQUOISE, ThemePalette.DEFAULT)
        assertEquals(PlayerTheme.RED, PlayerTheme.parse("RED"))
        assertNull(PlayerTheme.parse("red"))
    }

    @Test
    fun `plain values and unknown themes never produce writes`() {
        val state = ThemeState()
        assertNull(state.merge(null))
        assertNull(state.theme)
        assertNull(state.merge(mapOf("theme" to "FUTURE", "changedAt" to "5")))
        assertNull(state.theme)
        assertNull(state.merge(mapOf("theme" to "RED", "other" to "x")))
        assertEquals("RED", state.theme)
        // A removed server value keeps the last local theme.
        assertNull(state.merge(emptyMap()))
        assertEquals("RED", state.theme)
        assertNull(state.pendingAt)
        assertFalse(state.select("FUTURE", 10))
        assertNull(state.pendingAt)
    }

    @Test
    fun `an explicit choice returns only its own fields and is confirmed by the write`() {
        val state = ThemeState("RED")
        assertTrue(state.select("RED", 50))
        val updates = state.merge(mapOf("theme" to "GREEN", "changedAt" to "40", "other" to "x"))
        assertEquals(mapOf("theme" to "RED", "changedAt" to "50"), updates)
        assertTrue(state.confirm(updates!!))
        assertNull(state.pendingAt)
        assertFalse(state.confirm(updates))
    }

    @Test
    fun `a choice during the write stays pending`() {
        val state = ThemeState()
        state.select("RED", 50)
        val updates = state.merge(emptyMap())!!
        state.select("BLUE", 10)
        assertEquals(51L, state.pendingAt)
        assertFalse(state.confirm(updates))
        assertEquals("BLUE", state.theme)
        assertEquals(mapOf("theme" to "BLUE", "changedAt" to "51"), state.merge(updates))
    }

    @Test
    fun `a lost acknowledgement needs no second write`() {
        val state = ThemeState("RED", 123)
        assertNull(state.merge(mapOf("theme" to "RED", "changedAt" to "123")))
        assertNull(state.pendingAt)
    }

    @Test
    fun `newer remote edits win, unknown ones keep the local fallback`() {
        val known = ThemeState("RED", 100)
        assertNull(known.merge(mapOf("theme" to "GREEN", "changedAt" to "200")))
        assertEquals("GREEN", known.theme)
        assertNull(known.pendingAt)

        val unknown = ThemeState("RED", 100)
        assertNull(unknown.merge(mapOf("theme" to "FUTURE", "changedAt" to "200")))
        assertEquals("RED", unknown.theme)
        assertNull(unknown.pendingAt)
    }

    @Test
    fun `explicit choices supersede everything seen, also on a slower clock`() {
        val state = ThemeState()
        state.merge(mapOf("theme" to "GREEN", "changedAt" to "4102444800000"))
        state.select("ORANGE", 1)
        assertEquals(mapOf("theme" to "ORANGE", "changedAt" to "4102444800001"), state.merge(mapOf("theme" to "GREEN", "changedAt" to "4102444800000")))
        val restored = ThemeState("RED", Long.MAX_VALUE)
        restored.select("BLUE", 1)
        assertEquals(Long.MAX_VALUE, restored.pendingAt)
    }

    @Test
    fun `damaged input is treated as missing`() {
        assertNull(ThemeState("FUTURE", 5).theme)
        assertNull(ThemeState("FUTURE", 5).pendingAt)
        assertNull(ThemeState("RED", -1).pendingAt)
        // A server timestamp that is not plain digits counts as none, so the edit is written.
        for (stamp in listOf("12x", "-5", "+5", " 5", "99999999999999999999")) {
            val state = ThemeState("RED", 3)
            assertEquals("3", state.merge(mapOf("theme" to "GREEN", "changedAt" to stamp))?.get("changedAt"), stamp)
        }
    }

    @Test
    fun `another copy hands over only newer pending choices`() {
        val state = ThemeState("RED", 100)
        assertFalse(state.absorb("GREEN", null))
        assertFalse(state.absorb("GREEN", 90))
        assertFalse(state.absorb("FUTURE", 300))
        assertEquals("RED", state.theme)
        assertTrue(state.absorb("GREEN", 200))
        assertEquals("GREEN", state.theme)
        assertEquals(200L, state.pendingAt)
        state.select("BLUE", 1)
        assertEquals(201L, state.pendingAt)
    }

    @Test
    fun `a confirmed choice repairs a delayed older write of another device, also after restart`() {
        // TV uploads RED@10, its answer is delayed. The phone picks GREEN@11 and writes first.
        val phone = ThemeState("RED")
        phone.select("GREEN", 11)
        val write = phone.merge(mapOf("theme" to "RED", "changedAt" to "5"))!!
        assertTrue(phone.confirm(write))
        assertEquals(11L, phone.confirmedAt)
        assertNull(phone.pendingAt)
        // Then the TV's full document lands. Reading it brings the phone's choice back.
        val tv = mapOf("theme" to "RED", "changedAt" to "10", "other" to "x")
        val repair = mapOf("theme" to "GREEN", "changedAt" to "11")
        assertEquals(repair, phone.merge(tv))
        assertEquals("GREEN", phone.theme)
        assertEquals(11L, phone.pendingAt)
        assertNull(phone.confirmedAt)
        assertTrue(phone.confirm(repair))
        assertNull(phone.merge(repair))
        assertEquals(11L, phone.confirmedAt)

        val restarted = ThemeState("GREEN", null, 11)
        assertEquals(repair, restarted.merge(tv))
        // A plain or legacy cache never writes because of the same answer.
        val plain = ThemeState("GREEN")
        assertNull(plain.merge(tv))
        assertEquals("RED", plain.theme)
    }

    @Test
    fun `only a proven older known theme repairs a confirmed choice`() {
        fun confirmed() = ThemeState("GREEN", null, 11)
        // A missing value or timestamp never writes; a missing value keeps the confirmed choice.
        for (remote in listOf(null, emptyMap(), mapOf("changedAt" to "10"), mapOf("other" to "x"))) {
            val state = confirmed()
            assertNull(state.merge(remote), remote.toString())
            assertEquals("GREEN", state.theme)
            assertEquals(11L, state.confirmedAt)
        }
        // A newer, equally old, unstamped or damaged remote theme is taken over without a write.
        for (stamp in listOf("12", "11", null, "abc", "99999999999999999999")) {
            val state = confirmed()
            assertNull(state.merge(mapOf("theme" to "RED", "changedAt" to stamp)), stamp)
            assertEquals("RED", state.theme)
            assertNull(state.confirmedAt)
            assertNull(state.merge(mapOf("theme" to "RED", "changedAt" to "10")), "dropped after $stamp")
        }
        // An unknown theme is never overwritten, even with an older timestamp; the local fallback stays.
        val unknown = confirmed()
        assertNull(unknown.merge(mapOf("theme" to "FUTURE", "changedAt" to "5")))
        assertEquals("GREEN", unknown.theme)
        assertNull(unknown.confirmedAt)
        // A pending edit wins over a confirmed time given with it.
        val both = ThemeState("RED", 5, 7)
        assertEquals(5L, both.pendingAt)
        assertNull(both.confirmedAt)
        assertNull(ThemeState("FUTURE", null, 7).confirmedAt)
        assertNull(ThemeState("RED", null, 0).confirmedAt)
    }

    @Test
    fun `a confirmed choice from a clock far ahead still yields to a later choice`() {
        val ahead = ThemeState("GREEN", null, Long.MAX_VALUE)
        assertEquals(
            mapOf("theme" to "GREEN", "changedAt" to Long.MAX_VALUE.toString()),
            ahead.merge(mapOf("theme" to "RED", "changedAt" to "4102444800000")),
        )
        assertTrue(ahead.confirm(ahead.merge(mapOf("theme" to "RED", "changedAt" to "1"))!!))
        // Any device that read the far stamp before choosing replaces it, and nobody writes back.
        val tv = ThemeState()
        val server = mapOf("theme" to "GREEN", "changedAt" to Long.MAX_VALUE.toString())
        tv.merge(server)
        tv.select("BLUE", 100)
        val write = tv.merge(server)!!
        assertTrue(tv.confirm(write))
        assertNull(ahead.merge(write))
        assertEquals("BLUE", ahead.theme)
        assertNull(ahead.confirmedAt)
        assertNull(tv.merge(write))
    }

    @Test
    fun `another copy hands over confirmed choices, older ones never replace newer local ones`() {
        val plain = ThemeState("RED")
        assertTrue(plain.absorb("GREEN", null, 11))
        assertEquals("GREEN", plain.theme)
        assertEquals(11L, plain.confirmedAt)
        // The other tab already confirmed the edit this one still sends.
        val pending = ThemeState("GREEN", 11)
        assertTrue(pending.absorb("GREEN", null, 11))
        assertNull(pending.pendingAt)
        assertEquals(11L, pending.confirmedAt)
        // A late, older state of another tab changes nothing.
        val newer = ThemeState("GREEN", null, 11)
        assertFalse(newer.absorb("RED", null, 10))
        assertFalse(newer.absorb("RED", 10, null))
        assertFalse(newer.absorb("RED", null, 11))
        assertFalse(newer.absorb("RED", null, null))
        assertEquals("GREEN", newer.theme)
        assertEquals(11L, newer.confirmedAt)
        val local = ThemeState("BLUE", 12)
        assertFalse(local.absorb("GREEN", null, 12))
        assertEquals(12L, local.pendingAt)
        // What was absorbed still counts for the next choice.
        newer.absorb("RED", null, 20)
        newer.select("BLUE", 1)
        assertEquals(21L, newer.pendingAt)
    }

    @Test
    fun `a remote choice taken over keeps its time, so late older answers cannot undo it`() {
        // Two tabs share the offline choice RED@10. Tab B reads the phone's newer GREEN@20.
        val a = ThemeState("RED", 10)
        val b = ThemeState("RED", 10)
        assertNull(b.merge(mapOf("theme" to "GREEN", "changedAt" to "20")))
        assertEquals("GREEN", b.theme)
        assertNull(b.pendingAt)
        assertEquals(20L, b.observedAt)
        // Tab A takes B's stored state over before merging its own older answer and writes nothing.
        assertTrue(a.absorb(b.theme, b.pendingAt, b.confirmedAt, b.observedAt))
        assertNull(a.pendingAt)
        val stale = listOf(
            emptyMap(),
            mapOf("theme" to "RED"),
            mapOf("theme" to "RED", "changedAt" to "10"),
            mapOf("theme" to "BLUE", "changedAt" to "19"),
            mapOf("theme" to "FUTURE", "changedAt" to "5"),
        )
        for (answer in stale) {
            assertNull(a.merge(answer), answer.toString())
            assertEquals("GREEN", a.theme, answer.toString())
            assertEquals(20L, a.observedAt, answer.toString())
            // The same holds after a restart from the stored time.
            val restarted = ThemeState("GREEN", null, null, 20)
            assertNull(restarted.merge(answer), answer.toString())
            assertEquals("GREEN", restarted.theme, answer.toString())
        }
        // The same answer again, a tie, a newer and an unknown newer edit are followed without writes.
        assertNull(a.merge(mapOf("theme" to "GREEN", "changedAt" to "20")))
        assertEquals(20L, a.observedAt)
        assertNull(a.merge(mapOf("theme" to "BLUE", "changedAt" to "20")))
        assertEquals("BLUE", a.theme)
        assertNull(a.merge(mapOf("theme" to "RED", "changedAt" to "30")))
        assertEquals("RED", a.theme)
        assertEquals(30L, a.observedAt)
        assertNull(a.merge(mapOf("theme" to "FUTURE", "changedAt" to "40")))
        assertEquals("RED", a.theme)
        assertEquals(40L, a.observedAt)
        assertNull(a.merge(mapOf("theme" to "GREEN", "changedAt" to "35")))
        assertEquals("RED", a.theme)
        // A plain value has no time and still follows any server answer without writing.
        val plain = ThemeState("GREEN")
        assertNull(plain.merge(mapOf("theme" to "RED", "changedAt" to "10")))
        assertEquals(10L, plain.observedAt)
        assertNull(plain.merge(mapOf("theme" to "RED", "changedAt" to "10")))
    }

    @Test
    fun `a newer unknown remote edit retires older pending edits of other copies, too`() {
        val b = ThemeState("RED", 100)
        assertNull(b.merge(mapOf("theme" to "FUTURE", "changedAt" to "200")))
        assertEquals("RED", b.theme)
        assertEquals(200L, b.observedAt)
        val a = ThemeState("RED", 100)
        assertTrue(a.absorb(b.theme, b.pendingAt, b.confirmedAt, b.observedAt))
        assertNull(a.merge(mapOf("theme" to "RED", "changedAt" to "50")))
        assertNull(a.pendingAt)
        assertNull(ThemeState().apply { merge(mapOf("theme" to "FUTURE", "changedAt" to "5")) }.observedAt)
    }

    @Test
    fun `a choice after a restart beats the stored remote time on a slower clock`() {
        val restarted = ThemeState("GREEN", null, null, 4102444800000)
        restarted.select("RED", 1)
        assertEquals(4102444800001, restarted.pendingAt)
        assertNull(restarted.observedAt)
        assertEquals(
            mapOf("theme" to "RED", "changedAt" to "4102444800001"),
            restarted.merge(mapOf("theme" to "GREEN", "changedAt" to "4102444800000")),
        )
        // Absorbing another copy's remote time counts for the next choice as well.
        val other = ThemeState("BLUE")
        assertTrue(other.absorb("GREEN", null, null, 500))
        other.select("RED", 1)
        assertEquals(501L, other.pendingAt)
    }

    @Test
    fun `another copy hands over observed times only when they are newer`() {
        val pending = ThemeState("RED", 10)
        assertFalse(pending.absorb("GREEN", null, null, 10))
        assertFalse(pending.absorb("GREEN", null, null, 9))
        assertEquals(10L, pending.pendingAt)
        // The other copy saw the server hold exactly this edit: it is confirmed.
        assertTrue(pending.absorb("RED", null, null, 10))
        assertNull(pending.pendingAt)
        assertEquals(10L, pending.confirmedAt)
        val observed = ThemeState("GREEN", null, null, 20)
        assertFalse(observed.absorb("RED", 10))
        assertFalse(observed.absorb("RED", null, 15))
        assertFalse(observed.absorb("RED", null, null, 15))
        assertFalse(observed.absorb("RED", null, null))
        assertEquals("GREEN", observed.theme)
        assertTrue(observed.absorb("RED", 21))
        assertEquals(21L, observed.pendingAt)
        assertNull(observed.observedAt)
        // Damaged or contradictory input is dropped.
        assertNull(ThemeState("FUTURE", null, null, 5).observedAt)
        assertNull(ThemeState("RED", 5, null, 7).observedAt)
        assertNull(ThemeState("RED", null, 5, 7).observedAt)
        assertNull(ThemeState("RED", null, null, 0).observedAt)
        assertNull(ThemeState("RED", null, null, -3).observedAt)
    }

    @Test
    fun `simultaneous choices in the same millisecond settle without a write loop`() {
        var server: Map<String, String> = mapOf("other" to "x")
        fun round(state: ThemeState): Boolean {
            val write = state.merge(server) ?: return false
            server = server + write
            assertTrue(state.confirm(write))
            return true
        }
        val tv = ThemeState().apply { select("RED", 10) }
        val phone = ThemeState().apply { select("GREEN", 10) }
        assertTrue(round(tv))
        assertTrue(round(phone))
        repeat(3) {
            assertFalse(round(tv))
            assertFalse(round(phone))
        }
        assertEquals("GREEN", tv.theme)
        assertEquals("GREEN", phone.theme)
        assertEquals("x", server["other"])
    }
}
