package app.chilifin.player

/**
 * One audio or subtitle stream, reduced to what the automatic choice depends on.
 * Every host maps its own stream type (Jellyfin SDK MediaStream, StreamTrack, web MediaStream).
 */
data class TrackFacts(
    /** Jellyfin's stream index. */
    val index: Int,
    /** Language tag as the server reports it (ISO 639-1, 639-2/B or /T, regional tags). */
    val language: String? = null,
    /** The stream's own title from the file, e.g. "Signs & Songs" or "Commentary". */
    val title: String? = null,
    val isDefault: Boolean = false,
    val isForced: Boolean = false,
    /** A separate subtitle file next to the media. */
    val isExternal: Boolean = false,
    /** The server's original-language flag; null when the server or SDK does not report it. */
    val isOriginal: Boolean? = null,
    val isHearingImpaired: Boolean = false,
    /** Audio channel count, null if unknown. */
    val channels: Int? = null,
)

/**
 * The viewer's account wishes in wire format ([PlayerPolicy.defaults]) plus what the client knows
 * about the Jellyfin user profile. Profile values are null when the client does not read them.
 */
data class TrackWishes(
    /** "" (server profile), "any", "original" or a language code. */
    val audio: String = "",
    /** "" (server profile), "any" or a language code. */
    val subtitle: String = "",
    /** "auto" (server profile), "default", "smart", "off", "forced" or "always". */
    val subtitles: String = "auto",
    /** Jellyfin profile audio language. */
    val profileAudio: String? = null,
    /** Jellyfin profile subtitle language. */
    val profileSubtitle: String? = null,
    /** Jellyfin profile subtitle mode as a wire value ("default", "smart", "forced", "always", "off"). */
    val profileMode: String? = null,
    /** "" (none) or the second audio language, tried when [audio] names a language the file lacks. */
    val audioFallback: String = "",
)

/**
 * An automatic audio choice. [reason] says why, so a UI never claims an original language it did
 * not find: "language" (the wished or the second language found), "original" (flagged by the
 * server), "file" (the file's default track or its first one), "server" (the server's or profile's
 * choice was kept), "missing" (neither wished language nor original is in this file, [index] is
 * the fallback), "none" (no tracks).
 */
data class TrackPick(val index: Int?, val reason: String)

/**
 * Automatic audio and subtitle choice shared by Android, desktop and web.
 *
 * Priority, highest first: a manual choice for this item, the series or season choice, the
 * account wishes ([TrackWishes]), the server profile. Hosts apply the first two themselves and call
 * this policy for the rest; [follow] matches a carried-over choice in the next episode.
 *
 * Subtitle modes follow the Jellyfin server rules (`MediaStreamSelector`) and Wholphin's documented
 * Android behavior:
 * - default: tracks flagged default or forced, the wished language first.
 * - smart: full subtitles in the wished language unless the audio is understood; then only forced.
 *   The audio is understood when it is in the subtitle language, or in the profile's audio
 *   language while the account audio follows the server profile (Wholphin's Android rule). An
 *   explicit account audio language is a wish for a track, not proof of understanding: anime in
 *   Japanese with German subtitles must still show German subtitles.
 * - forced: forced or signs tracks in the subtitle language, else in the audio language, else
 *   with unknown language; without a subtitle language any forced track.
 * - always: full subtitles in the wished (or unknown) language; without a wish any full track.
 * - auto: the server's choice; an explicit account language replaces a track in another language.
 *   Hosts that do not get a server choice resolve "auto" with the profile mode instead.
 */
object TrackPolicy {
    private val unknownLanguages = setOf("unknown", "und", "undetermined", "mul", "zxx")
    private val commentaryWords = listOf("commentary", "kommentar", "audio description", "audiodeskription", "descriptive")

    fun isUnknownLanguage(code: String?): Boolean =
        code.isNullOrBlank() || code.trim().lowercase() in unknownLanguages

    /** Same language for ISO 639-1, 639-2/B and /T and regional tags. Unknown never matches. */
    fun sameLanguage(a: String?, b: String?): Boolean =
        !isUnknownLanguage(a) && !isUnknownLanguage(b) && PlayerPolicy.language(a!!) == PlayerPolicy.language(b!!)

