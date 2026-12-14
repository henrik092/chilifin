package app.chilifin.shared.subtitle

import app.chilifin.player.SourceTrack
import app.chilifin.player.SubtitlePolicy
import app.chilifin.player.SubtitleUpdate
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.RemoteSubtitleInfo

/** Shared SDK bridge for desktop, phone and TV. A refresh can also move audio streams. */
fun matchSubtitleUpdate(before: List<MediaStream>, after: List<MediaStream>, language: String?): SubtitleUpdate =
    SubtitlePolicy.refresh(before.sourceTracks(), after.sourceTracks(), language)

fun List<MediaStream>.sourceTracks(): List<SourceTrack> = mapNotNull { it.asTrack() }

private fun MediaStream.asTrack(): SourceTrack? {
    if (index < 0 || (type != MediaStreamType.AUDIO && type != MediaStreamType.SUBTITLE)) return null
    return SourceTrack(index, type == MediaStreamType.SUBTITLE, isExternal, path, language, codec, title, isForced, isHearingImpaired)
}

fun List<RemoteSubtitleInfo>.rankedSubtitles(): List<RemoteSubtitleInfo> =
    SubtitlePolicy.rank(this, { it.isHashMatch == true }, { it.communityRating }, { it.downloadCount })
