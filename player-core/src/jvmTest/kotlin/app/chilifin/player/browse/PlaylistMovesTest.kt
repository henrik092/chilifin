package app.chilifin.player.browse

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class PlaylistMovesTest {
    @Test
    fun onlyNeighborsInServerOrder() {
        assertEquals(1, PlaylistMoves.destination(0, 1, 2, true, ""))
        assertEquals(0, PlaylistMoves.destination(1, -1, 2, true, ""))
        assertNull(PlaylistMoves.destination(1, 1, 2, true, ""))
        assertNull(PlaylistMoves.destination(1, -1, 2, false, ""))
        assertNull(PlaylistMoves.destination(1, -1, 2, true, "a"))
        assertEquals(setOf("entry"), PlaylistMoves.uniqueIds(listOf("A", "a", "", null, "Entry")))
    }
}
