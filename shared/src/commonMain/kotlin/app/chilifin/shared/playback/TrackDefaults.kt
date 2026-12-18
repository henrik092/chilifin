package app.chilifin.shared.playback

import app.chilifin.player.TrackFacts
import app.chilifin.player.TrackPolicy
import app.chilifin.player.TrackWishes

/**
 * Desktop adapter of the shared track rules ([TrackPolicy]) for a fresh [PlaybackPlan]. The plan's
 * own selection is the server's: it already follows the Jellyfin user profile, which is what the
 * empty audio/subtitle value and subtitle mode "auto" keep.
 *
 * Priority: explicit choices of the viewer in this chain of episodes ([TrackPreference]), then the
 * account wishes, then the server's choice. [resolve] applies all three.
 */
object TrackDefaults {
    /**
     * Returns the audio index and the subtitle index (null = off) for [plan].
     * @param audio "" (server profile), "any", "original" or a language code.
     * @param subtitle "" (server profile), "any" or a language code.
     * @param mode "auto" (server profile), "default", "smart", "off", "forced" or "always".
     */
    fun pick(plan: PlaybackPlan, audio: String, subtitle: String, mode: String): Pair<Int?, Int?> {
        val wishes = TrackWishes(audio = audio, subtitle = subtitle, subtitles = mode)
        val audioIndex = audioIndex(plan, wishes)
        return audioIndex to subtitleIndex(plan, wishes, audioIndex)
    }

    /**
     * Track indices for a fresh plan: the viewer's explicit choices of this chain where they
     * match this episode, the account wishes for the rest and for choices this episode cannot
     * meet (e.g. a dub that only some episodes have). Automatic subtitles follow the audio that
     * will actually play, so a carried-over Japanese track still gets German subtitles.
     */
    fun resolve(plan: PlaybackPlan, chosen: TrackPreference, p: PlayerPrefs): Pair<Int?, Int?> {
        val wishes = TrackWishes(
            audio = p.audio, subtitle = p.subtitle, subtitles = p.subtitles,
            profileAudio = p.profileLanguages.audio, profileSubtitle = p.profileLanguages.subtitle,
            profileMode = if (p.profileLanguages.smartSubtitles) "smart" else null,
            audioFallback = p.audioFallback,
        )
        val audioIndex = chosenAudio(plan, chosen) ?: audioIndex(plan, wishes)
        val subtitleIndex = when {
            // A carried choice must not introduce a second caption over permanent subtitles.
            // Explicit additional subtitles can still be selected for this file in the player.
            plan.burnedSubtitle != null -> null
            !chosen.subtitleChosen -> subtitleIndex(plan, wishes, audioIndex)
            chosen.subtitlesOff -> null
            else -> TrackPolicy.follow(
                subtitles(plan),
                chosen.subtitleLanguage,
                chosen.subtitleTitle,
                forced = chosen.subtitleForced,
            ) ?: subtitleIndex(plan, wishes, audioIndex)
        }
        return audioIndex to subtitleIndex
    }

    private fun chosenAudio(plan: PlaybackPlan, chosen: TrackPreference): Int? =
        if (!chosen.audioChosen) null
        else TrackPolicy.follow(audio(plan), chosen.audioLanguage, chosen.audioTitle, forced = null)

    private fun audioIndex(plan: PlaybackPlan, wishes: TrackWishes): Int? {
        // An empty plan list keeps the plan's own value, as before.
        if (plan.audioTracks.isEmpty()) return plan.audioIndex
        return TrackPolicy.audio(audio(plan), wishes, plan.audioIndex).index
    }

    private fun subtitleIndex(plan: PlaybackPlan, wishes: TrackWishes, audioIndex: Int?): Int? {
        // The download already has captions in the picture. Do not automatically add a second language.
        if (plan.burnedSubtitle != null) return null
        val audioLanguage = plan.audioTracks.firstOrNull { it.index == audioIndex }?.language
        return TrackPolicy.subtitle(
            subtitles(plan),
            wishes,
            audioLanguage,
            serverIndex = plan.subtitleIndex,
            serverKnown = true,
            serverAudioLanguage = plan.audioTracks.firstOrNull { it.index == plan.audioIndex }?.language,
        )
    }

    private fun audio(plan: PlaybackPlan) = plan.audioTracks.map { facts(it, external = false) }

    // Separate files keep their rank even if the server currently burns subtitles in.
    private fun subtitles(plan: PlaybackPlan) = plan.subtitleTracks.map { facts(it, external = it.isExternal) }

    /**
     * The facts the rules use. SDK 1.7 has no original-language flag, so [TrackFacts.isOriginal]
     * stays unknown and "original" falls back to the file's default track.
     */
    fun facts(track: StreamTrack, external: Boolean = false): TrackFacts = TrackFacts(
        index = track.index,
        language = track.language,
        title = track.title,
        isDefault = track.isDefault,
        isForced = track.isForced,
        isExternal = external,
        isOriginal = null,
        isHearingImpaired = track.isHearingImpaired,
        channels = track.channels ?: channels(track.channelLayout),
    )

    /** "5.1" -> 6, "7.1" -> 8, "stereo" -> 2, "mono" -> 1; null if unknown. */
    internal fun channels(layout: String?): Int? {
        val l = layout?.trim()?.lowercase() ?: return null
        return when {
            l.startsWith("mono") -> 1
            l.startsWith("stereo") -> 2
            else -> {
                val parts = l.substringBefore('(').split('.')
                val main = parts.getOrNull(0)?.toIntOrNull() ?: return null
                main + (parts.getOrNull(1)?.toIntOrNull() ?: 0)
            }
        }
    }
}
