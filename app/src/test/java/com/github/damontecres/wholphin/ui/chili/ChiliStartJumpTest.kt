package com.github.damontecres.wholphin.ui.chili

// ChiliFin: own test for ChiliStartJumpGuard, not from Wholphin.

import androidx.media3.common.Player
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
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
    fun `guard restores the previous index and position only on seekable media`() {
        val player = mockk<Player>(relaxed = true)
        val guard = ChiliStartJumpGuard(player)
        val old = Player.PositionInfo(null, 3, null, null, 0, 315_000L, 315_000L, -1, -1)
        val new = Player.PositionInfo(null, 3, null, null, 0, 0L, 0L, -1, -1)
        every { player.isCurrentMediaItemSeekable } returns false
        guard.onPositionDiscontinuity(old, new, Player.DISCONTINUITY_REASON_INTERNAL)
        every { player.isCurrentMediaItemSeekable } returns true
        guard.onPositionDiscontinuity(old, new, Player.DISCONTINUITY_REASON_SEEK)
        verify(exactly = 0) { player.seekTo(any<Int>(), any<Long>()) }
        guard.onPositionDiscontinuity(old, new, Player.DISCONTINUITY_REASON_INTERNAL)
        verify(exactly = 1) { player.seekTo(3, 315_000L) }

        // If audio has drifted ahead, restoring its clock would skip unseen video.
        ChiliStartJumpGuard(player) { 300_000L }.onPositionDiscontinuity(old, new, Player.DISCONTINUITY_REASON_INTERNAL)
        verify(exactly = 1) { player.seekTo(3, 300_000L) }
    }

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
