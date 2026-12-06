@file:UseSerializers(UUIDSerializer::class)

package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Collection (box set) page as the TV's CollectionDetails: header with image, overview, play
// all and shuffle; below the items with sort and filter. Items come from Wholphin's
// CollectionFolderViewModel (not CollectionViewModel: that one saves sort/filter for the TV and
// plays the theme song).

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.filter.DefaultPlaylistItemsOptions
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.ui.LocalImageUrlService
import com.github.damontecres.wholphin.ui.data.BoxSetSortOptions
import com.github.damontecres.wholphin.ui.data.SortAndDirection
import com.github.damontecres.wholphin.ui.toServerString
import com.github.damontecres.wholphin.util.successValue
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.serializer.UUIDSerializer
import java.util.UUID

@Serializable
data class HandySammlungZiel(
    val id: UUID,
    val nr: Long,
) : HandyZiel.EigeneSeite {
    override fun ohneNr(): HandyZiel = copy(nr = 0)

    @Composable
    override fun Inhalt() {
        val navigator = handyNavigator()
        val modell = rememberHandyRaster(sammlungQuelle(id))
        val state by modell.viewModel.state.collectAsState()
        val titel = state.item.successValue?.name ?: ""
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = { HandyKopf(titel, onZurueck = { navigator.zurueck() }) },
        ) { innen ->
            HandyRasterInhalt(
                modell = modell,
                breit = false,
                sammlungsTyp = null,
                modifier = Modifier.padding(innen),
                // Play all / shuffle follow the active filter and sort, as on the TV.
                kopf = { sammlung -> if (sammlung != null) SammlungKopf(sammlung, state.filter, state.sortAndDirection) },
            )
        }
    }
}

/** Items of a collection in the collection's own order by default (TV: "Default"). */
fun sammlungQuelle(id: UUID) =
    HandyRasterQuelle(
        name = "sammlung",
        itemId = id.toServerString(),
        basisFilter = GetItemsFilter(),
        rekursiv = false,
        sortOptionen = BoxSetSortOptions,
        filterOptionen = DefaultPlaylistItemsOptions,
        standard = HandyAnsicht(sort = ItemSortBy.DEFAULT, richtung = SortOrder.ASCENDING),
        speicherBereich = "sammlung",
        filterEltern = id,
    )

@Composable
private fun SammlungKopf(
    sammlung: BaseItem,
    filter: GetItemsFilter,
    sortierung: SortAndDirection,
) {
    val navigator = handyNavigator()
    val urls = LocalImageUrlService.current
    val bild = remember(sammlung) { urls.getItemImageUrl(sammlung, ImageType.BACKDROP, fillWidth = 1080) } ?: breitesBild(sammlung)
    val quer = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(if (quer) 3.6f else 16f / 9f)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer),
        ) {
            AsyncImage(model = bild, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        val zeile =
            listOfNotNull(
                sammlung.data.productionYear?.toString(),
                sammlung.data.childCount?.let { pluralStringResource(R.plurals.handy_items_count, it, it) },
            ).joinToString(" · ")
        if (zeile.isNotBlank()) {
            Text(zeile, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { navigator.listeAbspielen(sammlung.id, filter = filter, sortierung = sortierung) }) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Text(stringResource(R.string.handy_browse_play_all), Modifier.padding(start = 6.dp))
            }
            FilledTonalButton(onClick = { navigator.listeAbspielen(sammlung.id, zufall = true, filter = filter) }) {
                Icon(painterResource(R.drawable.handy_browse_shuffle), contentDescription = null)
                Text(stringResource(R.string.shuffle), Modifier.padding(start = 6.dp))
            }
        }
        Ueberblick(sammlung.data.overview)
    }
}

/** Overview with "more" on tap (4 lines collapsed). */
@Composable
fun Ueberblick(text: String?) {
    if (text.isNullOrBlank()) return
    var offen by rememberSaveable { mutableStateOf(false) }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = if (offen) Int.MAX_VALUE else 4,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clickable { offen = !offen },
    )
}
