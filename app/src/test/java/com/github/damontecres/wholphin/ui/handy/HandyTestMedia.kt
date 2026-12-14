package com.github.damontecres.wholphin.ui.handy

import org.jellyfin.sdk.model.api.MediaProtocol
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaSourceType
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamProtocol
import org.jellyfin.sdk.model.api.MediaStreamType

internal fun testMediaStream(
    index: Int,
    type: MediaStreamType,
    language: String? = null,
    codec: String? = null,
    external: Boolean = false,
    default: Boolean = false,
    forced: Boolean = false,
    title: String? = null,
    text: Boolean = type == MediaStreamType.SUBTITLE,
) = MediaStream(
    index = index,
    type = type,
    language = language,
    codec = codec,
    title = title,
    isDefault = default,
    isForced = forced,
    isExternal = external,
    isInterlaced = false,
    isTextSubtitleStream = text,
    supportsExternalStream = external,
    isHearingImpaired = false,
)

internal val localMovieSource = MediaSourceInfo(
    protocol = MediaProtocol.FILE,
    type = MediaSourceType.DEFAULT,
    container = "mkv",
    isRemote = false,
    readAtNativeFramerate = false,
    ignoreDts = false,
    ignoreIndex = false,
    genPtsInput = false,
    supportsTranscoding = true,
    supportsDirectStream = true,
    supportsDirectPlay = true,
    isInfiniteStream = false,
    requiresOpening = false,
    requiresClosing = false,
    requiresLooping = false,
    supportsProbing = true,
    transcodingSubProtocol = MediaStreamProtocol.HLS,
    hasSegments = false,
)
