package app.chilifin.shared

import app.chilifin.player.NextUpCard
import app.chilifin.player.NextUpTiming
import app.chilifin.player.PlayerPolicy
import app.chilifin.player.ProfileState
import app.chilifin.shared.playback.PlayerPrefs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The account field "nextWhen": when every player offers the next title (Android's "Show next up"). */
class NextUpTimingTest {
    @Test
    fun `holding the last frame after seeking back is not a viewer pause`() {
        val card = NextUpCard()
        fun at(ms: Long, ended: Boolean = false, paused: Boolean = true) =
            card.update("credits", true, ended, if (ended) 60.0 else 52.0, 50.0, "auto", 5, ms, paused)
        assertEquals(5, at(0, ended = true))
        assertNull(at(2_000))
        assertTrue(card.visible)
        assertNull(at(20_000))
        assertEquals(5, at(21_000, paused = false))
        assertEquals(4, at(22_000, paused = false))
        card.cancel()
        assertNull(at(23_000, ended = true))
        assertNull(at(24_000))
        assertNull(at(25_000, paused = false))
    }

    @Test
    fun `a paused viewer keeps the credits while an ordinary end still advances`() {
        val card = NextUpCard()
        assertEquals(5, card.update("credits", true, false, 50.0, 50.0, "auto", 5, 0))
        assertNull(card.update("credits", true, false, 52.0, 50.0, "auto", 5, 2000, paused = true))
        assertTrue(card.visible)
        assertNull(card.update("credits", true, true, 55.0, 50.0, "auto", 5, 6000))
        assertEquals(5, NextUpCard().update("end", true, true, 55.0, null, "auto", 5, 6000, paused = true))
    }

    @Test
    fun `the field is part of the account profile with Android's default`() {
        assertEquals(NextUpTiming.END, PlayerPolicy.defaults[NextUpTiming.KEY])
        for (value in listOf("end", "credits", "never")) assertTrue(PlayerPolicy.valid("nextWhen", value), value)
        for (value in listOf("", "End", "outro", "credits ", "never!")) assertFalse(PlayerPolicy.valid("nextWhen", value), value)
        assertEquals("credits", PlayerPrefs.effective(mapOf("nextWhen" to "credits")).nextWhen)
        // A future value from another client falls back to this device, then to the default
        assertEquals("never", PlayerPrefs.effective(mapOf("nextWhen" to "outro"), mapOf("nextWhen" to "never")).nextWhen)
        assertEquals("end", PlayerPrefs.effective(emptyMap()).nextWhen)
    }

    @Test
    fun `an explicit choice syncs like every other account field`() {
        val state = ProfileState.empty()
        assertFalse(state.select(mapOf("nextWhen" to "outro"), 500))
        assertTrue(state.select(mapOf("nextWhen" to "credits"), 1_000))
        assertEquals(mapOf("nextWhen" to "credits", "nextWhen.changedAt" to "1000"), state.merge(emptyMap()))
        assertEquals("credits", ProfileState.decode(state.encode()).values()["nextWhen"])
        // Signing in without a choice never uploads the default
        assertNull(ProfileState.empty().merge(mapOf("nextWhen" to null)))
    }

    @Test
    fun `the credits start at the earliest outro of any case`() {
        assertEquals(1200.0, NextUpTiming.creditsStart(listOf("Intro", "OUTRO", "Outro"), listOf(30.0, 1300.0, 1200.0)))
        assertNull(NextUpTiming.creditsStart(listOf("Intro", "Recap", "Unknown"), listOf(0.0, 10.0, 20.0)))
        assertNull(NextUpTiming.creditsStart(emptyList(), emptyList()))
        // Mismatched or broken input never throws
        assertNull(NextUpTiming.creditsStart(listOf("Outro"), emptyList()))
        assertNull(NextUpTiming.creditsStart(listOf("Outro"), listOf(Double.NaN)))
        assertEquals(0.0, NextUpTiming.creditsStart(listOf("outro"), listOf(-5.0)))
    }

    @Test
    fun `when the card is offered`() {
        fun visible(nextWhen: String, ended: Boolean, position: Double, credits: Double? = 1200.0, hasNext: Boolean = true) =
            NextUpTiming.visible(nextWhen, hasNext, ended, position, credits)
        assertFalse(visible("end", false, 1250.0))
        assertTrue(visible("end", true, 1300.0))
        assertFalse(visible("credits", false, 1199.9))
        assertTrue(visible("credits", false, 1200.0))
        assertTrue(visible("credits", false, 1290.0))
        assertFalse(visible("credits", false, 1250.0, credits = null))
        assertTrue(visible("credits", true, 1300.0, credits = null))
        assertFalse(visible("never", true, 1300.0))
        assertFalse(visible("credits", true, 1300.0, hasNext = false))
        // An unknown value behaves like the default
        assertFalse(visible("outro", false, 1250.0))
        assertTrue(visible("outro", true, 1300.0))
    }

    @Test
    fun `what the end of playback does matches Android`() {
        assertEquals(NextUpTiming.CARD, NextUpTiming.atEnd("end", autoplay = false, hasNext = true))
        assertEquals(NextUpTiming.CARD, NextUpTiming.atEnd("credits", autoplay = true, hasNext = true))
        // Wholphin: "Never" with autoplay keeps the player with its controls, without autoplay it closes
        assertEquals(NextUpTiming.STAY, NextUpTiming.atEnd("never", autoplay = true, hasNext = true))
        assertEquals(NextUpTiming.LEAVE, NextUpTiming.atEnd("never", autoplay = false, hasNext = true))
        assertEquals(NextUpTiming.LEAVE, NextUpTiming.atEnd("end", autoplay = true, hasNext = false))
        assertTrue(NextUpTiming.skipButton(cardVisible = false))
        assertFalse(NextUpTiming.skipButton(cardVisible = true))
    }

    @Test
    fun `the card uses the shared countdown, follows seeking and keeps an explicit cancel`() {
        val card = NextUpCard()
        fun update(ended: Boolean, position: Double, now: Long, mode: String = "auto", delay: Int = 10) =
            card.update("credits", true, ended, position, 1200.0, mode, delay, now)
        assertNull(update(false, 1100.0, 0))
        assertFalse(card.visible)
        assertEquals(10, update(false, 1200.0, 1_000))
        assertEquals(7, update(false, 1203.0, 4_000))
        // Seeking back resets the countdown, coming back starts it again
        assertNull(update(false, 900.0, 5_000))
        assertFalse(card.visible)
        assertEquals(10, update(false, 1201.0, 6_000))
        card.cancel()
        assertNull(update(false, 1202.0, 7_000))
        assertTrue(card.visible)
        assertNull(update(false, 900.0, 8_000))
        assertNull(update(true, 1300.0, 9_000))
        assertTrue(card.visible)
    }

    @Test
    fun `a dismissed card returns at the end, still watching and an immediate start`() {
        val card = NextUpCard()
        assertNull(card.update("credits", true, false, 1200.0, 1200.0, "ask", 10, 0))
        assertTrue(card.asking)
        card.dismiss()
        assertFalse(card.visible)
        assertFalse(card.asking)
        assertNull(card.update("credits", true, false, 1250.0, 1200.0, "auto", 10, 1_000))
        assertFalse(card.visible)
        assertEquals(10, card.update("credits", true, true, 1300.0, 1200.0, "auto", 10, 2_000))
        assertTrue(card.visible)
        // A delay of 0 starts the next title at once
        assertEquals(0, NextUpCard().update("end", true, true, 1300.0, null, "auto", 0, 0))
        // Manual: the card shows without a countdown
        val manual = NextUpCard()
        assertNull(manual.update("end", true, true, 1300.0, null, "manual", 10, 0))
        assertTrue(manual.visible)
        assertFalse(manual.asking)
    }
}
