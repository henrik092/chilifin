package com.github.damontecres.wholphin.ui.chili

// ChiliFin: own test for ChiliStartJumpGuard, not from Wholphin.

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChiliStartJumpTest {
    private fun unwanted(
        reason: Int = Player.DISCONTINUITY_REASON_INTERNAL,
        oldItem: Int = 0,
        oldMs: Long = 300_000,
        newItem: Int = 0,
        newMs: Long = 0,
    ) = ChiliStartJump.isUnwanted(reason, oldItem, oldMs, newItem, newMs)

    @Test
    fun `internal jump from the resume position to the start is undone`() {
        assertTrue(unwanted())
    }

    @Test
    fun `seeks, item changes and jumps elsewhere are left alone`() {
        assertFalse(unwanted(reason = Player.DISCONTINUITY_REASON_SEEK))
        assertFalse(unwanted(reason = Player.DISCONTINUITY_REASON_AUTO_TRANSITION))
        assertFalse(unwanted(newItem = 1))
        assertFalse(unwanted(newMs = 120_000))
        assertFalse(unwanted(oldMs = 5_000))
    }
}
