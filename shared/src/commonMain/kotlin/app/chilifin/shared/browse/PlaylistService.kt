package app.chilifin.shared.browse

import app.chilifin.shared.auth.Session
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.model.toMediaItem
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.playlistsApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CreatePlaylistDto
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.serializer.toUUID
import kotlin.coroutines.cancellation.CancellationException

/**
 * One line of a playlist. [entryId] is Jellyfin's id of this entry ("PlaylistItemId"): the same
 * video can be in a playlist twice, and only the entry id tells the two apart. [key] is unique
 * within the loaded list (the entry id, or the original position when the server sent none) and
 * stays the same when the view is sorted or filtered.
 */
data class PlaylistEntry(val key: String, val entryId: String?, val item: MediaItem, val canMove: Boolean = entryId != null) {
    val canRemove: Boolean get() = entryId != null
}

/** What the signed-in user may do with a playlist, as far as Jellyfin tells. */
enum class PlaylistAccess {
    /** The user created it. */
    OWNER,

    /** Shared with the user with edit rights. */
    EDITOR,

    /** Visible to the user, but not changeable (shared read-only or open access). */
    READ_ONLY,

    /** The server did not say (older server, network error). Changes are offered; the server decides. */
    UNKNOWN;

    /** Whether the UI offers adding and removing. Only [READ_ONLY] hides them. */
    val mayChange: Boolean get() = this != READ_ONLY
}

/** Why a playlist change failed, for the message the user sees. */
enum class PlaylistFailure { FORBIDDEN, NOT_FOUND, OTHER }

fun playlistFailureOf(error: Throwable): PlaylistFailure = when ((error as? InvalidStatusException)?.status) {
    401, 403 -> PlaylistFailure.FORBIDDEN
    404 -> PlaylistFailure.NOT_FOUND
    else -> PlaylistFailure.OTHER
}

/** The longest playlist name ChiliFin sends; Jellyfin itself has no documented limit. */
const val PLAYLIST_NAME_MAX = 200

/** [name] trimmed, or null when it cannot be used as a playlist name. */
fun cleanPlaylistName(name: String): String? =
    name.trim().replace(Regex("\\s+"), " ").takeIf { it.isNotEmpty() && it.length <= PLAYLIST_NAME_MAX }

/**
 * Video playlists of the signed-in user of [session]: list, read, create, add and remove single
 * entries. Every change is one explicit user action; nothing here deletes a playlist, a video or
 * a file, and removal takes exactly one entry id.
 *
 * SDK 1.7.1 has typed calls for all of this (`PlaylistsApi`); the server's newer `position`
 * parameter for adding is not used.
 */
class PlaylistService(private val session: Session) {
    private val api get() = session.api
    private val userId get() = session.userId

    /** The session this service reads and writes as. */
    val owner: Session get() = session

    /**
     * Playlists the user can see that hold videos, by name. Audio, photo and book playlists are
     * left out; playlists of an unknown or mixed type (older servers, empty ones) stay in.
     */
    suspend fun videoPlaylists(): List<MediaItem> =
        api.itemsApi.getItems(
            userId = userId,
            recursive = true,
            includeItemTypes = listOf(BaseItemKind.PLAYLIST),
            sortBy = listOf(ItemSortBy.SORT_NAME),
            fields = BrowseService.LIST_FIELDS,
            enableUserData = true,
            enableTotalRecordCount = false,
        ).content.items
            .filter { it.mediaType !in NOT_VIDEO }
            .map { it.toMediaItem() }

    /**
     * All entries of [playlistId] in the playlist's own order, read in pages of [pageSize], at
     * most [max] entries.
     */
    suspend fun entries(playlistId: String, pageSize: Int = 200, max: Int = 5000): List<PlaylistEntry> {
        val id = playlistId.toUUID()
        val result = mutableListOf<PlaylistEntry>()
        while (result.size < max) {
            val page = api.playlistsApi.getPlaylistItems(
                playlistId = id,
                userId = userId,
                startIndex = result.size,
                limit = pageSize,
                fields = BrowseService.LIST_FIELDS,
                enableUserData = true,
            ).content
            val start = result.size
            page.items.forEachIndexed { i, dto ->
                val entryId = dto.playlistItemId?.takeIf { it.isNotBlank() }
                val item = dto.toExtraItem()
                result += PlaylistEntry(key = entryId ?: "#${start + i}:${item.id}", entryId = entryId, item = item)
            }
            // A short page is the last one; the total is only trusted when the server sent one.
            if (page.items.size < pageSize || (page.totalRecordCount > 0 && result.size >= page.totalRecordCount)) break
        }
        return distinctKeys(result.take(max))
    }

