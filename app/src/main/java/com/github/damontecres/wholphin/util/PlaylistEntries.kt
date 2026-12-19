package com.github.damontecres.wholphin.util

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.chilifin.player.browse.PlaylistMoves
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.ui.data.SortAndDirection
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.Response
import org.jellyfin.sdk.model.api.BaseItemDtoQueryResult
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.sdk.model.api.request.GetPlaylistItemsRequest
import java.util.UUID
import kotlin.random.Random

internal val originalPlaylistOrder = SortAndDirection(ItemSortBy.DEFAULT, SortOrder.ASCENDING)

// A random view and its player must resolve the same index while the app is running.
private val sessionSeed = Random.nextInt()

private data class Entry(val mediaId: UUID, val entryId: String?)

/** Only the playlist endpoint preserves repeated occurrences. Keep just the IDs across pages. */
private suspend fun playlistIndex(api: ApiClient, playlistId: UUID, userId: UUID?): List<Entry> {
    val entries = mutableListOf<Entry>()
    var total: Int? = null
    do {
        val page = GetPlaylistItemsRequestHandler.execute(
            api,
            GetPlaylistItemsRequest(
                playlistId = playlistId,
                userId = userId,
                startIndex = entries.size,
                limit = 200,
                enableImages = false,
                enableUserData = false,
            ),
        ).content
        if (total == null) total = page.totalRecordCount
        check(total == page.totalRecordCount && (page.items.isNotEmpty() || total == 0)) { "Incomplete playlist" }
        page.items.mapTo(entries) { Entry(it.id, it.playlistItemId) }
        check(entries.size <= page.totalRecordCount) { "Playlist changed while loading" }
    } while (entries.size < page.totalRecordCount)
    return entries
}

/** One handler per pager. The ordinary view and Play from here need just one paged SDK call. */
internal class PlaylistEntries(
    private val order: SortAndDirection,
    private val filter: GetItemsFilter,
    private val audioOnly: Boolean = false,
    private val shuffle: Boolean = false,
) : RequestHandler<GetItemsRequest> by GetItemsRequestHandler {
    private var ordered: List<Entry>? = null
    var editableIds by mutableStateOf<Set<String>?>(null)
        private set

    override suspend fun countMatching(api: ApiClient, request: GetItemsRequest): Int =
        execute(api, request).content.totalRecordCount

    override suspend fun execute(api: ApiClient, request: GetItemsRequest): Response<BaseItemDtoQueryResult> {
        val playlistId = requireNotNull(request.parentId)
        if (!audioOnly && order == originalPlaylistOrder && filter == GetItemsFilter() && request.nameLessThan == null) {
            val response = GetPlaylistItemsRequestHandler.execute(
                api,
                GetPlaylistItemsRequest(
                    playlistId = playlistId,
                    userId = request.userId,
                    fields = request.fields,
                    enableImageTypes = request.enableImageTypes,
                    enableUserData = true,
                    startIndex = request.startIndex,
                    limit = request.limit,
                ),
            )
            if (request.enableTotalRecordCount == true) {
                val page = response.content
                // Keep the normal read paged. If only a subset is loaded we still verify the
                // entire playlist at write time, including copies outside the loaded page.
                editableIds = if (page.items.size == page.totalRecordCount) {
                    PlaylistMoves.uniqueIds(page.items.map { it.playlistItemId })
                } else {
                    null
                }
            }
            return response
        }

        // The playlist endpoint has no filters or sort parameters. Use the library query only
        // for membership and rank, then apply those to occurrences BEFORE slicing the page.
        if (ordered == null || request.enableTotalRecordCount == true) {
            val entries = playlistIndex(api, playlistId, request.userId)
            editableIds = PlaylistMoves.uniqueIds(entries.map { it.entryId })
            val matches = GetItemsRequestHandler.execute(
                api,
                request.copy(startIndex = 0, limit = null, fields = null, enableImages = false),
            ).content.items.map { it.id }.distinct()
            ordered = when (order.sort) {
                ItemSortBy.DEFAULT -> {
                    val ids = matches.toHashSet()
                    val visible = entries.filter { it.mediaId in ids }
                    if (order.direction == SortOrder.DESCENDING) visible.reversed() else visible
                }
                ItemSortBy.RANDOM -> {
                    val ids = matches.toHashSet()
                    val random = if (shuffle) Random.Default else Random(sessionSeed xor playlistId.hashCode())
                    entries.filter { it.mediaId in ids }.shuffled(random)
                }
                else -> {
                    val byId = entries.groupBy { it.mediaId }
                    matches.flatMap { byId[it].orEmpty() }
                }
            }
        }
        val rows = checkNotNull(ordered)
        val start = request.startIndex ?: 0
        val page = rows.asSequence().drop(start).take(request.limit ?: rows.size).toList()
        if (page.isEmpty()) return Response(BaseItemDtoQueryResult(emptyList(), rows.size, start), 200, emptyMap())
        val result = GetItemsRequestHandler.execute(
            api,
            GetItemsRequest(
                userId = request.userId,
                ids = page.map { it.mediaId }.distinct(),
                fields = request.fields,
                enableImageTypes = request.enableImageTypes,
            ),
        )
        val byId = result.content.items.associateBy { it.id }
        val items = page.map { byId.getValue(it.mediaId).copy(playlistItemId = it.entryId) }
        return Response(BaseItemDtoQueryResult(items, rows.size, start), result.status, result.headers)
    }
}

internal fun List<BaseItem?>?.canEditEntry(item: BaseItem?): Boolean {
    val id = item?.data?.playlistItemId?.takeIf { it.isNotBlank() } ?: return false
    val entries = (this as? ApiRequestPager<*>)?.requestHandler as? PlaylistEntries ?: return false
    return entries.editableIds?.contains(id.lowercase()) ?: true
}

/** Recheck the whole server playlist at write time. Two copies can share a PlaylistItemId,
 * even when a filter or page boundary hides the other copy. Never fall back to a media ID. */
internal suspend fun checkedPlaylistEntry(
    api: ApiClient,
    playlistId: UUID,
    userId: UUID?,
    mediaId: UUID,
    entryId: String?,
    position: Int? = null,
    destination: Int? = null,
): String {
    require(!entryId.isNullOrBlank())
    val entries = playlistIndex(api, playlistId, userId)
    check(entryId.lowercase() in PlaylistMoves.uniqueIds(entries.map { it.entryId })) { "Ambiguous playlist entry" }
    val expected = Entry(mediaId, entryId)
    if (position == null) {
        check(expected in entries)
    } else {
        check(entries.getOrNull(position) == expected)
        check(destination != null && PlaylistMoves.destination(position, destination - position, entries.size, true, "") == destination)
    }
    return entryId
}
