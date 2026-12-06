package app.chillfin.shared.playback

import app.chillfin.shared.model.MediaItem
import app.chillfin.shared.model.TICKS_PER_SECOND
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
    val title: String,
    val language: String?,
    val codec: String?,
    val isDefault: Boolean,
    val isForced: Boolean,
    /** Number of the track in mpv (`aid`/`sid`) for streams inside the played file. */
    val mpvId: Int?,
    /** Absolute URL for subtitles the player loads separately (`sub-add`). */
    val externalUrl: String?,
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
) {
    /**
     * A transcoded stream contains only the selected audio track, and burnt-in subtitles are
     * part of the picture: switching means asking the server for a new stream.
     */
    val trackChangeNeedsReload: Boolean get() = playMethod == PlayMethod.TRANSCODE
}

/** Display name of a stream: Jellyfin's display title, else language and codec. */
fun MediaStream.trackTitle(): String =
    displayTitle?.takeIf { it.isNotBlank() }
        ?: listOfNotNull(title, language, codec?.uppercase()).joinToString(" · ").ifBlank { "#$index" }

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
            title = s.trackTitle(),
            language = s.language,
            codec = s.codec,
            isDefault = s.isDefault,
            isForced = s.isForced,
            mpvId = if (direct && !s.isExternal) embeddedAudio.indexOf(s) + 1 else null,
            externalUrl = null,
        )
    }
    val subs = streams.filter { it.type == MediaStreamType.SUBTITLE }.sortedBy { it.index }.map { s ->
        val external = s.isExternal || s.deliveryMethod == SubtitleDeliveryMethod.EXTERNAL
        StreamTrack(
            index = s.index,
            title = s.trackTitle(),
            language = s.language,
            codec = s.codec,
            isDefault = s.isDefault,
            isForced = s.isForced,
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
