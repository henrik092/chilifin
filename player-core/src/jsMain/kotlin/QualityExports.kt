@file:OptIn(ExperimentalJsExport::class)

import app.chilifin.player.QualityLimits
import app.chilifin.player.TranscodeReasons

// Quality limits and transcoding reasons for the browser. Same rules as Android and the PC, see
// QualityLimits. Numbers cross as JS numbers (Double); bitrates are converted to Long here.

private fun bits(value: Double?): Long? = value?.takeIf { it.isFinite() }?.toLong()
private fun pixels(value: Double?): Int? = value?.takeIf { it.isFinite() }?.toInt()

@JsExport fun bitrateChoicesMbps(): Array<Int> = QualityLimits.bitrateMbps.toTypedArray()
@JsExport fun resolutionChoices(): Array<Int> = QualityLimits.resolutions.toTypedArray()
@JsExport fun resolutionLimit(value: Double?): Int = QualityLimits.resolution(pixels(value))
@JsExport fun fitsResolution(height: Double?, maxHeight: Double): Boolean =
    QualityLimits.fitsResolution(pixels(height), resolutionLimit(maxHeight))
@JsExport fun qualityLimitsExceeded(bitrate: Double?, height: Double?, maxBitrate: Double, maxHeight: Double): Array<String> =
    QualityLimits.limitsExceeded(bits(bitrate), pixels(height), bits(maxBitrate) ?: 0, resolutionLimit(maxHeight)).toTypedArray()
@JsExport fun resolutionLimitName(maxHeight: Double): String? = QualityLimits.limitName(resolutionLimit(maxHeight))
@JsExport fun resolutionName(width: Double?, height: Double?): String? = QualityLimits.resolutionName(pixels(width), pixels(height))
@JsExport fun transcodeReasons(raw: String?): Array<String> = TranscodeReasons.parse(raw).toTypedArray()
@JsExport fun transcodeReasonGroup(reason: String): String? = TranscodeReasons.group(reason)
