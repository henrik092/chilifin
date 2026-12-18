package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// The phone's grid of a library, collection, genre or favorites tab: Wholphin's
// CollectionFolderViewModel loads the items page by page (ApiRequestPager); on top of it a bar
// with sort, filter, play all, shuffle, random item and grid/list, plus a letter jump. The
// phone's choices are stored in HandyAnsichtSpeicher (HandyFilter.kt), never in the TV's
// saved library display info (useSavedLibraryDisplayInfo = false).

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Badge
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.chilifin.player.browse.LibraryScope
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.filter.ItemFilterBy
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.CollectionFolderFilter
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.ui.components.CollectionFolderState
import com.github.damontecres.wholphin.ui.components.CollectionFolderViewModel
import com.github.damontecres.wholphin.ui.components.ViewOptionsPoster
import com.github.damontecres.wholphin.ui.data.SortAndDirection
import com.github.damontecres.wholphin.ui.data.getStringRes
import com.github.damontecres.wholphin.util.ApiRequestPager
import com.github.damontecres.wholphin.util.BlockingList
import com.github.damontecres.wholphin.util.DataLoadingState
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.successValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemSortBy
import timber.log.Timber
import java.util.UUID
import kotlin.random.Random

/** Parents whose children Wholphin's PlaylistCreator plays as a queue with filter and sort (not FOLDER). */
val handyListenQuellen = setOf(BaseItemKind.COLLECTION_FOLDER, BaseItemKind.USER_VIEW, BaseItemKind.BOX_SET, BaseItemKind.PLAYLIST)

/** What a phone grid shows and offers. */
data class HandyRasterQuelle(
    /** Distinguishes the ViewModels of different grids on the same page (tabs). */
    val name: String,
    /** Parent for the ViewModel; "" = none (whole server, e.g. favorites). */
    val itemId: String,
    /** Fixed part of the filter (types, genre ...); user filters come on top. */
    val basisFilter: GetItemsFilter,
    val rekursiv: Boolean,
    val sortOptionen: List<ItemSortBy>,
    val filterOptionen: List<ItemFilterBy<*>>,
    val standard: HandyAnsicht = HandyAnsicht(),
    /** Area for the stored view (with [itemId] and the user); null = only for this session. */
    val speicherBereich: String? = null,
    /** Parent for the possible filter values; null = whole server. */
    val filterEltern: UUID? = null,
    /** Shared [LibraryScope] when recursion and item types depend on active filters (e.g. home videos, folders). */
    val libraryScope: LibraryScope? = null,
) {
    /** Effective query filter and recursion for the user's chosen [nutzer] filter. */
    fun abfrage(nutzer: GetItemsFilter): HandyRasterAbfrage =
        libraryScope?.let { scope ->
            homeVideoBrowseQuery(scope, basisFilter, nutzer, filterOptionen)
        } ?: HandyRasterAbfrage(
            filter = mitNutzerFilter(basisFilter, nutzer, filterOptionen),
            rekursiv = rekursiv,
        )
}

/** A grid's ViewModel with the phone's view and its actions. */
class HandyRasterModell(
    val quelle: HandyRasterQuelle,
    val viewModel: CollectionFolderViewModel,
    val browse: HandyBrowseViewModel,
    ansichtZustand: MutableState<HandyAnsicht>,
    private val speichern: (HandyAnsicht) -> Unit,
    /** Creates a new ViewModel (the first step, loading the parent item, cannot be repeated). */
    val neuerVersuch: () -> Unit,
) {
    var ansicht by ansichtZustand
        private set

    private fun setzen(neu: HandyAnsicht) {
        ansicht = neu
        speichern(neu)
    }

    fun sortieren(sort: SortAndDirection) {
        setzen(ansicht.copy(sort = sort.sort, richtung = sort.direction))
        val abfrage = quelle.abfrage(ansicht.filter)
        viewModel.onSortChange(sort, abfrage.rekursiv, abfrage.filter)
    }

    fun filtern(nutzer: GetItemsFilter) {
        val nur = nurNutzerFilter(nutzer, quelle.filterOptionen)
        setzen(ansicht.copy(filter = nur))
        val abfrage = quelle.abfrage(nur)
        viewModel.onFilterChange(abfrage.filter, abfrage.rekursiv)
    }

    fun listeUmschalten() = setzen(ansicht.copy(liste = !ansicht.liste))

    /** Loads the list again with the same sort and filter (after an error). */
    fun nochmal() {
        val s = viewModel.state.value
        val abfrage = quelle.abfrage(ansicht.filter)
        viewModel.onSortChange(s.sortAndDirection, abfrage.rekursiv, abfrage.filter)
    }

    /** Fetches the loaded pages again in place (scroll position stays), e.g. after "watched". */
    suspend fun auffrischen() {
        val pager = viewModel.state.value.items.successValue as? ApiRequestPager<*> ?: return
        try {
            withContext(WholphinDispatchers.IO) { pager.refresh() }
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            Timber.w(ex, "ChiliFin: grid refresh failed")
        }
    }
}

