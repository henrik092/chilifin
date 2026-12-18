package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI, not from Wholphin.
// History page (Henrik 2026-12-07): everything played, also finished titles, grouped by day,
// the last played first. Opened from the library tab below "Favorites". The TV has the same page
// in its nav drawer (HistoryPage), the PC app in its side bar.
// Pictures (Henrik 2026-12-12): posters as in the movie and series grids, an episode shows the
// poster of its series (PosterArt.kt) with the series' name, "S1 · E3 · episode title" and the
// time on own lines. Home and music videos keep their landscape picture.

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.chilifin.player.usesVideoThumbnail
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.services.VerlaufService
import com.github.damontecres.wholphin.services.nachTagGruppieren
import com.github.damontecres.wholphin.services.zuletztGespielt
import com.github.damontecres.wholphin.ui.verlaufTagText
import com.github.damontecres.wholphin.ui.verlaufZeitText
import com.github.damontecres.wholphin.util.WholphinDispatchers
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.jellyfin.sdk.model.api.BaseItemKind
import timber.log.Timber
import javax.inject.Inject

@Serializable
data object HandyVerlaufZiel : HandyZiel.EigeneSeite {
    @Composable
    override fun Inhalt() {
        HandyVerlaufSeite()
    }
}

sealed interface VerlaufZustand {
    data object Laedt : VerlaufZustand

    data class Fertig(
        val eintraege: List<BaseItem>,
    ) : VerlaufZustand

    data class Fehler(
        val meldung: String?,
    ) : VerlaufZustand
}

@HiltViewModel
class HandyVerlaufViewModel
    @Inject
    constructor(
        private val serverRepository: ServerRepository,
        private val verlaufService: VerlaufService,
    ) : ViewModel() {
        private val _zustand = MutableStateFlow<VerlaufZustand>(VerlaufZustand.Laedt)
        val zustand: StateFlow<VerlaufZustand> = _zustand
        private var laufend: Job? = null

        /** Loads the history; with [still] the old list stays on screen while loading and on errors. */
        fun laden(still: Boolean = false) {
            laufend?.cancel()
            val alt = _zustand.value as? VerlaufZustand.Fertig
            if (!still || alt == null) _zustand.value = VerlaufZustand.Laedt
            laufend =
                viewModelScope.launch {
                    try {
                        val eintraege =
                            withContext(WholphinDispatchers.IO) {
                                val nutzer = serverRepository.currentUser?.id ?: error("no user")
                                verlaufService.laden(nutzer)
                            }
                        _zustand.value = VerlaufZustand.Fertig(eintraege)
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        ensureActive()
                        Timber.e(ex, "chilifin: history not loaded")
                        if (!still || alt == null) _zustand.value = VerlaufZustand.Fehler(ex.localizedMessage)
                    }
                }
        }
    }

@Composable
private fun HandyVerlaufSeite(viewModel: HandyVerlaufViewModel = hiltViewModel()) {
    val navigator = handyNavigator()
    val zustand by viewModel.zustand.collectAsState()
    // Loads on every visit (e.g. back from the player) and keeps the list meanwhile.
    OnPageVisitOrItemChange { viewModel.laden(still = true) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { HandyKopf(stringResource(R.string.chilifin_history), onZurueck = { navigator.zurueck() }) },
    ) { innen ->
        when (val z = zustand) {
            VerlaufZustand.Laedt -> {
                HandyLaden(Modifier.padding(innen))
            }

            is VerlaufZustand.Fehler -> {
                HandyFehler(
                    stringResource(R.string.chilifin_history_error),
                    { viewModel.laden() },
                    Modifier.padding(innen),
                    detail = z.meldung,
                )
            }

            is VerlaufZustand.Fertig -> {
                val tage = remember(z.eintraege) { nachTagGruppieren(z.eintraege, ::zuletztGespielt) }
                LazyColumn(
                    state = rememberHandyListState(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    modifier = Modifier.fillMaxSize().padding(innen),
                ) {
                    if (tage.isEmpty()) {
                        item(contentType = "leer") {
                            Text(
                                stringResource(R.string.chilifin_history_empty),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 24.dp),
                            )
                        }
                    }
                    tage.forEach { tag ->
                        item(key = "t" + tag.tag, contentType = "tag") {
                            Text(
                                verlaufTagText(tag.tag),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 16.dp, bottom = 6.dp),
                            )
                        }
                        items(tag.eintraege, key = { "e" + tag.tag + it.id }, contentType = { "eintrag" }) { item ->
                            val folge = if (item.type == BaseItemKind.EPISODE) folgenTitelText(item) else null
                            HandyListenZeile(
                                item = item,
                                onClick = { navigator.oeffnen(it) },
                                untertitel = folge ?: item.data.productionYear?.toString(),
                                zusatz = zuletztGespielt(item)?.let { verlaufZeitText(it) },
                                breit = usesVideoThumbnail(item.type.name) || item.type == BaseItemKind.MUSIC_VIDEO,
                            )
                        }
                    }
                }
            }
        }
    }
}
