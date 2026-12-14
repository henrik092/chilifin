package app.chilifin.shared.offline

import app.chilifin.player.MediaVersions
import app.chilifin.player.TrackPolicy
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStreamType

/** What the signed-in user may do, from the server's user policy. */
data class OfflinePermissions(
    /** "Allow media downloading" (EnableContentDownloading). */
    val download: Boolean,
    /** "Allow video playback that requires transcoding" – needed for "smaller". */
    val transcode: Boolean,
)

/** The data of the download dialog for one movie or episode. */
data class OfflineOffer(
    /** The entry that would be created (without the user's choice yet). */
    val template: OfflineEntry,
    val originalAllowed: Boolean,
    val smallerAllowed: Boolean,
    val originalBytes: Long?,
    val smallerBytes: Long?,
    /** Audio streams the "smaller" conversion can use (one is chosen). */
    val audio: List<OfflineStream>,
    /** Subtitles that can be burnt into the "smaller" picture. */
    val subtitles: List<OfflineStream>,
    val defaultAudioIndex: Int?,
    /** The download that already exists for this item, if any. */
    val existing: OfflineEntry?,
    val freeBytes: Long,
    /** What queued downloads still need. */
    val outstandingBytes: Long,
) {
    val anyAllowed: Boolean get() = originalAllowed || smallerAllowed

    /** A new download may be started (none, or only a failed one exists). */
    val canStart: Boolean get() = anyAllowed && OfflineRules.mayReplace(existing)

    fun enoughSpaceFor(variant: OfflineVariant): Boolean =
        OfflineRules.enoughSpace(freeBytes, outstandingBytes + ((if (variant == OfflineVariant.ORIGINAL) originalBytes else smallerBytes) ?: 0))

    /** Offer "smaller" with its estimate only where it saves something (decisions.md 2026-12-12). */
    val smallerSaves: Boolean get() = OfflineRules.smallerSaves(originalBytes, smallerBytes)
}

/** The user's choice in the item dialog. [burnSubtitleIndex] null = no burnt-in subtitles. */
data class OfflineChoice(
    val variant: OfflineVariant,
    val audioIndex: Int? = null,
    val burnSubtitleIndex: Int? = null,
)

/** The data of the season dialog: only episodes that are not downloaded or queued yet. */
data class SeasonOffer(
    val seriesId: String,
    val seasonId: String,
    val missing: List<OfflineEntry>,
    /** Episodes of the season that are already downloaded, queued or paused. */
    val present: Int,
    val originalAllowed: Boolean,
    val smallerAllowed: Boolean,
    val originalBytes: Long,
    val smallerBytes: Long,
    /** Audio languages (ISO codes as Jellyfin reports them) that all episodes could use. */
    val audioLanguages: List<String>,
    val subtitleLanguages: List<String>,
    val freeBytes: Long,
    val outstandingBytes: Long,
    /** Size of each missing episode (item id in lower case → bytes, 0 = unknown). */
    val originalSizes: Map<String, Long> = emptyMap(),
    val smallerSizes: Map<String, Long> = emptyMap(),
) {
    val smallerSaves: Boolean
        get() = OfflineRules.smallerSaves(originalBytes.takeIf { it > 0 }, smallerBytes.takeIf { it > 0 })

    fun enoughSpaceFor(variant: OfflineVariant): Boolean =
        OfflineRules.enoughSpace(freeBytes, outstandingBytes + if (variant == OfflineVariant.ORIGINAL) originalBytes else smallerBytes)

    /** Expected size of episode [itemId] in [variant]; null if unknown. */
    fun expectedBytes(itemId: String, variant: OfflineVariant): Long? =
        (if (variant == OfflineVariant.ORIGINAL) originalSizes else smallerSizes)[itemId.lowercase()]?.takeIf { it > 0 }
}

/**
 * Season choice by language, resolved per episode. [audioLanguage] null = each episode's default;
 * [burnSubtitleLanguage] null = no burnt-in subtitles ("smaller" only).
 */
data class SeasonChoice(
    val variant: OfflineVariant,
    val audioLanguage: String? = null,
    val burnSubtitleLanguage: String? = null,
)

/** Builds dialog data and entries from SDK items. Pure; tested without a server. */
object OfflineOffers {
    /** Movies, episodes and videos with a media source can be downloaded. */
    fun kindOf(item: BaseItemDto): OfflineKind? = when (item.type) {
        BaseItemKind.MOVIE -> OfflineKind.MOVIE
        BaseItemKind.EPISODE -> OfflineKind.EPISODE
        BaseItemKind.VIDEO, BaseItemKind.MUSIC_VIDEO -> OfflineKind.VIDEO
        else -> null
    }

