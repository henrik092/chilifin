package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (phase 2), not from Wholphin.
// Data comes unchanged from Wholphin's HomeViewModel (the same rows as on the TV).

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.chilifin.player.usesVideoThumbnail
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.CurrentUser
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.HomeRowConfig
import com.github.damontecres.wholphin.data.model.HomeRowViewOptions
import com.github.damontecres.wholphin.ui.AspectRatio
import com.github.damontecres.wholphin.ui.LocalImageUrlService
import com.github.damontecres.wholphin.ui.main.HomeState
import com.github.damontecres.wholphin.ui.main.HomeViewModel
import com.github.damontecres.wholphin.ui.main.settings.Library
import com.github.damontecres.wholphin.util.DataLoadingState
import com.github.damontecres.wholphin.util.HomeRowLoadingState
import com.github.damontecres.wholphin.util.LoadingState
import com.github.damontecres.wholphin.util.successValue
import kotlinx.coroutines.delay
import com.github.damontecres.wholphin.ui.nav.Destination
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ImageType
import kotlin.time.Duration.Companion.milliseconds

/**
 * Home page after draft B, "overview": header with search field and account, filter chips
 * below. "All" shows the home rows, one chip per library shows its items.
 */
@Composable
fun HandyStartSeite(
    current: CurrentUser,
    bibliotheken: DataLoadingState<List<Library>>,
    onBenutzerWechseln: () -> Unit,
    onServerWechseln: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    OnPageVisitOrItemChange { viewModel.init() }
    val state by viewModel.state.collectAsState()
    val navigator = handyNavigator()
    val onItem: (BaseItem) -> Unit = remember(navigator) { { navigator.startOeffnen(it) } }
    val onAbspielen: (BaseItem) -> Unit = remember(navigator) { { navigator.abspielen(it) } }
    // null = "All", otherwise the ID of the chosen library
    var gewaehlt by rememberSaveable { mutableStateOf<String?>(null) }
    val onBibliothekWaehlen: (String?) -> Unit = { gewaehlt = it }
    val geladeneBibliotheken = bibliotheken.successValue
    val liste = geladeneBibliotheken.orEmpty()
    val gewaehlteBibliothek = liste.firstOrNull { it.itemId.toString() == gewaehlt }
    // Henrik's wish (2026-12-06): back on a library chip first returns to "All" instead of
    // leaving the app. Only while the home page is the only open page.
    BackHandler(enabled = gewaehlteBibliothek != null && navigator.nurStart) { gewaehlt = null }
    // Each chip keeps its own scroll position.
    val chipZustand = rememberSaveableStateHolder()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(Modifier.background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
                StartKopf(current, onBenutzerWechseln, onServerWechseln, { navigator.einstellungenOeffnen() }) {
                    navigator.reiterWaehlen(HandyReiter.SUCHE)
                }
                FilterChips(liste, gewaehlt, onBibliothekWaehlen)
            }
        },
    ) { innen ->
        chipZustand.SaveableStateProvider(gewaehlt ?: "alles") {
            if (gewaehlteBibliothek != null) {
                HandyRaster(
                    id = gewaehlteBibliothek.itemId,
                    sammlungsTyp = gewaehlteBibliothek.collectionType,
                    modifier = Modifier.padding(innen),
                )
            } else {
                Alles(
                    state = state,
                    innen = innen,
                    bibliotheken = geladeneBibliotheken,
                    onBibliothekWaehlen = onBibliothekWaehlen,
                    onItem = onItem,
                    onAbspielen = onAbspielen,
                    onNeuLaden = { viewModel.init() },
                )
            }
        }
    }
}

