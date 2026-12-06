package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Bottom sheets for sort and filter of a phone grid (replaces the TV's SortByButton and
// FilterByButton menus). Filter changes are collected and applied with one button, so the grid
// loads once instead of after every chip.

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.filter.FavoriteFilter
import com.github.damontecres.wholphin.data.filter.FilterValueOption
import com.github.damontecres.wholphin.data.filter.ItemFilterBy
import com.github.damontecres.wholphin.data.filter.PlayedFilter
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.ui.data.SortAndDirection
import com.github.damontecres.wholphin.ui.data.getStringRes
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder

/** Sort field and direction. Choosing a field applies it at once. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HandySortierBlatt(
    aktuell: SortAndDirection,
    optionen: List<ItemSortBy>,
    onWaehlen: (SortAndDirection) -> Unit,
    onSchliessen: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onSchliessen, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Text(
                stringResource(R.string.handy_browse_sort_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            // Direction does not matter for random and the server's own order.
            val richtungEgal = aktuell.sort == ItemSortBy.RANDOM || aktuell.sort == ItemSortBy.DEFAULT
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                listOf(SortOrder.ASCENDING, SortOrder.DESCENDING).forEachIndexed { index, richtung ->
                    SegmentedButton(
                        selected = aktuell.direction == richtung,
                        enabled = !richtungEgal,
                        onClick = { onWaehlen(aktuell.copy(direction = richtung)) },
                        shape = SegmentedButtonDefaults.itemShape(index, 2),
                    ) {
                        Text(
                            stringResource(
                                if (richtung == SortOrder.ASCENDING) R.string.handy_browse_ascending else R.string.handy_browse_descending,
                            ),
                        )
                    }
                }
            }
            LazyColumn {
                items(optionen, key = { it.name }) { sort ->
                    val gewaehlt = sort == aktuell.sort
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onWaehlen(aktuell.copy(sort = sort))
                                    onSchliessen()
                                }.padding(horizontal = 20.dp, vertical = 14.dp),
                    ) {
                        Text(
                            stringResource(getStringRes(sort)),
                            fontWeight = if (gewaehlt) FontWeight.Bold else FontWeight.Normal,
                            color = if (gewaehlt) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        if (gewaehlt) Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

/**
 * All [optionen] as sections with chips. Sections with server values load them when opened
 * ([werte]). "Reset" clears all of them; [onAnwenden] gets the new filter.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HandyFilterBlatt(
    aktuell: GetItemsFilter,
    optionen: List<ItemFilterBy<*>>,
    werte: suspend (ItemFilterBy<*>) -> List<FilterValueOption>,
    onAnwenden: (GetItemsFilter) -> Unit,
    onSchliessen: () -> Unit,
) {
    var entwurf by remember(aktuell) { mutableStateOf(aktuell) }
    ModalBottomSheet(onDismissRequest = onSchliessen, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.navigationBarsPadding()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
            ) {
                Text(
                    stringResource(R.string.filter),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { entwurf = entwurf.delete(optionen) },
                    enabled = aktiveFilter(entwurf, optionen) > 0,
                ) { Text(stringResource(R.string.reset)) }
            }
            LazyColumn(
                contentPadding = PaddingValues(bottom = 8.dp),
                modifier = Modifier.weight(1f, fill = false),
            ) {
                items(optionen, key = { it.toString() }) { option ->
                    FilterAbschnitt(option, entwurf, werte) { entwurf = it }
                    HorizontalDivider()
                }
            }
            Button(
                onClick = {
                    onAnwenden(entwurf)
                    onSchliessen()
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            ) { Text(stringResource(R.string.handy_browse_apply)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterAbschnitt(
    option: ItemFilterBy<*>,
    entwurf: GetItemsFilter,
    werte: suspend (ItemFilterBy<*>) -> List<FilterValueOption>,
    onAendern: (GetItemsFilter) -> Unit,
) {
    val aktiv = option.get(entwurf) != null
    // Sections with a value start open; the others open on tap and only then ask the server.
    var offen by rememberSaveable(option.toString()) { mutableStateOf(aktiv || option !in serverFilter) }
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable { offen = !offen }
                    .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Text(
                stringResource(option.stringRes),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (aktiv) FontWeight.Bold else FontWeight.Normal,
                color = if (aktiv) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Icon(
                if (offen) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (offen) {
            var liste by remember(option) { mutableStateOf<List<FilterValueOption>?>(festeWerte(option)) }
            LaunchedEffect(option) {
                if (liste == null) liste = werte(option)
            }
            when (val l = liste) {
                null -> {
                    Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    }
                }

                else -> {
                    if (l.isEmpty()) {
                        Text(
                            stringResource(R.string.handy_browse_no_values),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(start = 20.dp, bottom = 12.dp),
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
                        ) {
                            l.forEach { wert ->
                                val schluessel = wertFuerFilter(option, wert)
                                FilterChip(
                                    selected = istGewaehlt(entwurf, option, schluessel),
                                    onClick = { onAendern(umschalten(entwurf, option, schluessel)) },
                                    label = { Text(chipText(option, wert)) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun chipText(
    option: ItemFilterBy<*>,
    wert: FilterValueOption,
): String =
    when (option) {
        PlayedFilter, FavoriteFilter -> {
            stringResource(if (wert.value == true) R.string.handy_browse_yes else R.string.handy_browse_no)
        }

        else -> {
            wert.name
        }
    }
