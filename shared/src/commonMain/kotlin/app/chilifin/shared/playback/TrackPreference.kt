package app.chilifin.shared.playback

/**
 * The audio and subtitle choice of one episode, carried over to the next one. Stream indices
 * differ between files, so the choice is kept as language and title and matched again.
 */
data class TrackPreference(
    val audioLanguage: String?,
    val audioTitle: String?,
    val subtitlesOff: Boolean,
    val subtitleLanguage: String?,
    val subtitleTitle: String?,
    val subtitleForced: Boolean,
) {
    /**
     * Audio and subtitle index for [plan]: the same language and title, else the same language,
     * else the plan's default. Subtitle index null means off.
     */
    fun pick(plan: PlaybackPlan): Pair<Int?, Int?> {
        val audio = match(plan.audioTracks, audioLanguage, audioTitle, forced = null)?.index ?: plan.audioIndex
        val subtitle = if (subtitlesOff) {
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

    companion object {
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