private val ansichtSaver: Saver<MutableState<HandyAnsicht>, String> =
    Saver(
        save = { ansichtZuText(it.value) },
        restore = { text -> ansichtAusText(text)?.let { mutableStateOf(it) } },
    )

/** Creates (or finds again) the ViewModel of [quelle] with the stored phone view. */
@Composable
fun rememberHandyRaster(quelle: HandyRasterQuelle): HandyRasterModell {
    val context = LocalContext.current
    val browse = hiltViewModel<HandyBrowseViewModel>()
    val speicher = remember(context) { HandyAnsichtSpeicher.von(context) }
    val schluessel = quelle.speicherBereich?.let { ansichtSchluessel(browse.benutzerId, quelle.itemId, it) }
    val ansichtZustand =
        rememberSaveable(schluessel, quelle.name, saver = ansichtSaver) {
            val gespeichert = schluessel?.let { speicher.lesen(it) }
            mutableStateOf(bereinigteAnsicht(gespeichert, quelle.sortOptionen, quelle.standard))
        }
    var versuch by rememberSaveable(quelle.name) { mutableIntStateOf(0) }
    val ansicht = ansichtZustand.value
    val abfrage = quelle.abfrage(ansicht.filter)
    val viewModel =
        hiltViewModel<CollectionFolderViewModel, CollectionFolderViewModel.Factory>(
            key = "handy-${quelle.name}-${quelle.itemId}-$versuch",
        ) {
            it.create(
                itemId = quelle.itemId,
                initialSortAndDirection = ansicht.sortUndRichtung,
                recursive = abfrage.rekursiv,
                collectionFilter =
                    CollectionFolderFilter(
                        filter = abfrage.filter,
                        useSavedLibraryDisplayInfo = false,
                    ),
                useSeriesForPrimary = true,
                defaultViewOptions = ViewOptionsPoster,
            )
        }
    return remember(viewModel, ansichtZustand, schluessel) {
        HandyRasterModell(
            quelle = quelle,
            viewModel = viewModel,
            browse = browse,
            ansichtZustand = ansichtZustand,
            speichern = { neu -> schluessel?.let { speicher.schreiben(it, neu) } },
            neuerVersuch = { versuch++ },
        )
    }
}

/**
 * Bar, grid or list, letter jump and the empty/error states of [modell].
 * [abspielenId]: target of "play all" and "shuffle" (null hides them). [kopf]: own content above
 * the bar (e.g. a collection's header), gets the parent item. [breit]: wide tiles.
 */
