package app.chilifin.desktop.player

import app.chilifin.player.QualityLimits
import app.chilifin.shared.playback.PlaybackPlan
import app.chilifin.shared.store.PlaybackSettings
import org.jellyfin.sdk.model.api.PlayMethod

/** The `MPV_ERROR_*` codes (libmpv client.h) the player tells apart. */
internal object MpvErrors {
    /** The stream could not be opened: network, HTTP errors such as 401/403/404, missing file. */
    const val LOADING_FAILED = -13
    const val AO_INIT_FAILED = -14
    const val VO_INIT_FAILED = -15

    /** The file opened, but no audio or video stream could be decoded. */
    const val NOTHING_TO_PLAY = -16

    /** The stream opened, but no demuxer could read it. */
    const val UNKNOWN_FORMAT = -17
}

/**
 * Errors that come from the file itself and come back with every direct attempt, so only
 * transcoding by the server can help. Network, permission (HTTP 401/403) and audio or video
 * output errors are not among them: a transcode would fail the same way.
 */
internal fun isMediaError(code: Int?): Boolean = code == MpvErrors.UNKNOWN_FORMAT || code == MpvErrors.NOTHING_TO_PLAY

/**
 * Whether a failed playback of [plan] may switch to server transcoding: once per title, only from
 * a server stream in direct play or direct stream (never a downloaded file), only when the server
 * can transcode the source and only for a [media error][isMediaError]. The account's policy is
 * checked separately before the switch.
 */
internal fun canFallBackToTranscoding(plan: PlaybackPlan?, errorCode: Int?, alreadyTried: Boolean): Boolean =
    plan != null && !alreadyTried && plan.playMethod != PlayMethod.TRANSCODE && plan.transcodingAllowed &&
        isServerStream(plan.url) && isMediaError(errorCode)

private fun isServerStream(url: String): Boolean = url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

/**
 * Whether a new bitrate limit ([limit] in bit/s, null = original) changes what the server sends
 * for [plan]. A transcode always follows the limit. A direct stream stays as it is when it already
 * fits under the limit or the limit is lifted; with an unknown source bitrate the server decides.
 */
internal fun qualityChangeNeedsReload(plan: PlaybackPlan, limit: Int?): Boolean {
    if (plan.playMethod == PlayMethod.TRANSCODE) return true
    if (limit == null) return false
    val bitrate = plan.details?.bitrate ?: return true
    return bitrate > limit
}

/** The limits the player offers, in bit/s; null is the original quality. Same steps as the settings. */
internal val qualityChoices: List<Int?> = PlaybackSettings.bitrateLimits.map { if (it == 0) null else it * 1_000_000 }

/** "Original" or "8 Mbit/s". */
internal fun qualityLabel(limit: Int?, o: PlayerOptionStrings): String =
    if (limit == null) o.originalQuality else "${limit / 1_000_000} Mbit/s"

/**
 * Whether a new resolution limit ([limit] as picture height, 0 = none) changes what the server
 * sends for [plan]. The original stays when it fits the new limit (an unknown height fits) or
 * the server cannot transcode it anyway. A transcode reloads only when the height it is scaled
 * to changes; with an unknown source height, whenever the limit changes.
 */
internal fun resolutionChangeNeedsReload(plan: PlaybackPlan, limit: Int): Boolean {
    val height = plan.details?.video?.height
    if (plan.playMethod != PlayMethod.TRANSCODE) {
        return plan.transcodingAllowed && !QualityLimits.fitsResolution(height, limit)
    }
    val old = QualityLimits.resolution(plan.maxHeight)
    val new = QualityLimits.resolution(limit)
    if (height == null) return old != new
    fun scaled(to: Int) = if (QualityLimits.fitsResolution(height, to)) height else to
    return scaled(old) != scaled(new)
}

/** "No limit", "1080p", "4K". */
internal fun resolutionLabel(maxHeight: Int, o: PlayerOptionStrings): String =
    QualityLimits.limitName(maxHeight) ?: o.noLimit
