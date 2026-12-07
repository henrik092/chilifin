@file:UseSerializers(UUIDSerializer::class)

package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Items of one genre or studio (the TV's FilteredCollection page): grid with sort and filter.
// Scoped to a library when it is known, otherwise to the whole server and the library type.

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.github.damontecres.wholphin.data.filter.DefaultForGenresFilterOptions
import com.github.damontecres.wholphin.data.filter.DefaultForStudiosFilterOptions
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.ui.toServerString
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.serializer.UUIDSerializer
import java.util.UUID

/** What a [HandyGefiltertZiel] page filters by. */
enum class HandyFilterArt { GENRE, STUDIO }

@Serializable
data class HandyGefiltertZiel(
    val art: HandyFilterArt,
    val id: UUID,
    val name: String,
    /** Type of the library the genre/studio was opened from, if known. */
    val sammlungsTyp: CollectionType?,
    val nr: Long,
    /** The library the genre/studio was opened from, if known; null = whole server. */
    val elternId: UUID? = null,
) : HandyZiel.EigeneSeite {
    override fun ohneNr(): HandyZiel = copy(nr = 0)

    @Composable
    override fun Inhalt() {
        val navigator = handyNavigator()
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = { HandyKopf(name, onZurueck = { navigator.zurueck() }) },
        ) { innen ->
            val modell = rememberHandyRaster(gefiltertQuelle(this))
            HandyRasterInhalt(
                modell = modell,
                breit = breiteKacheln(sammlungsTyp),
                sammlungsTyp = sammlungsTyp,
                modifier = Modifier.padding(innen),
            )
        }
    }
}

/**
 * Grid source of a genre or studio page. The view is stored per library and kind (like the TV's
 * "<library>_genres"), not per genre.
 */
fun gefiltertQuelle(ziel: HandyGefiltertZiel): HandyRasterQuelle {
    val typen = typenFuer(ziel.sammlungsTyp)
    val basis =
        when (ziel.art) {
            HandyFilterArt.GENRE -> GetItemsFilter(genres = listOf(ziel.id), includeItemTypes = typen)
            HandyFilterArt.STUDIO -> GetItemsFilter(studios = listOf(ziel.id), includeItemTypes = typen)
        }
    return HandyRasterQuelle(
        name = "gefiltert-${ziel.art}-${ziel.id}",
        itemId = ziel.elternId?.toServerString() ?: "",
        basisFilter = basis,
        rekursiv = true,
        sortOptionen = sortOptionenFuer(ziel.sammlungsTyp),
        filterOptionen =
            when (ziel.art) {
                HandyFilterArt.GENRE -> DefaultForGenresFilterOptions
                HandyFilterArt.STUDIO -> DefaultForStudiosFilterOptions
            },
        speicherBereich = if (ziel.art == HandyFilterArt.GENRE) "genres" else "studios",
        filterEltern = ziel.elternId,
    )
}
