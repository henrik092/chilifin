package app.chilifin.desktop.player

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.chilifin.shared.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Decoded trickplay sheets of one title. A sheet holds up to 100 thumbnails and decodes to tens of
 * megabytes, so only the [capacity] most recently used ones stay in memory. A sheet that failed
 * once is not asked for again during this title, so a missing image never turns every mouse move
 * into a request. Cancelling a caller (the pointer moved on) cancels its download and does not
 * count as a failure.
 */
internal class TrickplaySheets<T : Any>(
    private val fetch: suspend (Int) -> ByteArray?,
    private val decode: (ByteArray) -> T?,
    private val capacity: Int = 2,
) {
    private val lock = Mutex()
    private val cache = LinkedHashMap<Int, T>(4, 0.75f, true)
    private val failed = mutableSetOf<Int>()

    suspend fun sheet(index: Int): T? {
        if (index < 0) return null
        lock.withLock {
            cache[index]?.let { return it }
            if (index in failed) return null
        }
        val image = runCatchingCancellable {
            val bytes = fetch(index) ?: return@runCatchingCancellable null
            withContext(Dispatchers.Default) { decode(bytes) }
        }.getOrNull()
        lock.withLock {
            if (image == null) {
                failed += index
                return null
            }
            cache[index] = image
            while (cache.size > capacity) cache.remove(cache.keys.first())
        }
        return image
    }
}

/** JPEG bytes to a Compose image; null for anything Skia cannot read. */
internal fun decodeTrickplaySheet(bytes: ByteArray): ImageBitmap? =
    runCatchingCancellable { org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
