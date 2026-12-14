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

/** The movie and season forms use the same profile defaults and TV controls (Wholphin v1.1.2). */
internal class RequestOptions(data: SeerrRequestData, val is4k: Boolean) {
    val profiles = if (is4k) data.profiles4k else data.profiles
    val folders = if (is4k) data.rootFolders4k else data.rootFolders
    var profile by mutableStateOf(profiles.firstOrNull { it.default } ?: profiles.firstOrNull())
    var folder by mutableStateOf(folders.firstOrNull { it.default } ?: folders.firstOrNull())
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
    options.profile?.let { profile ->
        item { ChooseProfile(profile, options.profiles, { options.profile = it }) }
    }
    options.folder?.let { folder ->
        item { ChooseFolder(folder, options.folders, { options.folder = it }) }
    }
}