    /** Forced flag or a title that marks signs and songs only. */
    fun isForcedOrSigns(track: TrackFacts): Boolean = track.isForced || isSignsTitle(track.title)

    /** Wholphin's title rule ("forced", "signs", "songs"), except full tracks such as "Full + Songs". */
    fun isSignsTitle(title: String?): Boolean {
        val t = title?.lowercase() ?: return false
        if ("full" in t) return false
        return "forced" in t || "signs" in t || "songs" in t
    }

    /** True if at least one track carries the server's original-language flag. */
    fun originalKnown(tracks: List<TrackFacts>): Boolean = tracks.any { it.isOriginal != null }

    // ------------------------------------------------------------------ audio

    /** A single available language can be a gap in a dub. Only learn a queue default from a choice. */
    fun queueAudioLanguage(languages: List<String?>, playing: String?): String? {
        val current = seriesLanguage(playing) ?: return null
        val choices = languages.mapNotNull(::seriesLanguage).toSet()
        return current.takeIf { choices.size > 1 && it in choices }
    }

    /** Persist a language rather than an index. Ignore unspecified tracks and preference keywords. */
    fun seriesLanguage(language: String?): String? {
        val key = language?.let(PlayerPolicy::language) ?: return null
        return key.takeUnless { isUnknownLanguage(it) || it in setOf("any", "auto", "default", "original") }
    }

    /**
     * The audio track for the account wish. [serverIndex] is the server's choice (it already
     * follows the Jellyfin profile); null if the host has none, then [TrackWishes.profileAudio]
     * stands in for the empty wish. A wished language that is missing falls back to
     * [TrackWishes.audioFallback], then to the server's choice or the file's default track.
     */
    fun audio(
        tracks: List<TrackFacts>,
        wishes: TrackWishes,
        serverIndex: Int?,
        episodeLanguage: String? = null,
    ): TrackPick {
        if (tracks.isEmpty()) return TrackPick(null, "none")
        // A missing series dub leaves the regular account and server fallback order intact.
        seriesLanguage(episodeLanguage)?.let { language ->
            bestAudio(tracks, language)?.let { return TrackPick(it.index, "language") }
        }
        val server = tracks.firstOrNull { it.index == serverIndex }
        fun fallback(reason: String) = server?.let { TrackPick(it.index, reason) } ?: TrackPick(fileDefault(tracks).index, reason)
        return when (val wish = wishes.audio.trim().lowercase()) {
            "" -> when {
                server != null -> TrackPick(server.index, "server")
                !isUnknownLanguage(wishes.profileAudio) ->
                    bestAudio(tracks, wishes.profileAudio!!)?.let { TrackPick(it.index, "language") } ?: fallback("missing")
                else -> TrackPick(fileDefault(tracks).index, "file")
            }
            "any" -> TrackPick(fileDefault(tracks).index, "file")
            // Original only where the server says so. Without the flag, keep the file's default
            // track and say so; never guess an original language from metadata.
            "original" -> tracks.firstOrNull { it.isOriginal == true }?.let { TrackPick(it.index, "original") }
                ?: TrackPick(fileDefault(tracks).index, if (originalKnown(tracks)) "missing" else "file")
            else -> (bestAudio(tracks, wish) ?: seriesLanguage(wishes.audioFallback)?.let { bestAudio(tracks, it) })
                ?.let { TrackPick(it.index, "language") } ?: fallback("missing")
        }
    }

    private fun bestAudio(tracks: List<TrackFacts>, language: String): TrackFacts? =
        tracks.filter { sameLanguage(it.language, language) }.sortedWith(
            compareBy<TrackFacts> { isCommentary(it) }
                .thenByDescending { it.isDefault }
                .thenByDescending { it.channels ?: 0 },
        ).firstOrNull()

    private fun isCommentary(track: TrackFacts): Boolean {
        val title = track.title?.lowercase() ?: return false
        return commentaryWords.any { it in title }
    }

