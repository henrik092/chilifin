package app.chilifin.shared.playback

/**
 * The audio and subtitle choice of one episode, carried over to the next one. Stream indices
 * differ between files, so the choice is kept as language and title and matched again.
 * [audioChosen] and [subtitleChosen] say whether the viewer picked that part explicitly in this
 * chain of episodes; a part that was not chosen leaves the plan's (or the account's) default.
 */
data class TrackPreference(
    val audioLanguage: String?,
    val audioTitle: String?,
    val subtitlesOff: Boolean,
    val subtitleLanguage: String?,
    val subtitleTitle: String?,
    val subtitleForced: Boolean,
    val audioChosen: Boolean = true,
    val subtitleChosen: Boolean = true,
) {
    /**
     * Audio and subtitle index for [plan]: the same language and title, else the same language,
     * else the plan's default. Subtitle index null means off. Parts not chosen keep the default.
     */
    fun pick(plan: PlaybackPlan): Pair<Int?, Int?> {
        val audio = if (!audioChosen) {
            plan.audioIndex
        } else {
            match(plan.audioTracks, audioLanguage, audioTitle, forced = null)?.index ?: plan.audioIndex
        }
        val subtitle = if (!subtitleChosen) {
            plan.subtitleIndex
        } else if (subtitlesOff) {
            null
        } else {
            match(plan.subtitleTracks, subtitleLanguage, subtitleTitle, subtitleForced)?.index ?: plan.subtitleIndex
        }
        return audio to subtitle
    }

    private fun match(tracks: List<StreamTrack>, language: String?, title: String?, forced: Boolean?): StreamTrack? {
        if (language == null && title == null) return null
        val candidates = tracks.filter { forced == null || it.isForced == forced }
        return candidates.firstOrNull { it.language.eq(language) && it.title.eq(title) }
            ?: language?.let { l -> candidates.firstOrNull { it.language.eq(l) } }
    }

    private fun String?.eq(other: String?) = this.equals(other, ignoreCase = true)

    /** This choice with [track] as the viewer's explicit audio choice. */
    fun withAudio(track: StreamTrack): TrackPreference =
        copy(audioLanguage = track.language, audioTitle = track.title, audioChosen = true)

    /** This choice with [track] (null = off) as the viewer's explicit subtitle choice. */
    fun withSubtitle(track: StreamTrack?): TrackPreference = copy(
        subtitlesOff = track == null,
        subtitleLanguage = track?.language,
        subtitleTitle = track?.title,
        subtitleForced = track?.isForced ?: false,
        subtitleChosen = true,
    )

    companion object {
        /** Nothing chosen explicitly: every part follows the defaults. */
        val NONE = TrackPreference(null, null, false, null, null, false, audioChosen = false, subtitleChosen = false)

        /** The current choice in [plan], or null if nothing is chosen yet. */
        fun of(plan: PlaybackPlan, audioIndex: Int?, subtitleIndex: Int?): TrackPreference {
            val audio = plan.audioTracks.firstOrNull { it.index == audioIndex }
            val sub = plan.subtitleTracks.firstOrNull { it.index == subtitleIndex }
            return TrackPreference(
                audioLanguage = audio?.language,
                audioTitle = audio?.title,
                subtitlesOff = sub == null,
                subtitleLanguage = sub?.language,
                subtitleTitle = sub?.title,
                subtitleForced = sub?.isForced ?: false,
            )
        }
    }
}
