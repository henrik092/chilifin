package com.github.damontecres.wholphin.ui.handy

// chillfin: eigene Datei für die Handy-Oberfläche (Phase 2), nicht aus Wholphin.
// Daten kommen unverändert aus Wholphins HomeViewModel (dieselben Reihen wie am Fernseher).

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.data.CurrentUser
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.HomeRowConfig
import com.github.damontecres.wholphin.data.model.HomeRowViewOptions
import com.github.damontecres.wholphin.ui.AspectRatio
import com.github.damontecres.wholphin.ui.LocalImageUrlService
import com.github.damontecres.wholphin.ui.main.HomeViewModel
import com.github.damontecres.wholphin.util.HomeRowLoadingState
import com.github.damontecres.wholphin.util.LoadingState
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import kotlin.time.Duration

/** Startseite nach Entwurf B „Übersicht“. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HandyStartSeite(
    current: CurrentUser,
    onBenutzerWechseln: () -> Unit,
    onServerWechseln: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    LaunchedEffect(Unit) { viewModel.init() }
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val spaeter: (BaseItem) -> Unit = {
        // Detailseiten und Abspielen auf dem Handy kommen in Schritt 2.3 und 2.4.
        Toast.makeText(context, "${it.title ?: it.name}: Detailseite kommt im nächsten Schritt", Toast.LENGTH_SHORT).show()
    }
    var menueOffen by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("chillfin", fontWeight = FontWeight.Bold) },
                actions = {
                    Box {
                        IconButton(onClick = { menueOffen = true }) {
                            Icon(Icons.Default.AccountCircle, contentDescription = "Konto")
                        }
                        DropdownMenu(expanded = menueOffen, onDismissRequest = { menueOffen = false }) {
                            Text(
                                current.user.name ?: "",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Benutzer wechseln") },
                                onClick = {
                                    menueOffen = false
                                    onBenutzerWechseln()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Server wechseln") },
                                onClick = {
                                    menueOffen = false
                                    onServerWechseln()
                                },
                            )
                        }
                    }
                },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
            )
        },
    ) { innen ->
        when (val laden = state.loadingState) {
            LoadingState.Pending, LoadingState.Loading -> {
                HandyLaden(Modifier.padding(innen))
            }

            is LoadingState.Error -> {
                Column(
                    Modifier.fillMaxSize().padding(innen).padding(20.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(laden.localizedMessage, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { viewModel.init() }) { Text("Nochmal versuchen") }
                }
            }

            LoadingState.Success -> {
                PullToRefreshBox(
                    isRefreshing = state.refreshState == LoadingState.Loading,
                    onRefresh = { viewModel.init() },
                    modifier = Modifier.fillMaxSize().padding(innen),
                ) {
                    Reihen(state.homeRows, onItem = spaeter)
                }
            }
        }
    }
}

private fun istWeiterschauen(row: HomeRowConfig?) =
    row is HomeRowConfig.ContinueWatching ||
        row is HomeRowConfig.NextUp ||
        row is HomeRowConfig.ContinueWatchingCombined

@Composable
private fun Reihen(
    reihen: List<HomeRowLoadingState>,
    onItem: (BaseItem) -> Unit,
) {
    // Die erste Weiterschauen-Reihe bekommt oben die große Karte, wie im Entwurf.
    val ersteWeiter =
        reihen.indexOfFirst {
            it is HomeRowLoadingState.Success && istWeiterschauen(it.rowType) && it.items.any { i -> i != null }
        }
    LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        reihen.forEachIndexed { index, reihe ->
            when (reihe) {
                is HomeRowLoadingState.Success -> {
                    val items = reihe.items.filterNotNull()
                    if (items.isEmpty()) return@forEachIndexed
                    if (index == ersteWeiter) {
                        item(key = "weiter-$index") {
                            Column(
                                Modifier.padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                GrosseKarte(items.first(), reihe.title.getString(), onItem)
                                items.drop(1).take(4).forEach { WeiterZeile(it, onItem) }
                            }
                        }
                    } else if (istWeiterschauen(reihe.rowType)) {
                        item(key = "liste-$index") {
                            Column(
                                Modifier.padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                ReihenTitel(reihe.title.getString())
                                items.take(5).forEach { WeiterZeile(it, onItem) }
                            }
                        }
                    } else {
                        item(key = "reihe-$index") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                ReihenTitel(reihe.title.getString(), Modifier.padding(horizontal = 16.dp))
                                PosterReihe(items, reihe.viewOptions, onItem)
                            }
                        }
                    }
                }

                is HomeRowLoadingState.Pending, is HomeRowLoadingState.Loading -> {
                    item(key = "laden-$index") {
                        Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
                    }
                }

                is HomeRowLoadingState.Error -> {
                    item(key = "fehler-$index") {
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            ReihenTitel(reihe.title.getString())
                            Text(
                                reihe.localizedMessage,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReihenTitel(
    titel: String,
    modifier: Modifier = Modifier,
) {
    Text(
        titel,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        modifier = modifier,
    )
}

/** Querformat-Bild: bei Folgen das Bild der Folge, sonst Thumb oder Hintergrund. */
@Composable
private fun breitesBild(item: BaseItem): String? {
    val urls = LocalImageUrlService.current
    return remember(item) {
        if (item.type == BaseItemKind.EPISODE) {
            urls.getItemImageUrl(item, ImageType.PRIMARY, fillWidth = 480, useSeriesForPrimary = false)
        } else {
            urls.getItemImageUrl(item, ImageType.THUMB, fillWidth = 480)
        }
    }
}

