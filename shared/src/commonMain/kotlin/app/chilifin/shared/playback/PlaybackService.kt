package app.chilifin.shared.playback

import app.chilifin.player.QualityLimits
import app.chilifin.shared.auth.Session
import app.chilifin.shared.runCatchingCancellable
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.model.TICKS_PER_SECOND
import app.chilifin.shared.model.secondsToTicks
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.mediaInfoApi
import org.jellyfin.sdk.api.client.extensions.mediaSegmentsApi
import org.jellyfin.sdk.api.client.extensions.trickplayApi
import org.jellyfin.sdk.api.client.extensions.userApi
import org.jellyfin.sdk.api.client.extensions.videosApi
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaybackErrorCode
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
     * @param transcode true asks for a full server transcode (no direct play, no stream copy),
     *   the fallback after the player could not read the file itself.
     * @param mediaSourceId the version the viewer chose; null = the server's first one. A version
     *   the server no longer offers is an error, as on the web: never silently another version.
     * @param maxHeight the device's resolution limit (QualityLimits, 0 = none). When the server
     *   offers no way to play under it (an account that may not transcode), the original is asked
     *   for without it instead of failing; the plan's [PlaybackPlan.maxHeight] is then 0.
     */
    suspend fun prepare(
        item: MediaItem,
        startSeconds: Double? = null,
        audioIndex: Int? = null,
        subtitleIndex: Int? = null,
        maxBitrate: Int? = null,
        transcode: Boolean = false,
        mediaSourceId: String? = null,
        maxHeight: Int = QualityLimits.NO_LIMIT,
    ): PlaybackPlan {
        val start = startSeconds ?: if (item.isResumable) item.positionTicks.toDouble() / TICKS_PER_SECOND else 0.0
        suspend fun ask(heightLimit: Int) = api.mediaInfoApi.getPostedPlaybackInfo(
            itemId = item.id.toUUID(),
            data = PlaybackInfoDto(
                userId = session.userId,
                maxStreamingBitrate = maxBitrate,
                startTimeTicks = secondsToTicks(start),
                audioStreamIndex = audioIndex,
                subtitleStreamIndex = subtitleIndex,
                mediaSourceId = mediaSourceId,
                deviceProfile = DeviceProfiles.mpv(maxBitrate, heightLimit),
                enableDirectPlay = !transcode,
                enableDirectStream = !transcode,
                enableTranscoding = true,
                autoOpenLiveStream = true,
                // Copying the streams again could hand the player the same unreadable data.
                allowVideoStreamCopy = !transcode,
                allowAudioStreamCopy = !transcode,
            ),
        ).content
        var heightLimit = QualityLimits.resolution(maxHeight)
        var info = ask(heightLimit)
        if (heightLimit != QualityLimits.NO_LIMIT && !transcode && unplayableUnderLimit(info, mediaSourceId)) {
            heightLimit = QualityLimits.NO_LIMIT
            info = ask(heightLimit)
        }
        val segments = runCatchingCancellable { segments(item.id) }.getOrDefault(emptyList())
        return planFrom(
            item, info, start, audioIndex, subtitleIndex, segments,
            requireTranscode = transcode, mediaSourceId = mediaSourceId, maxHeight = heightLimit,
        )
    }

    /**
     * A carried or account track may differ from the server selection. Direct playback selects
     * it locally. Jellyfin needs the actual media source ID to honor indices in a transcode.
     */
    suspend fun selectTracks(
        first: PlaybackPlan,
        audio: Int?,
        subtitle: Int?,
        maxBitrate: Int?,
        transcode: Boolean,
    ): PlaybackPlan = when {
        audio == first.audioIndex && subtitle == first.subtitleIndex -> first
        first.trackChangeNeedsReload -> prepare(
            first.item, first.startSeconds, audio, subtitle ?: SUBTITLES_OFF, maxBitrate, transcode,
            mediaSourceId = first.mediaSourceId, maxHeight = first.maxHeight,
        )
        else -> first.copy(audioIndex = audio, subtitleIndex = subtitle)
    }

    /**
     * Whether the server found no way to play the (chosen) source under a height limit: no
     * compatible stream, or neither the original nor a transcode. Other refusals and a missing
     * version are not about the limit; [planFrom] reports them.
     */
    private fun unplayableUnderLimit(info: PlaybackInfoResponse, mediaSourceId: String?): Boolean {
        when (info.errorCode) {
            null -> Unit
            PlaybackErrorCode.NO_COMPATIBLE_STREAM -> return true
            else -> return false
        }
        val source = (if (mediaSourceId == null) info.mediaSources.firstOrNull() else info.mediaSources.firstOrNull { it.id == mediaSourceId })
            ?: return false
        return !source.supportsDirectPlay && !source.supportsDirectStream && !(source.supportsTranscoding && source.transcodingUrl != null)
    }

    /**
     * Whether this account may have videos transcoded at all (its policy on the server). Asked
     * before falling back to transcoding, so a refused fallback keeps the original error.
     */
    suspend fun transcodingAllowed(): Boolean {
        val policy = api.userApi.getCurrentUser().content.policy ?: return false
        return policy.enableMediaPlayback && policy.enableVideoPlaybackTranscoding
    }

    /**
     * Builds the plan from the server's answer. Separate so it can be tested without a server.
     * [maxHeight] is the resolution limit the server was asked with: a known taller picture is
     * transcoded (scaled down) when the server offers that, otherwise the original is played.
     */
    fun planFrom(
        item: MediaItem,
        info: PlaybackInfoResponse,
        startSeconds: Double,
        requestedAudio: Int?,
        requestedSubtitle: Int?,
        segments: List<Segment>,
        requireTranscode: Boolean = false,
        mediaSourceId: String? = null,
        maxHeight: Int = QualityLimits.NO_LIMIT,
    ): PlaybackPlan {
        info.errorCode?.let { throw PlaybackException("server refused playback: ${it.serialName}") }
        val source = if (mediaSourceId == null) {
            info.mediaSources.firstOrNull() ?: throw PlaybackException("no media source")
        } else {
            info.mediaSources.firstOrNull { it.id == mediaSourceId } ?: throw PlaybackException("the chosen version is unavailable")
        }
        val sourceId = source.id ?: item.id
        val baseUrl = api.baseUrl ?: throw PlaybackException("no server address")
        val heightLimit = QualityLimits.resolution(maxHeight)
        val canTranscode = source.supportsTranscoding && source.transcodingUrl != null
        val height = source.mediaStreams.orEmpty().firstOrNull { it.type == MediaStreamType.VIDEO }?.height
        // The server checks the height itself; this only catches an original it offered anyway.
        val fits = QualityLimits.fitsResolution(height, heightLimit) || !canTranscode
        val (method, url) = when {
            !requireTranscode && fits && (source.supportsDirectPlay || source.supportsDirectStream) -> {
                val u = api.videosApi.getVideoStreamUrl(
                    itemId = item.id.toUUID(),
                    static = true,
                    mediaSourceId = sourceId,
                    tag = source.eTag,
                    playSessionId = info.playSessionId,
                )
                (if (source.supportsDirectPlay) PlayMethod.DIRECT_PLAY else PlayMethod.DIRECT_STREAM) to u
            }
            canTranscode ->
                PlayMethod.TRANSCODE to absoluteUrl(baseUrl, source.transcodingUrl!!)
            requireTranscode -> throw PlaybackException("the server offers no transcoding for this item")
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
            details = streamDetailsOf(source),
            transcodingAllowed = source.supportsTranscoding,
            maxHeight = heightLimit,
        )
    }

    /**
     * Chapters and trickplay data of [itemId], fetched like the web player does. Separate from
     * [prepare] so a slow answer never delays the start; the caller treats a failure as "none".
     */
    suspend fun extras(itemId: String, durationSeconds: Double?): PlaybackExtras {
        val dto = api.itemsApi.getItems(
            userId = session.userId,
            ids = listOf(itemId.toUUID()),
            fields = listOf(ItemFields.CHAPTERS, ItemFields.TRICKPLAY),
            enableImages = false,
            enableUserData = false,
        ).content.items.firstOrNull() ?: return PlaybackExtras.NONE
        return PlaybackExtras(
            chapters = chaptersOf(dto.chapters, durationSeconds ?: ticksToSecondsOrNull(dto.runTimeTicks)),
            trickplay = dto.trickplay.orEmpty(),
        )
    }

    /** One encoded trickplay sheet (JPEG) through the SDK, which sends the authorization. */
    suspend fun trickplaySheet(itemId: String, mediaSourceId: String, width: Int, sheet: Int): ByteArray =
        api.trickplayApi.getTrickplayTileImage(
            itemId = itemId.toUUID(),
            width = width,
            index = sheet,
            mediaSourceId = mediaSourceId.toUUID(),
        ).content

    /** Intro, outro, recap, preview and commercial segments, if the server has any (e.g. from a plugin). */
    suspend fun segments(itemId: String): List<Segment> =
        api.mediaSegmentsApi.getItemSegments(
            itemId = itemId.toUUID(),
            includeSegmentTypes = listOf(
                MediaSegmentType.INTRO, MediaSegmentType.OUTRO, MediaSegmentType.RECAP,
                MediaSegmentType.PREVIEW, MediaSegmentType.COMMERCIAL,
            ),
        ).content.items.map {
            Segment(it.type, it.startTicks.toDouble() / TICKS_PER_SECOND, it.endTicks.toDouble() / TICKS_PER_SECOND)
        }

    companion object {
        /** Jellyfin's value for "no subtitles". */
        const val SUBTITLES_OFF = -1
    }
}
