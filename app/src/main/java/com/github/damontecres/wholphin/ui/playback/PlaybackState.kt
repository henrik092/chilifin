package com.github.damontecres.wholphin.ui.playback

import androidx.compose.ui.text.intl.Locale
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.session.MediaSession
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.ItemPlayback
import com.github.damontecres.wholphin.data.model.Playlist
import com.github.damontecres.wholphin.data.model.PlaylistItem
import com.github.damontecres.wholphin.data.model.TrackIndex
import com.github.damontecres.wholphin.preferences.PlayerBackend
import com.github.damontecres.wholphin.ui.formatBitrate
import com.github.damontecres.wholphin.util.LoadingState
import io.github.peerless2012.ass.media.AssHandler
import org.jellyfin.sdk.model.api.MediaSegmentDto

data class PlaybackState(
    val loading: LoadingState = LoadingState.Loading,
    val currentMediaInfo: CurrentMediaInfo = CurrentMediaInfo.EMPTY,
    val currentPlayback: CurrentPlayback? = null,
    val currentItemPlayback: ItemPlayback? = null,
    val currentSegment: MediaSegmentState? = null,
    val analyticsState: AnalyticsState = AnalyticsState(),
    val subtitleCues: List<Cue> = emptyList(),
    val nextUp: BaseItem? = null,
    val pausedDuringCredits: Boolean = false,
    val endCard: Boolean = false,
    val playlistIndex: Int = 0,
    val requestedPositionMs: Long? = null,
    val playlist: Playlist = Playlist(emptyList()),
    val maxBitrate: Long = -1L,
    val maxHeight: Int = 0,
    val pendingSelection: StreamSelection? = null,
) {
    val selectedAudio: Int? get() = pendingSelection?.audio ?: currentPlayback?.audioIndex
    // Keep the viewer's forced-only mode separate from the concrete stream reported to Jellyfin.
    val selectedSubtitle: Int?
        get() = pendingSelection?.subtitle ?: currentPlayback?.let {
            currentItemPlayback?.subtitleIndex?.takeIf { choice -> choice == TrackIndex.ONLY_FORCED } ?: it.subtitleIndex
        }
    val selectedBitrate: Long get() = pendingSelection?.bitrate ?: maxBitrate
    val selectedHeight: Int get() = pendingSelection?.height ?: maxHeight

    val hasNext: Boolean get() = (playlistIndex + 1) < playlist.items.size
    val hasPrevious: Boolean get() = playlistIndex > 0
    val upcomingItems: List<PlaylistItem>
        get() =
            playlist.items.subList(
                (playlistIndex + 1).coerceAtMost(playlist.items.size),
                playlist.items.size,
            )

    /** The next-title card owns input while visible. Automatic seeks have no manual action. */
    val offeredSegment: MediaSegmentState?
        get() = currentSegment?.takeUnless { it.automatic || nextUp != null }

    /** The next title always gets a fresh countdown, including a previous episode or a repeat. */
    fun forPlaylistEntry(index: Int, positionMs: Long): PlaybackState =
        copy(
            playlistIndex = index,
            requestedPositionMs = positionMs,
            nextUp = null,
            endCard = false,
            pausedDuringCredits = false,
            currentSegment = null,
            currentPlayback = null,
            pendingSelection = null,
        )

    fun nextItem(): PlaylistItem? = playlist.items.getOrNull(playlistIndex + 1)
}

data class PlayerInstance(
    val player: Player,
    val backend: PlayerBackend,
    val assHandler: AssHandler?,
    val mediaSession: MediaSession? = null,
)

data class MediaSegmentState(
    val segment: MediaSegmentDto,
    val interacted: Boolean,
    val automatic: Boolean = false,
)

data class AnalyticsState(
    val bitrate: String = formatBitrate(0),
    val bitrateEstimate: String = formatBitrate(0),
    val droppedFrames: Int = 0,
)

data class SubtitleSearchState(
    val status: SubtitleSearchStatus = SubtitleSearchStatus.Inactive,
    val language: String = Locale.current.language,
)
