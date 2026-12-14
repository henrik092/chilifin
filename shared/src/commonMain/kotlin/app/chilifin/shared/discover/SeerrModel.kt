package app.chilifin.shared.discover

// ChiliFin: Seerr display data and request rules shared by the clients. The status codes and the
// permission flags follow Wholphin's DiscoverItem.kt and SeerrPermission.kt (GPL-2.0), the button
// and season rules ChiliFin's phone logic (HandySeerrLogik.kt), without Android types.

/** A Seerr title type that can be requested. People and collections are left out. */
enum class SeerrMediaType(val apiName: String) {
    MOVIE("movie"),
    TV("tv"),
    ;

    companion object {
        fun from(value: String?): SeerrMediaType? = entries.firstOrNull { it.apiName == value }
    }
}

/** How available a title is in Jellyfin, as Seerr reports it (`MediaStatus`). */
enum class SeerrAvailability(val code: Int) {
    UNKNOWN(1),
    PENDING(2),
    PROCESSING(3),
    PARTIALLY_AVAILABLE(4),
    AVAILABLE(5),
    BLOCKLISTED(6),
    DELETED(7),
    ;

    companion object {
        fun from(code: Int?): SeerrAvailability = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

/** State of a request (`MediaRequestStatus`). */
enum class SeerrRequestStatus(val code: Int) {
    UNKNOWN(0),
    PENDING(1),
    APPROVED(2),
    DECLINED(3),
    FAILED(4),
    COMPLETED(5),
    ;

    companion object {
        fun from(code: Int?): SeerrRequestStatus = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

/** Seerr permission flags (seerr `server/lib/permissions.ts`); a flag also counts through its parents. */
enum class SeerrPermission(private val flag: Int, vararg val parents: SeerrPermission) {
    ADMIN(2),
    MANAGE_REQUESTS(16),
    REQUEST(32),
    REQUEST_4K(1024),
    REQUEST_4K_MOVIE(2048, REQUEST_4K),
    REQUEST_4K_TV(4096, REQUEST_4K),
    REQUEST_MOVIE(262144, REQUEST),
    REQUEST_TV(524288, REQUEST),
    ;

    internal fun setIn(permissions: Int): Boolean = flag and permissions == flag
}

/** The signed-in Seerr user. [permissions] is Seerr's bit field. */
data class SeerrUser(val id: Int, val displayName: String, val permissions: Int) {
    fun has(permission: SeerrPermission): Boolean =
        permission.setIn(permissions) ||
            permission.parents.any { has(it) } ||
            SeerrPermission.ADMIN.setIn(permissions)

    // Seerr's own request check: REQUEST_MOVIE (or its parent REQUEST) for normal, REQUEST_4K_MOVIE for 4K.
    fun mayRequest(type: SeerrMediaType, is4k: Boolean): Boolean = when (type) {
        SeerrMediaType.MOVIE -> has(if (is4k) SeerrPermission.REQUEST_4K_MOVIE else SeerrPermission.REQUEST_MOVIE)
        SeerrMediaType.TV -> has(if (is4k) SeerrPermission.REQUEST_4K_TV else SeerrPermission.REQUEST_TV)
    }

    override fun toString() = "SeerrUser(id=$id)"
}

/** Public Seerr settings that change what the client offers. */
data class SeerrServerSettings(
    val movie4kEnabled: Boolean = false,
    val series4kEnabled: Boolean = false,
    /** Seerr serves TMDB images through its own `/imageproxy`. */
    val cacheImages: Boolean = false,
)

/** One title of a Seerr list or search. Image fields are TMDB paths ("/abc.jpg"), already checked. */
data class SeerrTitle(
    val id: Int,
    val type: SeerrMediaType,
    val title: String,
    val year: Int?,
    val overview: String?,
    val availability: SeerrAvailability,
    val posterPath: String?,
    val backdropPath: String?,
    /** The Jellyfin item Seerr matched, if any; must still be looked up in the signed-in account. */
    val jellyfinItemId: String?,
) {
    /** Stable key for lists: ids of movies and series can be the same number. */
    val key: String get() = type.apiName + ":" + id
}

/** Lists of the Discover page, in the order they are shown. */
enum class SeerrRow(internal val path: String) {
    TRENDING("discover/trending"),
    POPULAR_MOVIES("discover/movies"),
    POPULAR_TV("discover/tv"),
    UPCOMING_MOVIES("discover/movies/upcoming"),
    UPCOMING_TV("discover/tv/upcoming"),
}

/** A season of a series with its state for one quality (normal or 4K). */
data class SeerrSeason(
    val number: Int,
    val name: String?,
    val episodes: Int?,
    val availability: SeerrAvailability,
    /** Already in a request of this quality that is pending, approved or done. */
    val requested: Boolean,
) {
    /** Can be put into a new request. */
    val selectable: Boolean
        get() = !requested && availability in SELECTABLE

    private companion object {
        val SELECTABLE = setOf(SeerrAvailability.UNKNOWN, SeerrAvailability.DELETED)
    }
}

/** A request already on the title, reduced to what the detail page needs. */
data class SeerrExistingRequest(
    val status: SeerrRequestStatus,
    val is4k: Boolean,
    val requestedBy: Int?,
    val seasons: List<Int>,
)

/** Details of a title, loaded when the user opens it. */
data class SeerrDetails(
    val title: SeerrTitle,
    val tagline: String?,
    val genres: List<String>,
    val runtimeMinutes: Int?,
    val rating: Double?,
    val availability4k: SeerrAvailability,
    /** Seasons without the specials (season 0, which Seerr's own request dialog leaves out too). Empty for movies. */
    val seasons: List<SeerrSeasonInfo>,
    val requests: List<SeerrExistingRequest>,
    val jellyfinItemId4k: String?,
) {
    /**
     * Season states for [is4k]. Only pending and approved requests block a season; after a
     * completed request the availability decides (as the phone's `serienStaffeln`), declined and
     * failed requests do not count.
     */
    fun seasonStates(is4k: Boolean): List<SeerrSeason> = seasons.map { info ->
        val requested = requests.any { r -> r.is4k == is4k && info.number in r.seasons && r.status.isOpen }
        SeerrSeason(info.number, info.name, info.episodes, if (is4k) info.availability4k else info.availability, requested)
    }

    fun availability(is4k: Boolean): SeerrAvailability = if (is4k) availability4k else title.availability

    /** The Jellyfin item to open: the normal version first, as the library shows it. */
    val libraryItemId: String? get() = title.jellyfinItemId ?: jellyfinItemId4k
}

data class SeerrSeasonInfo(
    val number: Int,
    val name: String?,
    val episodes: Int?,
    val availability: SeerrAvailability,
    val availability4k: SeerrAvailability,
)

/** What the detail page offers for one quality. */
enum class SeerrRequestOffer {
    /** "Request" (movie) or "Request seasons" (series). */
    REQUEST,

    /** Already requested or being processed. */
    REQUESTED,

    /** Already (fully) available in this quality. */
    AVAILABLE,

    /** The user may not request this (permission or 4K off in Seerr). */
    NOT_ALLOWED,

    /** Blocklisted in Seerr. */
    BLOCKED,
}

/** Rules of the request button, the same for every client. */
object SeerrRequestRules {
    /** Whether [is4k] can be offered at all: 4K must be on in Seerr for the type. */
    fun fourKEnabled(settings: SeerrServerSettings, type: SeerrMediaType): Boolean = when (type) {
        SeerrMediaType.MOVIE -> settings.movie4kEnabled
        SeerrMediaType.TV -> settings.series4kEnabled
    }

    fun offer(details: SeerrDetails, user: SeerrUser, settings: SeerrServerSettings, is4k: Boolean): SeerrRequestOffer {
        val type = details.title.type
        if (is4k && !fourKEnabled(settings, type)) return SeerrRequestOffer.NOT_ALLOWED
        val availability = details.availability(is4k)
        if (availability == SeerrAvailability.BLOCKLISTED) return SeerrRequestOffer.BLOCKED
        if (availability == SeerrAvailability.AVAILABLE) return SeerrRequestOffer.AVAILABLE
        val allowed = user.mayRequest(type, is4k)
        return when (type) {
            SeerrMediaType.MOVIE -> when {
                availability == SeerrAvailability.PENDING || availability == SeerrAvailability.PROCESSING ||
                    details.requests.any { it.is4k == is4k && it.status.isOpen } -> SeerrRequestOffer.REQUESTED
                !allowed -> SeerrRequestOffer.NOT_ALLOWED
                else -> SeerrRequestOffer.REQUEST
            }
            SeerrMediaType.TV -> {
                val states = details.seasonStates(is4k)
                when {
                    // Seerr needs at least one season; without a season list nothing can be sent.
                    states.isEmpty() -> SeerrRequestOffer.NOT_ALLOWED
                    states.any { it.selectable } -> if (allowed) SeerrRequestOffer.REQUEST else SeerrRequestOffer.NOT_ALLOWED
                    states.all { it.availability == SeerrAvailability.AVAILABLE || it.availability == SeerrAvailability.PARTIALLY_AVAILABLE } ->
                        SeerrRequestOffer.AVAILABLE
                    else -> SeerrRequestOffer.REQUESTED
                }
            }
        }
    }

    /** Seasons the user picked that may go into a request; others are dropped. */
    fun requestableSeasons(details: SeerrDetails, is4k: Boolean, picked: Set<Int>): List<Int> =
        details.seasonStates(is4k).filter { it.selectable && it.number in picked }.map { it.number }.sorted()
}

/** A request that still runs: it blocks a second request for the same title, quality and seasons. */
internal val SeerrRequestStatus.isOpen: Boolean
    get() = this == SeerrRequestStatus.PENDING || this == SeerrRequestStatus.APPROVED
