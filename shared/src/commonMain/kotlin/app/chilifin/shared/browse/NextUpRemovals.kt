package app.chilifin.shared.browse

import app.chilifin.player.browse.NextUpVisibility
import app.chilifin.shared.auth.Session
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.runCatchingCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.api.client.extensions.displayPreferencesApi
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.serializer.toUUID

/** Wholphin's RemovedSeriesIds format, also used by ChiliFin on Android. */
@Serializable
internal data class NextUpRemovals(val value: Map<String, String> = emptyMap()) {
    suspend fun filter(items: List<MediaItem>, latest: suspend (String) -> String?): List<MediaItem> {
        if (value.isEmpty()) return items
        val rules = NextUpVisibility(value)
        return items.filter { item ->
            val series = item.seriesId ?: return@filter true
            rules.visible(series, item.lastPlayed) || rules.visible(series, latest(series))
        }
    }
}

internal class NextUpPreferences(private val session: Session) {
    private val api get() = session.api.displayPreferencesApi
    private val mutex = Mutex()
    private suspend fun read() = api.getDisplayPreferences("default", session.userId, "ChiliFin").content
    private fun decode(raw: String?) = if (raw.isNullOrBlank()) NextUpRemovals() else Json.decodeFromString<NextUpRemovals>(raw)

    suspend fun visible(load: suspend () -> List<MediaItem>): List<MediaItem> = coroutineScope {
        val removed = async { runCatchingCancellable { decode(read().customPrefs[KEY]) }.getOrNull() }
        val items = load()
        removed.await()?.filter(items) { series ->
            // The next episode can be new even though a previous one was just watched.
            runCatchingCancellable {
                session.api.itemsApi.getItems(
                    userId = session.userId, parentId = series.toUUID(), recursive = true,
                    includeItemTypes = listOf(BaseItemKind.EPISODE), sortBy = listOf(ItemSortBy.DATE_PLAYED),
                    sortOrder = listOf(SortOrder.DESCENDING), limit = 1, enableUserData = true,
                ).content.items.firstOrNull()?.userData?.lastPlayedDate?.toString()
            }.getOrNull()
        } ?: items
    }

    /** Serialize the read-modify-write. A bad payload must never replace existing preferences. */
    suspend fun hide(seriesId: String, localTime: String) = mutex.withLock {
        val prefs = read()
        val previous = decode(prefs.customPrefs[KEY])
        val id = seriesId.toUUID().toString()
        val others = previous.value.filterKeys { NextUpVisibility.seriesKey(it) != id }
        val updated = NextUpRemovals(others + (id to localTime))
        api.updateDisplayPreferences(
            "default", session.userId, "ChiliFin",
            prefs.copy(customPrefs = prefs.customPrefs + (KEY to Json.encodeToString(updated))),
        )
        Unit
    }

    private companion object {
        const val KEY = "removeNextUp"
    }
}
