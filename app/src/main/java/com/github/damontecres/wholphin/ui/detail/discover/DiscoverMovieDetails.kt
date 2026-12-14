package com.github.damontecres.wholphin.ui.detail.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.api.seerr.model.MovieDetails
import com.github.damontecres.wholphin.data.model.LocalTrailer
import com.github.damontecres.wholphin.data.model.RemoteTrailer
import com.github.damontecres.wholphin.data.model.SeerrAvailability
import com.github.damontecres.wholphin.data.model.Trailer
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.services.TrailerService
import com.github.damontecres.wholphin.ui.Cards
import com.github.damontecres.wholphin.ui.cards.SeasonCard
import com.github.damontecres.wholphin.ui.components.ErrorMessage
import com.github.damontecres.wholphin.ui.components.LoadingPage
import com.github.damontecres.wholphin.ui.data.ItemDetailsDialog
import com.github.damontecres.wholphin.ui.data.ItemDetailsDialogInfo
import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.util.DataLoadingState
import org.jellyfin.sdk.model.api.BaseItemKind

@Composable
fun DiscoverMovieDetails(
    preferences: UserPreferences,
    destination: Destination.DiscoveredItem,
    modifier: Modifier = Modifier,
    viewModel: DiscoverMovieViewModel =
        hiltViewModel<DiscoverMovieViewModel, DiscoverMovieViewModel.Factory>(
            creationCallback = { it.create(destination.item) },
        ),
) {
    val resources = LocalResources.current
    val context = LocalContext.current
    LifecycleResumeEffect(Unit) {
        viewModel.init()
        onPauseOrDispose { }
    }
    val state by viewModel.state.collectAsState()
    val current by viewModel.requests.current.collectAsState(null)
    val standard = current?.requestMovieEnabled == true
    val uhd = current?.request4kMovieEnabled == true

    var overviewDialog by remember { mutableStateOf<ItemDetailsDialogInfo?>(null) }
    var showRequestDialog by remember(state.requestPage, current) { mutableStateOf(false) }

    when (val st = state.movie) {
        is DataLoadingState.Error -> {
            ErrorMessage(st, modifier)
        }

        DataLoadingState.Loading,
        DataLoadingState.Pending,
        -> {
            LoadingPage(modifier)
        }

        is DataLoadingState.Success<MovieDetails> -> {
            val movie = st.data
            val page = state.requestPage ?: return
            DiscoverDetails(
                isSeries = false,
                availability = SeerrAvailability.from(movie.mediaInfo?.status) ?: SeerrAvailability.UNKNOWN,
                canRequest = standard || uhd,
                people = state.people,
                trailers = state.trailers,
                similar = state.similar,
                recommended = state.recommended,
                onRequest = { showRequestDialog = true },
                onCancel = rememberCancelRequest(page, current?.config, viewModel.requests::cancel),
                onGoTo = { viewModel.goTo(movie.mediaInfo, BaseItemKind.MOVIE) },
                onTrailer = { TrailerService.onClick(context, it, viewModel::navigateTo) },
                onOpen = { viewModel.navigateTo(Destination.DiscoveredItem(it)) },
                modifier = modifier,
            ) { headerModifier, bringIntoView ->
                DiscoverMovieDetailsHeader(
                    movie = movie,
                    preferences = preferences,
                    bringIntoViewRequester = bringIntoView,
                    rating = state.rating,
                    showLogo = preferences.appPreferences.interfacePreferences.showLogos,
                    overviewOnClick = {
                        overviewDialog = ItemDetailsDialogInfo(
                            title = movie.title ?: resources.getString(R.string.unknown),
                            overview = movie.overview,
                            genres = movie.genres?.mapNotNull { it.name }.orEmpty(),
                            files = emptyList(),
                        )
                    },
                    modifier = headerModifier,
                )
            }
            if (showRequestDialog && (standard || uhd)) {
                RequestDialog({ viewModel.requests.profiles(page) }, { showRequestDialog = false }) { profiles, mod ->
                    RequestMovie(
                        movie = movie,
                        data = profiles,
                        requestEnabled = standard,
                        request4kEnabled = uhd,
                        onSubmit = {
                            showRequestDialog = false
                            viewModel.requests.submit(page, it)
                        },
                        modifier = mod.padding(24.dp),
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
fun TrailerRow(
    trailers: List<Trailer>,
    onClickTrailer: (Trailer) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = rememberLazyListState()
    val firstFocus = remember { FocusRequester() }
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier,
    ) {
        Text(
            text = stringResource(R.string.trailers_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
        LazyRow(
            state = state,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .focusRestorer(firstFocus),
        ) {
            itemsIndexed(trailers) { index, item ->
                val cardModifier =
                    if (index == 0) {
                        Modifier.focusRequester(firstFocus)
                    } else {
                        Modifier
                    }
                when (item) {
                    is LocalTrailer -> {
                        SeasonCard(
                            item = item.baseItem,
                            onClick = { onClickTrailer.invoke(item) },
                            onLongClick = {},
                            imageHeight = Cards.height2x3,
                            imageWidth = Dp.Unspecified,
                            showImageOverlay = false,
                            modifier = cardModifier,
                        )
                    }

                    is RemoteTrailer -> {
                        val subtitle =
                            when (item.url.toUri().host) {
                                "youtube.com", "www.youtube.com" -> "YouTube"
                                else -> null
                            }
                        SeasonCard(
                            title = item.name,
                            subtitle = subtitle,
                            name = item.name,
                            imageUrl = null,
                            isFavorite = false,
                            isPlayed = false,
                            unplayedItemCount = 0,
                            playedPercentage = 0.0,
                            numberOfVersions = -1,
                            onClick = { onClickTrailer.invoke(item) },
                            onLongClick = {},
                            modifier = cardModifier,
                            showImageOverlay = false,
                            imageHeight = Cards.height2x3,
                            imageWidth = Dp.Unspecified,
                        )
                    }
                }
            }
        }
    }
}
