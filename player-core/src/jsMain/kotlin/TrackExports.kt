@file:OptIn(ExperimentalJsExport::class)

import app.chilifin.player.TrackFacts
import app.chilifin.player.TrackPolicy
import app.chilifin.player.TrackWishes

/** Browser bridge to [TrackPolicy]. The web host maps Jellyfin MediaStream objects to this. */
@JsExport
class TrackInput(
    val index: Int,
    val language: String?,
    val title: String?,
    val isDefault: Boolean,
    val isForced: Boolean,
    val isExternal: Boolean,
    /** null when the server does not report the original-language flag. */
    val isOriginal: Boolean?,
    val isHearingImpaired: Boolean,
    val channels: Int?,
)

/** An automatic audio choice and why it was made; see [app.chilifin.player.TrackPick]. */
@JsExport
class TrackChoice(val index: Int?, val reason: String)

private fun facts(tracks: Array<TrackInput>): List<TrackFacts> = tracks.map {
    TrackFacts(
        index = it.index,
        language = it.language,
        title = it.title,
        isDefault = it.isDefault,
        isForced = it.isForced,
        isExternal = it.isExternal,
        isOriginal = it.isOriginal,
        isHearingImpaired = it.isHearingImpaired,
        channels = it.channels,
    )
}

@JsExport
fun seriesLanguage(language: String?): String? = TrackPolicy.seriesLanguage(language)

@JsExport
fun queueAudioLanguage(languages: Array<String?>, playing: String?): String? =
    TrackPolicy.queueAudioLanguage(languages.asList(), playing)

/**
 * [audio] and [audioFallback] are the account wire values; [serverIndex] the server's default
 * audio stream, if any.
 */
@JsExport
fun pickAudioTrack(
    tracks: Array<TrackInput>,
    audio: String,
    serverIndex: Int?,
    profileAudio: String? = null,
    episodeLanguage: String? = null,
    audioFallback: String = "",
): TrackChoice =
    TrackPolicy.audio(
        facts(tracks),
        TrackWishes(audio = audio, profileAudio = profileAudio, audioFallback = audioFallback),
        serverIndex,
        episodeLanguage,
    ).let { TrackChoice(it.index, it.reason) }

/**
 * Subtitle index for the account wishes, null = off. [serverIndex] is the server's default
 * subtitle stream (null or -1 = none). Smart may need a new decision after an audio change.
 */
@JsExport
fun pickSubtitleTrack(
    tracks: Array<TrackInput>,
    subtitle: String,
    subtitles: String,
    audioLanguage: String?,
    serverIndex: Int?,
    audio: String = "",
    profileAudio: String? = null,
    profileSubtitle: String? = null,
    smartSubtitles: Boolean = false,
    serverAudioLanguage: String? = null,
): Int? = TrackPolicy.subtitle(
    facts(tracks),
    TrackWishes(
        audio = audio, subtitle = subtitle, subtitles = subtitles,
        profileAudio = profileAudio, profileSubtitle = profileSubtitle,
        profileMode = if (smartSubtitles) "smart" else null,
    ),
    audioLanguage,
    serverIndex,
    serverKnown = true,
    serverAudioLanguage = serverAudioLanguage,
)

/** Same language across ISO 639-1, 639-2/B and /T tags; unknown tags never match. */
@JsExport
fun sameTrackLanguage(a: String?, b: String?): Boolean = TrackPolicy.sameLanguage(a, b)

/**
 * The track in this episode that matches the viewer's explicit choice from the previous episode
 * of the series ([TrackPolicy.follow]): same language and title, else same language. [forced]
 * limits subtitles to the same forced flag; null for audio. Null if nothing matches, then the host
 * falls back to the account wishes and the server.
 */
@JsExport
fun followTrack(tracks: Array<TrackInput>, language: String?, title: String?, forced: Boolean?): Int? =
    TrackPolicy.follow(facts(tracks), language, title, forced)