    /**
     * What the user may do with [playlistId]. Jellyfin answers the user list only to the owner and
     * a user's own entry only when it exists; anything unclear is [PlaylistAccess.UNKNOWN].
     */
    suspend fun access(playlistId: String): PlaylistAccess {
        val id = playlistId.toUUID()
        val owner = statusOf { api.playlistsApi.getPlaylistUsers(playlistId = id) }
        if (owner == null) return PlaylistAccess.OWNER
        if (owner != 403) return PlaylistAccess.UNKNOWN
        var canEdit = false
        val self = statusOf { canEdit = api.playlistsApi.getPlaylistUser(playlistId = id, userId = userId).content.canEdit }
        return when (self) {
            null -> if (canEdit) PlaylistAccess.EDITOR else PlaylistAccess.READ_ONLY
            403, 404 -> PlaylistAccess.READ_ONLY
            else -> PlaylistAccess.UNKNOWN
        }
    }

    /**
     * Creates a private video playlist named [name] (see [cleanPlaylistName]) for the user, with
     * [itemIds] as its first entries, and returns its id.
     */
    suspend fun create(name: String, itemIds: List<String> = emptyList()): String {
        val clean = requireNotNull(cleanPlaylistName(name)) { "invalid playlist name" }
        return api.playlistsApi.createPlaylist(
            CreatePlaylistDto(
                name = clean,
                ids = itemIds.map { it.toUUID() },
                userId = userId,
                mediaType = MediaType.VIDEO,
                users = emptyList(),
                isPublic = false,
            ),
        ).content.id
    }

    /** Appends [itemIds] to the end of [playlistId]. */
    suspend fun add(playlistId: String, itemIds: List<String>) {
        require(itemIds.isNotEmpty()) { "nothing to add" }
        api.playlistsApi.addItemToPlaylist(playlistId = playlistId.toUUID(), ids = itemIds.map { it.toUUID() }, userId = userId)
    }

    /**
     * Removes exactly one entry, the one with [entryId], from [playlistId]. Another entry of the
     * same video stays; the video itself stays in the library.
     */
    suspend fun removeEntry(playlistId: String, entryId: String) {
        require(entryId.isNotBlank()) { "entry id missing" }
        api.playlistsApi.removeItemFromPlaylist(playlistId = playlistId, entryIds = listOf(entryId))
    }

    /** Move one occurrence, never the first matching media title. */
    suspend fun moveEntry(playlistId: String, entryId: String, index: Int) {
        require(entryId.isNotBlank() && index >= 0)
        api.playlistsApi.moveItem(playlistId = playlistId, itemId = entryId, newIndex = index)
    }

    /** Null when [block] succeeded, else the HTTP status, or -1 for an error without one. */
    private suspend fun statusOf(block: suspend () -> Unit): Int? =
        try {
            block()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: InvalidStatusException) {
            e.status
        } catch (e: Exception) {
            -1
        }

    companion object {
        internal val NOT_VIDEO = setOf(MediaType.AUDIO, MediaType.PHOTO, MediaType.BOOK)
    }
}

/** Keeps every key unique, also when a server sends the same entry id twice. */
internal fun distinctKeys(entries: List<PlaylistEntry>): List<PlaylistEntry> {
    val seen = HashSet<String>()
    val unique = app.chilifin.player.browse.PlaylistMoves.uniqueIds(entries.map { it.entryId })
    return entries.mapIndexed { i, entry ->
        val e = entry.copy(canMove = entry.entryId?.lowercase() in unique)
        if (seen.add(e.key)) e else e.copy(key = "#$i:${e.key}", entryId = null).also { seen.add(it.key) }
    }
}

/** How the playlist page orders its visible entries. The playlist on the server stays as it is. */
enum class PlaylistOrder { ORIGINAL, TITLE, REVERSE }

/**
 * The entries the playlist page shows: those whose title or series name contains [filter]
 * (ignoring case), in [order]. Sorting by title is stable, so equal titles keep their order.
 */
fun visibleEntries(entries: List<PlaylistEntry>, filter: String, order: PlaylistOrder): List<PlaylistEntry> {
    val needle = filter.trim().lowercase()
    val shown = if (needle.isEmpty()) {
        entries
    } else {
        entries.filter { e ->
            e.item.name.lowercase().contains(needle) || e.item.seriesName?.lowercase()?.contains(needle) == true
        }
    }
    return when (order) {
        PlaylistOrder.ORIGINAL -> shown
        PlaylistOrder.TITLE -> shown.sortedWith(compareBy<PlaylistEntry> { it.item.name.lowercase() })
        PlaylistOrder.REVERSE -> shown.asReversed().toList()
    }
}
