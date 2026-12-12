package app.chilifin.desktop.ui

import app.chilifin.shared.auth.Session
import app.chilifin.shared.runCatchingCancellable
import app.chilifin.shared.store.SettingsStore
import app.chilifin.shared.theme.CachedTheme
import app.chilifin.shared.theme.PlayerTheme
import app.chilifin.shared.theme.ThemeSync
import kotlinx.coroutines.channels.Channel

/** One server/user session, including its local cache and pending refresh signal. */
internal class DesktopThemeSettings(session: Session, store: SettingsStore) {
    private val cacheKey = "${session.server.id}:${session.user.id}"
    private val cachedTheme = CachedTheme.decode(store.loadSettings()?.themes?.get(cacheKey))
    private val sync = ThemeSync(session.api, session.userId, cachedTheme) { theme ->
        runCatchingCancellable {
            store.loadSettings()?.let { settings ->
                store.saveSettings(settings.copy(themes = settings.themes + (cacheKey to theme.encode())))
            }
        }
    }

    val theme = sync.theme
    val failed = sync.failed
    private val requests = Channel<Unit>(Channel.CONFLATED)

    fun select(theme: PlayerTheme) {
        sync.select(theme)
        requestRefresh()
    }

    fun requestRefresh() {
        requests.trySend(Unit)
    }

    suspend fun refreshOnRequest() {
        for (request in requests) sync.refresh()
    }
}
