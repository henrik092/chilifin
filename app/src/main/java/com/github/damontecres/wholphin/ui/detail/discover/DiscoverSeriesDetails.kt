package com.github.damontecres.wholphin.ui.detail.discover

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.api.seerr.model.TvDetails
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.DiscoverRating
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.services.TrailerService
import com.github.damontecres.wholphin.services.jellyfinId
import com.github.damontecres.wholphin.ui.LocalImageUrlService
import com.github.damontecres.wholphin.ui.components.DialogItem
import com.github.damontecres.wholphin.ui.components.DialogParams
import com.github.damontecres.wholphin.ui.components.ErrorMessage
import com.github.damontecres.wholphin.ui.components.GenreText
import com.github.damontecres.wholphin.ui.components.HeaderUtils
import com.github.damontecres.wholphin.ui.components.LoadingPage
import com.github.damontecres.wholphin.ui.components.OverviewText
import com.github.damontecres.wholphin.ui.components.QuickDetailsText
import com.github.damontecres.wholphin.ui.components.TitleOrLogo
import com.github.damontecres.wholphin.ui.data.ItemDetailsDialog
import com.github.damontecres.wholphin.ui.data.ItemDetailsDialogInfo
import com.github.damontecres.wholphin.ui.formatDuration
import com.github.damontecres.wholphin.ui.letNotEmpty
import com.github.damontecres.wholphin.ui.listToDotString
import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.ui.roundMinutes
import com.github.damontecres.wholphin.util.DataLoadingState
import kotlin.time.Duration.Companion.minutes
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType

@Composable
fun DiscoverSeriesDetails(
    preferences: UserPreferences,
    destination: Destination.DiscoveredItem,
    modifier: Modifier = Modifier,
    viewModel: DiscoverSeriesViewModel =
        hiltViewModel<DiscoverSeriesViewModel, DiscoverSeriesViewModel.Factory>(
            creationCallback = { it.create(destination.item) },
        ),
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val state by viewModel.state.collectAsState()
    val current by viewModel.requests.current.collectAsState(null)
    val standard = current?.requestTvEnabled == true
    val uhd = current?.request4kTvEnabled == true

    var overviewDialog by remember { mutableStateOf<ItemDetailsDialogInfo?>(null) }
    var showRequestDialog by remember(state.requestPage, current) { mutableStateOf(false) }

    when (val st = state.tvSeries) {
        is DataLoadingState.Error -> {
            ErrorMessage(st, modifier)
        }

        DataLoadingState.Loading,
        DataLoadingState.Pending,
        -> {
            LoadingPage(modifier)
        }

        is DataLoadingState.Success<TvDetails> -> {
            val item = st.data
            val page = state.requestPage ?: return
            DiscoverDetails(
                isSeries = true,
                availability = state.availability,
                canRequest = standard || uhd,
                people = state.people,
                trailers = state.trailers,
                similar = state.similar,
                recommended = state.recommended,
                onRequest = { showRequestDialog = true },
                onCancel = rememberCancelRequest(page, current?.config, viewModel.requests::cancel),
                onGoTo = { viewModel.goTo(item.mediaInfo, BaseItemKind.SERIES) },
                onTrailer = { TrailerService.onClick(context, it, viewModel::navigateTo) },
                onOpen = { viewModel.navigateTo(Destination.DiscoveredItem(it)) },
                modifier = modifier,
            ) { headerModifier, _ ->
                DiscoverSeriesDetailsHeader(
                    series = item,
                    rating = state.rating,
                    showLogo = preferences.appPreferences.interfacePreferences.showLogos,
                    overviewOnClick = {
                        overviewDialog = ItemDetailsDialogInfo(
                            title = item.name ?: resources.getString(R.string.unknown),
                            overview = item.overview,
                            genres = item.genres?.mapNotNull { it.name }.orEmpty(),
                            files = emptyList(),
                        )
                    },
                    modifier = headerModifier,
                )
            }
            if (showRequestDialog && (standard || uhd)) {
                RequestDialog({ viewModel.requests.profiles(page) }, { showRequestDialog = false }) { profiles, mod ->
                    RequestSeasons(
                        id = page.mediaId,
                        page = page,
                        title = item.name.orEmpty(),
                        seasons = state.seasons,
                        seasons4k = state.seasons4k,
                        data = profiles,
                        requestEnabled = standard,
                        request4kEnabled = uhd,
                        onSubmit = {
                            showRequestDialog = false
                            viewModel.requests.submit(page, it)
                        },
                        modifier = mod.padding(16.dp),
                    )
                }
            }
        }
    }
    overviewDialog?.let { info ->
        ItemDetailsDialog(
            info = info,
            showFilePath = false,
            onDismissRequest = { overviewDialog = null },
        )
    }
}

