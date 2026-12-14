package com.github.damontecres.wholphin.ui.detail.discover

import android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import androidx.tv.material3.contentColorFor
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.api.seerr.model.Season
import com.github.damontecres.wholphin.data.model.RequestStatus
import com.github.damontecres.wholphin.data.model.SeerrAvailability
import com.github.damontecres.wholphin.ui.cards.AvailableIndicator
import com.github.damontecres.wholphin.ui.cards.PartiallyAvailableIndicator
import com.github.damontecres.wholphin.ui.cards.PendingIndicator
import com.github.damontecres.wholphin.ui.formatSeasonNumber
import com.github.damontecres.wholphin.ui.theme.WholphinTheme

data class RequestSeason(
    val season: Season,
    val status: RequestStatus,
    val availability: SeerrAvailability,
    val editable: Boolean,
)

@Composable
fun RequestSeasons(
    id: Int,
    title: String,
    seasons: List<RequestSeason>,
    seasons4k: List<RequestSeason>,
    data: SeerrRequestData,
    requestEnabled: Boolean,
    request4kEnabled: Boolean,
    onSubmit: (TvRequest) -> Unit,
    modifier: Modifier = Modifier,
    page: SeerrRequestPage? = null,
) {
    var is4k by remember(requestEnabled, request4kEnabled) { mutableStateOf(!requestEnabled) }
    val current = if (is4k) seasons4k else seasons

    val allSeasonNumbers = remember(current) { selectableSeasons(current) }
    val availableSeasons = remember(current) { existingSeasons(current) }
    val selectedSeasons =
        remember(is4k, current) {
            mutableStateSetOf<Int>().apply { addAll(initialSeasons(current)) }
        }

    val options = remember(is4k, data, page) { RequestOptions(data, is4k, page?.editing(is4k)) }
    val submit = {
        onSubmit.invoke(
            TvRequest(
                data = data,
                tvId = id,
                seasons = selectedSeasons.toList(),
                is4k = options.is4k,
                profileId = options.profile?.id,
                folder = options.folder?.path,
            ),
        )
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier,
        )
        LazyColumn(
            modifier = Modifier,
        ) {
            requestOptions(
                options = options,
                showQuality = requestEnabled && request4kEnabled,
                toggleQuality = { is4k = !is4k },
                onSubmit = submit,
                enabled = selectedSeasons.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
            item {
                HorizontalDivider()
            }
            item {
                Text(
                    text = stringResource(R.string.tv_seasons),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val isSelected = allSeasonNumbers.isNotEmpty() && selectedSeasons.containsAll(allSeasonNumbers)
                ClickSwitch(
                    label = stringResource(R.string.select_all),
                    checked = isSelected,
                    onClick = {
                        if (isSelected) {
                            selectedSeasons.removeAll(allSeasonNumbers)
                        } else {
                            selectedSeasons.addAll(allSeasonNumbers)
                        }
                    },
                )
            }
            itemsIndexed(current) { index, season ->
                val seasonNumber = season.season.seasonNumber
                val checked = seasonNumber in selectedSeasons || seasonNumber in availableSeasons
                SeasonListItem(
                    season = season,
                    checked = checked,
                    onClick = {
                        if (checked) {
                            selectedSeasons.remove(seasonNumber)
                        } else {
                            seasonNumber?.let { selectedSeasons.add(it) }
                        }
                    },
                    modifier = Modifier,
                )
            }
            if (current.size > 3) {
                item {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                    ) {
                        Button(
                            onClick = submit,
                            enabled = selectedSeasons.isNotEmpty(),
                        ) {
                            Text(
                                text = stringResource(R.string.submit),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SeasonListItem(
    season: RequestSeason,
    checked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ListItem(
        enabled = season.editable,
        selected = false,
        headlineContent = {
            Text(
                text =
                    season.season.name
                        ?: season.season.seasonNumber?.let { formatSeasonNumber(it) }
                        ?: "",
            )
        },
        supportingContent = {
            season.season.episodeCount?.let {
                Text(
                    // TODO should use plurals string
                    text = "${season.season.episodeCount} " + stringResource(R.string.episodes),
                )
            }
        },
        leadingContent = {
            when (season.availability) {
                SeerrAvailability.UNKNOWN,
                SeerrAvailability.DELETED,
                -> {
                }

                SeerrAvailability.PENDING,
                SeerrAvailability.PROCESSING,
                -> {
                    PendingIndicator()
                }

                SeerrAvailability.PARTIALLY_AVAILABLE -> {
                    PartiallyAvailableIndicator()
                }

                SeerrAvailability.AVAILABLE -> {
                    AvailableIndicator()
                }

                SeerrAvailability.BLOCKLISTED -> {
                    // TODO handle block listed
                    //                    BlocklistedIndicator()
                }
            }
        },
        trailingContent = {
            Row {
                Switch(
                    checked = checked,
                    onCheckedChange = {
                        onClick.invoke()
                    },
                )
            }
        },
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
private fun ClickSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Surface(
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
                focusedContainerColor = MaterialTheme.colorScheme.inverseSurface,
                focusedContentColor = contentColorFor(MaterialTheme.colorScheme.inverseSurface),
                pressedContainerColor = MaterialTheme.colorScheme.inverseSurface,
                pressedContentColor = contentColorFor(MaterialTheme.colorScheme.inverseSurface),
            ),
        onClick = onClick,
        content = content,
        modifier = modifier,
    )
}

@Composable
fun ClickSwitch(
    label: String,
    checked: Boolean,
    onClick: () -> Unit,
) {
    ClickSurface(
        onClick = onClick,
        modifier = Modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .padding(horizontal = 8.dp)
                    .height(54.dp),
        ) {
            Switch(
                checked = checked,
                onCheckedChange = {},
                modifier = Modifier.padding(end = 8.dp),
            )
            Text(
                text = label,
            )
        }
    }
}

@Preview(
    device = "spec:parent=tv_1080p",
    backgroundColor = 0xFF383535,
    uiMode = UI_MODE_TYPE_TELEVISION,
    heightDp = 800,
)
@Composable
fun RequestSeasonsPreview() {
    val seasons =
        List(10) {
            RequestSeason(
                season =
                    Season(
                        seasonNumber = it + 1,
                        episodeCount = 10 + it,
                    ),
                status = RequestStatus.UNKNOWN,
                availability =
                    if (it < 3) {
                        SeerrAvailability.AVAILABLE
                    } else {
                        SeerrAvailability.UNKNOWN
                    },
                editable = it >= 3,
            )
        }

    WholphinTheme {
        RequestSeasons(
            id = 1,
            title = "Series title",
            seasons = seasons,
            seasons4k = emptyList(),
            data =
                SeerrRequestData(
                    profiles4k =
                        listOf(
                            SeerrProfile(1, "HD", true),
                            SeerrProfile(2, "Ultra HD", false),
                        ),
                    rootFolders4k =
                        listOf(
                            SeerrRootFolder(1, "/tv", "400GB", true),
                        ),
                ),
            requestEnabled = true,
            request4kEnabled = true,
            onSubmit = { },
            modifier = Modifier.width(400.dp),
        )
    }
}
