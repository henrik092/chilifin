package com.github.damontecres.wholphin.ui.handy

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.util.UUID

@Composable
internal fun StateFlow<Map<UUID, HandyDownload>>.collectDownloadAsState(itemId: UUID?): State<HandyDownload?> =
    // A changed key also resets the collected value to the new title's initial state.
    key(this, itemId) {
        val download = remember { if (itemId == null) flowOf(null) else map { it[itemId] }.distinctUntilChanged() }
        download.collectAsState(initial = itemId?.let { value[it] })
    }
