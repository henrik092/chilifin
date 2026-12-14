package app.chilifin.shared.quality

import app.chilifin.player.QualityLimits
import org.jellyfin.sdk.model.api.CodecProfile
import org.jellyfin.sdk.model.api.CodecType
import org.jellyfin.sdk.model.api.DeviceProfile
import org.jellyfin.sdk.model.api.DlnaProfileType
import org.jellyfin.sdk.model.api.ProfileCondition
import org.jellyfin.sdk.model.api.ProfileConditionType
import org.jellyfin.sdk.model.api.ProfileConditionValue

/**
 * Apply a height limit to a base mpv profile. The codec rule covers direct play and the
 * transcoding rule sets the output size even for a conversion triggered by something else.
 * Each player keeps its own containers, audio codecs and subtitle capabilities.
 */
fun DeviceProfile.withMpvResolution(maxHeight: Int): DeviceProfile {
    val limit = QualityLimits.resolution(maxHeight)
    if (limit == QualityLimits.NO_LIMIT) return this
    val height = ProfileCondition(
        condition = ProfileConditionType.LESS_THAN_EQUAL,
        property = ProfileConditionValue.HEIGHT,
        value = limit.toString(),
        isRequired = false,
    )
    return copy(
        codecProfiles = codecProfiles + CodecProfile(type = CodecType.VIDEO, conditions = listOf(height), applyConditions = emptyList()),
        transcodingProfiles = transcodingProfiles.map {
            if (it.type == DlnaProfileType.VIDEO) it.copy(conditions = it.conditions.orEmpty() + height) else it
        },
    )
}
