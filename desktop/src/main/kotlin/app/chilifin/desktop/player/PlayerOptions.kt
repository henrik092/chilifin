package app.chilifin.desktop.player

import app.chilifin.desktop.mpv.PlaybackState
import app.chilifin.desktop.ui.Strings
import app.chilifin.player.QualityLimits
import app.chilifin.shared.browse.PlayQueue
import app.chilifin.shared.browse.PlayQueueKind
import app.chilifin.shared.playback.Chapter
import app.chilifin.shared.playback.PlaybackPlan
import app.chilifin.shared.playback.VideoDetails
import app.chilifin.shared.playback.canShiftSubtitle
import app.chilifin.shared.playback.indexAt
import app.chilifin.shared.playback.jumpable
import org.jellyfin.sdk.model.api.PlayMethod
import kotlin.math.abs
import kotlin.math.roundToLong

/** Which parts the options menu offers for the current playback; nothing that would not work. */
internal data class OptionsAvailability(
    val chapters: Boolean,
    val subtitleOffset: Boolean,
    val picture: Boolean,
    val mediaInfo: Boolean,
    /** Bitrate and resolution limit; only for server playback (a plan) that is running. */
    val quality: Boolean = false,
) {
    val any: Boolean get() = chapters || subtitleOffset || picture || mediaInfo || quality
}

internal fun optionsAvailability(ui: PlayerUi, state: PlaybackState): OptionsAvailability {
    val plan = ui.plan
    val playing = plan != null && ui.error == null
    return OptionsAvailability(
        chapters = playing && ui.chapters.jumpable,
        subtitleOffset = playing && canShiftSubtitle(plan, ui.subtitleIndex),
        picture = playing && (state.videoWidth > 0 || plan.details?.video != null),
        mediaInfo = plan != null,
        quality = playing && !ui.offline,
    )
}

/** One line of the media info: a short label and its value. */
internal data class InfoLine(val label: String, val value: String)

private fun Double.decimals(max: Int, decimal: Char): String {
    var text = "%.${max}f".format(java.util.Locale.ROOT, this)
    if ('.' in text) text = text.trimEnd('0').trimEnd('.')
    return text.replace('.', decimal)
}

/** "23.976 fps", "25 fps". */
internal fun frameRateLabel(fps: Float, decimal: Char): String = fps.toDouble().decimals(3, decimal) + " fps"

/** "12.3 Mbit/s", "850 kbit/s". */
internal fun bitrateLabel(bitsPerSecond: Int, decimal: Char): String = when {
    bitsPerSecond >= 1_000_000 -> (bitsPerSecond / 1_000_000.0).decimals(1, decimal) + " Mbit/s"
    else -> (bitsPerSecond / 1000.0).roundToLong().toString() + " kbit/s"
}

/** Subtitle offset as shown in the menu: "0 s", "+0.3 s", "−1.25 s" (true minus sign). */
internal fun offsetLabel(seconds: Double, decimal: Char): String {
    if (abs(seconds) < 0.0005) return "0 s"
    val sign = if (seconds > 0) "+" else "−"
    return sign + abs(seconds).decimals(3, decimal) + " s"
}

/** Step shown on the offset buttons and in their descriptions: "0.1 s", "1 s". */
internal fun stepLabel(seconds: Double, decimal: Char): String = seconds.decimals(3, decimal) + " s"

internal fun videoCodecName(codec: String?): String? = when (val c = codec?.lowercase()?.trim()) {
    null, "" -> null
    "h264", "avc", "avc1" -> "H.264"
    "hevc", "h265", "hvc1", "hev1" -> "HEVC"
    "av1" -> "AV1"
    "vp9" -> "VP9"
    "vp8" -> "VP8"
    "mpeg2video" -> "MPEG-2"
    "mpeg4" -> "MPEG-4"
    "vc1" -> "VC-1"
    else -> c.uppercase()
}

/** Jellyfin's VideoRangeType wire names in the usual product spelling. */
internal fun rangeName(range: String?): String? = when {
    range.isNullOrBlank() -> null
    range.startsWith("DOVI", ignoreCase = true) -> "Dolby Vision"
    range.equals("HDR10Plus", ignoreCase = true) -> "HDR10+"
    else -> range
}

