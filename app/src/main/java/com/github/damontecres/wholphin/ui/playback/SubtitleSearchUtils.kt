package com.github.damontecres.wholphin.ui.playback

import android.widget.Toast
import androidx.compose.ui.text.intl.Locale
import androidx.lifecycle.viewModelScope
import app.chilifin.player.MediaVersions
import app.chilifin.player.PlayerPolicy
import app.chilifin.shared.subtitle.matchSubtitleUpdate
import app.chilifin.shared.subtitle.rankedSubtitles
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.PlaylistItem
import com.github.damontecres.wholphin.data.model.TrackIndex
import com.github.damontecres.wholphin.services.getPreferredLanguage
import com.github.damontecres.wholphin.ui.chili.uiString
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.showToast
import com.github.damontecres.wholphin.util.WholphinDispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.extensions.subtitleApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.RemoteSubtitleInfo
import timber.log.Timber
import kotlin.time.Duration.Companion.milliseconds

sealed interface SubtitleSearchStatus {
    data object Inactive : SubtitleSearchStatus

    data object Searching : SubtitleSearchStatus

    data object Downloading : SubtitleSearchStatus

    data class Success(
        val options: List<RemoteSubtitleInfo>,
    ) : SubtitleSearchStatus

    data class Error(
        val message: String?,
        val ex: Exception?,
    ) : SubtitleSearchStatus
}

// ChiliFin: how often and how long to wait for the server to list a downloaded subtitle
private const val DOWNLOAD_POLL_ATTEMPTS = 12
private val DOWNLOAD_POLL_DELAY = 1500.milliseconds

/**
 * ChiliFin: the playback a search or download started now belongs to; null while nothing plays
 * or a new title is being started (the playback still describes the previous one).
 */
internal fun PlaybackViewModel.currentSubtitleTarget(): SubtitleSearchTarget? {
    val playback = state.value.currentPlayback ?: return null
    if (currentItem.id != playback.itemId) return null
    return SubtitleSearchTarget(
        userId = serverRepository.currentUser?.id,
        itemId = playback.itemId,
        mediaSourceId = playback.mediaSourceInfo.id,
        versionId = playback.sourceId ?: playback.itemId,
    )
}

/** The played version in a refreshed item; ids compared as text first, then as UUIDs as Wholphin did. */
internal fun MediaSourceInfo.isSameSource(mediaSourceId: String?): Boolean =
    MediaVersions.same(id, mediaSourceId)

/**
 * ChiliFin: call when the played media changes (before [PlaybackViewModel.currentItem] is
 * replaced). Drops running searches and downloads and closes the search.
 */
internal fun PlaybackViewModel.onSubtitleSearchMediaChanged() {
    subtitleSearchSession.invalidate()
    subtitleSearchState.update {
        if (it.status == SubtitleSearchStatus.Inactive) it else it.copy(status = SubtitleSearchStatus.Inactive)
    }
}

/**
 * Trigger a search for subtitles in the given language for the currently playing media
 */
