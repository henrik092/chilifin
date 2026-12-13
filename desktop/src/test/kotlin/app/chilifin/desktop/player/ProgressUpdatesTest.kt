package app.chilifin.desktop.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProgressUpdatesTest {
    @Test
    fun `a slow report leaves local ticks free and only the latest sample waiting`() = runBlocking {
        withTimeout(5_000) {
            val updates = progressUpdates()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val finished = CompletableDeferred<Unit>()
            val sent = mutableListOf<Int>()
            updates.trySend {
                started.complete(Unit)
                release.await()
                sent.add(0)
            }
            started.await()
            for (tick in 1..100) {
                assertTrue(updates.trySend {
                    sent.add(tick)
                    if (tick == 100) finished.complete(Unit)
                }.isSuccess)
            }
            updates.close()
            assertTrue(sent.isEmpty())
            release.complete(Unit)
            finished.await()
            assertEquals(listOf(0, 100), sent)
        }
    }
}
