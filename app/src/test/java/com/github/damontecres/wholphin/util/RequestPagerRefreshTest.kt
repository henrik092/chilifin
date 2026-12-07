package com.github.damontecres.wholphin.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** ChiliFin: refresh() must fetch every cached page again, not only the first one. */
class RequestPagerRefreshTest {
    /** Six items in pages of two; [stand] stands for the server's current data. */
    private class TestPager(
        scope: CoroutineScope,
    ) : RequestPager<String>(scope, pageSize = 2) {
        var stand = "a"

        override suspend fun fetchPage(
            pageNumber: Int,
            includeTotalCount: Boolean,
        ): QueryResult<String> {
            val start = pageNumber * pageSize
            return QueryResult((start until start + pageSize).map { "$stand$it" }, 6)
        }
    }

    @Test
    fun `refresh fetches all cached pages again`() =
        runBlocking {
            val pager = TestPager(this)
            pager.init()
            assertEquals("a2", pager.getBlocking(2))
            assertEquals("a4", pager.getBlocking(4))

            pager.stand = "b"
            pager.refresh()

            assertEquals("b0", pager.getBlocking(0))
            assertEquals("b2", pager.getBlocking(2))
            assertEquals("b5", pager.getBlocking(5))
        }
}
