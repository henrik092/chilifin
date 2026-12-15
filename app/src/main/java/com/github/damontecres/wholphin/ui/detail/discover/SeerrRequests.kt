package com.github.damontecres.wholphin.ui.detail.discover

import com.github.damontecres.wholphin.api.seerr.model.MediaInfo
import com.github.damontecres.wholphin.api.seerr.model.MediaRequest
import com.github.damontecres.wholphin.api.seerr.model.RequestPostRequest
import com.github.damontecres.wholphin.api.seerr.model.RequestRequestIdPutRequest
import com.github.damontecres.wholphin.api.seerr.model.TvDetails
import com.github.damontecres.wholphin.data.model.RequestStatus
import com.github.damontecres.wholphin.data.model.SeerrPermission
import com.github.damontecres.wholphin.data.model.hasPermission
import com.github.damontecres.wholphin.services.SeerrRequestOwner
import com.github.damontecres.wholphin.services.SeerrRequestSession
import com.github.damontecres.wholphin.services.SeerrServerRepository
import com.github.damontecres.wholphin.services.SeerrUserConfig
import com.github.damontecres.wholphin.services.canRequest

/** A title and the login that supplied its requests. Never keep a mutable "current client" in UI state. */
data class SeerrRequestPage(
    val owner: SeerrRequestOwner,
    val mediaId: Int,
    val isSeries: Boolean,
    val requests: List<MediaRequest>,
    val seasons: List<RequestSeason> = emptyList(),
    val seasons4k: List<RequestSeason> = emptyList(),
    /** Server setting the season lists were built with; season 0 is hidden without it. */
    val showSpecials: Boolean = false,
) {
    internal constructor(owner: SeerrRequestOwner, tv: TvDetails, showSpecials: Boolean) : this(
        owner,
        tv.id ?: throw StaleRequest(),
        true,
        tv.mediaInfo?.requests.orEmpty(),
        requestSeasons(tv, false, owner.userId, showSpecials),
        requestSeasons(tv, true, owner.userId, showSpecials),
        showSpecials,
    )

    fun seasonsFor(is4k: Boolean) = if (is4k) seasons4k else seasons
}

/** The phone only offers personal cancellations. TV managers explicitly pick a request to remove. */
internal fun cancellableRequests(
    user: SeerrUserConfig?,
    requests: List<MediaRequest>?,
    manage: Boolean = false,
): List<MediaRequest> {
    if (user == null || user.id <= 0 || requests.isNullOrEmpty()) return emptyList()
    // DELETE depends on ownership and pending status, even with only a title-specific request right.
    val manager = manage && user.hasPermission(SeerrPermission.MANAGE_REQUESTS)
    fun mine(request: MediaRequest) = request.requestedBy?.id == user.id && request.status == RequestStatus.PENDING.status
    return requests.filter { it.id > 0 && (manager || mine(it)) }.sortedByDescending(::mine)
}

/** Server, profile and folder all stay unset when Seerr should choose the defaults. */
internal data class RequestOverrides(
    val serverId: Int?,
    val profileId: Int?,
    val folder: String?,
) {
    val specified get() = serverId != null || profileId != null || folder != null

    /** A season edit must not move existing downloads to the defaults or another server. */
    fun keepDestination(request: MediaRequest): RequestOverrides {
        if (serverId != null && request.serverId != null && serverId != request.serverId) throw StaleRequest()
        return RequestOverrides(serverId ?: request.serverId, profileId ?: request.profileId, folder ?: request.rootFolder)
    }
}

internal fun SeerrRequestData.overrides(
    is4k: Boolean,
    profileId: Int?,
    folder: String?,
): RequestOverrides {
    val server =
        when {
            profileId == null && folder == null -> null
            is4k -> server4kId
            else -> serverId
        }
    return RequestOverrides(server, profileId, folder)
}

internal class StaleRequest : Exception()

/** Read and validate a title through the same login for display and for edits. */
internal suspend fun SeerrRequestSession.movie(id: Int) =
    client.moviesApi.movieMovieIdGet(id).also { validateTitle(id, it.id, it.mediaInfo, "movie") }

internal suspend fun SeerrRequestSession.series(id: Int) =
    client.tvApi.tvTvIdGet(id).also { validateTitle(id, it.id, it.mediaInfo, "tv") }

// Read the current setting when the title has specials. Reloading after a changed
// setting must refresh the form even if the user has not signed in again.
internal suspend fun SeerrRequestSession.seriesPage(tv: TvDetails): SeerrRequestPage {
    val showSpecials = tv.seasons.orEmpty().any { it.seasonNumber == 0 } &&
        client.settingsApi.settingsPublicGet().enableSpecialEpisodes == true
    return SeerrRequestPage(owner, tv, showSpecials)
}

private fun validateTitle(id: Int, returned: Int?, media: MediaInfo?, type: String) {
    if (id <= 0 || returned != id || (media?.tmdbId != null && media.tmdbId != id)) throw StaleRequest()
    for (request in media?.requests.orEmpty()) {
        val tmdb = request.media?.tmdbId
        if ((tmdb != null && tmdb != id) || (request.type != null && request.type != type)) throw StaleRequest()
    }
}

private suspend fun SeerrRequestSession.reload(page: SeerrRequestPage): List<MediaRequest> {
    val media = if (page.isSeries) series(page.mediaId).mediaInfo else movie(page.mediaId).mediaInfo
    return media?.requests.orEmpty()
}

