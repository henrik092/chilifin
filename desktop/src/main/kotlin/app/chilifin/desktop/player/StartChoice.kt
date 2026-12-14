package app.chilifin.desktop.player

import app.chilifin.player.SourceTrack
import app.chilifin.player.SubtitlePolicy
import app.chilifin.shared.playback.DownloadedSubtitle
import app.chilifin.shared.playback.PlaybackPlan
import app.chilifin.shared.playback.PlaybackService
import app.chilifin.shared.playback.PlayerPrefs
import app.chilifin.shared.playback.TrackDefaults
import app.chilifin.shared.playback.TrackPreference

/** Track numbers belong to a particular file, even when the viewer let Jellyfin pick it. */
internal fun PlayerUi.reloadSelection(pending: StartChoice?): StartChoice =
    pending ?: StartChoice(requireNotNull(plan).mediaSourceId, audioIndex, subtitleIndex ?: PlaybackService.SUBTITLES_OFF)

/** Only a stable, directly playing file can apply a new track in mpv without replacing a load. */
internal fun PlayerUi.selectionForTrackChange(pending: StartChoice?): StartChoice? =
    if (pending == null && plan?.trackChangeNeedsReload != true) null else reloadSelection(pending)

/**
 * A different quality or track can already be in flight when Jellyfin finishes adding a file.
 * Map from the player menu in use now. It may already include the newly inserted subtitle.
 */
internal fun PlaybackPlan.afterSubtitleDownload(result: DownloadedSubtitle, selected: StartChoice): StartChoice? {
    if (item.id != result.plan.item.id || mediaSourceId != result.plan.mediaSourceId) return null
    fun PlaybackPlan.audio() = audioTracks.map {
        SourceTrack(it.index, false, it.isExternal, null, it.language, it.codec, it.title, it.isForced, it.isHearingImpaired)
    }
    val moved = SubtitlePolicy.refresh(audio(), result.plan.audio(), null).indexMap
    return StartChoice(mediaSourceId, selected.audioIndex?.let { moved[it] }, result.track.index)
}

/**
 * Version, audio and subtitle the viewer picked on the detail page before playback. Applies to
 * this one title only: the next or previous episode follows the account (and the choices made in
 * the player, see [TrackPreference]). Every null part stays automatic.
 *
 * @param sourceId Jellyfin media source id of the version; null = the server's first version.
 * @param audioIndex Jellyfin stream index; null = automatic.
 * @param subtitleIndex Jellyfin stream index, [PlaybackService.SUBTITLES_OFF] = off, null = automatic.
 */
data class StartChoice(
    val sourceId: String? = null,
    val audioIndex: Int? = null,
    val subtitleIndex: Int? = null,
) {
    val isAutomatic: Boolean get() = sourceId == null && audioIndex == null && subtitleIndex == null

    /**
     * Audio and subtitle index (null = off) for the first start of the title. A chosen track the
     * plan does not have (the file changed since the detail page loaded) falls back to the
     * automatic choice. Automatic subtitles follow the chosen audio's language, as after a choice
     * in the player ([TrackDefaults.resolve]).
     */
    fun resolve(plan: PlaybackPlan, chain: TrackPreference, prefs: PlayerPrefs): Pair<Int?, Int?> {
        val audio = plan.audioTracks.firstOrNull { it.index == audioIndex }
        val off = subtitleIndex == PlaybackService.SUBTITLES_OFF
        val subtitle = plan.subtitleTracks.firstOrNull { it.index == subtitleIndex }
        var preference = chain
        if (audio != null) preference = preference.withAudio(audio)
        if (off) preference = preference.withSubtitle(null) else if (subtitle != null) preference = preference.withSubtitle(subtitle)
        val (autoAudio, autoSubtitle) = TrackDefaults.resolve(plan, preference, prefs)
        return (audio?.index ?: autoAudio) to when {
            off -> null
            subtitle != null -> subtitle.index
            else -> autoSubtitle
        }
    }
}
