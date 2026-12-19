package app.chilifin.shared.playback

import app.chilifin.player.PlayerPolicy
import app.chilifin.player.SubtitlePolicy
import app.chilifin.shared.subtitle.matchSubtitleUpdate
import app.chilifin.shared.auth.Session
import kotlinx.coroutines.delay
import org.jellyfin.sdk.api.client.extensions.subtitleApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.RemoteSubtitleInfo
import org.jellyfin.sdk.model.api.UserDto
import org.jellyfin.sdk.model.serializer.toUUID
import org.jellyfin.sdk.model.serializer.toUUIDOrNull

/** One subtitle a subtitle provider of the server offers for the title, as the search lists it. */
data class RemoteSubtitle(
    /** Provider-specific id that the server downloads by; never empty. */
    val id: String,
    val name: String?,
    val provider: String?,
    /** ISO 639-2 code as the provider reports it, e.g. "ger". */
    val language: String?,
    val format: String?,
    val author: String?,
    val comment: String?,
    val rating: Float?,
    val downloads: Int?,
    /** The provider matched the file's hash: made for exactly this file. */
    val hashMatch: Boolean,
    val forced: Boolean,
    /** Machine or AI translated according to the provider. */
    val machineTranslated: Boolean,
)

/** null when the provider sent no id: such a result cannot be downloaded. */
fun RemoteSubtitleInfo.toRemoteSubtitle(): RemoteSubtitle? {
    val id = id?.takeIf { it.isNotBlank() } ?: return null
    return RemoteSubtitle(
        id = id,
        name = name?.trim()?.takeIf { it.isNotEmpty() },
        provider = providerName?.trim()?.takeIf { it.isNotEmpty() },
        language = threeLetterIsoLanguageName?.trim()?.takeIf { it.isNotEmpty() },
        format = format?.trim()?.takeIf { it.isNotEmpty() },
        author = author?.trim()?.takeIf { it.isNotEmpty() },
        comment = comment?.trim()?.takeIf { it.isNotEmpty() },
        rating = communityRating,
        downloads = downloadCount,
        hashMatch = isHashMatch == true,
        forced = forced == true,
        machineTranslated = machineTranslated == true || aiTranslated == true,
    )
}

/** Best matches first, as on Android: file hash, then rating, then downloads. Stable otherwise. */
fun List<RemoteSubtitle>.bestFirst(): List<RemoteSubtitle> =
    SubtitlePolicy.rank(this, { it.hashMatch }, { it.rating }, { it.downloads })

/**
 * Languages offered for the subtitle search. Jellyfin's subtitle providers take ISO 639-2 codes;
 * the web client sends the bibliographic form ("ger", "fre"), so this list uses it too.
 */
object SubtitleLanguages {
    /** Frequent choices in menu order. An account can also supply any other supported language. */
    val codes = listOf(
        "de", "en", "fr", "es", "it", "nl", "pt", "pl", "tr", "ru", "uk", "cs", "sk",
        "hu", "ro", "el", "sv", "da", "no", "fi", "ar", "he", "hi", "ja", "ko", "zh",
    ).map(PlayerPolicy::bibliographic)

    /**
     * The search code for a 2- or 3-letter code in any of its forms, lowercase; null for empty,
     * "und" and anything that is not a plain language code (e.g. "any", "original").
     */
    fun searchCode(code: String?): String? = PlayerPolicy.subtitleSearchCode(code)

    /**
     * The language the search starts with: the account's subtitle language of ChiliFin, else the
     * Jellyfin profile's, else the UI language. Never empty.
     */
    fun initial(accountSubtitle: String?, profileSubtitle: String?, uiLanguage: String): String =
        searchCode(accountSubtitle) ?: searchCode(profileSubtitle) ?: searchCode(uiLanguage.substringBefore('-')) ?: "eng"

    /** [codes] plus [current] at the front if the list does not have it. */
    fun choices(current: String): List<String> = if (current in codes) codes else listOf(current) + codes
}

/** The result of a download: the plan with the server's new track list, ready to switch to. */
data class DownloadedSubtitle(
    /** The plan the download started from, with the refreshed audio and subtitle tracks. */
    val plan: PlaybackPlan,
    /** The new subtitle in [plan]'s subtitle tracks. */
    val track: StreamTrack,
    /**
     * Old Jellyfin stream index to new one, for every audio and subtitle stream that still exists.
     * The server can renumber streams when a file is added; anything keyed by index (the current
     * selection, mpv ids of added external subtitles) has to be moved with it.
     */
    val indexMap: Map<Int, Int>,
)

/** The server saved the subtitle, but it did not appear in the title's streams in time. */
class SubtitleNotVisibleException : Exception("the server has not listed the new subtitle yet")

/** Search and download of subtitles through the server's subtitle providers. */
interface RemoteSubtitleSource {
    /** Whether this account may download subtitles (administrator or subtitle management). */
    suspend fun canManage(): Boolean

    /** Subtitles for the version [plan] plays, in [language] (ISO 639-2), best first. */
    suspend fun search(plan: PlaybackPlan, language: String): List<RemoteSubtitle>

    /**
     * Has the server download [subtitle] for the version [plan] plays and waits until the title
     * lists it. Throws [SubtitleNotVisibleException] when it does not show up in time.
     */
    suspend fun download(plan: PlaybackPlan, subtitle: RemoteSubtitle): DownloadedSubtitle
}

