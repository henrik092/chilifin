package com.github.damontecres.wholphin.ui.detail.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.DiscoverItem
import com.github.damontecres.wholphin.data.model.SeerrAvailability
import com.github.damontecres.wholphin.data.model.Trailer
import com.github.damontecres.wholphin.ui.cards.DiscoverItemCard
import com.github.damontecres.wholphin.ui.cards.DiscoverPersonRow
import com.github.damontecres.wholphin.ui.cards.ItemRow
import com.github.damontecres.wholphin.ui.components.HeaderUtils
import com.github.damontecres.wholphin.ui.rememberInt
import com.github.damontecres.wholphin.ui.tryRequestFocus
import com.github.damontecres.wholphin.util.ExceptionHandler
import kotlinx.coroutines.launch

/** Shared detail rows from Wholphin v1.1.2's DiscoverMovieDetails and DiscoverSeriesDetails. */
@Composable
internal fun DiscoverDetails(
    isSeries: Boolean,
    availability: SeerrAvailability,
    canRequest: Boolean,
    people: List<DiscoverItem>,
    trailers: List<Trailer>,
    similar: List<DiscoverItem>,
    recommended: List<DiscoverItem>,
    onRequest: () -> Unit,
    onCancel: (() -> Unit)?,
    onGoTo: () -> Unit,
    onTrailer: (Trailer) -> Unit,
    onOpen: (DiscoverItem) -> Unit,
    modifier: Modifier = Modifier,
    header: @Composable (Modifier, BringIntoViewRequester) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val bringIntoView = remember { BringIntoViewRequester() }
    var position by rememberInt()
    val focus = remember { List(4) { FocusRequester() } }
    LaunchedEffect(Unit) { focus.getOrNull(position)?.tryRequestFocus() }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(if (isSeries) 0.dp else 16.dp),
        contentPadding = if (isSeries) PaddingValues(bottom = 80.dp) else PaddingValues(horizontal = 32.dp, vertical = 8.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        item {
            Column(Modifier.fillMaxWidth().bringIntoViewRequester(bringIntoView)) {
                header(Modifier.fillMaxWidth().padding(top = HeaderUtils.topPadding, bottom = 16.dp), bringIntoView)
                ExpandableDiscoverButtons(
                    availability = availability,
                    requestOnClick = onRequest,
                    pendingOnClick = { if (isSeries && canRequest) onRequest() },
                    cancelOnClick = { onCancel?.invoke() },
                    moreOnClick = {},
                    goToOnClick = onGoTo,
                    buttonOnFocusChanged = {
                        if (it.isFocused) {
                            position = 0
                            scope.launch(ExceptionHandler()) { bringIntoView.bringIntoView() }
                        }
                    },
                    canRequest = canRequest,
                    canCancel = onCancel != null,
                    trailers = trailers,
                    trailerOnClick = onTrailer,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp).focusRequester(focus[0]),
                )
            }
        }
        if (people.isNotEmpty()) {
            item {
                DiscoverPersonRow(
                    people = people,
                    onClick = {
                        position = 1
                        onOpen(it)
                    },
                    onLongClick = { _, _ -> position = 1 },
                    modifier = Modifier.focusRequester(focus[1]),
                )
            }
        }

        fun related(row: Int, title: Int, items: List<DiscoverItem>) {
            if (items.isEmpty()) return
            item {
                ItemRow(
                    title = stringResource(title),
                    items = items,
                    onClickItem = { _, item ->
                        position = row
                        onOpen(item)
                    },
                    onLongClickItem = { _, _ -> position = row },
                    cardContent = { _, item, mod, onClick, onLongClick ->
                        DiscoverItemCard(
                            item = item,
                            onClick = onClick,
                            onLongClick = onLongClick,
                            showOverlay = true,
                            modifier = mod,
                        )
                    },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus[row]),
                )
            }
        }
        related(2, R.string.more_like_this, similar)
        related(3, R.string.recommended, recommended)
    }
}
