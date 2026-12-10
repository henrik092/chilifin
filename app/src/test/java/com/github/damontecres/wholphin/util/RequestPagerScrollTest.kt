package com.github.damontecres.wholphin.util

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** ChiliFin: verifies RequestPager deduplicates page fetches and prefetches near page end. */
class RequestPagerScrollTest {
    private class PrefetchPager(
        scope: CoroutineScope,
        pageSize: Int = 20,
        private val total: Int = 60,
        private val gate: CompletableDeferred<Unit>? = null,
    ) : RequestPager<String>(scope, pageSize = pageSize, cacheSize = 2) {
        val fetchCounts = mutableMapOf<Int, AtomicInteger>()

        override suspend fun fetchPage(
            pageNumber: Int,
            includeTotalCount: Boolean,
        ): QueryResult<String> {
            fetchCounts.computeIfAbsent(pageNumber) { AtomicInteger(0) }.incrementAndGet()
            if (pageNumber > 0) gate?.await()
            val start = pageNumber * pageSize
            val end = (start + pageSize).coerceAtMost(total)
            return QueryResult((start until end).map { "item-$it" }, total)
        }
    }

    @Test
    fun `deduplicates concurrent fetches for the same missing page`() =
        runBlocking {
            val gate = CompletableDeferred<Unit>()
            val pager = PrefetchPager(this, gate = gate)
            pager.init()

            // Multiple visible tiles on page 1 all return null while page 1 is loading.
            assertNull(pager[20])
            assertNull(pager[21])
            assertNull(pager[22])
            assertNull(pager[23])

            gate.complete(Unit)
            // Wait until the background fetch populates page 1.
            repeat(50) {
                if (pager[20] != null) return@repeat
                delay(10)
            }

            assertEquals("item-20", pager[20])
            assertEquals(1, pager.fetchCounts[1]?.get())
        }

    @Test
    fun `prefetches next page when reading near the end of a page`() =
        runBlocking {
            val pager = PrefetchPager(this)
            pager.init()

            // Index 15 is in the last quarter of page 0 (pageSize = 20), so page 1 prefetches.
            assertEquals("item-15", pager[15])

            repeat(50) {
                if (pager.fetchCounts[1]?.get() == 1 && pager[20] != null) return@repeat
                delay(10)
            }

            assertEquals(1, pager.fetchCounts[1]?.get())
            assertEquals("item-20", pager[20])
        }
}