@Composable
fun HandyRasterInhalt(
    modell: HandyRasterModell,
    breit: Boolean,
    sammlungsTyp: CollectionType?,
    modifier: Modifier = Modifier,
    abspielenId: UUID? = null,
    zufallErlaubt: Boolean = true,
    kopf: (@Composable (BaseItem?) -> Unit)? = null,
) {
    val state by modell.viewModel.state.collectAsState()
    BeiAenderung { modell.auffrischen() }
    // The parent item comes first; while it fails or loads, the list stays at Loading.
    when (val eltern = state.item) {
        DataLoadingState.Pending, DataLoadingState.Loading -> {
            HandyLaden(modifier)
            return
        }

        is DataLoadingState.Error -> {
            HandyFehler(
                stringResource(R.string.handy_error_library),
                onNochmal = modell.neuerVersuch,
                modifier = modifier,
                detail = eltern.localizedMessage,
            )
            return
        }

        is DataLoadingState.Success -> {}
    }
    val elternItem = state.item.successValue
    // Header and bar: inside the grid they scroll away with it (the grid has its own side padding).
    val oben: @Composable (Modifier) -> Unit = { m ->
        Column(m) {
            kopf?.invoke(elternItem)
            // Wholphin's PlaylistCreator cannot build a queue from a plain folder: no play all there.
            RasterLeiste(modell, state, abspielenId?.takeIf { elternItem?.type in handyListenQuellen }, zufallErlaubt, sammlungsTyp)
        }
    }
    val obenMitRand = Modifier.padding(horizontal = 16.dp)
    when (val items = state.items) {
        DataLoadingState.Pending, DataLoadingState.Loading -> {
            Column(modifier.fillMaxSize()) {
                oben(obenMitRand)
                HandyLaden(Modifier.weight(1f))
            }
        }

        is DataLoadingState.Error -> {
            Column(modifier.fillMaxSize()) {
                oben(obenMitRand)
                HandyFehler(
                    stringResource(R.string.handy_error_library),
                    detail = items.localizedMessage,
                    onNochmal = { modell.nochmal() },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        is DataLoadingState.Success -> {
            val liste = items.data
            if (liste.isEmpty()) {
                Column(modifier.fillMaxSize()) {
                    oben(obenMitRand)
                    LeereListe(modell, Modifier.weight(1f))
                }
            } else {
                RasterListe(modell, liste, state.sortAndDirection, breit, sammlungsTyp, oben, modifier)
            }
        }
    }
}

@Composable
private fun LeereListe(
    modell: HandyRasterModell,
    modifier: Modifier,
) {
    val gefiltert = aktiveFilter(modell.ansicht.filter, modell.quelle.filterOptionen) > 0
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(if (gefiltert) R.string.handy_browse_no_match else R.string.handy_empty),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (gefiltert) {
            TextButton(onClick = { modell.filtern(GetItemsFilter()) }) { Text(stringResource(R.string.handy_browse_reset_filters)) }
        }
    }
}

/**
 * Sort, filter, play all, shuffle, random and grid/list. Wraps onto a second line on narrow
 * screens instead of scrolling, so no button sits off-screen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RasterLeiste(
    modell: HandyRasterModell,
    state: CollectionFolderState,
    abspielenId: UUID?,
    zufallErlaubt: Boolean,
    sammlungsTyp: CollectionType?,
) {
    val navigator = handyNavigator()
    val scope = rememberCoroutineScope()
    var sortOffen by rememberSaveable { mutableStateOf(false) }
    var filterOffen by rememberSaveable { mutableStateOf(false) }
    val quelle = modell.quelle
    val liste = state.items.successValue
    FlowRow(
        itemVerticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
    ) {
        if (quelle.sortOptionen.size > 1) {
            AssistChip(
                onClick = { sortOffen = true },
                label = { Text(stringResource(getStringRes(state.sortAndDirection.sort))) },
                leadingIcon = {
                    Icon(
                        painterResource(R.drawable.handy_browse_sort),
                        contentDescription = stringResource(R.string.sort),
                        modifier = Modifier.size(AssistChipDefaults.IconSize),
                    )
                },
                shape = RoundedCornerShape(50),
            )
        }
        if (quelle.filterOptionen.isNotEmpty()) {
            val anzahl = aktiveFilter(modell.ansicht.filter, quelle.filterOptionen)
            FilterChip(
                selected = anzahl > 0,
                onClick = { filterOffen = true },
                label = { Text(stringResource(R.string.filter)) },
                leadingIcon = {
                    Icon(
                        painterResource(R.drawable.handy_browse_filter),
                        contentDescription = null,
                        modifier = Modifier.size(AssistChipDefaults.IconSize),
                    )
                },
                trailingIcon =
                    if (anzahl > 0) {
                        { Badge { Text(anzahl.toString()) } }
                    } else {
                        null
                    },
                shape = RoundedCornerShape(50),
            )
        }
        val nichtLeer = !liste.isNullOrEmpty()
        if (abspielenId != null) {
            // The queue follows the grid's filter and sort, as on the TV (CollectionFolderView).
            IconButton(
                onClick = { navigator.listeAbspielen(abspielenId, filter = state.filter, sortierung = state.sortAndDirection) },
                enabled = nichtLeer,
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = stringResource(R.string.handy_browse_play_all))
            }
            IconButton(onClick = { navigator.listeAbspielen(abspielenId, zufall = true, filter = state.filter) }, enabled = nichtLeer) {
                Icon(painterResource(R.drawable.handy_browse_shuffle), contentDescription = stringResource(R.string.shuffle))
            }
        }
        if (zufallErlaubt) {
            IconButton(
                enabled = nichtLeer,
                onClick = {
                    val l = liste as? BlockingList<BaseItem?> ?: return@IconButton
                    if (l.isEmpty()) return@IconButton
                    scope.launch {
                        try {
                            val item = withContext(WholphinDispatchers.IO) { l.getBlocking(Random.nextInt(l.size)) }
                            if (item != null) navigator.oeffnen(item, sammlungsTyp)
                        } catch (ex: CancellationException) {
                            throw ex
                        } catch (ex: Exception) {
                            Timber.w(ex, "ChiliFin: random item failed")
                        }
                    }
                },
            ) {
                Icon(painterResource(R.drawable.handy_browse_random), contentDescription = stringResource(R.string.handy_browse_random))
            }
        }
        IconButton(onClick = { modell.listeUmschalten() }) {
            if (modell.ansicht.liste) {
                Icon(painterResource(R.drawable.handy_browse_grid), contentDescription = stringResource(R.string.handy_browse_grid))
            } else {
                Icon(painterResource(R.drawable.handy_browse_list), contentDescription = stringResource(R.string.handy_browse_list))
            }
        }
    }
    if (sortOffen) {
        HandySortierBlatt(
            aktuell = state.sortAndDirection,
            optionen = quelle.sortOptionen,
            onWaehlen = { modell.sortieren(it) },
            onSchliessen = { sortOffen = false },
        )
    }
    if (filterOffen) {
        HandyFilterBlatt(
            aktuell = modell.ansicht.filter,
            optionen = quelle.filterOptionen,
            werte = { modell.browse.filterWerte(quelle.filterEltern, it) },
            onAnwenden = { modell.filtern(it) },
            onSchliessen = { filterOffen = false },
        )
    }
}

@Composable
private fun RasterListe(
    modell: HandyRasterModell,
    liste: List<BaseItem?>,
    sort: SortAndDirection,
    breit: Boolean,
    sammlungsTyp: CollectionType?,
    oben: @Composable (Modifier) -> Unit,
    modifier: Modifier,
) {
    val navigator = handyNavigator()
    val scope = rememberCoroutineScope()
    // One state per mode, so switching keeps both positions; the header counts as one entry.
    val gridState = rememberHandyGridState()
    val listState = rememberHandyListState()
    val onItem: (BaseItem) -> Unit = remember(navigator, sammlungsTyp) { { navigator.oeffnen(it, sammlungsTyp) } }
    val mitBuchstaben = buchstabenSprungMoeglich(sort) && liste.size > BUCHSTABEN_AB
    // Room for the letter bar at the right edge.
    val rechts = if (mitBuchstaben) 32.dp else 16.dp
    Box(modifier.fillMaxSize()) {
        if (modell.ansicht.liste) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = rechts, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "oben", contentType = "oben") { oben(Modifier) }
                // Accessing liste[index] loads the missing page in the background.
                items(count = liste.size, contentType = { "zeile" }) { index ->
                    val item = liste[index]
                    HandyListenZeile(
                        item = item,
                        onClick = onItem,
                        untertitel = item?.let { rasterUntertitel(it, sammlungsTyp) },
                        breit = breit,
                    )
                }
            }
        } else {
            val wideGrid = breit || remember(liste) { isVideoOnlyGrid(liste) }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(if (wideGrid) 160.dp else 104.dp),
                state = gridState,
                contentPadding = PaddingValues(start = 16.dp, end = rechts, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "oben", span = { GridItemSpan(maxLineSpan) }, contentType = "oben") { oben(Modifier) }
                items(count = liste.size, contentType = { "kachel" }) { index ->
                    val item = liste[index]
                    HandyKachel(
                        item = item,
                        breit = if (item == null) wideGrid else breit,
                        onClick = onItem,
                        untertitel = item?.let { rasterUntertitel(it, sammlungsTyp) },
                        // Room for the episode title below a narrow poster.
                        untertitelZeilen = if (!breit && item?.type == BaseItemKind.EPISODE) 2 else 1,
                    )
                }
            }
        }
        if (mitBuchstaben) {
            var sprung by remember { mutableStateOf<Job?>(null) }
            HandyBuchstabenLeiste(
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 4.dp, top = 56.dp, bottom = 24.dp),
            ) { buchstabe ->
                sprung?.cancel()
                sprung =
                    scope.launch {
                        val position =
                            try {
                                modell.viewModel.positionOfLetter(buchstabe)
                            } catch (ex: CancellationException) {
                                throw ex
                            } catch (ex: Exception) {
                                Timber.w(ex, "ChiliFin: letter position failed")
                                null
                            } ?: return@launch
                        // +1: the header entry above the items
                        val ziel = (position + 1).coerceIn(0, liste.size)
                        if (modell.ansicht.liste) springen(listState, ziel) else springen(gridState, ziel)
                    }
            }
        }
    }
}

private suspend fun springen(
    state: LazyGridState,
    index: Int,
) = state.scrollToItem(index)

private suspend fun springen(
    state: LazyListState,
    index: Int,
) = state.scrollToItem(index)

/** The letter bar only appears for lists longer than this. */
private const val BUCHSTABEN_AB = 30

/** Narrow bar # A ... Z at the right edge; tapping or dragging jumps to the letter. */
@Composable
fun HandyBuchstabenLeiste(
    modifier: Modifier = Modifier,
    onBuchstabe: (Char) -> Unit,
) {
    val buchstaben = stringResource(R.string.jump_letters)
    var aktiv by remember { mutableStateOf<Char?>(null) }
    var hoehe by remember { mutableIntStateOf(0) }
    // [neu]: a new touch always jumps, also to the letter tapped last (while dragging only changes count).
    fun waehlen(
        y: Float,
        neu: Boolean = false,
    ) {
        val b = buchstabeBei(y, hoehe.toFloat(), buchstaben) ?: return
        if (neu || b != aktiv) {
            aktiv = b
            onBuchstabe(b)
        }
    }
    Column(
        verticalArrangement = Arrangement.SpaceEvenly,
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            modifier
                .fillMaxHeight()
                .width(24.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.6f))
                .pointerInput(buchstaben) {
                    hoehe = size.height
                    // Highlighted while pressed; a finished tap clears it (a drag clears it at its end).
                    detectTapGestures(onPress = { p ->
                        waehlen(p.y, neu = true)
                        if (tryAwaitRelease()) aktiv = null
                    })
                }.pointerInput(buchstaben) {
                    hoehe = size.height
                    detectVerticalDragGestures(
                        onDragStart = { waehlen(it.y) },
                        onDragEnd = { aktiv = null },
                        onDragCancel = { aktiv = null },
                    ) { change, _ -> waehlen(change.position.y) }
                },
    ) {
        buchstaben.forEach { b ->
            Text(
                b.toString(),
                fontSize = 10.sp,
                lineHeight = 10.sp,
                fontWeight = if (b == aktiv) FontWeight.Bold else FontWeight.Normal,
                color = if (b == aktiv) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Below a tile or row of a grid: an episode shows "S1 · E3 · episode title", because its title
 * line is the series' name and its poster the series' poster; everything else [jahrOderAnzahl].
 */
@Composable
private fun rasterUntertitel(
    item: BaseItem,
    collectionType: CollectionType?,
): String? =
    when {
        // Jellyfin's child count includes photos that the phone cannot show.
        collectionType == CollectionType.HOMEVIDEOS && isFolderLike(item.type) -> stringResource(R.string.handy_home_video_folder)
        item.type == BaseItemKind.EPISODE -> folgenTitelText(item)
        else -> jahrOderAnzahl(item)
    }

/** Year/duration for videos and movies, number of items for folders, photo albums and collections. */
@Composable
fun jahrOderAnzahl(item: BaseItem): String? =
    when (item.type) {
        BaseItemKind.FOLDER, BaseItemKind.PHOTO_ALBUM, BaseItemKind.BOX_SET, BaseItemKind.PLAYLIST -> {
            item.data.childCount?.let { pluralStringResource(R.plurals.handy_items_count, it, it) }
        }

        BaseItemKind.EPISODE -> {
            folgenText(item)
        }

        BaseItemKind.VIDEO -> {
            videoTileSubtitle(item)
        }

        else -> {
            item.data.productionYear?.toString()
        }
    }
