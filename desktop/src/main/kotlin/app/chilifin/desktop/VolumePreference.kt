package app.chilifin.desktop

import app.chilifin.shared.runCatchingCancellable
import app.chilifin.shared.store.SettingsStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Keeps playback volume in memory and coalesces disk writes away from the UI thread. */
class VolumePreference(
    private val store: SettingsStore,
    scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    @Volatile var value: Int = store.loadSettings()?.volume ?: 100
        private set
    private var saved = value
    private val writes = Mutex()
    private val changes = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch(dispatcher) {
            for (change in changes) {
                delay(300)
                runCatchingCancellable { flush() }
                    .onFailure { System.err.println("saving volume failed: $it") }
            }
        }
    }

    fun set(volume: Int) {
        value = volume
        changes.trySend(Unit)
    }

    /** Called after player shutdown so the last adjustment survives closing the window. */
    suspend fun flush() = withContext(dispatcher) {
        writes.withLock {
            val volume = value
            if (volume != saved) {
                store.updateSettings { it.copy(volume = volume) }
                saved = volume
            }
        }
    }
}