/**
 * [RemoteSubtitleSource] over the Jellyfin SDK. Refuses plans that do not stream from this
 * session's server (downloads, local files): nothing about them is sent anywhere.
 */
class RemoteSubtitleService(
    private val session: Session,
    private val pollDelayMs: Long = 1_500,
    private val attempts: Int = 12,
) : RemoteSubtitleSource {
    private val api get() = session.api

    override suspend fun canManage(): Boolean = mayManageSubtitles(session.currentUser())

    override suspend fun search(plan: PlaybackPlan, language: String): List<RemoteSubtitle> {
        requireServerStream(plan)
        val code = SubtitleLanguages.searchCode(language) ?: throw IllegalArgumentException("not a language code: $language")
        return api.subtitleApi.searchRemoteSubtitles(itemId = versionId(plan), language = code).content
            .mapNotNull { it.toRemoteSubtitle() }
            .bestFirst()
    }

    override suspend fun download(plan: PlaybackPlan, subtitle: RemoteSubtitle): DownloadedSubtitle {
        requireServerStream(plan)
        // Without the streams from before, an existing subtitle could be taken for the new one.
        val before = (source(plan) ?: throw IllegalStateException("the played version is unavailable")).mediaStreams.orEmpty()
        api.subtitleApi.downloadRemoteSubtitles(itemId = versionId(plan), subtitleId = subtitle.id)
        // The server saves the file and refreshes the item in the background.
        repeat(attempts) {
            delay(pollDelayMs)
            val after = source(plan) ?: return@repeat
            adoptRefreshedSource(plan, before, after, subtitle.language, ::subtitleUrl)?.let { return it }
        }
        throw SubtitleNotVisibleException()
    }

    /** The played version as the server lists it now. */
    private suspend fun source(plan: PlaybackPlan): MediaSourceInfo? =
        api.userLibraryApi.getItem(itemId = plan.item.id.toUUID(), userId = session.userId).content
            .mediaSources.orEmpty().firstOrNull { it.id == plan.mediaSourceId }

    /** The version's own item (alternate versions are items of their own), else the title. */
    private fun versionId(plan: PlaybackPlan) = plan.mediaSourceId.toUUIDOrNull() ?: plan.item.id.toUUID()

    /** The URL Jellyfin gives external subtitles in direct play, built with the typed endpoint. */
    private fun subtitleUrl(plan: PlaybackPlan, stream: MediaStream): String =
        api.subtitleApi.getSubtitleWithTicksUrl(
            routeItemId = plan.item.id.toUUID(),
            routeMediaSourceId = plan.mediaSourceId,
            routeIndex = stream.index,
            routeStartPositionTicks = 0,
            routeFormat = externalSubtitleFormat(stream.codec),
            // As in the server's own DeliveryUrl: no extra parameters.
            copyTimestamps = null,
            addVttTimeMap = null,
        )

    private fun requireServerStream(plan: PlaybackPlan) {
        val base = api.baseUrl?.trimEnd('/')
        if (base == null || !isServerStream(plan, base)) throw IllegalStateException("not a stream of this server")
    }
}

/** Administrators and accounts with subtitle management may download subtitles. */
fun mayManageSubtitles(user: UserDto): Boolean = user.policy?.let { it.isAdministrator || it.enableSubtitleManagement } == true

/** Whether [plan] streams from the server at [baseUrl]; false for downloads and local files. */
fun isServerStream(plan: PlaybackPlan, baseUrl: String): Boolean {
    val base = baseUrl.trimEnd('/')
    return (base.startsWith("http://") || base.startsWith("https://")) &&
        (plan.url == base || plan.url.startsWith("$base/"))
}

/** The format mpv gets an external text subtitle in; the server converts others to SRT. */
fun externalSubtitleFormat(codec: String?): String = when (val c = codec?.lowercase()) {
    "ass", "ssa", "srt", "vtt" -> c
    "webvtt" -> "vtt"
    else -> "srt"
}

/**
 * The plan after the server refreshed the played version: tracks from [after], indices moved
 * from [before] (the server's streams when the download started) to [after], and the new external
 * subtitle. null while [after] has no new external subtitle. Several new ones prefer [language].
 * Embedded streams keep their place in the file, so their mpv ids stay valid.
 */
fun adoptRefreshedSource(
    plan: PlaybackPlan,
    before: List<MediaStream>,
    after: MediaSourceInfo,
    language: String?,
    subtitleUrl: (PlaybackPlan, MediaStream) -> String,
): DownloadedSubtitle? {
    val now = after.mediaStreams.orEmpty()
    val (indexMap, addedIndex) = matchSubtitleUpdate(before, now, language)
    if (addedIndex == null) return null
    val (audio, mapped) = mapTracks(after, plan.playMethod, "")
    val subs = mapped.map { t ->
        val stream = now.first { it.index == t.index && it.type == MediaStreamType.SUBTITLE }
        if (stream.isExternal) t.copy(externalUrl = subtitleUrl(plan, stream)) else t.copy(externalUrl = null)
    }
    val updated = plan.copy(
        audioTracks = audio,
        subtitleTracks = subs,
        audioIndex = plan.audioIndex?.let { indexMap[it] },
        subtitleIndex = plan.subtitleIndex?.let { indexMap[it] },
    )
    return DownloadedSubtitle(updated, subs.first { it.index == addedIndex }, indexMap)
}
