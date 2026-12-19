@file:UseSerializers(UUIDSerializer::class)

package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Playlist page as the TV's PlaylistDetails: play all, shuffle, tap plays from that entry,
// remove (with confirmation) and move up/down if the user may edit the playlist. Items in the
// playlist's own order from Wholphin's CollectionFolderViewModel; edits with the same SDK calls
// as Wholphin's PlaylistViewModel (HandyBrowseViewModel).

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.ui.toServerString
import com.github.damontecres.wholphin.util.DataLoadingState
import com.github.damontecres.wholphin.util.canEditEntry
import com.github.damontecres.wholphin.util.successValue
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.serializer.UUIDSerializer
import java.util.UUID

@Serializable
data class HandyPlaylistZiel(
    val id: UUID,
    val nr: Long,
) : HandyZiel.EigeneSeite {
    override fun ohneNr(): HandyZiel = copy(nr = 0)

    @Composable
    override fun Inhalt() {
        HandyPlaylistSeite(id)
    }
}

/**
 * Playlist entries in the playlist's order (no sort or filter: "play from here" passes the
 * position, which must match the order the player uses).
 */
fun playlistQuelle(id: UUID) =
    HandyRasterQuelle(
        name = "playlist",
        itemId = id.toServerString(),
        basisFilter = GetItemsFilter(),
        rekursiv = false,
        sortOptionen = emptyList(),
        filterOptionen = emptyList(),
        standard = HandyAnsicht(sort = ItemSortBy.DEFAULT, richtung = SortOrder.ASCENDING),
    )

/** New position of an entry moved one step up or down; null if it is already at that end. */
fun verschobenerIndex(
    index: Int,
    nachOben: Boolean,
    anzahl: Int,
): Int? {
    val neu = if (nachOben) index - 1 else index + 1
    return neu.takeIf { it in 0 until anzahl && index in 0 until anzahl }
}

@Composable
private fun HandyPlaylistSeite(id: UUID) {
    val navigator = handyNavigator()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val modell = rememberHandyRaster(playlistQuelle(id))
    val browse = modell.browse
    val state by modell.viewModel.state.collectAsState()
    val bearbeitbar by produceState(false, id) { value = browse.playlistBearbeitbar(id) }
    var entfernen by remember { mutableStateOf<BaseItem?>(null) }
    // While a change runs, the menus are locked so two moves cannot overlap.
    var aendert by remember { mutableStateOf(false) }
    BeiAenderung { modell.auffrischen() }

    val nachAenderung: (Boolean) -> Unit = { ok ->
        if (!ok) Toast.makeText(context, context.getString(R.string.handy_browse_error_playlist), Toast.LENGTH_SHORT).show()
        scope.launch {
            modell.auffrischen()
            aendert = false
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { HandyKopf(state.item.successValue?.name ?: "", onZurueck = { navigator.zurueck() }) },
    ) { innen ->
        val m = Modifier.padding(innen)
        when (val eltern = state.item) {
            DataLoadingState.Pending, DataLoadingState.Loading -> {
                HandyLaden(m)
                return@Scaffold
            }

            is DataLoadingState.Error -> {
                HandyFehler(stringResource(R.string.handy_error_library), modell.neuerVersuch, m, detail = eltern.localizedMessage)
                return@Scaffold
            }

            is DataLoadingState.Success -> {}
        }
        when (val items = state.items) {
            DataLoadingState.Pending, DataLoadingState.Loading -> {
                HandyLaden(m)
            }

            is DataLoadingState.Error -> {
                HandyFehler(stringResource(R.string.handy_error_library), { modell.nochmal() }, m, detail = items.localizedMessage)
            }

            is DataLoadingState.Success -> {
                val liste = items.data
                LazyColumn(
                    state = rememberHandyListState(),
                    contentPadding = PaddingValues(start = 16.dp, end = 4.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = m.fillMaxSize(),
                ) {
                    item(key = "kopf", contentType = "kopf") {
                        Column(Modifier.padding(end = 12.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                pluralStringResource(R.plurals.handy_items_count, liste.size, liste.size),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(onClick = { navigator.listeAbspielen(id) }, enabled = liste.isNotEmpty()) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                                    Text(stringResource(R.string.handy_browse_play_all), Modifier.padding(start = 6.dp))
                                }
                                FilledTonalButton(onClick = { navigator.listeAbspielen(id, zufall = true) }, enabled = liste.isNotEmpty()) {
                                    Icon(painterResource(R.drawable.handy_browse_shuffle), contentDescription = null)
                                    Text(stringResource(R.string.shuffle), Modifier.padding(start = 6.dp))
                                }
                            }
                            if (liste.isEmpty()) {
                                Text(stringResource(R.string.handy_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    items(count = liste.size, contentType = { "eintrag" }) { index ->
                        val item = liste[index]
                        HandyListenZeile(
                            item = item,
                            // Tap plays the playlist from this entry, as on the TV.
                            onClick = { navigator.listeAbspielen(id, startIndex = index) },
                            untertitel = item?.let { jahrOderAnzahl(it) },
                            breit = true,
                        ) {
                            if (bearbeitbar && item != null && liste.canEditEntry(item)) {
                                EintragMenue(
                                    gesperrt = aendert,
                                    nachOben = verschobenerIndex(index, true, liste.size),
                                    nachUnten = verschobenerIndex(index, false, liste.size),
                                    onVerschieben = { neu ->
                                        aendert = true
                                        browse.inPlaylistVerschieben(id, item, index, neu, nachAenderung)
                                    },
                                    onEntfernen = { entfernen = item },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    entfernen?.let { item ->
        AlertDialog(
            onDismissRequest = { entfernen = null },
            title = { Text(stringResource(R.string.handy_browse_remove_title)) },
            text = { Text(stringResource(R.string.handy_browse_remove_text, item.title ?: item.name ?: "")) },
            confirmButton = {
                TextButton(onClick = {
                    entfernen = null
                    aendert = true
                    browse.ausPlaylistEntfernen(id, item, nachAenderung)
                }) { Text(stringResource(R.string.handy_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { entfernen = null }) { Text(stringResource(R.string.handy_cancel)) }
            },
        )
    }
}

@Composable
private fun EintragMenue(
    gesperrt: Boolean,
    nachOben: Int?,
    nachUnten: Int?,
    onVerschieben: (Int) -> Unit,
    onEntfernen: () -> Unit,
) {
    var offen by remember { mutableStateOf(false) }
    Box(contentAlignment = Alignment.Center) {
        IconButton(onClick = { offen = true }, enabled = !gesperrt) {
            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.handy_browse_more))
        }
        DropdownMenu(expanded = offen, onDismissRequest = { offen = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.handy_browse_move_up)) },
                leadingIcon = { Icon(Icons.Default.KeyboardArrowUp, contentDescription = null) },
                enabled = nachOben != null,
                onClick = {
                    offen = false
                    nachOben?.let(onVerschieben)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.handy_browse_move_down)) },
                leadingIcon = { Icon(Icons.Default.KeyboardArrowDown, contentDescription = null) },
                enabled = nachUnten != null,
                onClick = {
                    offen = false
                    nachUnten?.let(onVerschieben)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.remove_from_playlist)) },
                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                onClick = {
                    offen = false
                    onEntfernen()
                },
            )
        }
    }
}