@Composable
fun DiscoverSeriesDetailsHeader(
    series: TvDetails,
    rating: DiscoverRating?,
    overviewOnClick: () -> Unit,
    showLogo: Boolean,
    modifier: Modifier = Modifier,
) {
    val imageUrlService = LocalImageUrlService.current
    val logoImageUrl =
        remember(series) {
            series.mediaInfo?.jellyfinId?.let {
                imageUrlService.getItemImageUrl(it, ImageType.LOGO)
            }
        }
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier,
    ) {
        TitleOrLogo(
            title = series.name,
            logoImageUrl = logoImageUrl,
            showLogo = showLogo,
            modifier =
                Modifier
                    .fillMaxWidth(.75f)
                    .padding(start = HeaderUtils.startPadding),
        )
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth(.60f),
        ) {
            val resources = LocalResources.current
            val details =
                remember(series, rating, resources) {
                    buildList {
                        series.firstAirDate?.let(::add)
                        series.episodeRunTime
                            ?.average()
                            ?.takeIf { !it.isNaN() && it > 0 }
                            ?.minutes
                            ?.roundMinutes
                            ?.let { add(resources.formatDuration(it)) }
                        // TODO
                    }.let {
                        listToDotString(
                            it,
                            rating?.audienceRating,
                            rating?.criticRating?.toFloat(),
                        )
                    }
                }

            QuickDetailsText(details, Modifier.padding(start = HeaderUtils.startPadding))
            series.genres?.mapNotNull { it.name }?.letNotEmpty {
                GenreText(it, Modifier.padding(start = HeaderUtils.startPadding, bottom = 4.dp))
            }
            series.overview?.let { overview ->
                OverviewText(
                    overview = overview,
                    maxLines = 3,
                    onClick = overviewOnClick,
                    textBoxHeight = Dp.Unspecified,
                )
            }
        }
    }
}

fun buildDialogForSeason(
    resources: Resources,
    s: BaseItem,
    onClickItem: (BaseItem) -> Unit,
    markPlayed: (Boolean) -> Unit,
    onClickPlay: (Boolean) -> Unit,
): DialogParams {
    val items =
        buildList {
            add(
                DialogItem(resources.getString(R.string.go_to), Icons.Default.PlayArrow) {
                    onClickItem.invoke(s)
                },
            )
            if (s.data.userData?.played == true) {
                add(
                    DialogItem(resources.getString(R.string.mark_unwatched), R.string.fa_eye) {
                        markPlayed.invoke(false)
                    },
                )
            } else {
                add(
                    DialogItem(resources.getString(R.string.mark_watched), R.string.fa_eye_slash) {
                        markPlayed.invoke(true)
                    },
                )
            }
            add(
                DialogItem(
                    resources.getString(R.string.play),
                    Icons.Default.PlayArrow,
                ) {
                    onClickPlay.invoke(false)
                },
            )
            add(
                DialogItem(
                    resources.getString(R.string.shuffle),
                    R.string.fa_shuffle,
                ) {
                    onClickPlay.invoke(true)
                },
            )
        }
    return DialogParams(
        title = s.name ?: resources.getString(R.string.tv_season),
        fromLongClick = true,
        items = items,
    )
}