    /** The template entry for [item], or null if it cannot be downloaded at all. */
    fun template(item: BaseItemDto, source: MediaSourceInfo?, now: Long, order: Int = 0): OfflineEntry? {
        val kind = kindOf(item) ?: return null
        if (item.locationType == LocationType.VIRTUAL || source == null) return null
        val itemId = item.id.toString()
        val sourceId = source.id?.takeIf { OfflinePaths.isUuid(it) }
        val multiple = item.mediaSources.orEmpty().size > 1
        if (multiple && sourceId == null) return null
        return OfflineEntry(
            id = "",
            itemId = itemId,
            kind = kind,
            name = MediaVersions.title(item.name.orEmpty(), MediaVersions.label(source.name, multiple)),
            variant = OfflineVariant.ORIGINAL,
            seriesId = item.seriesId?.toString(),
            seriesName = item.seriesName,
            seasonId = item.seasonId?.toString(),
            seasonName = item.seasonName,
            indexNumber = item.indexNumber,
            parentIndexNumber = item.parentIndexNumber,
            productionYear = item.productionYear,
            overview = item.overview?.take(4_000),
            runTimeTicks = source.runTimeTicks ?: item.runTimeTicks,
            mediaSourceId = sourceId,
            container = source.container?.take(64),
            streams = streamsOf(source),
            defaultAudioIndex = source.defaultAudioStreamIndex,
            defaultSubtitleIndex = source.defaultSubtitleStreamIndex,
            createdAt = now,
            order = order,
        )
    }

    fun streamsOf(source: MediaSourceInfo): List<OfflineStream> = source.mediaStreams.orEmpty()
        .filter { it.type == MediaStreamType.AUDIO || it.type == MediaStreamType.SUBTITLE }
        .sortedBy { it.index }
        .map {
            OfflineStream(
                index = it.index,
                audio = it.type == MediaStreamType.AUDIO,
                title = it.title?.trim()?.takeIf { t -> t.isNotEmpty() }?.take(200),
                language = it.language?.take(16),
                codec = it.codec?.take(32),
                channelLayout = it.channelLayout?.take(32),
                isDefault = it.isDefault,
                isForced = it.isForced,
                isHearingImpaired = it.isHearingImpaired,
                channels = it.channels,
                embedded = !it.isExternal,
            )
        }

    fun originalBytes(source: MediaSourceInfo?): Long? = source?.size?.takeIf { it > 0 }

    fun smallerBytes(item: BaseItemDto, source: MediaSourceInfo?): Long? =
        OfflineRules.smallerBytes(source?.runTimeTicks ?: item.runTimeTicks, source?.bitrate?.toLong())

    fun originalAllowed(item: BaseItemDto, permissions: OfflinePermissions): Boolean =
        permissions.download && item.canDownload == true

    fun smallerAllowed(permissions: OfflinePermissions): Boolean = permissions.download && permissions.transcode

    /** A selected version that disappeared must not silently turn into another cut. */
    fun sourceOf(item: BaseItemDto, preferredId: String? = null): MediaSourceInfo? =
        if (preferredId == null) item.mediaSources?.firstOrNull()
        else item.mediaSources?.firstOrNull { MediaVersions.same(it.id, preferredId) }

    /**
     * Audio stream for a season choice: the default stream in [language], else the first one in
     * it, else the episode's default (null).
     */
    fun audioFor(entry: OfflineEntry, language: String?): Int? {
        if (language == null) return null
        val matching = entry.streams.filter { it.audio && TrackPolicy.sameLanguage(it.language, language) }
        return (matching.firstOrNull { it.isDefault } ?: matching.firstOrNull())?.index
    }

    /** Subtitle to burn in for a season choice: a full (not forced) one in [language] first. */
    fun subtitleFor(entry: OfflineEntry, language: String?): Int? {
        if (language == null) return null
        val matching = entry.streams.filter { !it.audio && TrackPolicy.sameLanguage(it.language, language) }
        return (matching.firstOrNull { !it.isForced } ?: matching.firstOrNull())?.index
    }

    /** Languages that occur in at least one of [entries], in first-seen order. */
    fun languages(entries: List<OfflineEntry>, audio: Boolean): List<String> = entries
        .flatMap { e -> e.streams.filter { it.audio == audio }.mapNotNull { it.language?.lowercase()?.takeIf { l -> l.isNotBlank() && l != "und" } } }
        .distinct()

    /** The entry to save for [template] with the user's [choice]. */
    fun entryFor(template: OfflineEntry, choice: OfflineChoice, id: String, expectedBytes: Long?): OfflineEntry {
        val smaller = choice.variant == OfflineVariant.SMALLER
        val audio = choice.audioIndex?.takeIf { i -> template.streams.any { it.audio && it.index == i } }
        val burn = choice.burnSubtitleIndex?.takeIf { i -> template.streams.any { !it.audio && it.index == i } }
        return template.copy(
            id = id,
            variant = choice.variant,
            audioIndex = if (smaller) audio else null,
            burnSubtitleIndex = if (smaller) burn else null,
            expectedBytes = expectedBytes ?: 0,
            state = OfflineState.QUEUED,
        )
    }
}