    private fun fileDefault(tracks: List<TrackFacts>): TrackFacts = tracks.firstOrNull { it.isDefault } ?: tracks.first()

    // ------------------------------------------------------------------ subtitles

    /**
     * The subtitle index for the account wish, null = off.
     * @param audioLanguage language of the audio track that will play.
     * @param serverIndex the server's subtitle choice (null = off); only used when [serverKnown].
     * @param serverKnown whether the host got a server choice. Without one, "auto" uses the
     *   profile mode and "" the profile language, as Wholphin does on Android.
     * @param serverAudioLanguage audio the server used for its subtitle decision, if known.
     */
    fun subtitle(
        tracks: List<TrackFacts>,
        wishes: TrackWishes,
        audioLanguage: String?,
        serverIndex: Int?,
        serverKnown: Boolean,
        serverAudioLanguage: String? = null,
    ): Int? {
        val wish = wishes.subtitle.trim().lowercase()
        // "original" is an audio wish only; for subtitles it means no language, as on Android.
        val explicit = wish.takeUnless { it.isEmpty() || it == "any" || it == "original" || isUnknownLanguage(it) }
        val language = when (wish) {
            "" -> wishes.profileSubtitle?.takeUnless { isUnknownLanguage(it) }
            else -> explicit
        }
        var mode = wishes.subtitles.trim().lowercase()
        if (mode == "auto") {
            // The profile's Smart decision was made for a particular audio language.
            // A carried or local dub can turn a signs-only choice into a need for dialogue.
            val reconsider = wishes.profileMode.equals("smart", ignoreCase = true) && language != null &&
                !isUnknownLanguage(serverAudioLanguage) && !isUnknownLanguage(audioLanguage) &&
                !sameLanguage(serverAudioLanguage, audioLanguage)
            if (serverKnown && !reconsider) return serverWithLanguage(tracks, serverIndex, explicit)
            mode = wishes.profileMode?.trim()?.lowercase()?.takeUnless { it == "auto" } ?: "default"
        }
        val ranked = rank(tracks, language)
        return when (mode) {
            "off" -> null
            "always" -> always(ranked, language)
            "forced" -> forcedIn(ranked, language, audioLanguage)
            "smart" -> smart(ranked, language, audioLanguage, wishes)
            // "default" and unknown future modes: what the file marks.
            else -> {
                val marked = ranked.filter { it.isDefault || it.isForced }
                (language?.let { l -> marked.firstOrNull { sameLanguage(it.language, l) } } ?: marked.firstOrNull())?.index
            }
        }
    }

    /**
     * The forced or signs track for a viewer who asked for "only forced": subtitle language, then
     * audio language, then unknown language; with a subtitle language null rather than a wrong
     * one. Without a subtitle language the mode takes any forced track ([anyWithoutLanguage],
     * Jellyfin and Wholphin mode rule); Wholphin's manual "only forced" choice does not.
     */
    fun forced(
        tracks: List<TrackFacts>,
        subtitleLanguage: String?,
        audioLanguage: String?,
        anyWithoutLanguage: Boolean = true,
    ): Int? {
        val language = subtitleLanguage?.takeUnless { isUnknownLanguage(it) }
        return forcedIn(rank(tracks, language), language, audioLanguage, anyWithoutLanguage)
    }

    private fun forcedIn(ranked: List<TrackFacts>, language: String?, audioLanguage: String?, anyWithoutLanguage: Boolean = true): Int? {
        val signs = ranked.filter { isForcedOrSigns(it) }
        return (
            language?.let { l -> signs.firstOrNull { sameLanguage(it.language, l) } }
                ?: audioLanguage?.let { a -> signs.firstOrNull { sameLanguage(it.language, a) } }
                ?: signs.firstOrNull { isUnknownLanguage(it.language) }
                ?: if (anyWithoutLanguage && language == null) signs.firstOrNull() else null
            )?.index
    }

