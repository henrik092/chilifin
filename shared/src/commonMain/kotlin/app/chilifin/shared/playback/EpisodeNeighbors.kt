package app.chilifin.shared.playback

import app.chilifin.shared.auth.Session
import app.chilifin.shared.browse.PlayQueue
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.model.toMediaItem
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.serializer.toUUID

/**
 * All available episodes of [seriesId] across seasons in Jellyfin's order. One request supplies
 * previous, next and the player's episode list together.
 */
suspend fun seriesEpisodes(session: Session, seriesId: String): List<MediaItem> =
    session.api.tvShowsApi.getEpisodes(
        seriesId = seriesId.toUUID(),
        userId = session.userId,
        isMissing = false,
        fields = listOf(ItemFields.OVERVIEW, ItemFields.PRIMARY_IMAGE_ASPECT_RATIO),
        enableUserData = true,
    ).content.items.map { it.toMediaItem() }.filter { it.kind == ItemKind.EPISODE }

/**
 * The series episode list for [episode] positioned at [episode], or null when [episode] has no
 * series id or is not in the returned list.
 */
suspend fun seriesEpisodeQueue(session: Session, episode: MediaItem): PlayQueue? {
    val seriesId = episode.seriesId ?: return null
    return PlayQueue.series(session.key, seriesEpisodes(session, seriesId), episode.id, offline = false)
}

/**
 * The episode before [episode] in its series (across seasons, in Jellyfin's order), or null for
 * the first one. Jellyfin's `adjacentTo` returns the previous, the given and the next episode.
 */
suspend fun previousEpisode(session: Session, episode: MediaItem): MediaItem? {
    val seriesId = episode.seriesId ?: return null
    val items = session.api.tvShowsApi.getEpisodes(
        seriesId = seriesId.toUUID(),
        userId = session.userId,
        adjacentTo = episode.id.toUUID(),
        fields = listOf(ItemFields.OVERVIEW, ItemFields.PRIMARY_IMAGE_ASPECT_RATIO),
        enableUserData = true,
    ).content.items.map { it.toMediaItem() }
    return pickPreviousEpisode(episode, items)
}

/** The episode right before [current] in [neighbors], if [current] is in the list. */
fun pickPreviousEpisode(current: MediaItem, neighbors: List<MediaItem>): MediaItem? {
    val i = neighbors.indexOfFirst { it.id == current.id }
    if (i <= 0) return null
    return neighbors[i - 1].takeIf { it.kind == ItemKind.EPISODE }
}