private fun folgenText(item: BaseItem): String? {
    val d = item.data
    val teile = mutableListOf<String>()
    if (item.type == BaseItemKind.EPISODE) {
        d.parentIndexNumber?.let { teile.add("S$it") }
        d.indexNumber?.let { teile.add("F$it") }
    } else {
        d.productionYear?.let { teile.add(it.toString()) }
    }
    val rest = item.timeRemainingOrRuntime
    if (rest != null && rest > Duration.ZERO) {
        val min = rest.inWholeMinutes.coerceAtLeast(1)
        teile.add(if (item.playbackPosition > Duration.ZERO) "noch $min min" else "$min min")
    }
    return teile.joinToString(" · ").ifBlank { null }
}

private fun fortschritt(item: BaseItem): Float? =
    item.data.userData
        ?.playedPercentage
        ?.toFloat()
        ?.div(100f)
        ?.takeIf { it > 0f }

@Composable
private fun GrosseKarte(
    item: BaseItem,
    ueberschrift: String,
    onItem: (BaseItem) -> Unit,
) {
    val urls = LocalImageUrlService.current
    val hintergrund =
        remember(item) { urls.getItemImageUrl(item, ImageType.BACKDROP, fillWidth = 1080) }
    val bild = hintergrund ?: breitesBild(item)
    // Im Querformat flacher, sonst füllt die Karte den ganzen Bildschirm.
    val quer = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(if (quer) 3f else 16f / 10f)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable { onItem(item) },
    ) {
        AsyncImage(
            model = bild,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.35f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.85f),
                    ),
                ),
        )
        Row(
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.align(Alignment.BottomStart).padding(14.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    ueberschrift.uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    item.title ?: item.name ?: "",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                folgenText(item)?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f))
                }
                fortschritt(item)?.let {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { it },
                        modifier = Modifier.width(110.dp).height(4.dp).clip(CircleShape),
                        trackColor = Color.White.copy(alpha = 0.25f),
                        drawStopIndicator = {},
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable { onItem(item) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = "Abspielen",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
    }
}

@Composable
private fun WeiterZeile(
    item: BaseItem,
    onItem: (BaseItem) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { onItem(item) },
    ) {
        AsyncImage(
            model = breitesBild(item),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier =
                Modifier
                    .width(104.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                item.title ?: item.name ?: "",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            folgenText(item)?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            fortschritt(item)?.let {
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { it },
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    drawStopIndicator = {},
                )
            }
        }
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable { onItem(item) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = "Abspielen", modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun PosterReihe(
    items: List<BaseItem>,
    optionen: HomeRowViewOptions,
    onItem: (BaseItem) -> Unit,
) {
    val urls = LocalImageUrlService.current
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(items) { item ->
            val folge = item.type == BaseItemKind.EPISODE
            val breit = (if (folge) optionen.episodeAspectRatio else optionen.aspectRatio) == AspectRatio.WIDE
            val bild =
                if (breit) {
                    breitesBild(item)
                } else {
                    remember(item) {
                        urls.getItemImageUrl(
                            item,
                            ImageType.PRIMARY,
                            fillWidth = 300,
                            useSeriesForPrimary = if (folge) optionen.useSeries else null,
                        )
                    }
                }
            Column(Modifier.width(if (breit) 200.dp else 112.dp)) {
                AsyncImage(
                    model = bild,
                    contentDescription = item.title ?: item.name,
                    contentScale = ContentScale.Crop,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(if (breit) 16f / 9f else 2f / 3f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .clickable { onItem(item) },
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    item.title ?: item.name ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
