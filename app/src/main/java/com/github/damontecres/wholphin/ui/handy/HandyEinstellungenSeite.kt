package com.github.damontecres.wholphin.ui.handy

// chillfin: own file for the phone UI (phase 2), not from Wholphin.
// Settings of the phone. Since the feature-parity work a hub with sections that open own pages
// (HandyEinstellungenBereiche.kt and others). The quality page holds the limits per network
// (step 2.5) and whether downloads may use mobile data (step 2.7).

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import com.github.damontecres.wholphin.BuildConfig
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.ui.formatMaxBitrate
import com.github.damontecres.wholphin.ui.launchIO
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.Serializable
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

/** A section of the settings hub. */
private data class Bereich(
    val titel: Int,
    val text: Int,
    val symbol: ImageVector? = null,
    @param:DrawableRes val drawable: Int? = null,
    val ziel: HandyZiel,
)

/** The settings hub, opened from the account menu on the home page. */
@Composable
fun HandyEinstellungenSeite() {
    val navigator = handyNavigator()
    val bereiche =
        buildList {
            add(Bereich(R.string.handy_settings_playback, R.string.handy_settings_playback_text, Icons.Default.PlayArrow, ziel = HandyWiedergabeEinstellungenZiel))
            add(Bereich(R.string.handy_settings_quality, R.string.handy_settings_quality_text, Icons.Default.Settings, ziel = HandyQualitaetEinstellungenZiel))
            add(Bereich(R.string.handy_settings_subtitles_audio, R.string.handy_settings_subtitles_audio_text, Icons.Default.Create, ziel = HandyUntertitelEinstellungenZiel))
            add(Bereich(R.string.handy_settings_player, R.string.handy_settings_player_text, Icons.Default.Build, ziel = HandySpielerEinstellungenZiel))
            add(Bereich(R.string.handy_theme_title, R.string.handy_theme_description, Icons.Default.Star, ziel = HandyDesignZiel))
            add(Bereich(R.string.user_interface_language, R.string.handy_settings_ui_language_text, drawable = R.drawable.handy_language, ziel = HandySpracheZiel))
            add(Bereich(R.string.handy_settings_home, R.string.handy_settings_home_text, Icons.Default.Home, ziel = HandyStartseiteAnpassenZiel))
            add(Bereich(R.string.handy_settings_account, R.string.handy_settings_account_text, Icons.Default.Lock, ziel = HandyKontoEinstellungenZiel))
            if (BuildConfig.DISCOVER_ENABLED) {
                add(Bereich(R.string.handy_settings_seerr, R.string.handy_settings_seerr_text, Icons.Default.Search, ziel = HandySeerrEinrichtenZiel))
            }
            add(Bereich(R.string.handy_settings_storage, R.string.handy_settings_storage_text, Icons.Default.Delete, ziel = HandySpeicherEinstellungenZiel))
            add(Bereich(R.string.handy_settings_about, R.string.handy_settings_about_text, Icons.Default.Info, ziel = HandyUeberEinstellungenZiel))
        }
    HandyEinstellungenRahmen(stringResource(R.string.handy_settings)) {
        bereiche.forEach { bereich ->
            item(key = bereich.titel) {
                BereichZeile(bereich) { navigator.hinzufuegen(bereich.ziel) }
            }
        }
    }
}

@Composable
private fun BereichZeile(
    bereich: Bereich,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .heightIn(min = 72.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        if (bereich.symbol != null) {
            Icon(bereich.symbol, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        } else if (bereich.drawable != null) {
            Icon(painterResource(bereich.drawable), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(bereich.titel), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(bereich.text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Quality per network and downloads over mobile data (the former settings page). */
@Serializable
data object HandyQualitaetEinstellungenZiel : HandyZiel.EigeneSeite {
    @Composable
    override fun Inhalt() {
        HandyQualitaetSeite()
    }
}

@Composable
private fun HandyQualitaetSeite(
    viewModel: HandyEinstellungenViewModel = hiltViewModel(),
    downloadsViewModel: HandyDownloadsViewModel = hiltViewModel(),
) {
    val wlan by viewModel.wlan.collectAsState()
    val mobil by viewModel.mobil.collectAsState()
    val netz by viewModel.netz.collectAsState()
    val mobilDownload by downloadsViewModel.mobilErlaubt.collectAsState()
    var auswahl by rememberSaveable { mutableStateOf<HandyNetz?>(null) }
    LifecycleResumeEffect(Unit) {
        viewModel.netzPruefen()
        onPauseOrDispose { }
    }

    HandyEinstellungenRahmen(stringResource(R.string.handy_settings_quality)) {
        item(key = "wlan") {
            HandyWertZeile(
                titel = stringResource(R.string.handy_quality_wifi),
                wert = wlan?.let { bitrateText(it) } ?: "",
                onClick = { auswahl = HandyNetz.WLAN },
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        }
        item(key = "mobil") {
            HandyWertZeile(
                titel = stringResource(R.string.handy_quality_mobile),
                wert = mobil?.let { bitrateText(it) } ?: "",
                onClick = { auswahl = HandyNetz.MOBIL },
            )
        }
        item(key = "hinweis") {
            HandyHinweis(stringResource(R.string.handy_quality_hint))
            HandyHinweis(
                stringResource(
                    R.string.handy_network_now,
                    stringResource(if (netz == HandyNetz.WLAN) R.string.handy_network_wifi else R.string.handy_network_mobile),
                ),
            )
        }
        item(key = "downloads") {
            HandyAbschnitt(stringResource(R.string.handy_settings_downloads))
            HandySchalterZeile(
                titel = stringResource(R.string.handy_download_mobile),
                untertitel = stringResource(R.string.handy_download_mobile_hint),
                wert = mobilDownload,
                onWechsel = { downloadsViewModel.mobilErlauben(it) },
            )
        }
    }

    auswahl?.let { fuer ->
        val texte = handyBitrateWahl.map { bitrateText(it) }
        val aktuell = if (fuer == HandyNetz.WLAN) wlan else mobil
        HandyWahlDialog(
            titel = stringResource(if (fuer == HandyNetz.WLAN) R.string.handy_quality_wifi else R.string.handy_quality_mobile),
            texte = texte,
            gewaehlt = handyBitrateWahl.indexOf(aktuell),
            onWahl = {
                viewModel.setzen(fuer, handyBitrateWahl[it])
                auswahl = null
            },
            onSchliessen = { auswahl = null },
        )
    }
}

@Composable
private fun bitrateText(wert: Long): String =
    if (wert <= HANDY_UNBEGRENZT) stringResource(R.string.handy_quality_unlimited) else formatMaxBitrate(wert)
