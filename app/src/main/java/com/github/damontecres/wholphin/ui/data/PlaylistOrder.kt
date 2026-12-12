package com.github.damontecres.wholphin.ui.data

import org.jellyfin.sdk.model.api.ItemSortBy

/** Match the playlist grid's title tie-breaker, preserving the playlist's own default order. */
internal fun SortAndDirection.playlistOrder(): List<SortAndDirection> =
    when (sort) {
        ItemSortBy.DEFAULT, ItemSortBy.SORT_NAME -> listOf(this)
        else -> listOf(this, SortAndDirection.DEFAULT)
    }
