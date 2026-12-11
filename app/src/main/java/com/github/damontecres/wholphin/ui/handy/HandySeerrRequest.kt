package com.github.damontecres.wholphin.ui.handy

import com.github.damontecres.wholphin.api.seerr.SeerrApiClient
import com.github.damontecres.wholphin.api.seerr.model.MediaRequest
import com.github.damontecres.wholphin.api.seerr.model.RequestPostRequest
import com.github.damontecres.wholphin.api.seerr.model.RequestRequestIdPutRequest
import com.github.damontecres.wholphin.data.model.RequestStatus

/** Phone equivalent of Wholphin's DiscoverMovieViewModel and DiscoverSeriesViewModel requests. */
internal suspend fun SeerrApiClient.sendPhoneRequest(
    mediaId: Int,
    isSeries: Boolean,
    is4k: Boolean,
    seasons: List<Int>,
    choices: SeerrUeberschreibung,
    userId: Int,
    existing: List<MediaRequest>,
) {
    // Only change an outstanding request for the same person, series and quality.
    val pending =
        existing.firstOrNull {
            isSeries && it.status == RequestStatus.PENDING.status && it.requestedBy?.id == userId &&
                (it.is4k ?: false) == is4k
        }
    if (pending != null) {
        requestApi.requestRequestIdPut(
            requestId = pending.id.toString(),
            requestRequestIdPutRequest =
                RequestRequestIdPutRequest(
                    is4k = is4k,
                    mediaType = RequestRequestIdPutRequest.MediaType.TV,
                    seasons = seasons,
                    serverId = choices.serverId,
                    profileId = choices.profilId,
                    rootFolder = choices.ordner,
                ),
        )
    } else {
        requestApi.requestPost(
            RequestPostRequest(
                is4k = is4k,
                mediaId = mediaId,
                mediaType = if (isSeries) RequestPostRequest.MediaType.TV else RequestPostRequest.MediaType.MOVIE,
                seasons = seasons.takeIf { isSeries },
                serverId = choices.serverId,
                profileId = choices.profilId,
                rootFolder = choices.ordner,
                tags = emptyList(),
            ),
        )
    }
}
