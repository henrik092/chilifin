package app.chilifin.player

/**
 * Device-local quality limits, the same on Android (TV and phone), the PC and the browser:
 *
 * - The bitrate limit in bits per second; 0 means automatic (the server's choice, the original
 *   when the file allows it).
 * - The maximum resolution as picture height in pixels ([RESOLUTION_KEY] "maxResolution");
 *   0 means no limit. The values are Android's `MaxResolution` (Wholphin), so 1080 means the same
 *   on every device.
 *
 * Rules, the same on every player:
 * - Only the height counts, as in Android's device profile. A wide film of 1920 × 800 is within
 *   1080, DCI 4K (4096 × 2160) within 2160. The name of a picture ([resolutionName]) looks at the
 *   width too, so the media info calls 1920 × 800 "1080p".
 * - Both limits apply together; whichever is stricter decides. Neither changes the automatic
 *   choice of source, audio or subtitle, and neither changes a chosen bitrate.
 * - The original file (direct play or remux) is only used when it fits both limits
 *   ([limitsExceeded] is empty). Otherwise the server transcodes and scales the picture down to
 *   the height limit. A limit above the source never scales up.
 * - An unknown height or bitrate counts as fitting; the device profile still carries the limit,
 *   so the server enforces it when it knows more.
 * - A limit changed during playback restarts the stream at the same position, like the bitrate.
 */
object QualityLimits {
    const val RESOLUTION_KEY = "maxResolution"
    const val NO_LIMIT = 0

    /** Shared video bitrate menu in Mbit/s. A client can offer extra levels or a cellular limit. */
    val bitrateMbps = listOf(1, 2, 4, 8, 12, 20, 40, 80)

    /**
     * Choices of the maximum resolution: "no limit" first, then from small to large like the
     * bitrate choices (Android's `MaxResolution` has the same values).
     */
    val resolutions = listOf(NO_LIMIT, 360, 480, 576, 720, 1080, 2160, 4320)

    /** [limitsExceeded] results */
    const val BITRATE = "bitrate"
    const val RESOLUTION = "resolution"

    /** A stored value as a valid choice; anything unknown means no limit. */
    fun resolution(value: Int?): Int = if (value != null && value in resolutions) value else NO_LIMIT

    /** Whether a picture of [height] pixels may be played unscaled under [maxHeight]. */
    fun fitsResolution(height: Int?, maxHeight: Int): Boolean {
        val limit = resolution(maxHeight)
        return limit == NO_LIMIT || height == null || height <= 0 || height <= limit
    }

    /** Whether a file of [bitrate] bits per second may be played as it is under [maxBitrate]. */
    fun fitsBitrate(bitrate: Long?, maxBitrate: Long): Boolean =
        maxBitrate <= 0 || bitrate == null || bitrate <= 0 || bitrate <= maxBitrate

    /**
     * Which limits keep the original file from being played: [BITRATE], [RESOLUTION], in this
     * order. Empty when it fits both.
     */
    fun limitsExceeded(bitrate: Long?, height: Int?, maxBitrate: Long, maxHeight: Int): List<String> =
        listOfNotNull(
            BITRATE.takeUnless { fitsBitrate(bitrate, maxBitrate) },
            RESOLUTION.takeUnless { fitsResolution(height, maxHeight) },
        )

    /** Short name of a limit choice ("4K", "1080p"); null for no limit, which each UI words itself. */
    fun limitName(maxHeight: Int): String? = when (val limit = resolution(maxHeight)) {
        NO_LIMIT -> null
        4320 -> "8K"
        2160 -> "4K"
        else -> "${limit}p"
    }

    /**
     * Common name of a picture size: "8K", "4K", "1440p", "1080p", "720p", "576p", "480p" or
     * "360p"; null when the size is unknown. Wide and narrow pictures get the name of their
     * class (1920 × 800 is "1080p", 1440 × 1080 too). The thresholds from 480p up are
     * Jellyfin web's, so both name a file alike. Below 360 lines there is no name.
     */
    fun resolutionName(width: Int?, height: Int?): String? {
        val w = width?.takeIf { it > 0 } ?: 0
        val h = height?.takeIf { it > 0 } ?: 0
        if (w == 0 && h == 0) return null
        return when {
            w >= 7600 || h >= 4000 -> "8K"
            w >= 3800 || h >= 2000 -> "4K"
            w >= 2500 || h >= 1400 -> "1440p"
            w >= 1800 || h >= 1000 -> "1080p"
            w >= 1200 || h >= 700 -> "720p"
            h >= 560 || w >= 1000 -> "576p"
            h >= 400 || w >= 700 -> "480p"
            h >= 350 || w >= 600 -> "360p"
            else -> null
        }
    }
}

/**
 * Jellyfin's reasons for transcoding (TranscodeReason, server 10.9 and later), for the media
 * info. The server lists them in the transcoding request; only known names are passed on, so no
 * other server text ends up in the UI.
 */
object TranscodeReasons {
    const val CONTAINER = "container"
    const val VIDEO = "video"
    const val AUDIO = "audio"
    const val SUBTITLE = "subtitle"
    const val BITRATE = "bitrate"
    const val OTHER = "other"

    /** Every known reason with its group, in Jellyfin's order. */
    val known: Map<String, String> = linkedMapOf(
        "ContainerNotSupported" to CONTAINER,
        "VideoCodecNotSupported" to VIDEO,
        "AudioCodecNotSupported" to AUDIO,
        "SubtitleCodecNotSupported" to SUBTITLE,
        "AudioIsExternal" to AUDIO,
        "SecondaryAudioNotSupported" to AUDIO,
        "VideoProfileNotSupported" to VIDEO,
        "VideoLevelNotSupported" to VIDEO,
        "VideoResolutionNotSupported" to VIDEO,
        "VideoBitDepthNotSupported" to VIDEO,
        "VideoFramerateNotSupported" to VIDEO,
        "RefFramesNotSupported" to VIDEO,
        "AnamorphicVideoNotSupported" to VIDEO,
        "InterlacedVideoNotSupported" to VIDEO,
        "AudioChannelsNotSupported" to AUDIO,
        "AudioProfileNotSupported" to AUDIO,
        "AudioSampleRateNotSupported" to AUDIO,
        "AudioBitDepthNotSupported" to AUDIO,
        "ContainerBitrateExceedsLimit" to BITRATE,
        "VideoBitrateNotSupported" to BITRATE,
        "AudioBitrateNotSupported" to BITRATE,
        "UnknownVideoStreamInfo" to VIDEO,
        "UnknownAudioStreamInfo" to AUDIO,
        "DirectPlayError" to OTHER,
        "VideoRangeTypeNotSupported" to VIDEO,
        "VideoCodecTagNotSupported" to VIDEO,
        "StreamCountExceedsLimit" to OTHER,
        "VideoRotationNotSupported" to VIDEO,
    )

    /**
     * The known reasons in [raw] (comma separated, as in the server's `TranscodeReasons`
     * parameter), each once and in Jellyfin's order. Unknown names are dropped.
     */
    fun parse(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val given = raw.split(',').map { it.trim() }.toSet()
        return known.keys.filter { it in given }
    }

    /** The group of a known reason, null for anything else. */
    fun group(reason: String): String? = known[reason]
}
