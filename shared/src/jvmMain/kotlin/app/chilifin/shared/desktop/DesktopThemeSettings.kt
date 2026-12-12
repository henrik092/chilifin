package app.chilifin.shared.desktop

import app.chilifin.shared.auth.Session
import app.chilifin.shared.runCatchingCancellable
import app.chilifin.shared.store.SettingsStore
import app.chilifin.shared.theme.CachedTheme
import app.chilifin.shared.theme.PlayerTheme
import app.chilifin.shared.theme.ThemeSync
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** One server/user session, including its local cache and pending refresh signal. */
class DesktopThemeSettings(session: Session, private val store: SettingsStore) {
    private val cacheKey = "${session.server.id}:${session.user.id}"
    private val cachedTheme = CachedTheme.decode(store.loadSettings()?.themes?.get(cacheKey))
    private var unsaved: CachedTheme? = null
    private val writeFailure = MutableStateFlow(false)
    private val sync = ThemeSync(session.api, session.userId, cachedTheme, ::save)

    val theme = sync.theme
    val failed = sync.failed
    val cacheFailed: StateFlow<Boolean> = writeFailure
    private val requests = Channel<Unit>(Channel.CONFLATED)

    private fun save(value: CachedTheme) {
        val result = runCatchingCancellable {
            val settings = checkNotNull(store.loadSettings())
            store.saveSettings(settings.copy(themes = settings.themes + (cacheKey to value.encode())))
        }
        unsaved = if (result.isFailure) value else null
        writeFailure.value = result.isFailure
    }

    fun select(theme: PlayerTheme) {
        sync.select(theme)
        requestRefresh()
    }

    fun requestRefresh() {
        requests.trySend(Unit)
    }

    internal suspend fun refresh() {
        unsaved?.let(::save)
        sync.refresh()
    }

    suspend fun refreshOnRequest() {
        for (request in requests) refresh()
    }
}
