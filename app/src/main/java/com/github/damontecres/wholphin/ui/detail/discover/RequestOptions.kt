package com.github.damontecres.wholphin.ui.detail.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.api.seerr.model.MediaRequest

/** A TV starts new requests with the offered defaults. Edits start with the saved destination. */
internal class RequestOptions(
    data: SeerrRequestData,
    val is4k: Boolean,
    saved: MediaRequest? = null,
    useDefaults: Boolean = true,
) {
    // Profiles and root folders belong to one Sonarr or Radarr server.
    private val sameServer = saved?.serverId == null || saved.serverId == (if (is4k) data.server4kId else data.serverId)
    val profiles = if (!sameServer) emptyList() else if (is4k) data.profiles4k else data.profiles
    val folders = if (!sameServer) emptyList() else if (is4k) data.rootFolders4k else data.rootFolders
    var profile by mutableStateOf(
        if (saved == null && useDefaults) profiles.firstOrNull { it.default } ?: profiles.firstOrNull()
        else profiles.firstOrNull { it.id == saved?.profileId },
    )
    var folder by mutableStateOf(
        if (saved == null && useDefaults) folders.firstOrNull { it.default } ?: folders.firstOrNull()
        else folders.firstOrNull { it.path == saved?.rootFolder },
    )
}

internal fun LazyListScope.requestOptions(
    options: RequestOptions,
    showQuality: Boolean,
    toggleQuality: () -> Unit,
    onSubmit: () -> Unit,
    enabled: Boolean,
    modifier: Modifier,
) {
    item {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = modifier,
        ) {
            if (showQuality) {
                ClickSwitch(
                    label = stringResource(R.string.request_4k),
                    checked = options.is4k,
                    onClick = toggleQuality,
                )
            }
            Button(onClick = onSubmit, enabled = enabled) { Text(stringResource(R.string.submit)) }
        }
    }
    if (options.profiles.isNotEmpty()) {
        item { ChooseProfile(options.profile, options.profiles, { options.profile = it }) }
    }
    if (options.folders.isNotEmpty()) {
        item { ChooseFolder(options.folder, options.folders, { options.folder = it }) }
    }
}