private fun VideoDetails.line(decimal: Char): String? = listOfNotNull(
    listOfNotNull(videoCodecName(codec), profile).joinToString(" ").ifBlank { null },
    if (width != null && height != null) "$width × $height" else null,
    bitDepth?.takeIf { it > 8 }?.let { "$it bit" },
    rangeName(range),
    frameRate?.let { frameRateLabel(it, decimal) },
).joinToString(" · ").ifBlank { null }

/**
 * The chosen limits ([maxBitrate] in bit/s, [maxHeight] as picture height) for the media info:
 * "≤ 8 Mbit/s · ≤ 1080p", null without limits. An original stream that exceeds them says so
 * (the server could not transcode it), and a height limit on an original of unknown size too.
 */
internal fun limitsLine(plan: PlaybackPlan, maxBitrate: Int?, maxHeight: Int, o: PlayerOptionStrings): String? {
    val height = QualityLimits.resolution(maxHeight)
    val parts = listOfNotNull(
        maxBitrate?.takeIf { it > 0 }?.let { "≤ " + bitrateLabel(it, o.decimal) },
        QualityLimits.limitName(height)?.let { "≤ $it" },
    )
    if (parts.isEmpty()) return null
    val original = plan.playMethod != PlayMethod.TRANSCODE
    val sourceHeight = plan.details?.video?.height
    val note = when {
        !original -> null
        QualityLimits.limitsExceeded(plan.details?.bitrate?.toLong(), sourceHeight, (maxBitrate ?: 0).toLong(), height).isNotEmpty() ->
            o.limitNotApplied
        height != QualityLimits.NO_LIMIT && sourceHeight == null -> o.sourceSizeUnknown
        else -> null
    }
    return (parts + listOfNotNull(note)).joinToString(" · ")
}

/**
 * The compact media info: how the server delivers the item, the chosen quality limits, the
 * source's video stream, what mpv actually decodes and the chosen audio and subtitle tracks.
 * Lines without data are left out.
 */
internal fun mediaInfoLines(
    plan: PlaybackPlan,
    state: PlaybackState,
    audioIndex: Int?,
    subtitleIndex: Int?,
    s: Strings,
    o: PlayerOptionStrings,
    maxBitrate: Int? = null,
    maxHeight: Int = QualityLimits.NO_LIMIT,
): List<InfoLine> {
    val d = o.decimal
    val details = plan.details
    val lines = mutableListOf<InfoLine>()
    lines += InfoLine(
        o.playback,
        listOfNotNull(
            o.method(plan.playMethod),
            details?.container?.uppercase(),
            details?.bitrate?.let { bitrateLabel(it, d) },
        ).joinToString(" · "),
    )
    limitsLine(plan, maxBitrate, maxHeight, o)?.let { lines += InfoLine(o.limits, it) }
    details?.video?.line(d)?.let { lines += InfoLine(o.video, it) }
    if (state.videoWidth > 0 && state.videoHeight > 0) {
        val hw = state.hwdec.takeIf { it.isNotBlank() && it != "no" }
        lines += InfoLine(o.decoded, listOfNotNull("${state.videoWidth} × ${state.videoHeight}", hw?.let { "hwdec $it" }).joinToString(" · "))
    }
    plan.audioTracks.firstOrNull { it.index == audioIndex }?.let { lines += InfoLine(o.audio, trackLabel(it, s)) }
    plan.burnedSubtitle?.let { lines += InfoLine(o.burnedIn, trackLabel(it, s)) }
    if (plan.subtitleTracks.isNotEmpty()) {
        val sub = plan.subtitleTracks.firstOrNull { it.index == subtitleIndex }
        val off = if (plan.burnedSubtitle != null) o.noExtraSubtitles else o.off
        lines += InfoLine(o.subtitles, sub?.let { trackLabel(it, s) } ?: off)
    }
    return lines
}

/** Whether [this] list offers another entry to choose from (playlists always, series from two episodes). */
internal fun PlayQueue?.isSelectable(): Boolean =
    this != null && (kind == PlayQueueKind.PLAYLIST || size > 1)