@Composable
private fun StartKopf(
    current: CurrentUser,
    onBenutzerWechseln: () -> Unit,
    onServerWechseln: () -> Unit,
    onEinstellungen: () -> Unit,
    onSuche: () -> Unit,
) {
    var menueOffen by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
    ) {
        Text("ChiliFin", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        // Looks like a search field, but opens the "Search" tab with the keyboard.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier =
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .clickable(onClick = onSuche)
                    .padding(horizontal = 12.dp),
        ) {
            Icon(
                Icons.Default.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Text(stringResource(R.string.handy_search_field), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FernZielKnopf()
        Box {
            IconButton(onClick = { menueOffen = true }) {
                Icon(Icons.Default.AccountCircle, contentDescription = stringResource(R.string.handy_account))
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
                    text = { Text(stringResource(R.string.handy_switch_user)) },
                    onClick = {
                        menueOffen = false
                        onBenutzerWechseln()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.handy_switch_server)) },
                    onClick = {
                        menueOffen = false
                        onServerWechseln()
                    },
                )
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.handy_settings)) },
                    onClick = {
                        menueOffen = false
                        onEinstellungen()
                    },
                )
            }
        }
    }
}

@Composable
private fun FilterChips(
    bibliotheken: List<Library>,
    gewaehlt: String?,
    onWaehlen: (String?) -> Unit,
) {
    val alle = stringResource(R.string.handy_all)
    val chips =
        remember(bibliotheken, alle) {
            listOf<Pair<String?, String>>(null to alle) + bibliotheken.map { it.itemId.toString() to it.name }
        }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(chips, key = { it.first ?: "alles" }, contentType = { "chip" }) { (id, name) ->
            val aktiv = id == gewaehlt
            FilterChip(
                selected = aktiv,
                onClick = { onWaehlen(id) },
                label = { Text(name, fontWeight = if (aktiv) FontWeight.Bold else FontWeight.Normal) },
                shape = HandyChipForm,
                colors =
                    FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        labelColor = MaterialTheme.colorScheme.onSurface,
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                border =
                    FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = aktiv,
                        borderColor = MaterialTheme.colorScheme.outline,
                    ),
            )
        }
    }
}

/** "All" chip: the home rows, with library shortcuts when the rows are empty. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Alles(
    state: HomeState,
    innen: PaddingValues,
    bibliotheken: List<Library>?,
    onBibliothekWaehlen: (String?) -> Unit,
    onItem: (BaseItem) -> Unit,
    onAbspielen: (BaseItem) -> Unit,
    onNeuLaden: () -> Unit,
) {
    when (val laden = state.loadingState) {
        LoadingState.Pending, LoadingState.Loading -> {
            HandyLaden(Modifier.padding(innen))
        }

        is LoadingState.Error -> {
            HandyFehler(
                stringResource(R.string.handy_error_home),
                onNeuLaden,
                Modifier.padding(innen),
                detail = laden.localizedMessage,
            )
        }

        LoadingState.Success -> {
            // The page refreshes on every return; the indicator only shows for a pull or when a
            // refresh takes noticeably long (leftover of step 2.3).
            val laedt = state.refreshState == LoadingState.Loading
            var gezogen by remember { mutableStateOf(false) }
            var lange by remember { mutableStateOf(false) }
            LaunchedEffect(laedt) {
                lange = false
                if (laedt) {
                    delay(LADEANZEIGE_NACH)
                    lange = true
                } else {
                    gezogen = false
                }
            }
            // A pull whose refresh never starts must not spin forever.
            val laedtJetzt by rememberUpdatedState(laedt)
            LaunchedEffect(gezogen) {
                if (gezogen) {
                    delay(LADEANZEIGE_NACH * 2)
                    if (!laedtJetzt) gezogen = false
                }
            }
            PullToRefreshBox(
                isRefreshing = gezogen || (laedt && lange),
                onRefresh = {
                    gezogen = true
                    onNeuLaden()
                },
                modifier = Modifier.fillMaxSize().padding(innen),
            ) {
                val leereStartBibliotheken =
                    bibliotheken?.takeIf {
                        state.refreshState == LoadingState.Success &&
                            state.homeRows.all { reihe ->
                                reihe is HomeRowLoadingState.Success && reihe.items.none { it != null && it.type != BaseItemKind.PHOTO }
                            }
                    }
                Reihen(state.homeRows, leereStartBibliotheken, onBibliothekWaehlen, onItem, onAbspielen)
            }
        }
    }
}

/** A refresh shorter than this shows no indicator (unless the user pulled). */
private val LADEANZEIGE_NACH = 800.milliseconds

