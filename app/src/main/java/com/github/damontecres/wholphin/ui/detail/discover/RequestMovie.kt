package com.github.damontecres.wholphin.ui.detail.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.api.seerr.model.MovieDetails
import com.github.damontecres.wholphin.ui.PreviewTvSpec
import com.github.damontecres.wholphin.ui.components.DialogItem
import com.github.damontecres.wholphin.ui.components.DialogParams
import com.github.damontecres.wholphin.ui.components.DialogPopup
import com.github.damontecres.wholphin.ui.components.DialogPopupContent
import com.github.damontecres.wholphin.ui.components.SelectedLeadingContent
import com.github.damontecres.wholphin.ui.theme.WholphinTheme

@Composable
fun RequestMovie(
    data: SeerrRequestData,
    requestEnabled: Boolean,
    request4kEnabled: Boolean,
    movie: MovieDetails,
    onSubmit: (MovieRequest) -> Unit,
    modifier: Modifier = Modifier,
) {
    val requestStr = stringResource(R.string.request)
    val request4kStr = stringResource(R.string.request_4k)
    if (data.profiles.isEmpty() && data.rootFolders.isEmpty() &&
        data.profiles4k.isEmpty() && data.rootFolders4k.isEmpty()
    ) {
        // Both enabled, show choice
        if (requestEnabled && request4kEnabled) {
            val items = listOf(
                DialogItem(requestStr) { onSubmit(MovieRequest(data, movie.id, false, null, null)) },
                DialogItem(request4kStr) { onSubmit(MovieRequest(data, movie.id, true, null, null)) },
            )
            DialogPopupContent(
                title = movie.title + " (${movie.releaseDate ?: ""})",
                dialogItems = items,
                waiting = false,
                onDismissRequest = {},
                dismissOnClick = false,
                modifier = modifier,
            )
        } else if (requestEnabled || request4kEnabled) {
            LaunchedEffect(Unit) {
                onSubmit.invoke(MovieRequest(data, movie.id, request4kEnabled, null, null))
            }
        }
    } else {
        RequestMovieWithOptions(
            data = data,
            requestEnabled = requestEnabled,
            request4kEnabled = request4kEnabled,
            movie = movie,
            onSubmit = onSubmit,
            modifier = modifier,
        )
    }
}

@Composable
private fun RequestMovieWithOptions(
    data: SeerrRequestData,
    requestEnabled: Boolean,
    request4kEnabled: Boolean,
    movie: MovieDetails,
    onSubmit: (MovieRequest) -> Unit,
    modifier: Modifier = Modifier,
) {
    var is4k by remember(requestEnabled, request4kEnabled) { mutableStateOf(!requestEnabled) }
    val options = remember(is4k, data) { RequestOptions(data, is4k) }
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier,
    ) {
        Text(
            text = movie.title + " (${movie.releaseDate ?: ""})",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        LazyColumn(
            contentPadding = PaddingValues(vertical = 8.dp),
            modifier = Modifier,
        ) {
            requestOptions(
                options = options,
                showQuality = requestEnabled && request4kEnabled,
                toggleQuality = { is4k = !is4k },
                onSubmit = { onSubmit(MovieRequest(data, movie.id, is4k, options.profile?.id, options.folder?.path)) },
                enabled = requestEnabled || request4kEnabled,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            )
        }
    }
}

@Composable
fun ChooseProfile(
    selectedProfile: SeerrProfile,
    profiles: List<SeerrProfile>,
    onClickProfile: (SeerrProfile) -> Unit,
    modifier: Modifier = Modifier,
) {
    val defaultStr = stringResource(R.string.is_default)
    val qualityProfileStr = stringResource(R.string.quality_profile)
    var showProfileDialog by remember { mutableStateOf(false) }
    ListItem(
        selected = false,
        headlineContent = {
            Text(qualityProfileStr)
        },
        supportingContent = {
            val text =
                remember(selectedProfile) {
                    if (selectedProfile.default) "${selectedProfile.name} ($defaultStr)" else selectedProfile.name
                }
            Text(text)
        },
        onClick = { showProfileDialog = true },
        modifier = modifier,
    )
    if (showProfileDialog) {
        val params =
            remember {
                val items =
                    profiles.map {
                        DialogItem(
                            headlineContent = {
                                Text(it.name)
                            },
                            supportingContent = {
                                if (it.default) {
                                    Text(defaultStr)
                                }
                            },
                            leadingContent = {
                                SelectedLeadingContent(it == selectedProfile)
                            },
                            onClick = { onClickProfile.invoke(it) },
                        )
                    }
                DialogParams(
                    fromLongClick = false,
                    title = qualityProfileStr,
                    items = items,
                )
            }
        DialogPopup(
            params = params,
            onDismissRequest = { showProfileDialog = false },
            dismissOnClick = true,
            elevation = 3.dp,
        )
    }
}

@Composable
fun ChooseFolder(
    selectedFolder: SeerrRootFolder,
    folders: List<SeerrRootFolder>,
    onClickFolder: (SeerrRootFolder) -> Unit,
    modifier: Modifier = Modifier,
) {
    val defaultStr = stringResource(R.string.is_default)
    val rootFolderStr = stringResource(R.string.root_folder)
    var showFolderDialog by remember { mutableStateOf(false) }
    ListItem(
        selected = false,
        headlineContent = {
            Text(rootFolderStr)
        },
        supportingContent = {
            val text =
                remember(selectedFolder) {
                    if (selectedFolder.default) "${selectedFolder.path} ($defaultStr)" else selectedFolder.path
                }
            Text(text)
        },
        trailingContent = {
            Text(selectedFolder.freeSpace)
        },
        onClick = { showFolderDialog = true },
        modifier = modifier,
    )
    if (showFolderDialog) {
        val params =
            remember {
                val items =
                    folders.map {
                        DialogItem(
                            headlineContent = {
                                Text(it.path)
                            },
                            supportingContent = {
                                if (it.default) {
                                    Text(defaultStr)
                                }
                            },
                            trailingContent = {
                                Text(it.freeSpace)
                            },
                            leadingContent = {
                                SelectedLeadingContent(it == selectedFolder)
                            },
                            onClick = { onClickFolder.invoke(it) },
                        )
                    }
                DialogParams(
                    fromLongClick = false,
                    title = rootFolderStr,
                    items = items,
                )
            }
        DialogPopup(
            params = params,
            onDismissRequest = { showFolderDialog = false },
            dismissOnClick = true,
            elevation = 3.dp,
        )
    }
}

@PreviewTvSpec
@Composable
fun MovieRequestPreview() {
    WholphinTheme {
        RequestMovie(
            data =
                SeerrRequestData(
                    profiles =
                        listOf(
                            SeerrProfile(1, "HD", true),
                            SeerrProfile(2, "Ultra HD", false),
                        ),
                    rootFolders =
                        listOf(
                            SeerrRootFolder(1, "/movies", "400GB", true),
                        ),
                    profiles4k =
                        listOf(
                            SeerrProfile(1, "4K", true),
                            SeerrProfile(2, "Ultra HD", false),
                        ),
                    rootFolders4k =
                        listOf(
                            SeerrRootFolder(1, "/movies", "400GB", true),
                        ),
                ),
            requestEnabled = true,
            request4kEnabled = true,
            movie = MovieDetails(id = 1, title = "Movie Name", releaseDate = "2026"),
            onSubmit = {},
            modifier =
                Modifier
                    .width(320.dp)
                    .padding(16.dp),
        )
    }
}
