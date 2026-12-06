package com.github.damontecres.wholphin.ui.handy

// chillfin: own file for the phone UI (phase 2), not from Wholphin.
// Settings of the phone (step 2.5): maximum quality on Wi-Fi and on mobile data.
// Since step 2.7 also whether downloads may use mobile data.

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.ui.formatMaxBitrate
import com.github.damontecres.wholphin.ui.launchIO
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class HandyEinstellungenViewModel
    @Inject
    constructor(
        private val qualitaet: HandyQualitaet,
    ) : ViewModel() {
        val wlan: StateFlow<Long?> = qualitaet.wlan.stateIn(viewModelScope, SharingStarted.Eagerly, null)
        val mobil: StateFlow<Long?> = qualitaet.mobil.stateIn(viewModelScope, SharingStarted.Eagerly, null)

        private val _netz = MutableStateFlow(qualitaet.netzJetzt())
        val netz: StateFlow<HandyNetz> = _netz

        fun netzPruefen() {
            _netz.value = qualitaet.netzJetzt()
        }

        fun setzen(
            netz: HandyNetz,
            wert: Long,
        ) {
            viewModelScope.launchIO { qualitaet.setzen(netz, wert) }
        }
    }

@Composable
fun HandyEinstellungenSeite(
    viewModel: HandyEinstellungenViewModel = hiltViewModel(),
    downloadsViewModel: HandyDownloadsViewModel = hiltViewModel(),
) {
    val navigator = handyNavigator()
    val wlan by viewModel.wlan.collectAsState()
    val mobil by viewModel.mobil.collectAsState()
    val netz by viewModel.netz.collectAsState()
    val mobilDownload by downloadsViewModel.mobilErlaubt.collectAsState()
    var auswahl by rememberSaveable { mutableStateOf<HandyNetz?>(null) }
    LifecycleResumeEffect(Unit) {
        viewModel.netzPruefen()
        onPauseOrDispose { }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { HandyKopf(stringResource(R.string.handy_settings), onZurueck = { navigator.zurueck() }) },
    ) { innen ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(innen)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                stringResource(R.string.handy_settings_quality),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
            )
            EinstellungZeile(
                titel = stringResource(R.string.handy_quality_wifi),
                wert = wlan?.let { bitrateText(it) } ?: "",
                onClick = { auswahl = HandyNetz.WLAN },
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            EinstellungZeile(
                titel = stringResource(R.string.handy_quality_mobile),
                wert = mobil?.let { bitrateText(it) } ?: "",
                onClick = { auswahl = HandyNetz.MOBIL },
            )
            Text(
                stringResource(R.string.handy_quality_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
            Text(
                stringResource(
                    R.string.handy_network_now,
                    stringResource(if (netz == HandyNetz.WLAN) R.string.handy_network_wifi else R.string.handy_network_mobile),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            Text(
                stringResource(R.string.handy_settings_downloads),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = mobilDownload,
                            role = Role.Switch,
                            onValueChange = { downloadsViewModel.mobilErlauben(it) },
                        ).heightIn(min = 64.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.handy_download_mobile), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.handy_download_mobile_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = mobilDownload, onCheckedChange = null)
            }
        }
    }

    auswahl?.let { fuer ->
        BitrateDialog(
            titel = stringResource(if (fuer == HandyNetz.WLAN) R.string.handy_quality_wifi else R.string.handy_quality_mobile),
            aktuell = if (fuer == HandyNetz.WLAN) wlan else mobil,
            onWahl = {
                viewModel.setzen(fuer, it)
                auswahl = null
            },
            onSchliessen = { auswahl = null },
        )
    }
}

@Composable
private fun EinstellungZeile(
    titel: String,
    wert: String,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(titel, style = MaterialTheme.typography.bodyLarge)
        Text(wert, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun BitrateDialog(
    titel: String,
    aktuell: Long?,
    onWahl: (Long) -> Unit,
    onSchliessen: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onSchliessen,
        title = { Text(titel) },
        text = {
            // A plain scrolling column: a lazy list inside AlertDialog trips over intrinsic measuring.
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                handyBitrateWahl.forEach { wert ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable { onWahl(wert) }
                                .padding(vertical = 2.dp),
                    ) {
                        RadioButton(selected = wert == aktuell, onClick = { onWahl(wert) })
                        Text(bitrateText(wert), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onSchliessen) { Text(stringResource(R.string.handy_cancel)) } },
    )
}

@Composable
private fun bitrateText(wert: Long): String =
    if (wert <= HANDY_UNBEGRENZT) stringResource(R.string.handy_quality_unlimited) else formatMaxBitrate(wert)
