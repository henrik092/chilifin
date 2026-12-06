package app.chilifin.shared.playback

import app.chilifin.shared.auth.Session
import app.chilifin.shared.runCatchingCancellable
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.model.TICKS_PER_SECOND
import app.chilifin.shared.model.secondsToTicks
import org.jellyfin.sdk.api.client.extensions.mediaInfoApi
import org.jellyfin.sdk.api.client.extensions.mediaSegmentsApi
import org.jellyfin.sdk.api.client.extensions.videosApi
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaybackInfoDto
import org.jellyfin.sdk.model.api.PlaybackInfoResponse
import org.jellyfin.sdk.model.serializer.toUUID

class PlaybackException(message: String) : Exception(message)

/** Asks the server how to play an item and builds the [PlaybackPlan]. */
class PlaybackService(private val session: Session) {
    private val api get() = session.api

    /**
     * @param startSeconds where to start; null resumes at the saved position.
     * @param audioIndex / [subtitleIndex] Jellyfin stream indices; null = server default,
     *   [SUBTITLES_OFF] turns subtitles off.
     */
    suspend fun prepare(
        item: MediaItem,
        startSeconds: Double? = null,
        audioIndex: Int? = null,
        subtitleIndex: Int? = null,
        maxBitrate: Int? = null,
    ): PlaybackPlan {
        val start = startSeconds ?: if (item.isResumable) item.positionTicks.toDouble() / TICKS_PER_SECOND else 0.0
        val info = api.mediaInfoApi.getPostedPlaybackInfo(
            itemId = item.id.toUUID(),
            data = PlaybackInfoDto(
                userId = session.userId,
                maxStreamingBitrate = maxBitrate,
                startTimeTicks = secondsToTicks(start),
                audioStreamIndex = audioIndex,
                subtitleStreamIndex = subtitleIndex,
                deviceProfile = DeviceProfiles.mpv(maxBitrate),
                enableDirectPlay = true,
                enableDirectStream = true,
                enableTranscoding = true,
                autoOpenLiveStream = true,
                allowVideoStreamCopy = true,
                allowAudioStreamCopy = true,
            ),
        ).content
        val segments = runCatchingCancellable { segments(item.id) }.getOrDefault(emptyList())
        return planFrom(item, info, start, audioIndex, subtitleIndex, segments)
    }

    /** Builds the plan from the server's answer. Separate so it can be tested without a server. */
    fun planFrom(
        item: MediaItem,
        info: PlaybackInfoResponse,
        startSeconds: Double,
        requestedAudio: Int?,
        requestedSubtitle: Int?,
        segments: List<Segment>,
    ): PlaybackPlan {
        info.errorCode?.let { throw PlaybackException("server refused playback: ${it.serialName}") }
        val source = info.mediaSources.firstOrNull() ?: throw PlaybackException("no media source")
        val sourceId = source.id ?: item.id
        val baseUrl = api.baseUrl ?: throw PlaybackException("no server address")
        val (method, url) = when {
            source.supportsDirectPlay || source.supportsDirectStream -> {
                val u = api.videosApi.getVideoStreamUrl(
                    itemId = item.id.toUUID(),
                    static = true,
                    mediaSourceId = sourceId,
                    tag = source.eTag,
                    playSessionId = info.playSessionId,
                )
                (if (source.supportsDirectPlay) PlayMethod.DIRECT_PLAY else PlayMethod.DIRECT_STREAM) to u
            }
            source.supportsTranscoding && source.transcodingUrl != null ->
                PlayMethod.TRANSCODE to absoluteUrl(baseUrl, source.transcodingUrl!!)
            else -> throw PlaybackException("the server offers no way to play this item")
        }
        val (audio, subs) = mapTracks(source, method, baseUrl)
        val audioIndex = requestedAudio ?: source.defaultAudioStreamIndex ?: audio.firstOrNull()?.index
        val subtitleIndex = when (requestedSubtitle) {
            SUBTITLES_OFF -> null
            null -> source.defaultSubtitleStreamIndex?.takeIf { it >= 0 }
            else -> requestedSubtitle
        }
        val client = api.clientInfo
        val device = api.deviceInfo
        val header = AuthorizationHeaderBuilder.buildHeader(client.name, client.version, device.id, device.name, api.accessToken)
        return PlaybackPlan(
            item = item,
            url = url,
            playMethod = method,
            mediaSourceId = sourceId,
            playSessionId = info.playSessionId,
            audioTracks = audio,
            subtitleTracks = subs,
            audioIndex = audioIndex,
            subtitleIndex = subtitleIndex,
            // Jellyfin's HLS playlist covers the whole item, so the player seeks in every case.
            startSeconds = startSeconds,
            durationSeconds = ticksToSecondsOrNull(source.runTimeTicks ?: item.runTimeTicks),
            httpHeaders = mapOf("Authorization" to header),
            segments = segments,
        )
    }

    /** Intro, outro, recap and preview segments, if the server has any (e.g. from a plugin). */
    suspend fun segments(itemId: String): List<Segment> =
        api.mediaSegmentsApi.getItemSegments(
            itemId = itemId.toUUID(),
            includeSegmentTypes = listOf(MediaSegmentType.INTRO, MediaSegmentType.OUTRO, MediaSegmentType.RECAP, MediaSegmentType.PREVIEW),
        ).content.items.map {
            Segment(it.type, it.startTicks.toDouble() / TICKS_PER_SECOND, it.endTicks.toDouble() / TICKS_PER_SECOND)
        }

    companion object {
        /** Jellyfin's value for "no subtitles". */
        const val SUBTITLES_OFF = -1
    }
}
