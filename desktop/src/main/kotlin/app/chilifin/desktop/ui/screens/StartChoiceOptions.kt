package app.chilifin.desktop.ui.screens

import app.chilifin.desktop.player.StartChoice
import app.chilifin.player.SourceTrack
import app.chilifin.player.SubtitlePolicy
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.playback.PlaybackPlan
import app.chilifin.shared.playback.PlaybackService
import app.chilifin.shared.playback.PlayerPrefs
import app.chilifin.shared.playback.StreamTrack
import app.chilifin.shared.playback.TrackDefaults
import app.chilifin.shared.playback.TrackPreference
import app.chilifin.shared.playback.mapTracks
import app.chilifin.shared.subtitle.sourceTracks
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.PlayMethod

/** One version (Jellyfin media source) of a title with its tracks, as the detail page offers it. */
internal data class VersionOption(
    val id: String,
    val name: String?,
    val audio: List<StreamTrack>,
    val subtitles: List<StreamTrack>,
    /** The server's audio choice for this account (its user profile), if it sent one. */
    val defaultAudio: Int?,
    /** The server's subtitle choice, null = none. */
    val defaultSubtitle: Int?,
    val streams: List<SourceTrack> = emptyList(),
    val details: app.chilifin.shared.playback.StreamDetails? = null,
    val sizeBytes: Long? = null,
)

/**
 * Versions with their tracks from the item's media sources. Track numbering and labels are the
 * player's ([mapTracks]). The item query sends no subtitle URLs, so a separate subtitle file is
 * marked with [EXTERNAL] to keep its label and its rank in the automatic choice.
 */
internal fun versionOptions(sources: List<MediaSourceInfo>, baseUrl: String): List<VersionOption> =
    sources.mapNotNull { source ->
        val id = source.id ?: return@mapNotNull null
        val (audio, subtitles) = mapTracks(source, PlayMethod.DIRECT_PLAY, baseUrl)
        val external = source.mediaStreams.orEmpty().filter { it.isExternal }.map { it.index }.toSet()
        VersionOption(
            id = id,
            name = source.name?.trim()?.takeIf { it.isNotEmpty() },
            audio = audio,
            subtitles = subtitles.map { if (it.index in external && it.externalUrl == null) it.copy(externalUrl = EXTERNAL) else it },
            defaultAudio = source.defaultAudioStreamIndex,
            defaultSubtitle = source.defaultSubtitleStreamIndex?.takeIf { it >= 0 },
            streams = source.mediaStreams.orEmpty().sourceTracks(),
            details = app.chilifin.shared.playback.streamDetailsOf(source),
            sizeBytes = source.size?.takeIf { it > 0 },
        )
    }

/** Placeholder URL of a separate subtitle file in [versionOptions]; never loaded. */
internal const val EXTERNAL = "external:"

/**
 * What the viewer picked on the detail page. Null parts are automatic; [subtitleIndex]
 * [PlaybackService.SUBTITLES_OFF] is off. Track indices belong to the selected version.
 */
internal data class StartSelection(
    val sourceId: String? = null,
    val audioIndex: Int? = null,
    val subtitleIndex: Int? = null,
) {
    /** Another version: its tracks are different streams, so both track choices start automatic. */
    fun withVersion(id: String): StartSelection = if (id == sourceId) this else StartSelection(sourceId = id)

    /** Track indices are local to the version shown, including the initially selected version. */
    fun withTracks(version: VersionOption, audio: Int? = audioIndex, subtitle: Int? = subtitleIndex): StartSelection =
        copy(sourceId = version.id, audioIndex = audio, subtitleIndex = subtitle)

    /** The version this selection plays: the chosen one, else the server's first. */
    fun version(options: List<VersionOption>): VersionOption? =
        options.firstOrNull { it.id == sourceId } ?: options.firstOrNull()

    /**
     * This selection after the item was loaded again (after playback, another device changed the
     * file): every part that no longer exists becomes automatic again.
     */
    fun validIn(options: List<VersionOption>, previous: VersionOption? = null): StartSelection {
        val version = options.firstOrNull { it.id == sourceId }
        if (sourceId != null && version == null) return StartSelection()
        val tracks = version ?: options.firstOrNull() ?: return StartSelection()
        // The player can add a new subtitle and the server can give it a previous track's number.
        val moved = previous?.takeIf { it.id == tracks.id && it.streams.isNotEmpty() }?.let {
            SubtitlePolicy.refresh(it.streams, tracks.streams, null).indexMap
        }
        fun updated(index: Int?): Int? = if (index == null || index < 0 || moved == null) index else moved[index]
        return StartSelection(
            sourceId = sourceId,
            audioIndex = updated(audioIndex)?.takeIf { i -> tracks.audio.any { it.index == i } },
            subtitleIndex = updated(subtitleIndex)?.takeIf { i -> i == PlaybackService.SUBTITLES_OFF || tracks.subtitles.any { it.index == i } },
        )
    }

    /** The request for the player, null if everything is automatic. */
    fun toChoice(): StartChoice? =
        StartChoice(sourceId, audioIndex, subtitleIndex).takeUnless { it.isAutomatic }
}

/**
 * The tracks the player will pick for [version] when nothing is chosen, to show next to
 * "Automatic". The player applies the same rules ([TrackDefaults.resolve]) to the server's answer
 * at the start, so this is the expectation, not a promise: the server decides again then.
 */
internal fun automaticTracks(item: MediaItem, version: VersionOption, prefs: PlayerPrefs, chosenAudio: Int? = null): Pair<Int?, Int?> {
    val plan = PlaybackPlan(
        item = item,
        url = "",
        playMethod = PlayMethod.DIRECT_PLAY,
        mediaSourceId = version.id,
        playSessionId = null,
        audioTracks = version.audio,
        subtitleTracks = version.subtitles,
        audioIndex = version.defaultAudio ?: version.audio.firstOrNull()?.index,
        subtitleIndex = version.defaultSubtitle,
        startSeconds = 0.0,
        durationSeconds = null,
        httpHeaders = emptyMap(),
    )
    val defaults = TrackDefaults.resolve(plan, TrackPreference.NONE, prefs)
    if (chosenAudio == null || chosenAudio == defaults.first) return defaults
    val playing = StartChoice(audioIndex = chosenAudio).resolve(plan, TrackPreference.NONE, prefs)
    return defaults.first to playing.second
}
