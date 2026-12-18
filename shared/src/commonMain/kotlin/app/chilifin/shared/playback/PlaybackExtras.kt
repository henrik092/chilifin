package app.chilifin.shared.playback

import app.chilifin.player.ChapterPolicy
import app.chilifin.shared.model.TICKS_PER_SECOND
import org.jellyfin.sdk.model.api.ChapterInfo
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.TrickplayInfo
import org.jellyfin.sdk.model.api.VideoRangeType
import kotlin.math.abs
import kotlin.math.floor

/** A chapter of the item as the server knows it. [name] null: the UI numbers it. */
data class Chapter(
    val name: String?,
    val startSeconds: Double,
    /** Original 0-based index in Jellyfin's chapter list when [imageTag] is present. */
    val imageIndex: Int? = null,
    val imageTag: String? = null,
)

/**
 * Server chapters in playback order. Like the web player, entries without a usable start are
 * dropped; so are chapters at or after the end and repeated starts, which only produce marks
 * that cannot be told apart.
 */
fun chaptersOf(infos: List<ChapterInfo>?, durationSeconds: Double?): List<Chapter> {
    val end = durationSeconds?.takeIf { it > 0 && it.isFinite() }
    val result = mutableListOf<Chapter>()
    infos.orEmpty()
        .withIndex()
        .filter { (_, info) -> info.startPositionTicks >= 0 }
        .sortedBy { (_, info) -> info.startPositionTicks }
        .forEach { (index, c) ->
            val start = c.startPositionTicks.toDouble() / TICKS_PER_SECOND
            if (end != null && start >= end) return@forEach
            if (result.lastOrNull()?.let { abs(it.startSeconds - start) < 0.5 } == true) return@forEach
            val tag = c.imageTag?.trim()?.takeIf { it.isNotEmpty() }
            result += Chapter(
                name = c.name?.trim()?.takeIf { it.isNotEmpty() },
                startSeconds = start,
                imageIndex = if (tag != null) index else null,
                imageTag = tag,
            )
        }
    return result
}

/** Chapters are worth offering only when there are at least two places to jump to. */
val List<Chapter>.jumpable: Boolean get() = size >= 2

/** Index of the chapter playing at [seconds], or -1 before the first one. */
fun List<Chapter>.indexAt(seconds: Double): Int = indexOfLast { it.startSeconds <= seconds + 0.25 }

/** Start of the next chapter after [seconds], null in the last one. */
fun List<Chapter>.nextStart(seconds: Double): Double? =
    ChapterPolicy.target(map { it.startSeconds }, seconds, next = true)

/**
 * Where "previous chapter" goes from [seconds]: back to the start of the current chapter, or to
 * the one before when the current one started less than [restartWindow] seconds ago (as in mpv).
 */
fun List<Chapter>.previousStart(seconds: Double, restartWindow: Double = 3.0): Double? =
    ChapterPolicy.target(map { it.startSeconds }, seconds, next = false, restartWindow = restartWindow)

/**
 * Trickplay sheet layout for one media source: [tileWidth] × [tileHeight] thumbnails of
 * [width] × [height] pixels per image, one thumbnail every [intervalMs].
 */
data class TrickplayTiles(
    val width: Int,
    val height: Int,
    val tileWidth: Int,
    val tileHeight: Int,
    val thumbnailCount: Int,
    val intervalMs: Int,
) {
    /** One thumbnail: sheet [sheet], pixel offset [x]/[y] within it. */
    data class Tile(val sheet: Int, val x: Int, val y: Int)

    val usable: Boolean
        get() = width > 0 && height > 0 && tileWidth > 0 && tileHeight > 0 && thumbnailCount > 0 && intervalMs > 0

    /** The thumbnail shown for [seconds]; the same arithmetic as jellyfin-web. */
    fun tileAt(seconds: Double): Tile? {
        if (!usable || !seconds.isFinite()) return null
        val perSheet = tileWidth * tileHeight
        val index = floor(seconds.coerceAtLeast(0.0) * 1000 / intervalMs).toLong()
            .coerceAtMost(thumbnailCount - 1L).toInt()
        val cell = index % perSheet
        return Tile(sheet = index / perSheet, x = cell % tileWidth * width, y = cell / tileWidth * height)
    }
}