fun PlaybackViewModel.searchForSubtitles(language: String? = null) {
    // ChiliFin: providers take one ISO 639-2 code ("ger"); anything else is not sent to the server
    val code =
        if (language != null) {
            subtitleSearchLanguage(requested = language, preferred = null, uiLanguage = null)
        } else {
            subtitleSearchLanguage(
                requested = null,
                preferred =
                    getPreferredLanguage(
                        MediaStreamType.SUBTITLE,
                        preferences,
                        serverRepository.currentUserDto?.configuration,
                    ),
                uiLanguage = Locale.current.language,
            )
        }
    val ticket = subtitleSearchSession.begin(currentSubtitleTarget())
    if (ticket == null) {
        subtitleSearchState.update {
            it.copy(status = SubtitleSearchStatus.Error(null, IllegalStateException("Nothing is playing")))
        }
        return
    }
    val now = { currentSubtitleTarget() }
    if (code == null) {
        // Keep what the user typed so it can be corrected; the dialogs show "no subtitles found"
        subtitleSearchState.update {
            it.copy(status = SubtitleSearchStatus.Success(emptyList()), language = language?.trim().orEmpty())
        }
        return
    }

    subtitleSearchState.update {
        it.copy(
            status = SubtitleSearchStatus.Searching,
            language = code,
        )
    }
    val job =
        viewModelScope.launchIO(start = CoroutineStart.LAZY) {
            try {
                Timber.v("Searching for remote subtitles for %s (version %s)", ticket.target.itemId, ticket.target.versionId)
                // ChiliFin: search the played version, as the download does
                val results =
                    api.subtitleApi
                        .searchRemoteSubtitles(
                            itemId = ticket.target.versionId,
                            language = code,
                        ).content
                        .rankedSubtitles()
                subtitleSearchSession.ifCurrent(ticket, now) {
                    subtitleSearchState.update { it.copy(status = SubtitleSearchStatus.Success(results)) }
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.e(ex, "Exception while searching for subtitles")
                subtitleSearchSession.ifCurrent(ticket, now) {
                    subtitleSearchState.update { it.copy(status = SubtitleSearchStatus.Error(null, ex)) }
                }
            } finally {
                subtitleSearchSession.finish(ticket)
            }
        }
    if (subtitleSearchSession.attach(ticket, job)) job.start()
}

/**
 * Download the remote subtitles and attempt to activate them once complete
 */
fun PlaybackViewModel.downloadAndSwitchSubtitles(
    subtitleId: String?,
    wasPlaying: Boolean,
) {
    if (subtitleId == null) {
        subtitleSearchState.update {
            it.copy(
                status =
                    SubtitleSearchStatus.Error(
                        "Subtitle has no ID",
                        null,
                    ),
            )
        }
        return
    }
    // ChiliFin: the chosen subtitle's language, else the search language, picks among new tracks
    val shown = subtitleSearchState.value
    val chosen = (shown.status as? SubtitleSearchStatus.Success)?.options?.firstOrNull { it.id == subtitleId }
    val language =
        PlayerPolicy.subtitleSearchCode(chosen?.threeLetterIsoLanguageName)
            ?: PlayerPolicy.subtitleSearchCode(shown.language)
    val ticket = subtitleSearchSession.begin(currentSubtitleTarget())
    val currentPlayback = state.value.currentPlayback
    if (ticket == null || currentPlayback == null) {
        subtitleSearchState.update {
            it.copy(status = SubtitleSearchStatus.Error(null, IllegalStateException("Nothing is playing")))
        }
        return
    }
    val now = { currentSubtitleTarget() }
    val isCurrent = { subtitleSearchSession.isCurrent(ticket, now) }

    subtitleSearchState.update { it.copy(status = SubtitleSearchStatus.Downloading) }
    val job =
        viewModelScope.launchIO(start = CoroutineStart.LAZY) {
            try {
                Timber.v(
                    "Downloading remote subtitles for itemId=%s, sourceId=%s: %s",
                    ticket.target.itemId,
                    ticket.target.versionId,
                    subtitleId,
                )
                // ChiliFin: all audio and subtitle streams from before, so renumbered ones can be followed
                val before = currentPlayback.mediaSourceInfo.mediaStreams.orEmpty()
                api.subtitleApi.downloadRemoteSubtitles(
                    itemId = ticket.target.versionId,
                    subtitleId = subtitleId,
                )

                var found: Triple<BaseItem, MediaSourceInfo, Pair<Map<Int, Int>, Int>>? = null
                // The server triggers a refresh in the background, so query periodically for the item until its updated
                var attempts = DOWNLOAD_POLL_ATTEMPTS
                while (found == null && attempts > 0) {
                    attempts--
                    delay(DOWNLOAD_POLL_DELAY)
                    if (!isCurrent()) return@launchIO
                    val base = BaseItem(api.userLibraryApi.getItem(itemId = ticket.target.itemId).content)
                    val mediaSource = base.data.mediaSources?.firstOrNull { it.isSameSource(ticket.target.mediaSourceId) }
                    if (mediaSource == null) {
                        // This shouldn't happen, but just in case
                        if (isCurrent()) {
                            showToast(context, context.uiString(R.string.chili_no_longer_playable), Toast.LENGTH_SHORT)
                            subtitleSearchState.update { it.copy(status = SubtitleSearchStatus.Inactive) }
                        }
                        return@launchIO
                    }
                    val update = matchSubtitleUpdate(before, mediaSource.mediaStreams.orEmpty(), language)
                    update.addedIndex?.let { found = Triple(base, mediaSource, update.indexMap to it) }
                }

                val result = found
                if (result == null) {
                    if (isCurrent()) {
                        showToast(context, context.uiString(R.string.subtitle_download_too_long))
                    }
                } else {
                    val (base, mediaSource, change) = result
                    val (indexMap, newIndex) = change
                    // A quality change may already include the new indices. Remap the current
                    // choice, keeping all pending selections and the latest playback position.
                    val switched =
                        withContext(WholphinDispatchers.Main) {
                            subtitleSearchSession.ifCurrent(ticket, now) {
                                streamChanges.afterRefresh { state ->
                                    val active = requireNotNull(state.currentPlayback)
                                    val from = active.mediaSourceInfo.mediaStreams.orEmpty()
                                    val moved =
                                        if (from == before) {
                                            indexMap
                                        } else {
                                            matchSubtitleUpdate(from, mediaSource.mediaStreams.orEmpty(), language).indexMap
                                        }
                                    val old = state.selectedAudio ?: active.audioIndex
                                    val audio = movedAudioIndex(old, moved, newIndex)
                                    val chosenAudio =
                                        old != active.audioIndex ||
                                            (state.currentItemPlayback?.audioIndex ?: TrackIndex.UNSPECIFIED) != TrackIndex.UNSPECIFIED
                                    currentItem =
                                        when (currentItem) {
                                            is PlaylistItem.Intro -> PlaylistItem.Intro(base)
                                            is PlaylistItem.Media -> PlaylistItem.Media(base)
                                        }
                                    updateCurrentPlayback {
                                        it?.copy(
                                            item = base,
                                            mediaSourceInfo = mediaSource,
                                            audioIndex = audio,
                                            subtitleIndex = newIndex,
                                        )
                                    }
                                    selectStream(
                                        audio = audio.takeIf { chosenAudio },
                                        subtitle = newIndex,
                                        bitrate = state.selectedBitrate,
                                        height = state.selectedHeight,
                                    )
                                }
                            }
                        } ?: return@launchIO
                    updateCurrentMedia {
                        if (isCurrent()) {
                            it.copy(
                                sourceId = mediaSource.id,
                                audioStreams = getAudioStreams(mediaSource),
                                subtitleStreams = getSubtitleStreams(mediaSource),
                            )
                        } else {
                            it
                        }
                    }
                    switched.join()
                }
                // Only the run counts here: switching the stream may hand out a new playback object
                subtitleSearchSession.ifLatest(ticket) {
                    subtitleSearchState.update { it.copy(status = SubtitleSearchStatus.Inactive) }
                } ?: return@launchIO
                withContext(WholphinDispatchers.Main) {
                    if (wasPlaying && subtitleSearchSession.isLatest(ticket)) {
                        player.play()
                    }
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.e(ex, "Exception while downloading subtitles: $subtitleId")
                subtitleSearchSession.ifCurrent(ticket, now) {
                    subtitleSearchState.update {
                        it.copy(
                            status =
                                SubtitleSearchStatus.Error(
                                    null,
                                    ex,
                                ),
                        )
                    }
                }
            } finally {
                subtitleSearchSession.finish(ticket)
            }
        }
    if (subtitleSearchSession.attach(ticket, job)) job.start()
}

fun PlaybackViewModel.cancelSubtitleSearch() {
    // ChiliFin: late answers of the cancelled search or download are dropped
    subtitleSearchSession.invalidate()
    subtitleSearchState.update { it.copy(status = SubtitleSearchStatus.Inactive) }
}
