package app.chilifin.shared

import kotlinx.coroutines.CancellationException
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CancellationTest {
    @Test
    fun `failures are caught, cancellation is not`() {
        assertTrue(runCatchingCancellable { error("boom") }.isFailure)
        assertFailsWith<CancellationException> { runCatchingCancellable { throw CancellationException("cancelled") } }
    }
}
