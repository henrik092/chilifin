package app.chilifin.desktop.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chilifin.desktop.ui.ChillColors
import app.chilifin.desktop.ui.LocalStrings
import app.chilifin.shared.discover.SeerrAvailability
import app.chilifin.shared.discover.SeerrTitle

/**
 * Entry to Discover on the home page, next to the page title: no extra navigation tab and no
 * network request until it is clicked. Hidden without a signed-in account.
 */
@Composable
fun DiscoverHomeEntry(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    LocalDesktopDiscover.current ?: return
    val t = discoverStrings(LocalStrings.current)
    Surface(
        onClick = onOpen,
        color = ChillColors.surface,
        contentColor = ChillColors.text,
        shape = RoundedCornerShape(24.dp),
        modifier = modifier.pointerHoverIcon(PointerIcon.Hand),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(DiscoverIcons.Explore, null, tint = ChillColors.accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Column {
                Text(t.discover, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(t.discoverHint, color = ChillColors.text2, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * The Seerr part at the end of the search results: a button "Search Seerr for …" for the typed
 * text (the text goes to Seerr only on that click), then the titles Seerr found that are not
 * fully in the library yet. [onOpenDiscover] leads to the Discover page (sign-in, lists).
 */
fun LazyListScope.discoverSearchSection(query: String, margin: Dp, poster: Dp, onOpenDiscover: () -> Unit) {
    if (query.isBlank()) return
    item(key = "discover-seerr") { DiscoverSearchBlock(query, margin, poster, onOpenDiscover) }
}

/** [discoverSearchSection] outside a list, e.g. under "nothing found". */
@Composable
fun DiscoverSearchBlock(query: String, margin: Dp, poster: Dp, onOpenDiscover: () -> Unit) {
    val discover = LocalDesktopDiscover.current ?: return
    val text = query.trim()
    if (text.isEmpty()) return
    val t = discoverStrings(LocalStrings.current)
    val search by discover.tabSearch.collectAsState()
    val connection by discover.connection.collectAsState()
    val current = search?.takeIf { it.query == text }
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Row(Modifier.padding(horizontal = margin), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (current == null) t.notInLibrary else t.seerrResults,
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(12.dp))
            TextButton(onClick = onOpenDiscover) { Text(t.discover) }
        }
        Spacer(Modifier.height(8.dp))
        val notReady = connection is DiscoverConnection.NotConfigured || connection is DiscoverConnection.Failed
        when {
            current == null && notReady -> Column(Modifier.padding(horizontal = margin)) {
                val c = connection
                Text(if (c is DiscoverConnection.Failed) t.problem(c.problem) else t.notConfigured, color = ChillColors.text2)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onOpenDiscover) { Text(t.discover) }
            }
            current == null -> Box(Modifier.padding(horizontal = margin)) {
                OutlinedButton(onClick = { discover.searchFromTab(text) }, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)) {
                    Icon(DiscoverIcons.Explore, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(t.searchSeerrFor(text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            else -> when (val r = current.result) {
                Loaded.Loading -> Box(Modifier.padding(horizontal = margin).height(48.dp), contentAlignment = Alignment.CenterStart) {
                    CircularProgressIndicator(Modifier.size(28.dp))
                }
                is Loaded.Failed -> Box(Modifier.padding(horizontal = margin)) {
                    Retry(t.problem(r.problem), t.tryAgain) { discover.searchFromTab(text) }
                }
                is Loaded.Ready -> {
                    val shown = seerrSearchHits(r.value)
                    val ready = (connection as? DiscoverConnection.Ready)?.connection
                    if (shown.isEmpty() || ready == null) {
                        Text(t.nothingFoundInSeerr, color = ChillColors.text2, modifier = Modifier.padding(horizontal = margin))
                    } else {
                        LazyRow(contentPadding = PaddingValues(horizontal = margin), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(shown, key = { it.key }) { title -> SeerrCard(title, ready, poster, t) { discover.showDetails(title) } }
                        }
                    }
                }
            }
        }
    }
}

/** As on the phone: titles fully in the library are left out, the library search shows them already. */
fun seerrSearchHits(titles: List<SeerrTitle>): List<SeerrTitle> = titles.filter { it.availability != SeerrAvailability.AVAILABLE }
