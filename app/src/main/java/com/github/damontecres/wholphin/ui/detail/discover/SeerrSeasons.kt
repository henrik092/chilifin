package com.github.damontecres.wholphin.ui.detail.discover

import com.github.damontecres.wholphin.api.seerr.model.TvDetails
import com.github.damontecres.wholphin.data.model.RequestStatus
import com.github.damontecres.wholphin.data.model.SeerrAvailability

/** Shared TV and phone rules, based on Wholphin v1.1.2's DiscoverSeriesViewModel. */
internal fun requestSeasons(
    tv: TvDetails,
    is4k: Boolean,
    userId: Int?,
): List<RequestSeason> {
    val media = tv.mediaInfo
    val known = media?.seasons.orEmpty().associateBy { it.seasonNumber }
    val requests =
        media?.requests.orEmpty()
            .filter { (it.is4k == true) == is4k }
            .flatMap { request -> request.seasons.orEmpty().map { it to request } }
            .groupBy { (season, _) -> season.seasonNumber }

    return tv.seasons.orEmpty().mapNotNull { season ->
        val number = season.seasonNumber ?: return@mapNotNull null
        val entries = requests[number].orEmpty()
        // The editable selection belongs to the active request. Older declined requests for the
        // same season must neither hide it nor make another user's pending season editable.
        val pending = entries.filter { (_, request) -> request.status == RequestStatus.PENDING.status }
        val status =
            if (pending.isNotEmpty()) RequestStatus.PENDING
            else entries.maxOfOrNull { (s, request) -> RequestStatus.from(s.status ?: request.status) } ?: RequestStatus.UNKNOWN
        val availability =
            when (status) {
                RequestStatus.PENDING -> SeerrAvailability.PENDING
                RequestStatus.APPROVED -> SeerrAvailability.PROCESSING
                RequestStatus.DECLINED, RequestStatus.FAILURE -> SeerrAvailability.UNKNOWN
                RequestStatus.UNKNOWN, RequestStatus.COMPLETED -> {
                    val tracked = known[number]
                    maxOf(
                        SeerrAvailability.from(if (is4k) season.status4k else season.status) ?: SeerrAvailability.UNKNOWN,
                        SeerrAvailability.from(if (is4k) tracked?.status4k else tracked?.status) ?: SeerrAvailability.UNKNOWN,
                    )
                }
            }
        val editable =
            if (entries.isEmpty()) {
                availability != SeerrAvailability.AVAILABLE &&
                    availability != SeerrAvailability.PARTIALLY_AVAILABLE &&
                    availability != SeerrAvailability.PROCESSING &&
                    availability != SeerrAvailability.BLOCKLISTED
            } else {
                val active = pending.ifEmpty { entries }
                active.any { (_, request) ->
                    userId != null && request.requestedBy?.id == userId &&
                        (request.status == RequestStatus.PENDING.status || request.status == RequestStatus.DECLINED.status)
                }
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