/** Jellyfin keys the trickplay map by media source id; compare ids without dashes and case. */
private fun sameId(a: String, b: String) = a.replace("-", "").equals(b.replace("-", ""), ignoreCase = true)

/**
 * The trickplay layout of [mediaSourceId], preferring the resolution closest to [preferredWidth].
 * null when the server has no trickplay images for it.
 */
fun trickplayFor(
    trickplay: Map<String, Map<String, TrickplayInfo>>?,
    mediaSourceId: String,
    preferredWidth: Int = 320,
): TrickplayTiles? {
    val byWidth = trickplay?.entries?.firstOrNull { sameId(it.key, mediaSourceId) }?.value ?: return null
    return byWidth.values
        .map { TrickplayTiles(it.width, it.height, it.tileWidth, it.tileHeight, it.thumbnailCount, it.interval) }
        .filter { it.usable }
        .minByOrNull { abs(it.width - preferredWidth) }
}

/** What the player loads besides the stream itself; none of it is needed to start playing. */
data class PlaybackExtras(
    val chapters: List<Chapter> = emptyList(),
    /** Raw trickplay data per media source; pick one with [trickplayFor]. */
    val trickplay: Map<String, Map<String, TrickplayInfo>> = emptyMap(),
) {
    fun trickplayFor(mediaSourceId: String): TrickplayTiles? =
        app.chilifin.shared.playback.trickplayFor(trickplay, mediaSourceId)

    companion object {
        val NONE = PlaybackExtras()
    }
}

/** The video stream of the played source, for the compact media info. */
data class VideoDetails(
    val codec: String?,
    val profile: String?,
    val width: Int?,
    val height: Int?,
    val bitDepth: Int?,
    val frameRate: Float?,
    /** e.g. "SDR", "HDR10", "DOVI"; null when unknown. */
    val range: String?,
    val bitrate: Int?,
)

/** The source the server plays: container and overall bitrate plus its video stream. */
data class StreamDetails(
    val container: String?,
    val bitrate: Int?,
    val video: VideoDetails?,
)

fun streamDetailsOf(source: MediaSourceInfo): StreamDetails {
    val v = source.mediaStreams.orEmpty().firstOrNull { it.type == MediaStreamType.VIDEO }
    return StreamDetails(
        container = source.container?.substringBefore(',')?.trim()?.takeIf { it.isNotEmpty() },
        bitrate = source.bitrate?.takeIf { it > 0 },
        video = v?.let {
            VideoDetails(
                codec = it.codec?.takeIf { c -> c.isNotBlank() },
                profile = it.profile?.takeIf { p -> p.isNotBlank() },
                width = it.width?.takeIf { w -> w > 0 },
                height = it.height?.takeIf { h -> h > 0 },
                bitDepth = it.bitDepth?.takeIf { b -> b > 0 },
                frameRate = (it.realFrameRate ?: it.averageFrameRate)?.takeIf { f -> f > 0f && f.isFinite() },
                range = it.videoRangeType.takeUnless { r -> r == VideoRangeType.UNKNOWN }?.serialName,
                bitrate = it.bitRate?.takeIf { b -> b > 0 },
            )
        },
    )
}

/**
 * Whether a subtitle offset can act on [subtitleIndex] in [plan]: mpv must render the subtitle
 * itself (an embedded track it knows or a separately loaded file). A subtitle the server burns
 * into a transcoded picture cannot be shifted.
 */
fun canShiftSubtitle(plan: PlaybackPlan?, subtitleIndex: Int?): Boolean {
    if (plan == null || subtitleIndex == null) return false
    val track = plan.subtitleTracks.firstOrNull { it.index == subtitleIndex } ?: return false
    return track.mpvId != null || track.externalUrl != null
}

/** Allowed subtitle offset in seconds, as on the web. */
const val SUBTITLE_DELAY_LIMIT = 60.0

/** Clamps and rounds an offset to whole milliseconds so repeated steps never drift. */
fun normalizeSubtitleDelay(seconds: Double): Double {
    if (!seconds.isFinite()) return 0.0
    val clamped = seconds.coerceIn(-SUBTITLE_DELAY_LIMIT, SUBTITLE_DELAY_LIMIT)
    val rounded = kotlin.math.round(clamped * 1000) / 1000
    return if (rounded == -0.0) 0.0 else rounded
}
