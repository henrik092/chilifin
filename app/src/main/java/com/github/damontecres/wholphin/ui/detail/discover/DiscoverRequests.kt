package com.github.damontecres.wholphin.ui.detail.discover

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.ui.chili.uiString
import com.github.damontecres.wholphin.api.seerr.model.MediaRequest
import com.github.damontecres.wholphin.data.model.RequestStatus
import com.github.damontecres.wholphin.data.model.SeerrItemType
import com.github.damontecres.wholphin.services.SeerrRequestSession
import com.github.damontecres.wholphin.services.SeerrServerRepository
import com.github.damontecres.wholphin.services.SeerrService
import com.github.damontecres.wholphin.services.SeerrUserConfig
import com.github.damontecres.wholphin.ui.components.BasicDialog
import com.github.damontecres.wholphin.ui.components.DialogItem
import com.github.damontecres.wholphin.ui.components.DialogPopup
import com.github.damontecres.wholphin.ui.components.LoadingPage
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.showToast
import com.github.damontecres.wholphin.ui.tryRequestFocus
import com.github.damontecres.wholphin.util.DataLoadingState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/** Keep TV requests in the detail view model, including the refresh after the dialog closes. */
internal class DiscoverRequests(
    private val scope: CoroutineScope,
    private val context: Context,
    private val repository: SeerrServerRepository,
    private val service: SeerrService,
    private val reload: suspend (SeerrRequestSession) -> Unit,
) {
    val current = repository.current
    private val details = Mutex()
    private val writing = Mutex()

    suspend fun load(): SeerrRequestSession =
        details.withLock {
            val session = repository.requestSession() ?: error(context.uiString(R.string.handy_discover_session_changed))
            reload(session)
            session
        }

    suspend fun profiles(page: SeerrRequestPage): SeerrRequestData {
        val session = repository.requestSession(page.owner) ?: throw StaleRequest()
        return service.getProfilesAndFolders(if (page.isSeries) SeerrItemType.TV else SeerrItemType.MOVIE, session)
    }

    fun submit(page: SeerrRequestPage, request: MovieRequest) =
        change(page) {
            if (page.isSeries || request.movieId != page.mediaId) throw StaleRequest()
            val choices = request.data.overrides(request.is4k, request.profileId, request.folder)
            repository.submitRequest(page, request.is4k, emptyList(), choices)
        }

    fun submit(page: SeerrRequestPage, request: TvRequest) =
        change(page) {
            if (!page.isSeries || request.tvId != page.mediaId) throw StaleRequest()
            val choices = request.data.overrides(request.is4k, request.profileId, request.folder)
            repository.submitRequest(page, request.is4k, request.seasons, choices)
        }

    fun cancel(page: SeerrRequestPage, request: MediaRequest) =
        change(page) { repository.cancelRequest(page, request, manage = true) }

    private fun change(page: SeerrRequestPage, send: suspend () -> Unit) {
        scope.launchIO {
            if (!writing.tryLock()) {
                showToast(context, context.uiString(R.string.seerr_write_busy))
                return@launchIO
            }
            try {
                try {
                    send()
                } catch (_: StaleRequest) {
                    showToast(context, context.uiString(R.string.seerr_request_changed))
                }
                details.withLock {
                    repository.requestSession(page.owner)?.let { reload(it) }
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                Timber.e(ex, "Seerr request or refresh failed")
                showToast(context, context.uiString(R.string.seerr_request_failed))
            } finally {
                writing.unlock()
            }
        }
    }
}

/** Never launch a one-click movie request with implicit defaults after a failed profile lookup. */
@Composable
internal fun RequestDialog(
    load: suspend () -> SeerrRequestData,
    onDismissRequest: () -> Unit,
    content: @Composable (SeerrRequestData, Modifier) -> Unit,
) {
    val context = LocalContext.current
    val state by produceState<DataLoadingState<SeerrRequestData>>(DataLoadingState.Loading) {
        value =
            try {
                DataLoadingState.Success(load())
            } catch (ex: CancellationException) {
                throw ex
            } catch (_: StaleRequest) {
                DataLoadingState.Error(context.getString(R.string.handy_discover_session_changed))
            } catch (ex: Exception) {
                Timber.w(ex, "Could not load Seerr profiles")
                DataLoadingState.Error(context.getString(R.string.seerr_options_failed))
            }
    }
    BasicDialog(onDismissRequest = onDismissRequest) {
        when (val result = state) {
            is DataLoadingState.Error -> Text(result.localizedMessage)
            is DataLoadingState.Success -> {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.tryRequestFocus() }
                content(result.data, Modifier.focusRequester(focus))
            }
            else -> LoadingPage(Modifier)
        }
    }
}

@Composable
internal fun rememberCancelRequest(
    page: SeerrRequestPage,
    user: SeerrUserConfig?,
    onCancel: (SeerrRequestPage, MediaRequest) -> Unit,
): (() -> Unit)? {
    if (user?.id != page.owner.userId) return null
    val options = remember(page, user) { cancellableRequests(user, page.requests, manage = true) }
    if (options.isEmpty()) return null
    var show by remember(page, user) { mutableStateOf(false) }
    if (show) {
        DialogPopup(
            showDialog = true,
            title = stringResource(R.string.handy_discover_cancel_title),
            dialogItems = cancellationChoices(page.owner.userId, options) { onCancel(page, it) },
            onDismissRequest = { show = false },
            waitToLoad = false,
        )
    }
    return { show = true }
}

@Composable
internal fun cancellationChoices(
    userId: Int,
    options: List<MediaRequest>,
    onCancel: (MediaRequest) -> Unit,
): List<DialogItem> =
    listOf(DialogItem(stringResource(R.string.handy_back)) {}) +
        options.map { request ->
            DialogItem(
                headlineContent = {
                    val author = request.requestedBy
                    val name =
                        when {
                            author == null || author.id <= 0 -> stringResource(R.string.unknown)
                            author.id == userId -> stringResource(R.string.handy_discover_requests_mine)
                            !author.username.isNullOrBlank() -> author.username
                            else -> "${stringResource(R.string.user)} #${author.id}"
                        }
                    Text("${requestLabel(request)} · $name", maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                supportingContent = { RequestSummary(request) },
                onClick = { onCancel(request) },
            )
        }

@Composable
internal fun requestLabel(request: MediaRequest): String {
    val quality = if (request.is4k == true) "4K" else stringResource(R.string.seerr_standard)
    return "#${request.id} · $quality"
}

@Composable
internal fun requestSeasonLabel(request: MediaRequest): String? {
    val seasons = request.seasons.orEmpty().mapNotNull { it.seasonNumber }.sorted()
    return when (seasons.size) {
        0 -> null
        1 -> stringResource(R.string.season_number, seasons.single())
        else -> stringResource(R.string.handy_discover_request_seasons, seasons.joinToString())
    }
}

@Composable
private fun RequestSummary(request: MediaRequest) {
    val status =
        when (RequestStatus.from(request.status)) {
            RequestStatus.PENDING -> R.string.handy_discover_request_waiting
            RequestStatus.APPROVED -> R.string.handy_discover_request_approved
            RequestStatus.DECLINED -> R.string.handy_discover_request_declined
            RequestStatus.FAILURE -> R.string.handy_discover_request_failed
            RequestStatus.COMPLETED -> R.string.handy_discover_status_available
            RequestStatus.UNKNOWN -> R.string.unknown
        }
    Text(
        listOfNotNull(stringResource(status), requestSeasonLabel(request)).joinToString(" · "),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}
