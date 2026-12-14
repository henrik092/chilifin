package app.chilifin.shared.playback

import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.model.TICKS_PER_SECOND
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod

/** An audio or subtitle stream as the player menu shows it. */
data class StreamTrack(
    /** Jellyfin's stream index (used for progress reports and transcoding requests). */
    val index: Int,
    /** The stream's own title from the file, e.g. "Commentary"; not localized, often missing. */
    val title: String?,
    /** ISO 639-2 code as Jellyfin reports it, e.g. "ger". */
    val language: String?,
    val codec: String?,
    /** Audio channel layout, e.g. "5.1"; null for subtitles. */
    val channelLayout: String?,
    val isDefault: Boolean,
    val isForced: Boolean,
    /** Number of the track in mpv (`aid`/`sid`) for streams inside the played file. */
    val mpvId: Int?,
    /** Absolute URL for subtitles the player loads separately (`sub-add`). */
    val externalUrl: String?,
    val isHearingImpaired: Boolean = false,
    val isExternal: Boolean = externalUrl != null && mpvId == null,
    val channels: Int? = null,
)

/** A marked part of the item, e.g. the intro. Times in seconds. */
data class Segment(val type: MediaSegmentType, val start: Double, val end: Double)

/**
 * Everything the player needs to start an item: the URL, how it is played, the tracks and which
 * of them are selected, where to start and the segments.
 */
data class PlaybackPlan(
    val item: MediaItem,
    val url: String,
    val playMethod: PlayMethod,
    val mediaSourceId: String,
    val playSessionId: String?,
    val audioTracks: List<StreamTrack>,
    val subtitleTracks: List<StreamTrack>,
    val audioIndex: Int?,
    /** null = subtitles off. */
    val subtitleIndex: Int?,
    val startSeconds: Double,
    val durationSeconds: Double?,
    /** HTTP headers the player sends with every request (authorization). */
    val httpHeaders: Map<String, String>,
    val segments: List<Segment> = emptyList(),
    /** Container, bitrate and video stream of the played source for the media info; null = unknown. */
    val details: StreamDetails? = null,
    /** The server can transcode this source (its `SupportsTranscoding`); a fallback is pointless otherwise. */
    val transcodingAllowed: Boolean = false,
    /**
     * Resolution limit (picture height, QualityLimits) the server was asked with; 0 = none, also
     * when the server could only offer the original and was asked again without it.
     */
    val maxHeight: Int = 0,
    /** A permanent part of a converted download. Additional text tracks remain selectable. */
    val burnedSubtitle: StreamTrack? = null,
) {
    /**
     * A transcoded stream contains only the selected audio track, and burnt-in subtitles are
     * part of the picture: switching means asking the server for a new stream.
     */
    val trackChangeNeedsReload: Boolean get() = playMethod == PlayMethod.TRANSCODE
}

/**
 * The stream's own title. Jellyfin's `DisplayTitle` is not used: the server builds it in its own
 * language (e.g. German "Standard" for default), which mixes languages in an English UI. The
 * player builds the label from title, language and codec in the UI language instead.
 */
private fun MediaStream.ownTitle(): String? = title?.trim()?.takeIf { it.isNotEmpty() }

/**
 * Maps the streams of [source] to player tracks. For direct play, embedded streams of one type
 * are numbered by mpv in file order starting at 1, which is also Jellyfin's index order.
 * External subtitles (separate files) get the server URL instead. For transcoded streams mpv only
 * sees what the server sends, so no mpv ids are assigned and changes reload the stream.
 */
fun mapTracks(
    source: MediaSourceInfo,
    playMethod: PlayMethod,
    baseUrl: String,
): Pair<List<StreamTrack>, List<StreamTrack>> {
    val streams = source.mediaStreams.orEmpty()
    val direct = playMethod != PlayMethod.TRANSCODE
    val embeddedAudio = streams.filter { it.type == MediaStreamType.AUDIO && !it.isExternal }.sortedBy { it.index }
    val embeddedSubs = streams.filter { it.type == MediaStreamType.SUBTITLE && !it.isExternal }.sortedBy { it.index }

    val audio = streams.filter { it.type == MediaStreamType.AUDIO }.sortedBy { it.index }.map { s ->
        StreamTrack(
            index = s.index,
            title = s.ownTitle(),
            language = s.language,
            codec = s.codec,
            channelLayout = s.channelLayout,
            isDefault = s.isDefault,
            isForced = s.isForced,
            isHearingImpaired = s.isHearingImpaired,
            isExternal = s.isExternal,
            channels = s.channels,
            mpvId = if (direct && !s.isExternal) embeddedAudio.indexOf(s) + 1 else null,
            externalUrl = null,
        )
    }
    val subs = streams.filter { it.type == MediaStreamType.SUBTITLE }.sortedBy { it.index }.map { s ->
        val external = s.isExternal || s.deliveryMethod == SubtitleDeliveryMethod.EXTERNAL
        StreamTrack(
            index = s.index,
            title = s.ownTitle(),
            language = s.language,
            codec = s.codec,
            channelLayout = null,
            isDefault = s.isDefault,
            isForced = s.isForced,
            isHearingImpaired = s.isHearingImpaired,
            isExternal = s.isExternal,
            channels = s.channels,
            mpvId = if (direct && !s.isExternal) embeddedSubs.indexOf(s) + 1 else null,
            externalUrl = if (external) s.deliveryUrl?.let { absoluteUrl(baseUrl, it) } else null,
        )
    }
    return audio to subs
}

/** The server returns paths like `/Videos/...`; the player needs full URLs. */
fun absoluteUrl(baseUrl: String, pathOrUrl: String): String =
    if (pathOrUrl.startsWith("http://") || pathOrUrl.startsWith("https://")) pathOrUrl
    else baseUrl.trimEnd('/') + "/" + pathOrUrl.trimStart('/')

/** The segment of [type] that contains [seconds], if any. */
fun List<Segment>.activeAt(seconds: Double, type: MediaSegmentType): Segment? =
    firstOrNull { it.type == type && seconds >= it.start && seconds < it.end - 0.5 }

fun ticksToSecondsOrNull(ticks: Long?): Double? = ticks?.let { it.toDouble() / TICKS_PER_SECOND }
