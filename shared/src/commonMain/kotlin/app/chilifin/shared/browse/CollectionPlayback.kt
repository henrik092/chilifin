package app.chilifin.shared.browse

import app.chilifin.shared.auth.Session
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.model.LibraryType

/** Shuffle the same filtered video selection that the collection grid shows. */
class CollectionPlayback(private val session: Session) {
    private val browse = BrowseService(session)
    val owner: Session get() = session

    suspend fun videos(
        collectionId: String,
        pageSize: Int = 200,
        max: Int = 2000,
        query: LibraryQuery = LibraryQuery(),
    ): List<MediaItem> {
        require(pageSize > 0)
        val result = mutableListOf<MediaItem>()
        var start = 0
        while (start < max) {
            val limit = minOf(pageSize, max - start)
            val page = browse.folderPage(collectionId, LibraryType.MIXED, start, limit, query)
            result += page.items.filter { it.isPlayable }
            start += page.consumed
            if (page.consumed < limit || page.totalCount > 0 && !page.hasMore) break
        }
        return result
    }

    /** A shuffled queue of [videos], keyed by position so a video listed twice plays twice. */
    fun shuffledQueue(videos: List<MediaItem>, random: kotlin.random.Random = kotlin.random.Random.Default): PlayQueue? =
        PlayQueue.shuffled(session.key, videos.mapIndexed { i, item -> QueueEntry("#$i:${item.id}", item) }, random)
}
