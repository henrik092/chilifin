package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI, not from Wholphin.
// Shared scroll states (cache window + nested row prefetch) and sized Coil image requests so
// scrolling stays smooth on high-refresh-rate phones (120 Hz = 8.3 ms frame budget).

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.request.ImageRequest
import coil3.size.Precision

/** Shared corner shapes so hot scroll items do not allocate new shape objects per composition. */
internal val HandyKachelForm = RoundedCornerShape(10.dp)
internal val HandyKleineForm = RoundedCornerShape(8.dp)
internal val HandyGrosseForm = RoundedCornerShape(16.dp)
internal val HandyMarkeForm = RoundedCornerShape(11.dp)
internal val HandyChipForm = RoundedCornerShape(50)

/**
 * Prefetches ~1–1.5 rows ahead during idle time between frames and keeps ~1 row behind in the
 * subcomposition pool. Larger windows cause burst work on grids when reversing scroll direction.
 * Top-level constants so rememberSaveable keeps stable keys.
 */
@OptIn(ExperimentalFoundationApi::class)
private val handyListenCacheFenster = LazyLayoutCacheWindow(ahead = 300.dp, behind = 200.dp)

@OptIn(ExperimentalFoundationApi::class)
private val handyRasterCacheFenster = LazyLayoutCacheWindow(ahead = 240.dp, behind = 160.dp)

/**
 * On modern phones (~410 dp wide) 4 poster tiles fit into a horizontal row; Compose's default
 * nested prefetch count of 2 forces the other 2 tiles to compose synchronously on the scroll frame.
 */
private const val ZEILEN_VORLADEN = 5

/** Vertical LazyColumn state with a cache window tuned for phone scrolling. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun rememberHandyListState(
    initialFirstVisibleItemIndex: Int = 0,
    initialFirstVisibleItemScrollOffset: Int = 0,
): LazyListState =
    rememberLazyListState(
        cacheWindow = handyListenCacheFenster,
        initialFirstVisibleItemIndex = initialFirstVisibleItemIndex,
        initialFirstVisibleItemScrollOffset = initialFirstVisibleItemScrollOffset,
    )

/** Vertical LazyVerticalGrid state with a cache window tuned for phone scrolling. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun rememberHandyGridState(
    initialFirstVisibleItemIndex: Int = 0,
    initialFirstVisibleItemScrollOffset: Int = 0,
): LazyGridState =
    rememberLazyGridState(
        cacheWindow = handyRasterCacheFenster,
        initialFirstVisibleItemIndex = initialFirstVisibleItemIndex,
        initialFirstVisibleItemScrollOffset = initialFirstVisibleItemScrollOffset,
    )

/**
 * Horizontal LazyRow state for rows nested inside a vertical LazyColumn: prefetches enough
 * tiles so a row entering the viewport already has its visible tiles composed.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun rememberHandyRowState(
    initialFirstVisibleItemIndex: Int = 0,
    initialFirstVisibleItemScrollOffset: Int = 0,
): LazyListState {
    val strategie = remember { LazyListPrefetchStrategy(nestedPrefetchItemCount = ZEILEN_VORLADEN) }
    return rememberLazyListState(
        initialFirstVisibleItemIndex = initialFirstVisibleItemIndex,
        initialFirstVisibleItemScrollOffset = initialFirstVisibleItemScrollOffset,
        prefetchStrategy = strategie,
    )
}

/**
 * Coil request with an explicit target size so Coil can serve RAM cache hits synchronously in
 * composition instead of suspending on ConstraintsSizeResolver until after layout, and so the
 * same poster/thumb shares one memory cache key across home rows, grids and detail pages.
 */
@Composable
fun handyBildAnfrage(
    url: String?,
    breite: Int,
    hoehe: Int,
): Any? {
    if (url.isNullOrBlank()) return null
    val context = LocalContext.current
    return remember(context, url, breite, hoehe) {
        ImageRequest
            .Builder(context)
            .data(url)
            .size(breite, hoehe)
            .precision(Precision.INEXACT)
            .build()
    }
}

private val bildGroessenParameter =
    Regex("(?i)(?:^|[?&])(?:fillWidth|maxWidth|width|fillHeight|maxHeight|height)=")

/**
 * Adds `fillWidth` to Jellyfin `/Items/.../Images/...` URLs that do not specify any size parameter
 * (such as Person portraits and Seerr items matched to local Jellyfin items), preventing Coil from
 * downloading and decoding full ~1 MB original posters for small tiles.
 */
internal fun mitBildBreite(
    url: String?,
    breite: Int,
): String? {
    if (url.isNullOrBlank() || breite <= 0) return url
    val pfadEnde = url.indexOfAny(charArrayOf('?', '#')).let { if (it < 0) url.length else it }
    val pfad = url.substring(0, pfadEnde)
    if (!pfad.contains("/Items/", ignoreCase = true) || !pfad.contains("/Images/", ignoreCase = true)) {
        return url
    }
    val fragmentStart = url.indexOf('#')
    val ohneFragment = if (fragmentStart >= 0) url.substring(0, fragmentStart) else url
    val fragment = if (fragmentStart >= 0) url.substring(fragmentStart) else ""
    val queryStart = ohneFragment.indexOf('?')
    val query = if (queryStart >= 0) ohneFragment.substring(queryStart + 1) else ""
    if (bildGroessenParameter.containsMatchIn(query)) return url
    val trenner = if (queryStart >= 0) (if (query.isEmpty()) "" else "&") else "?"
    return "$ohneFragment${trenner}fillWidth=$breite$fragment"
}