    private fun always(ranked: List<TrackFacts>, language: String?): Int? {
        if (language == null) return (ranked.firstOrNull { !isForcedOrSigns(it) } ?: ranked.firstOrNull())?.index
        val usable = ranked.filter { sameLanguage(it.language, language) || isUnknownLanguage(it.language) }
        return (usable.firstOrNull { !isForcedOrSigns(it) } ?: usable.firstOrNull())?.index
    }

    private fun smart(ranked: List<TrackFacts>, language: String?, audioLanguage: String?, wishes: TrackWishes): Int? {
        if (language == null) return ranked.firstOrNull { it.isDefault }?.index
        val profileAudio = wishes.profileAudio.takeIf { wishes.audio.isBlank() }
        val understood = sameLanguage(audioLanguage, language) || sameLanguage(audioLanguage, profileAudio)
        if (understood) {
            val signs = ranked.filter { isForcedOrSigns(it) }
            return (
                signs.firstOrNull { sameLanguage(it.language, language) }
                    ?: signs.firstOrNull { isUnknownLanguage(it.language) }
                )?.index
        }
        // An external or default signs stream lacks the dialogue. Prefer full subtitles in
        // the requested language even when the file marks its signs track as the default.
        val matching = ranked.filter { sameLanguage(it.language, language) }
        val fallback = ranked.filter { isUnknownLanguage(it.language) }
        return (matching.firstOrNull { !isForcedOrSigns(it) }
            ?: matching.firstOrNull()
            ?: fallback.firstOrNull { !isForcedOrSigns(it) }
            ?: fallback.firstOrNull())?.index
    }

    /** Server profile choice; an explicit account language replaces a track in another language. */
    private fun serverWithLanguage(tracks: List<TrackFacts>, serverIndex: Int?, language: String?): Int? {
        val current = tracks.firstOrNull { it.index == serverIndex } ?: return null
        if (language == null || isUnknownLanguage(current.language) || sameLanguage(current.language, language)) return current.index
        val forcedCurrent = isForcedOrSigns(current)
        val candidates = rank(tracks, language).filter { sameLanguage(it.language, language) }
        return (candidates.firstOrNull { isForcedOrSigns(it) == forcedCurrent } ?: current).index
    }

    /**
     * Wholphin's subtitle order: external files, default flag, full track in the wished language,
     * forced in the wished language, forced with unknown language, other forced; then tracks
     * without hearing-impaired marks, then file order.
     */
    private fun rank(tracks: List<TrackFacts>, language: String?): List<TrackFacts> {
        fun inLanguage(t: TrackFacts) = language != null && sameLanguage(t.language, language)
        return tracks.sortedWith(
            compareByDescending<TrackFacts> { it.isExternal }
                .thenByDescending { it.isDefault }
                .thenByDescending { !isForcedOrSigns(it) && inLanguage(it) }
                .thenByDescending { isForcedOrSigns(it) && inLanguage(it) }
                .thenByDescending { isForcedOrSigns(it) && isUnknownLanguage(it.language) }
                .thenByDescending { isForcedOrSigns(it) }
                .thenBy { it.isHearingImpaired },
        )
    }

    // ------------------------------------------------------------------ carried-over choices

    /**
     * The track in the next episode that matches a choice from the previous one: same language
     * and title, else same language (unknown languages only match by title). [forced] limits
     * subtitles to tracks with the same forced flag as the chosen one (hosts store the flag, not
     * the title rule); null for audio. Null if nothing matches, then the host falls back to the
     * account wishes rather than the server's choice.
     */
    fun follow(tracks: List<TrackFacts>, language: String?, title: String?, forced: Boolean?): Int? {
        if (isUnknownLanguage(language) && title.isNullOrBlank()) return null
        val candidates = tracks.filter { forced == null || it.isForced == forced }
        fun languageMatches(t: TrackFacts) =
            if (isUnknownLanguage(language)) isUnknownLanguage(t.language) else sameLanguage(t.language, language)
        return (
            candidates.firstOrNull { languageMatches(it) && it.title.equals(title, ignoreCase = true) }
                ?: if (isUnknownLanguage(language)) null else candidates.firstOrNull { languageMatches(it) }
            )?.index
    }
}
