package app.chilifin.shared.playback

import app.chilifin.player.QualityLimits
import app.chilifin.shared.quality.withMpvResolution
import org.jellyfin.sdk.model.api.DeviceProfile
import org.jellyfin.sdk.model.api.DirectPlayProfile
import org.jellyfin.sdk.model.api.DlnaProfileType
import org.jellyfin.sdk.model.api.EncodingContext
import org.jellyfin.sdk.model.api.MediaStreamProtocol
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.jellyfin.sdk.model.api.SubtitleProfile
import org.jellyfin.sdk.model.api.TranscodingProfile

/** Device profiles telling the server what a player can play without transcoding. */
object DeviceProfiles {
    private const val CONTAINERS =
        "mkv,matroska,webm,mp4,m4v,mov,avi,ts,mpegts,m2ts,wmv,asf,flv,mpg,mpeg,ogv,ogg,3gp,vob,wtv,dvr-ms"
    private val TEXT_SUBTITLES = listOf("srt", "subrip", "ass", "ssa", "vtt", "webvtt", "sub", "smi", "ttml")
    private val IMAGE_SUBTITLES = listOf("pgs", "pgssub", "dvdsub", "dvbsub", "vobsub", "sup")

    /**
     * mpv (FFmpeg) plays practically every container and codec, so everything is direct play.
     * The server only transcodes when the user limits the bitrate or the file cannot be read
     * directly; then it sends HLS with H.264/HEVC.
     *
     * [maxHeight] (QualityLimits, 0 = none) becomes a height condition for every video codec and
     * for the transcoding profile, as Android and the browser add it: the server only plays the
     * original when it is no taller and scales a transcode down to it. The condition is not
     * required, so an unknown height still fits.
     */
    fun mpv(maxBitrate: Int? = null, maxHeight: Int = QualityLimits.NO_LIMIT): DeviceProfile = DeviceProfile(
        name = "ChiliFin (mpv)",
        maxStreamingBitrate = maxBitrate ?: 200_000_000,
        maxStaticBitrate = maxBitrate ?: 200_000_000,
        directPlayProfiles = listOf(
            DirectPlayProfile(container = CONTAINERS, type = DlnaProfileType.VIDEO),
            DirectPlayProfile(container = "mp3,flac,aac,m4a,ogg,opus,wav,wma,ape,alac,dsf,mka", type = DlnaProfileType.AUDIO),
        ),
        transcodingProfiles = listOf(
            TranscodingProfile(
                container = "ts",
                type = DlnaProfileType.VIDEO,
                videoCodec = "h264,hevc",
                audioCodec = "aac,ac3,eac3,mp3,opus,flac",
                protocol = MediaStreamProtocol.HLS,
                context = EncodingContext.STREAMING,
                maxAudioChannels = "8",
                breakOnNonKeyFrames = true,
                conditions = emptyList(),
            ),
        ),
        containerProfiles = emptyList(),
        codecProfiles = emptyList(),
        subtitleProfiles =
            (TEXT_SUBTITLES + IMAGE_SUBTITLES).map { SubtitleProfile(format = it, method = SubtitleDeliveryMethod.EMBED) } +
                TEXT_SUBTITLES.map { SubtitleProfile(format = it, method = SubtitleDeliveryMethod.EXTERNAL) } +
                IMAGE_SUBTITLES.map { SubtitleProfile(format = it, method = SubtitleDeliveryMethod.ENCODE) },
    ).withMpvResolution(maxHeight)
}
