package app.chilifin.shared.offline

import kotlinx.serialization.Serializable

// Data of the PC app's offline downloads. Rules and reasons: docs/decisions.md,
// "PC offline downloads". Everything here is written to the account's own index file; it never
// contains a token, a server URL or a path outside the account's folder.

/** "Original" is the file as on the server, "smaller" a server conversion (H.264/AAC in MPEG-TS). */
@Serializable
enum class OfflineVariant { ORIGINAL, SMALLER }

/**
 * QUEUED waits for the worker (also after an interruption or a network error), RUNNING is being
 * loaded, PAUSED was paused by the user, FAILED needs "Try again", DONE can be played.
 */
@Serializable
enum class OfflineState { QUEUED, RUNNING, PAUSED, FAILED, DONE }

/** Why a download failed; the UI shows a text for each. */
@Serializable
enum class OfflineError {
    /** Connection lost too often. */
    NETWORK,

    /** The server or the user's policy does not allow downloading this item. */
    NOT_ALLOWED,

    /** The account was signed out on the server (HTTP 401). */
    SIGNED_OUT,

    /** The item no longer exists on the server. */
    NOT_FOUND,

    /** Any other HTTP status. */
    SERVER,

    /** Less than [OfflineRules.MIN_FREE_BYTES] free. */
    NO_SPACE,

    /** The conversion ended before the end of the title. */
    INCOMPLETE,

    /** The server sent the download to another address or the address did not match the server. */
    UNSAFE_ADDRESS,

    /** A local file could not be written. */
    STORAGE,
}

/** Item kinds a download can have. */
@Serializable
enum class OfflineKind { MOVIE, EPISODE, VIDEO }

/** Audio, embedded or external subtitle stream of the downloaded source, as Jellyfin reported it. */
@Serializable
data class OfflineStream(
    val index: Int,
    val audio: Boolean,
    val title: String? = null,
    val language: String? = null,
    val codec: String? = null,
    val channelLayout: String? = null,
    val isDefault: Boolean = false,
    val isForced: Boolean = false,
    /** Inside the video file; false for separate subtitle files. */
    val embedded: Boolean = true,
    /** Name of the downloaded subtitle file inside the entry's folder, null if none. */
    val file: String? = null,
    val isHearingImpaired: Boolean = false,
    val channels: Int? = null,
)

/** A marked part (intro, outro …) kept for offline playback. Times in seconds. */
@Serializable
data class OfflineSegment(val type: String, val start: Double, val end: Double)

/**
 * One download of one item for one account. [id] is a random local id and also the name of the
 * entry's folder, so a replaced or cancelled download never touches the files of another one.
 */
@Serializable
data class OfflineEntry(
    val id: String,
    val itemId: String,
    val kind: OfflineKind,
    val name: String,
    val variant: OfflineVariant,
    val seriesId: String? = null,
    val seriesName: String? = null,
    val seasonId: String? = null,
    val seasonName: String? = null,
    val indexNumber: Int? = null,
    val parentIndexNumber: Int? = null,
    val productionYear: Int? = null,
    val overview: String? = null,
    val runTimeTicks: Long? = null,
    val mediaSourceId: String? = null,
    /** Container of the source as the server reports it (only a whitelisted extension is used). */
    val container: String? = null,
    /** "Smaller": the one audio stream to convert; null = the server's default. */
    val audioIndex: Int? = null,
    /** "Smaller": the subtitle burnt into the picture; null = none. */
    val burnSubtitleIndex: Int? = null,
    val streams: List<OfflineStream> = emptyList(),
    val segments: List<OfflineSegment> = emptyList(),
    val state: OfflineState = OfflineState.QUEUED,
    val error: OfflineError? = null,
    /** Network errors in a row; reset by success, "Try again" and resume. */
    val attempts: Int = 0,
    /** Earliest time of the next attempt after a network error (ms since epoch); 0 = now. */
    val retryAt: Long = 0,
    /** Expected size before the download (source size or estimate), 0 = unknown. */
    val expectedBytes: Long = 0,
    val loadedBytes: Long = 0,
    /** Total size the server announced, null = unknown. */
    val totalBytes: Long? = null,
    /** ETag or Last-Modified of the original file, sent as If-Range when resuming. */
    val validator: String? = null,
    /** Final name, recorded just before the atomic rename. Only DONE entries can play. */
    val file: String? = null,
    /** Name of the cover image inside the folder, if one was saved. */
    val image: String? = null,
    /** Creation time (ms) and position in a season run: together the queue order. */
    val createdAt: Long = 0,
    val order: Int = 0,
    /** Jellyfin's choices for this version at download time, separate from conversion settings. */
    val defaultAudioIndex: Int? = null,
    val defaultSubtitleIndex: Int? = null,
) {
    val isActive: Boolean get() = state == OfflineState.QUEUED || state == OfflineState.RUNNING
    val isDone: Boolean get() = state == OfflineState.DONE && file != null
}

/** The index of one account's downloads (one file per account). */
@Serializable
data class OfflineIndex(
    val version: Int = 1,
    /** Account key "serverId:userId" the folder belongs to; checked on every load. */
    val account: String,
    val entries: List<OfflineEntry> = emptyList(),
)

/** One unsent or remembered playback state of an item. */
@Serializable
data class ProgressPoint(
    val itemId: String,
    val positionTicks: Long,
    val played: Boolean,
    /** When the state changed (ms since epoch, locally or taken over from the server); 0 = never. */
    val at: Long,
    /** true while the local change has not reached the server. */
    val pending: Boolean,
    /** Monotonic time of the change, to date it on the server's clock while the app runs. */
    val mono: MonoStamp? = null,
    /** No checkpoint was available when offline playback began. Preserve a farther server position. */
    val startedWithoutCheckpoint: Boolean = false,
    /** Last server value seen before this chain of offline changes. */
    val base: OfflineBaseline? = null,
    /** Last report sent without a reply, including one superseded during the request. */
    val sent: OfflineBaseline? = null,
)

/** Distinguishes an intentional local rewind from progress made on an unseen second device. */
@Serializable
data class OfflineBaseline(val positionTicks: Long, val played: Boolean, val at: Long)

/** A monotonic time stamp; only comparable within the same process ([run]). */
@Serializable
data class MonoStamp(val run: String, val elapsedMs: Long)

@Serializable
data class ProgressFile(
    val version: Int = 1,
    val account: String,
    val points: List<ProgressPoint> = emptyList(),
)
