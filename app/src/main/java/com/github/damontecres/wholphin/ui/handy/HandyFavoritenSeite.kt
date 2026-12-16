package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Favorites page as the TV's FavoritesPage: one tab per item type that has favorites (movies,
// shows, episodes, videos, collections, playlists, people), each a grid with sort and filter.
// Not Wholphin's FavoritesViewModel: it depends on the TV's nav drawer state and saves its sort
// and filter for the TV.

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.chilifin.player.usesVideoThumbnail
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.filter.DefaultForFavoritesFilterOptions
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.data.model.GetItemsFilterOverride
import com.github.damontecres.wholphin.ui.formatTypeName
import com.github.damontecres.wholphin.util.DataLoadingState
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import timber.log.Timber

@Serializable
data object HandyFavoritenZiel : HandyZiel.EigeneSeite {
    @Composable
    override fun Inhalt() {
        HandyFavoritenSeite()
    }
}

/** Grid source of one favorites tab (whole server, only favorites of [typ]). */
fun favoritenQuelle(typ: BaseItemKind): HandyRasterQuelle =
    if (typ == BaseItemKind.PERSON) {
        // People come from /Persons: no sort, no filters (as on the TV).
        HandyRasterQuelle(
            name = "favoriten-${typ.serialName}",
            itemId = "",
            basisFilter = GetItemsFilter(favorite = true, override = GetItemsFilterOverride.PERSON),
            rekursiv = true,
            sortOptionen = emptyList(),
            filterOptionen = emptyList(),
        )
    } else {
        HandyRasterQuelle(
            name = "favoriten-${typ.serialName}",
            itemId = "",
            basisFilter = GetItemsFilter(favorite = true, includeItemTypes = listOf(typ)),
            rekursiv = true,
            sortOptionen = sortOptionenFuerTyp(typ),
            filterOptionen = DefaultForFavoritesFilterOptions,
            speicherBereich = "favoriten-${typ.serialName}",
        )
    }

@Composable
private fun HandyFavoritenSeite() {
    val navigator = handyNavigator()
    val browse = hiltViewModel<HandyBrowseViewModel>()
    var typen by rememberSaveable { mutableStateOf<List<BaseItemKind>?>(null) }
    var fehler by rememberSaveable { mutableStateOf<String?>(null) }
    var versuch by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(versuch) {
        if (typen != null) return@LaunchedEffect
        fehler = null
        try {
            typen = browse.favoritenVorhanden()
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            Timber.e(ex, "ChiliFin: favorite types failed")
            fehler = ex.localizedMessage ?: ""
        }
    }
    // A favorite of a new type added elsewhere (or the last of a type removed) changes the tabs.
    BeiAenderung {
        try {
            typen = browse.favoritenVorhanden()
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            Timber.w(ex, "ChiliFin: favorite types refresh failed")
        }
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { HandyKopf(stringResource(R.string.favorites), onZurueck = { navigator.zurueck() }) },
    ) { innen ->
        val m = Modifier.padding(innen)
        val liste = typen
        when {
            fehler != null -> {
                HandyFehler(stringResource(R.string.handy_browse_error_favorites), { versuch++ }, m, detail = fehler)
            }

            liste == null -> {
                HandyLaden(m)
            }

            liste.isEmpty() -> {
                Box(m.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.handy_browse_no_favorites), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            else -> {
                var gewaehlt by rememberSaveable { mutableIntStateOf(0) }
                val index = gewaehlt.coerceIn(0, liste.lastIndex)
                val halter = rememberSaveableStateHolder()
                Column(m.fillMaxSize()) {
                    PrimaryScrollableTabRow(
                        selectedTabIndex = index,
                        edgePadding = 12.dp,
                        containerColor = MaterialTheme.colorScheme.background,
                    ) {
                        liste.forEachIndexed { i, typ ->
                            Tab(
                                selected = i == index,
                                onClick = { gewaehlt = i },
                                text = { Text(stringResource(formatTypeName(typ))) },
                            )
                        }
                    }
                    val typ = liste[index]
                    halter.SaveableStateProvider(typ.serialName) {
                        val modell = rememberHandyRaster(favoritenQuelle(typ))
                        HandyRasterInhalt(
                            modell = modell,
                            breit = typ == BaseItemKind.EPISODE || usesVideoThumbnail(typ.name),
                            sammlungsTyp = if (typ == BaseItemKind.MOVIE) CollectionType.MOVIES else null,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            zufallErlaubt = typ != BaseItemKind.PERSON,
                        )
                    }
                }
            }
        }
    }
}
