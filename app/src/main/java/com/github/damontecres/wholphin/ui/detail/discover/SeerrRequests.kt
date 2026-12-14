package com.github.damontecres.wholphin.ui.detail.discover

import com.github.damontecres.wholphin.api.seerr.model.MediaInfo
import com.github.damontecres.wholphin.api.seerr.model.MediaRequest
import com.github.damontecres.wholphin.api.seerr.model.RequestPostRequest
import com.github.damontecres.wholphin.api.seerr.model.RequestRequestIdPutRequest
import com.github.damontecres.wholphin.data.model.RequestStatus
import com.github.damontecres.wholphin.data.model.SeerrPermission
import com.github.damontecres.wholphin.data.model.hasPermission
import com.github.damontecres.wholphin.services.SeerrRequestOwner
import com.github.damontecres.wholphin.services.SeerrRequestSession
import com.github.damontecres.wholphin.services.SeerrServerRepository
import com.github.damontecres.wholphin.services.SeerrUserConfig

/** A title and the login that supplied its requests. Never keep a mutable "current client" in UI state. */
data class SeerrRequestPage(
    val owner: SeerrRequestOwner,
    val mediaId: Int,
    val isSeries: Boolean,
    val requests: List<MediaRequest>,
)

/** The phone only offers personal cancellations. TV managers explicitly pick a request to remove. */
internal fun cancellableRequests(
    user: SeerrUserConfig?,
    requests: List<MediaRequest>?,
    manage: Boolean = false,
): List<MediaRequest> {
    if (user == null || requests.isNullOrEmpty()) return emptyList()
    val manager = user.hasPermission(SeerrPermission.MANAGE_REQUESTS)
    if (!manager && !user.hasPermission(SeerrPermission.REQUEST)) return emptyList()
    return requests.filter {
        it.id > 0 && (it.requestedBy?.id ?: 0) > 0 &&
            ((it.requestedBy?.id == user.id && it.status == RequestStatus.PENDING.status) || (manage && manager))
    }.sortedByDescending { it.requestedBy?.id == user.id && it.status == RequestStatus.PENDING.status }
}

/** Server, profile and folder all stay unset when Seerr should choose the defaults. */
internal data class RequestOverrides(
    val serverId: Int?,
    val profileId: Int?,
    val folder: String?,
)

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
        seasons.orEmpty().map { it.seasonNumber to it.status }.toSet() ==
        other.seasons.orEmpty().map { it.seasonNumber to it.status }.toSet()
}

internal suspend fun SeerrServerRepository.cancelRequest(
    page: SeerrRequestPage,
    selected: MediaRequest,
    manage: Boolean = false,
) {
    val session = requestSession(page.owner) ?: throw StaleRequest()
    val current = session.reload(page)
    val login = requestSession(page.owner) ?: throw StaleRequest()
    for (requests in listOf(page.requests, current)) {
        val target = requests.singleOrNull { it.id == selected.id }
        if (!selected.sameTarget(target) || target !in cancellableRequests(login.user, requests, manage)) throw StaleRequest()
    }
    login.client.requestApi.requestRequestIdDelete(selected.id.toString())
}

private fun List<MediaRequest>.pending(
    userId: Int,
    is4k: Boolean,
): MediaRequest? {
    val matches = filter {
        it.status == RequestStatus.PENDING.status && it.requestedBy?.id == userId && (it.is4k == true) == is4k
    }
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
    val pending = if (page.isSeries) page.requests.pending(page.owner.userId, is4k) else null
    if (page.isSeries) {
        val session = requestSession(page.owner) ?: throw StaleRequest()
        val current = session.reload(page).pending(page.owner.userId, is4k)
        if (seasons.isEmpty() || !pending.sameTarget(current)) throw StaleRequest()
    }
    val login = requestSession(page.owner) ?: throw StaleRequest()
    val api = login.client.requestApi
    if (pending != null) {
        api.requestRequestIdPut(
            requestId = pending.id.toString(),
            requestRequestIdPutRequest =
                RequestRequestIdPutRequest(
                    is4k = is4k,
                    mediaType = RequestRequestIdPutRequest.MediaType.TV,
                    seasons = seasons,
                    serverId = choices.serverId,
                    profileId = choices.profileId,
                    rootFolder = choices.folder,
                ),
        )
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