/** Menu title for [queue]: playlists keep "Play queue", series show "Episodes" or "Downloaded episodes". */
internal fun queueTitle(queue: PlayQueue, s: Strings, o: PlayerOptionStrings): String = when (queue.kind) {
    PlayQueueKind.PLAYLIST -> s.queue
    PlayQueueKind.SERIES -> o.episodes
    PlayQueueKind.OFFLINE_SERIES -> o.downloadedEpisodes
}

/** Row text for position [index] of [queue]. Series omit the repeated show name and show Sx · Ex · Title. */
internal fun queueEntryLabel(queue: PlayQueue, index: Int, s: Strings): String {
    val item = queue.entries[index].item
    if (queue.kind == PlayQueueKind.PLAYLIST) return "${index + 1}. ${s.queuedTitle(item)}"
    val se = if (item.parentIndexNumber != null && item.indexNumber != null) {
        s.seasonEpisode(item.parentIndexNumber!!, item.indexNumber!!)
    } else {
        null
    }
    return when {
        se != null -> listOfNotNull(se, item.name.ifBlank { null }).joinToString(" · ")
        item.indexNumber != null -> "${item.indexNumber}. ${item.name}"
        else -> "${index + 1}. ${item.name}"
    }
}

/** Chapter title for lists and the seek preview; unnamed chapters are numbered from 1. */
internal fun chapterTitle(chapters: List<Chapter>, index: Int, o: PlayerOptionStrings): String =
    chapters.getOrNull(index)?.name ?: o.chapterNumber(index + 1)

/** The chapter at [seconds] as text for the seek preview, null before the first chapter or without chapters. */
internal fun chapterAt(chapters: List<Chapter>, seconds: Double, o: PlayerOptionStrings): String? {
    if (!chapters.jumpable) return null
    val i = chapters.indexAt(seconds)
    return if (i < 0) null else chapterTitle(chapters, i, o)
}

/** Fractions of the bar where chapter marks go; the first chapter at the very start has no mark. */
internal fun chapterMarks(chapters: List<Chapter>, durationSeconds: Double): List<Float> {
    if (!chapters.jumpable || durationSeconds <= 0 || !durationSeconds.isFinite()) return emptyList()
    return chapters.map { (it.startSeconds / durationSeconds).toFloat() }.filter { it > 0.002f && it < 1f }
}

/**
 * Position on a [SlimSlider] of [widthPx] with [padPx] room at both ends, as 0..1. Must match the
 * slider's own arithmetic so the preview shows the time a click there would seek to.
 */
internal fun sliderFraction(x: Float, widthPx: Int, padPx: Float): Float? {
    val track = widthPx - 2 * padPx
    if (track <= 0f) return null
    return ((x - padPx) / track).coerceIn(0f, 1f)
}

/** A rectangle in pixels. */
internal data class FrameRect(val left: Float, val top: Float, val width: Float, val height: Float)

/**
 * Where a rendered frame of [frameWidth] × [frameHeight] goes in a canvas of [canvasWidth] ×
 * [canvasHeight]: centered with its own aspect ratio. mpv renders at the canvas size, so this is
 * the full canvas almost always; during a resize the last frame keeps its shape instead of being
 * stretched until the next one arrives.
 */
internal fun fitFrame(frameWidth: Int, frameHeight: Int, canvasWidth: Float, canvasHeight: Float): FrameRect {
    if (frameWidth <= 0 || frameHeight <= 0 || canvasWidth <= 0f || canvasHeight <= 0f) {
        return FrameRect(0f, 0f, canvasWidth.coerceAtLeast(0f), canvasHeight.coerceAtLeast(0f))
    }
    val scale = minOf(canvasWidth / frameWidth, canvasHeight / frameHeight)
    val w = frameWidth * scale
    val h = frameHeight * scale
    // Rounding noise of one pixel is not a different shape; draw edge to edge then.
    if (abs(w - canvasWidth) < 1f && abs(h - canvasHeight) < 1f) return FrameRect(0f, 0f, canvasWidth, canvasHeight)
    return FrameRect((canvasWidth - w) / 2f, (canvasHeight - h) / 2f, w, h)
}