private fun istWeiterschauen(row: HomeRowConfig?) =
    row is HomeRowConfig.ContinueWatching ||
        row is HomeRowConfig.NextUp ||
        row is HomeRowConfig.ContinueWatchingCombined

@Composable
private fun Reihen(
    reihen: List<HomeRowLoadingState>,
    leereStartBibliotheken: List<Library>?,
    onBibliothekWaehlen: (String?) -> Unit,
    onItem: (BaseItem) -> Unit,
    onAbspielen: (BaseItem) -> Unit,
) {
    // The first continue-watching row gets the big card at the top, as in the draft.
    val ersteWeiter =
        remember(reihen) {
            reihen.indexOfFirst {
                it is HomeRowLoadingState.Success && istWeiterschauen(it.rowType) && it.items.any { i -> i != null }
            }
        }
    val listState = rememberHandyListState()
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(if (leereStartBibliotheken != null) 8.dp else 20.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (leereStartBibliotheken != null) {
            leereStartseite(leereStartBibliotheken, onBibliothekWaehlen)
            return@LazyColumn
        }
        reihen.forEachIndexed { index, reihe ->
            when (reihe) {
                is HomeRowLoadingState.Success -> {
                    // Mixed albums also appear in Latest. The phone has no photo viewer.
                    val items = reihe.items.mapNotNull { item -> item?.takeUnless { it.type == BaseItemKind.PHOTO } }
                    if (items.isEmpty()) return@forEachIndexed
                    if (index == ersteWeiter) {
                        item(key = "weiter-$index", contentType = "weiter") {
                            Column(
                                Modifier.padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                val zeile = HandyWeiterZeile.von(reihe.rowType)
                                GrosseKarte(items.first(), reihe.title.getString(), zeile, onItem, onAbspielen)
                                items.drop(1).take(4).forEach { WeiterZeile(it, zeile, onItem, onAbspielen) }
                                if (items.size > 5 || reihe.showViewMore) MehrKnopf(reihe)
                            }
                        }
                    } else if (istWeiterschauen(reihe.rowType)) {
                        item(key = "liste-$index", contentType = "liste") {
                            Column(
                                Modifier.padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                ReihenTitel(reihe.title.getString(), mehr = reihe.takeIf { items.size > 5 || it.showViewMore })
                                val zeile = HandyWeiterZeile.von(reihe.rowType)
                                items.take(5).forEach { WeiterZeile(it, zeile, onItem, onAbspielen) }
                            }
                        }
                    } else {
                        item(key = "reihe-$index", contentType = "reihe") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                ReihenTitel(
                                    reihe.title.getString(),
                                    Modifier.padding(horizontal = 16.dp),
                                    mehr = reihe.takeIf { it.showViewMore },
                                )
                                PosterReihe(items, reihe.viewOptions, onItem)
                            }
                        }
                    }
                }

                is HomeRowLoadingState.Pending, is HomeRowLoadingState.Loading -> {
                    item(key = "laden-$index", contentType = "laden") {
                        Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
                    }
                }

                is HomeRowLoadingState.Error -> {
                    item(key = "fehler-$index", contentType = "fehler") {
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            ReihenTitel(reihe.title.getString())
                            Text(
                                stringResource(R.string.handy_error_row),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            HandyFehlerDetail(reihe.localizedMessage)
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.leereStartseite(
    bibliotheken: List<Library>,
    onBibliothekWaehlen: (String?) -> Unit,
) {
    if (bibliotheken.isEmpty()) {
        item(key = "start-leer") {
            Text(
                stringResource(R.string.handy_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
        return
    }
    item(key = "start-bibliotheken") {
        ReihenTitel(stringResource(R.string.handy_home_libraries), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    }
    items(bibliotheken, key = { "start-bibliothek-${it.itemId}" }, contentType = { "start-bibliothek" }) { bibliothek ->
        ListItem(
            headlineContent = { Text(bibliothek.name) },
            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier =
                Modifier
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button) { onBibliothekWaehlen(bibliothek.itemId.toString()) },
        )
    }
}

/** Row title; with [mehr] a "View all" link opens the whole row as a grid. */
@Composable
fun ReihenTitel(
    titel: String,
    modifier: Modifier = Modifier,
    mehr: HomeRowLoadingState.Success? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.fillMaxWidth()) {
        Text(
            titel,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (mehr?.rowType != null) MehrKnopf(mehr)
    }
}

/** "View all" for a home row; only rows with a known config can be opened as a grid. */
@Composable
private fun MehrKnopf(reihe: HomeRowLoadingState.Success) {
    val config = reihe.rowType ?: return
    val navigator = handyNavigator()
    val titel = reihe.title.getString()
    TextButton(onClick = { navigator.hinzufuegen(HandyZeileMehrZiel(titel, config, neueNr())) }) {
        Text(stringResource(R.string.handy_browse_view_all))
    }
}

@Composable
private fun GrosseKarte(
    item: BaseItem,
    ueberschrift: String,
    zeile: HandyWeiterZeile,
    onItem: (BaseItem) -> Unit,
    onAbspielen: (BaseItem) -> Unit,
) {
    val urls = LocalImageUrlService.current
    val hintergrund =
        remember(item) { urls.getItemImageUrl(item, ImageType.BACKDROP, fillWidth = 1080) }
    val bild = hintergrund ?: breitesBild(item)
    val bildAnfrage = handyBildAnfrage(bild, 1080, 675)
    val aktionen = handyAktionen()
    // Flatter in landscape, otherwise the card fills the whole screen.
    val quer = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(if (quer) 3.6f else 16f / 10f)
            .clip(HandyGrosseForm)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .combinedClickable(
                onClick = { onItem(item) },
                onLongClick = { aktionen.oeffnen(item, zeile) },
            ),
    ) {
        PhoneTileArtwork(
            model = bildAnfrage,
            kind = item.type,
            contentDescription = null,
            contentScale = if (usesVideoThumbnail(item.type.name)) ContentScale.Fit else ContentScale.Crop,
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
                    HandyFortschritt(
                        wert = it,
                        modifier = Modifier.width(110.dp).height(4.dp),
                        spur = Color.White.copy(alpha = 0.25f),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable { onAbspielen(item) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = stringResource(R.string.handy_play),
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
    zeile: HandyWeiterZeile,
    onItem: (BaseItem) -> Unit,
    onAbspielen: (BaseItem) -> Unit,
) {
    val aktionen = handyAktionen()
    val bildAnfrage = handyBildAnfrage(breitesBild(item), 480, 270)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(HandyKachelForm)
                .combinedClickable(
                    onClick = { onItem(item) },
                    onLongClick = { aktionen.oeffnen(item, zeile) },
                ),
    ) {
        PhoneTileArtwork(
            model = bildAnfrage,
            kind = item.type,
            contentDescription = null,
            contentScale = if (usesVideoThumbnail(item.type.name)) ContentScale.Fit else ContentScale.Crop,
            compactFallback = true,
            modifier =
                Modifier
                    .width(104.dp)
                    .aspectRatio(16f / 9f)
                    .clip(HandyKleineForm)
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
                HandyFortschritt(
                    wert = it,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable { onAbspielen(item) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = stringResource(R.string.handy_play), modifier = Modifier.size(22.dp))
        }
    }
}

/**
 * Horizontal row of tiles (home page, library "Recommended" tab). Genres and studios appear as
 * name cards. Long press opens the item menu; [zeile] for continue-watching / next-up rows.
 */
@Composable
fun PosterReihe(
    items: List<BaseItem>,
    optionen: HomeRowViewOptions,
    onItem: (BaseItem) -> Unit,
    zeile: HandyWeiterZeile = HandyWeiterZeile.KEINE,
) {
    val urls = LocalImageUrlService.current
    val aktionen = handyAktionen()
    val rowState = rememberHandyRowState()
    LazyRow(
        state = rowState,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Index in the key: a row may list the same item twice.
        itemsIndexed(
            items,
            key = { index, item -> "$index-${item.id}" },
            contentType = { _, item ->
                when {
                    item.type in namensKartenTypen -> {
                        "name"
                    }

                    isWidePosterRowItem(item, optionen) -> {
                        "breit"
                    }

                    else -> {
                        "poster"
                    }
                }
            },
        ) { _, item ->
            if (item.type in namensKartenTypen) {
                NamensKarte(
                    item.name ?: "",
                    item.imageUrlOverride ?: breitesBild(item),
                    Modifier.width(200.dp),
                ) { onItem(item) }
                return@itemsIndexed
            }
            val folge = item.type == BaseItemKind.EPISODE
            val breit = isWidePosterRowItem(item, optionen)
            val bild =
                if (breit) {
                    breitesBild(item)
                } else {
                    remember(item, folge, optionen.useSeries) {
                        urls.getItemImageUrl(
                            item,
                            ImageType.PRIMARY,
                            fillWidth = 300,
                            useSeriesForPrimary = if (folge) optionen.useSeries else null,
                        )
                    }
                }
            val bildAnfrage =
                if (breit) {
                    handyBildAnfrage(bild, 480, 270)
                } else {
                    handyBildAnfrage(bild, 300, 450)
                }
            Column(Modifier.width(if (breit) 200.dp else 112.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(if (breit) 16f / 9f else 2f / 3f)
                        .clip(HandyKachelForm)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .combinedClickable(
                            onClick = { onItem(item) },
                            onLongClick = { aktionen.oeffnen(item, zeile) },
                        ),
                ) {
                    PhoneTileArtwork(
                        model = bildAnfrage,
                        kind = item.type,
                        contentDescription = item.title ?: item.name,
                        contentScale = if (usesVideoThumbnail(item.type.name)) ContentScale.Fit else ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (item.type == BaseItemKind.VIDEO) {
                        fortschritt(item)?.let {
                            HandyFortschritt(
                                it,
                                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(6.dp),
                                spur = Color.Black.copy(alpha = 0.5f),
                            )
                        }
                        KachelMarke(item, Modifier.align(Alignment.TopEnd).padding(6.dp))
                    }
                }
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

private fun isWidePosterRowItem(
    item: BaseItem,
    optionen: HomeRowViewOptions,
): Boolean =
    usesVideoThumbnail(item.type.name) ||
        (if (item.type == BaseItemKind.EPISODE) optionen.episodeAspectRatio else optionen.aspectRatio) == AspectRatio.WIDE

/** Items shown as name cards instead of posters. */
private val namensKartenTypen = setOf(BaseItemKind.GENRE, BaseItemKind.MUSIC_GENRE, BaseItemKind.STUDIO)

/**
 * Opens an item of a home or recommended row: genres and studios open their page scoped to the
 * library Wholphin attached to them (destinationOverride), channels play at once (as on the TV),
 * everything else as usual.
 */
fun HandyNavigator.startOeffnen(
    item: BaseItem,
    sammlungsTyp: CollectionType? = null,
) {
    when (item.type) {
        BaseItemKind.GENRE, BaseItemKind.MUSIC_GENRE, BaseItemKind.STUDIO -> {
            val ziel = item.destinationOverride as? Destination.FilteredCollection
            val art = if (item.type == BaseItemKind.STUDIO) HandyFilterArt.STUDIO else HandyFilterArt.GENRE
            hinzufuegen(
                HandyGefiltertZiel(
                    art,
                    item.id,
                    item.name ?: "",
                    ziel?.collectionType?.takeIf { it != CollectionType.UNKNOWN } ?: sammlungsTyp,
                    neueNr(),
                    elternId = ziel?.itemId,
                ),
            )
        }

        BaseItemKind.TV_CHANNEL -> {
            hinzufuegen(HandyZiel.Abspielen(item.id, 0L, neueNr()))
        }

        BaseItemKind.PROGRAM -> {
            val kanal = item.data.channelId
            if (kanal != null) hinzufuegen(HandyZiel.Abspielen(kanal, 0L, neueNr())) else oeffnen(item, sammlungsTyp)
        }

        else -> {
            oeffnen(item, sammlungsTyp)
        }
    }
}
