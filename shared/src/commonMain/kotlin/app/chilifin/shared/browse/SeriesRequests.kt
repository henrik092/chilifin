package app.chilifin.shared.browse

import app.chilifin.shared.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Seasons and episodes of one series for one refresh of its page. The page's season list, its
 * episode list and the play button's fallback (episode 1 of the first regular season, see
 * [BrowseService.episodeToPlay]) ask for the same data at about the same time; callers here
 * share one request per season list and per season instead of asking Jellyfin twice.
 *
 * Answers are kept for the lifetime of the instance, so every refresh of the page uses a new one.
 * A failed or cancelled request is not kept: the next caller, also one that was waiting for it,
 * asks again, exactly as if it had asked on its own. Used from one thread (the UI thread).
 */
class SeriesRequests(private val browse: BrowseService, val seriesId: String) {
    private val seasonList = SharedRequest { browse.seasons(seriesId) }
    private val episodeLists = mutableMapOf<String, SharedRequest<List<MediaItem>>>()

    suspend fun seasons(): List<MediaItem> = seasonList.get()

    suspend fun episodes(seasonId: String): List<MediaItem> =
        episodeLists.getOrPut(seasonId) { SharedRequest { browse.episodes(seriesId, seasonId) } }.get()

    suspend fun episodeToPlay(): MediaItem? =
        browse.episodeToPlay(seriesId, seasons = { seasons() }, episodes = { episodes(it) })
}

/**
 * Runs [block] for the first caller and hands its result to every caller after it, also to those
 * that call while it is still running. When the running request fails or its caller is cancelled,
 * the waiting callers do not get that failure; the first of them runs [block] again.
 */
internal class SharedRequest<T>(private val block: suspend () -> T) {
    private var current: CompletableDeferred<T>? = null

    suspend fun get(): T {
        while (true) {
            val running = current
            if (running != null) {
                try {
                    return running.await()
                } catch (e: CancellationException) {
                    // Either this caller is cancelled (rethrow) or the owner gave up (ask again).
                    currentCoroutineContext().ensureActive()
                    if (current === running) current = null
                    continue
                }
            }
            val own = CompletableDeferred<T>()
            current = own
            var completed = false
            try {
                val value = block()
                own.complete(value)
                completed = true
                return value
            } finally {
                if (!completed) {
                    if (current === own) current = null
                    own.cancel()
                }
            }
        }
    }
}
