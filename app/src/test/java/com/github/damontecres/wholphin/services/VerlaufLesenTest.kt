package com.github.damontecres.wholphin.services

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class VerlaufLesenTest {
    /** A server list: [gespielt] played items first, then never played ones, [gesamt] in total. */
    private class Server(
        private val gespielt: Int,
        private val gesamt: Int,
        private val luecken: Set<Int> = emptySet(),
    ) {
        val anfragen = mutableListOf<Pair<Int, Int>>()

        fun laden(
            start: Int,
            limit: Int,
        ): List<Int?> {
            anfragen += start to limit
            return (start until minOf(start + limit, gesamt)).map { i -> i.takeIf { it < gespielt && it !in luecken } }
        }
    }

    private suspend fun lesen(
        server: Server,
        max: Int = 200,
        erste: Int = 50,
    ) = gespieltLesen<Int?>(max, erste, { it != null }, server::laden)

    @Test
    fun `a short history needs one request`() =
        runTest {
            val server = Server(gespielt = 36, gesamt = 5000)
            assertEquals((0 until 36).toList(), lesen(server))
            assertEquals(listOf(0 to 50), server.anfragen)
        }

    @Test
    fun `a long history reads the rest in one more request`() =
        runTest {
            val server = Server(gespielt = 900, gesamt = 5000)
            assertEquals((0 until 200).toList(), lesen(server))
            assertEquals(listOf(0 to 50, 50 to 150), server.anfragen)
        }

    @Test
    fun `items without a date in between are skipped, not taken as the end`() =
        runTest {
            // Nine in a row at the end of the first page are still not the end.
            val luecken = setOf(3) + (41..49)
            val server = Server(gespielt = 120, gesamt = 5000, luecken = luecken)
            assertEquals((0 until 120).filter { it !in luecken }, lesen(server))
            assertEquals(listOf(0 to 50, 50 to 150), server.anfragen)
        }

    @Test
    fun `a first page full of played items is followed by one request that finds the end`() =
        runTest {
            val server = Server(gespielt = 50, gesamt = 5000)
            assertEquals(50, lesen(server).size)
            assertEquals(listOf(0 to 50, 50 to 150), server.anfragen)
        }

    @Test
    fun `a library smaller than the first page ends the reading`() =
        runTest {
            val server = Server(gespielt = 20, gesamt = 20)
            assertEquals(20, lesen(server).size)
            assertEquals(listOf(0 to 50), server.anfragen)
        }

    @Test
    fun `gaps in a full history are filled from the next request, up to the maximum`() =
        runTest {
            val server = Server(gespielt = 900, gesamt = 5000, luecken = setOf(10))
            assertEquals(200, lesen(server).size)
            assertEquals(listOf(0 to 50, 50 to 150, 200 to 50), server.anfragen)
        }
}