/** Ignore response order and unrelated metadata, but never silently overwrite a changed request. */
private fun MediaRequest?.sameTarget(other: MediaRequest?): Boolean {
    if (this == null || other == null) return this == other
    return id == other.id && status == other.status && requestedBy?.id == other.requestedBy?.id &&
        (is4k == true) == (other.is4k == true) &&
        serverId == other.serverId && profileId == other.profileId && rootFolder == other.rootFolder &&
        seasons.orEmpty().map { it.seasonNumber to it.status }.toSet() ==
        other.seasons.orEmpty().map { it.seasonNumber to it.status }.toSet()
}

/** Re-read privileges immediately before a write. A login restored during the checks needs a fresh attempt. */
private suspend fun SeerrServerRepository.confirmUser(session: SeerrRequestSession): SeerrUserConfig {
    val user = session.client.usersApi.authMeGet()
    if (user.id != session.owner.userId || requestSession(session.owner)?.client !== session.client) throw StaleRequest()
    return user
}

internal suspend fun SeerrServerRepository.cancelRequest(
    page: SeerrRequestPage,
    selected: MediaRequest,
    manage: Boolean = false,
) {
    val session = requestSession(page.owner) ?: throw StaleRequest()
    val current = session.reload(page)
    val user = confirmUser(session)
    for (requests in listOf(page.requests, current)) {
        val target = requests.singleOrNull { it.id == selected.id }
        if (!selected.sameTarget(target) || target !in cancellableRequests(user, requests, manage)) throw StaleRequest()
    }
    session.client.requestApi.requestRequestIdDelete(selected.id.toString())
}

private fun MediaRequest.pendingFor(userId: Int, uhd: Boolean) =
    status == RequestStatus.PENDING.status && requestedBy?.id == userId && (is4k == true) == uhd

internal fun SeerrRequestPage.editing(is4k: Boolean): MediaRequest? =
    requests.singleOrNull { isSeries && it.pendingFor(owner.userId, is4k) }

private fun List<MediaRequest>.pending(userId: Int, is4k: Boolean): MediaRequest? {
    val matches = filter { it.pendingFor(userId, is4k) }
    if (matches.isEmpty()) return null
    val target = matches.singleOrNull() ?: throw StaleRequest()
    if (target.id <= 0 || count { it.id == target.id } != 1) throw StaleRequest()
    return target
}

internal suspend fun SeerrServerRepository.submitRequest(
    page: SeerrRequestPage,
    is4k: Boolean,
    seasons: List<Int>,
    choices: RequestOverrides,
) {
    val session = requestSession(page.owner) ?: throw StaleRequest()
    val pending = if (page.isSeries) page.requests.pending(page.owner.userId, is4k) else null
    var sent = seasons
    if (page.isSeries) {
        val tv = session.series(page.mediaId)
        val current = tv.mediaInfo?.requests.orEmpty().pending(page.owner.userId, is4k)
        if (!pending.sameTarget(current) || seasons.isEmpty()) throw StaleRequest()
        // PUT replaces the whole list. Only a season editable both times could be deliberately removed.
        val shown = selectableSeasons(page.seasonsFor(is4k))
        // A hidden special still needs the same ownership and conflict checks. Seerr drops
        // seasons also held by another active request, even if the PUT includes them.
        val editable = selectableSeasons(requestSeasons(tv, is4k, page.owner.userId, showSpecials = true))
        val existing = current?.seasons.orEmpty()
        if (!shown.containsAll(seasons) || !editable.containsAll(seasons) ||
            existing.any {
                val number = it.seasonNumber
                number !in editable || (number !in shown && !hiddenSeason(number, page.showSpecials))
            }
        ) {
            throw StaleRequest()
        }
        if (!page.showSpecials && existing.any { it.seasonNumber == 0 }) sent = seasons + 0
    }
    val checkSpecials = page.showSpecials && (0 in seasons || pending?.seasons.orEmpty().any { it.seasonNumber == 0 })
    val settings = if (is4k || checkSpecials) session.client.settingsApi.settingsPublicGet() else null
    if (checkSpecials && settings?.enableSpecialEpisodes != true) throw StaleRequest()
    val user = confirmUser(session)
    val advanced = user.hasPermission(SeerrPermission.REQUEST_ADVANCED)
    if (!user.canRequest(page.isSeries, is4k, settings) || (choices.specified && !advanced)) throw StaleRequest()

    val api = session.client.requestApi
    if (pending != null) {
        val destination = if (advanced) choices.keepDestination(pending) else choices
        val updated = api.requestRequestIdPut(
            requestId = pending.id.toString(),
            requestRequestIdPutRequest =
                RequestRequestIdPutRequest(
                    is4k = is4k,
                    mediaType = RequestRequestIdPutRequest.MediaType.TV,
                    seasons = sent,
                    serverId = destination.serverId,
                    profileId = destination.profileId,
                    rootFolder = destination.folder,
                ),
        )
        // Seerr can accept only part of the selection if another request won the race.
        if (updated.seasons?.map { it.seasonNumber }?.toSet() != sent.toSet()) throw StaleRequest()
    } else {
        api.requestPost(
            RequestPostRequest(
                is4k = is4k,
                mediaId = page.mediaId,
                mediaType = if (page.isSeries) RequestPostRequest.MediaType.TV else RequestPostRequest.MediaType.MOVIE,
                seasons = seasons.takeIf { page.isSeries },
                serverId = choices.serverId,
                profileId = choices.profileId,
                rootFolder = choices.folder,
                tags = emptyList(),
            ),
        )
    }
}
