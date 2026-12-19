package com.github.damontecres.wholphin.ui.main

// ChiliFin: own file, not from Wholphin. History page of the TV (Henrik 2026-12-07): everything
// played, also finished titles, the last played first, one row per day ("Today", "Yesterday",
// "Saturday, December 5"). Built from the home page's rows (HomePageContent), so it looks and
// scrolls like the home page. Opened from the nav drawer below "Favorites". The phone has the
// same page (HandyVerlaufSeite), the PC app in its side bar.
// Pictures (Henrik 2026-12-12): posters, an episode shows the poster of its series; without one
// the season's poster or its own still (PosterArt.kt). Landscape pictures (stills, home videos)
// are shown whole in the 2:3 card instead of stretched.

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.HomeRowViewOptions
import com.github.damontecres.wholphin.preferences.PrefContentScale
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.services.BackdropService
import com.github.damontecres.wholphin.services.NavigationManager
import com.github.damontecres.wholphin.services.VerlaufService
import com.github.damontecres.wholphin.services.nachTagGruppieren
import com.github.damontecres.wholphin.services.zuletztGespielt
import com.github.damontecres.wholphin.ui.chili.uiString
import com.github.damontecres.wholphin.ui.components.ErrorMessage
import com.github.damontecres.wholphin.ui.components.LoadingPage
import com.github.damontecres.wholphin.ui.data.RowColumn
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.nav.Destination
import com.github.damontecres.wholphin.ui.rememberPosition
import com.github.damontecres.wholphin.ui.util.StringStringProvider
import com.github.damontecres.wholphin.ui.verlaufTagText
import com.github.damontecres.wholphin.util.HomeRowLoadingState
import com.github.damontecres.wholphin.util.LoadingState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import timber.log.Timber
import java.time.LocalDate
import javax.inject.Inject

data class HistoryState(
    val loading: LoadingState = LoadingState.Pending,
    val rows: List<HomeRowLoadingState> = emptyList(),
)

/** Poster cards as on the home page, but pictures keep their shape: a landscape one is not stretched to 2:3. */
private val historyViewOptions =
    HomeRowViewOptions(
        showTitles = true,
        contentScale = PrefContentScale.FIT,
        episodeContentScale = PrefContentScale.FIT,
    )

@HiltViewModel
class HistoryViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        val navigationManager: NavigationManager,
        private val serverRepository: ServerRepository,
        private val verlaufService: VerlaufService,
        private val backdropService: BackdropService,
    ) : ViewModel() {
        private val _state = MutableStateFlow(HistoryState())
        val state: StateFlow<HistoryState> = _state

        /** Loads the history; the rows on screen stay while it loads again (e.g. after playback). */
        fun load() {
            if (_state.value.loading !is LoadingState.Success) _state.value = HistoryState(LoadingState.Loading)
            viewModelScope.launchIO {
                try {
                    val userId = serverRepository.currentUser?.id ?: error("no user")
                    val items = verlaufService.laden(userId)
                    val today = LocalDate.now()
                    val rows =
                        nachTagGruppieren(items, ::zuletztGespielt).map { day ->
                            HomeRowLoadingState.Success(
                                title = StringStringProvider(verlaufTagText(context, day.tag, today)),
                                items = day.eintraege,
                                viewOptions = historyViewOptions,
                                showViewMore = false,
                            )
                        }
                    _state.value = HistoryState(LoadingState.Success, rows)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.e(ex, "chilifin: history not loaded")
                    if (_state.value.loading !is LoadingState.Success) {
                        _state.value = HistoryState(LoadingState.Error(context.uiString(R.string.chilifin_history_error), ex))
                    }
                }
            }
        }

        fun updateBackdrop(item: BaseItem) {
            viewModelScope.launchIO { backdropService.submit(item) }
        }
    }

@Composable
fun HistoryPage(
    preferences: UserPreferences,
    modifier: Modifier = Modifier,
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    LaunchedEffect(Unit) { viewModel.load() }
    val state by viewModel.state.collectAsState()
    when (val loading = state.loading) {
        is LoadingState.Error -> {
            ErrorMessage(loading, modifier)
        }

        LoadingState.Pending, LoadingState.Loading -> {
            LoadingPage(modifier)
        }

        LoadingState.Success -> {
            var position by rememberPosition()
            val rows =
                state.rows.ifEmpty {
                    listOf(
                        HomeRowLoadingState.Error(
                            StringStringProvider(androidx.compose.ui.res.stringResource(R.string.chilifin_history)),
                            message = androidx.compose.ui.res.stringResource(R.string.chilifin_history_empty),
                        ),
                    )
                }
            val onClickItem =
                remember {
                    { clicked: RowColumn, item: BaseItem ->
                        position = clicked
                        viewModel.navigationManager.navigateTo(item.destination())
                    }
                }
            val onClickPlay =
                remember {
                    { _: RowColumn, item: BaseItem ->
                        viewModel.navigationManager.navigateTo(Destination.Playback(item))
                    }
                }
            HomePageContent(
                homeRows = rows,
                position = position,
                onFocusPosition = { position = it },
                onClickItem = onClickItem,
                onLongClickItem = onClickItem,
                onClickPlay = onClickPlay,
                showClock = preferences.appPreferences.interfacePreferences.showClock,
                onUpdateBackdrop = viewModel::updateBackdrop,
                showLogo = preferences.appPreferences.interfacePreferences.showLogos,
                showViewMore = false,
                showEmptyRows = true,
                modifier = modifier,
            )
        }
    }
}
