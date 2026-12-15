package com.github.damontecres.wholphin.ui.detail.discover

import com.github.damontecres.wholphin.api.seerr.model.TvDetails
import com.github.damontecres.wholphin.data.model.RequestStatus
import com.github.damontecres.wholphin.data.model.SeerrAvailability

/**
 * Season 0 (specials) stays hidden unless the Seerr server enables special episodes.
 * Rule from Wholphin 3a51d229 (#2335, DiscoverSeriesViewModel), shared by TV and phone here.
 */
internal fun hiddenSeason(
    seasonNumber: Int?,
    showSpecials: Boolean,
) = seasonNumber == 0 && !showSpecials

/** Shared TV and phone rules, based on Wholphin v1.1.2's DiscoverSeriesViewModel. */
internal fun requestSeasons(
    tv: TvDetails,
    is4k: Boolean,
    userId: Int?,
    showSpecials: Boolean,
): List<RequestSeason> {
    val media = tv.mediaInfo
    val known = media?.seasons.orEmpty().associateBy { it.seasonNumber }
    val requests =
        media?.requests.orEmpty()
            .filter { (it.is4k == true) == is4k && it.status != RequestStatus.DECLINED.status }
            .flatMap { request -> request.seasons.orEmpty().map { it to request } }
            .groupBy { (season, _) -> season.seasonNumber }

    // Duplicate numbers would collide as UI keys. Treat ambiguous seasons as unavailable.
    val counts = tv.seasons.orEmpty().groupingBy { it.seasonNumber }.eachCount()
    return tv.seasons.orEmpty().mapNotNull { season ->
        val number = season.seasonNumber ?: return@mapNotNull null
        if (counts[number] != 1 || hiddenSeason(number, showSpecials)) return@mapNotNull null
        // A re-request after deletion can coexist with the old, completed request.
        val history = requests[number].orEmpty()
        val entries = history.filterNot { (_, r) -> r.status == RequestStatus.COMPLETED.status }.ifEmpty { history }
        // A season can already be complete while its parent request is still approved.
        val status =
            when {
                entries.any { (s, _) -> s.status == RequestStatus.COMPLETED.status } -> RequestStatus.COMPLETED
                entries.any { (s, r) -> s.status == RequestStatus.APPROVED.status || r.status == RequestStatus.APPROVED.status } -> RequestStatus.APPROVED
                entries.any { (_, r) -> r.status == RequestStatus.PENDING.status } -> RequestStatus.PENDING
                else -> entries.maxOfOrNull { (_, r) -> RequestStatus.from(r.status) } ?: RequestStatus.UNKNOWN
            }
        val tracked = known[number]
        val availability =
            when (status) {
                RequestStatus.PENDING -> SeerrAvailability.PENDING
                RequestStatus.APPROVED -> SeerrAvailability.PROCESSING
                else ->
                    maxOf(
                        SeerrAvailability.from(if (is4k) season.status4k else season.status) ?: SeerrAvailability.UNKNOWN,
                        SeerrAvailability.from(if (is4k) tracked?.status4k else tracked?.status) ?: SeerrAvailability.UNKNOWN,
                    )
            }
        val editable =
            if (entries.isEmpty()) {
                availability == SeerrAvailability.UNKNOWN || availability == SeerrAvailability.DELETED
            } else {
                status == RequestStatus.PENDING && userId != null &&
                    entries.all { (_, r) -> r.status == RequestStatus.PENDING.status && r.requestedBy?.id == userId }
            }
        RequestSeason(season, status, availability, editable)
    }.sortedBy { it.season.seasonNumber }
}

internal fun seriesAvailability(
    tv: TvDetails,
    userId: Int?,
): SeerrAvailability {
    val overall = SeerrAvailability.from(tv.mediaInfo?.status)
    if (overall != null && overall != SeerrAvailability.UNKNOWN) return overall
    val own = tv.mediaInfo?.requests.orEmpty().filter { userId != null && it.requestedBy?.id == userId }
    return when {
        own.any { it.status == RequestStatus.PENDING.status } -> SeerrAvailability.PENDING
        own.any { it.status == RequestStatus.APPROVED.status } -> SeerrAvailability.PROCESSING
        else -> SeerrAvailability.UNKNOWN
    }
}

internal fun selectableSeasons(seasons: List<RequestSeason>): Set<Int> =
    seasons.filter { it.editable }.mapNotNull { it.season.seasonNumber }.toSet()

/** Locked seasons that still appear checked. */
internal fun existingSeasons(seasons: List<RequestSeason>): Set<Int> =
    seasons.filter {
        !it.editable && (
            it.status == RequestStatus.PENDING ||
                it.status == RequestStatus.APPROVED ||
                it.status == RequestStatus.COMPLETED ||
                it.availability == SeerrAvailability.PARTIALLY_AVAILABLE ||
                it.availability == SeerrAvailability.AVAILABLE
        )
    }.mapNotNull { it.season.seasonNumber }.toSet()

internal fun initialSeasons(seasons: List<RequestSeason>): Set<Int> =
    seasons.filter { it.editable && it.status == RequestStatus.PENDING }.mapNotNull { it.season.seasonNumber }.toSet()
