package app.chilifin.shared

import kotlin.coroutines.cancellation.CancellationException

/**
 * Like [runCatching], but lets a [CancellationException] through. `runCatching` around a suspend
 * call would swallow the cancellation, and a cancelled job would carry on as if nothing happened.
 */
inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }
