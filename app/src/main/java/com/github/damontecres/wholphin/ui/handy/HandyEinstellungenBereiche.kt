package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Sections of the settings hub: playback, player, account & security, storage, about.
// The options are Wholphin's own definitions (AppPreference.kt, ExperimentalPreference.kt), only
// the ones that make sense on a phone (no D-pad, screensaver, refresh-rate switching etc.).

import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.SingletonImageLoader
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.preferences.AppPreference
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.ExperimentalPreference
import com.github.damontecres.wholphin.preferences.PlayerBackend
import com.github.damontecres.wholphin.services.ServerReportService
import com.github.damontecres.wholphin.ui.chili.ChiliFeedback
import com.github.damontecres.wholphin.ui.chili.ChiliUpdate
import com.github.damontecres.wholphin.ui.chili.LocalPlaybackProfile
import com.github.damontecres.wholphin.ui.chili.PlaybackProfileMapping
import com.github.damontecres.wholphin.ui.chili.ShortcutDialog
import com.github.damontecres.wholphin.ui.chili.chiliVersionLabel
import com.github.damontecres.wholphin.ui.chili.editor
import com.github.damontecres.wholphin.ui.chili.statusText
import com.github.damontecres.wholphin.ui.components.LicenseInfo
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.playback.SegmentButtonTimeout
import com.github.damontecres.wholphin.ui.playback.ResumeSkipBack
import com.github.damontecres.wholphin.ui.playback.StillWatching
import com.github.damontecres.wholphin.ui.preferences.PreferencesViewModel
import com.github.damontecres.wholphin.util.ExceptionHandler
import com.github.damontecres.wholphin.util.LoadingState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import javax.inject.Inject

// ---------------------------------------------------------------- Playback

private val wiedergabeSpruenge =
    listOf(AppPreference.SkipForward, AppPreference.SkipBack, AppPreference.SkipBackOnResume, ResumeSkipBack.MinPausePreference)

private val wiedergabeSegmente =
    listOf(
        AppPreference.SkipIntros,
        AppPreference.SkipOutros,
        AppPreference.SkipRecaps,
        AppPreference.SkipPreviews,
        AppPreference.SkipCommercials,
        SegmentButtonTimeout.Preference,
    )

private val wiedergabeMehr =
    listOf(AppPreference.MaxResolutionPref, AppPreference.CinemaMode, AppPreference.PlaybackDebugInfo)

/** Skip amounts, next up, segment skipping and more. */
@Serializable
data object HandyWiedergabeEinstellungenZiel : HandyZiel.EigeneSeite {
    @Composable
    override fun Inhalt() {
        HandyWiedergabeSeite()
    }
}

@Composable
private fun HandyWiedergabeSeite(viewModel: HandyAppEinstellungenViewModel = hiltViewModel()) {
    val prefs by viewModel.prefs.collectAsState()
    // Account-wide fields show the account's choice and are saved for the account, not the device.
    val profil = LocalPlaybackProfile.current
    HandyEinstellungenRahmen(stringResource(R.string.handy_settings_playback)) {
        val geraet = prefs
        if (geraet == null) {
            item(key = "laden") { HandyLadenKlein() }
        } else {
            val p = PlaybackProfileMapping.apply(geraet, profil.values)
            val aendernFuer = { pref: AppPreference<AppPreferences, *> -> profil.editor(pref, p, viewModel::aendern) }
            item(key = "konto") {
                HandyWertZeile(
                    titel = stringResource(R.string.chili_profile_title),
                    wert = profil.statusText() ?: stringResource(R.string.chili_profile_status_device),
                    onClick = { profil.retry() },
                    aktiv = profil.active,
                )
            }
            item(key = "shortcuts") {
                var open by rememberSaveable { mutableStateOf(false) }
                HandyWertZeile(
                    titel = stringResource(R.string.chili_shortcuts),
                    wert = stringResource(R.string.chili_shortcuts_hint),
                    onClick = { open = true },
                    aktiv = profil.active,
                )
                if (open) ShortcutDialog(television = false) { open = false }
            }
            item(key = "t-sprung") { HandyAbschnitt(stringResource(R.string.handy_settings_skipping)) }
            handyAppEinstellungen(p, wiedergabeSpruenge, viewModel::aendern, aendernFuer = aendernFuer)

            item(key = "t-naechste") { HandyAbschnitt(stringResource(R.string.next_up)) }
            item(key = "naechste") {
                HandyEinstellung(AppPreference.ShowNextUpTiming, p, aendernFuer(AppPreference.ShowNextUpTiming))
                HandyEinstellung(AppPreference.AutoPlayNextUp, p, aendernFuer(AppPreference.AutoPlayNextUp))
                HandyEinstellung(
                    AppPreference.AutoPlayNextDelay,
                    p,
                    aendernFuer(AppPreference.AutoPlayNextDelay),
                    aktiv = p.playbackPreferences.autoPlayNext,
                )
                HandyEinstellung(AppPreference.PassOutProtection, p, viewModel::aendern)
                HandyEinstellung(StillWatching.Preference, p, aendernFuer(StillWatching.Preference))
            }

            item(key = "t-segmente") { HandyAbschnitt(stringResource(R.string.skip_behavior)) }
            handyAppEinstellungen(p, wiedergabeSegmente, viewModel::aendern, aendernFuer = aendernFuer)
            item(key = "h-segmente") { HandyHinweis(stringResource(R.string.handy_settings_segments_hint)) }

            item(key = "t-mehr") { HandyAbschnitt(stringResource(R.string.more)) }
            handyAppEinstellungen(p, wiedergabeMehr, viewModel::aendern)
        }
    }
}

// ---------------------------------------------------------------- Player

private val exoOptionen =
    listOf(
        AppPreference.FfmpegPreference,
        AppPreference.DownMixStereo,
        AppPreference.Ac3Supported,
        AppPreference.AssSubtitleMode,
        AppPreference.DirectPlayPgs,
        AppPreference.DecodeAv1,
    )

private val hdrOptionen =
    listOf(
        AppPreference.Hdr10Override,
        AppPreference.Hdr10PlusOverride,
        AppPreference.DoviProfile5Override,
        AppPreference.DoviProfile7Override,
        AppPreference.DoviProfile8Override,
    )

private val mpvOptionen = listOf(AppPreference.MpvHardwareDecoding, AppPreference.MpvGpuNext)

private val experimentelleOptionen =
    listOf(
        ExperimentalPreference.VideoTunneling,
        ExperimentalPreference.PreferDolbyVisionOverHdr10Plus,
        ExperimentalPreference.ConvertDolbyVisionProfile7,
        ExperimentalPreference.PreferAc3ForSurround,
        ExperimentalPreference.DisableAudioOffload,
    )

/** Which option sections the player page shows for [backend] (as Wholphin's advanced settings). */
fun spielerBereiche(backend: PlayerBackend): Pair<Boolean, Boolean> {
    val exo = backend == PlayerBackend.EXO_PLAYER || backend == PlayerBackend.PREFER_MPV
    val mpv = backend == PlayerBackend.MPV || backend == PlayerBackend.PREFER_MPV
    return exo to mpv
}

/** Player backend and its options. */
@Serializable
data object HandySpielerEinstellungenZiel : HandyZiel.EigeneSeite {
    @Composable
    override fun Inhalt() {
        HandySpielerEinstellungenSeite()
    }
}

@Composable
private fun HandySpielerEinstellungenSeite(viewModel: HandyAppEinstellungenViewModel = hiltViewModel()) {
    val prefs by viewModel.prefs.collectAsState()
    var mpvConfOffen by rememberSaveable { mutableStateOf(false) }
    var experimentellFragen by rememberSaveable { mutableStateOf(false) }
    HandyEinstellungenRahmen(stringResource(R.string.handy_settings_player)) {
        val p = prefs
        if (p == null) {
            item(key = "laden") { HandyLadenKlein() }
        } else {
            val (exo, mpv) = spielerBereiche(p.playbackPreferences.playerBackend)
            item(key = "backend") {
                HandyEinstellung(
                    AppPreference.PlayerBackendPref,
                    p,
                    viewModel::aendern,
                    erlaubt = ::handyBackendErlaubt,
                    onWahl = { (it as? PlayerBackend)?.let(viewModel::backendSetzen) },
                )
                HandyHinweis(stringResource(R.string.handy_settings_player_hint))
            }
            if (exo) {
                item(key = "t-exo") { HandyAbschnitt(stringResource(R.string.exoplayer_options)) }
                handyAppEinstellungen(p, exoOptionen, viewModel::aendern)
                item(key = "t-hdr") { HandyAbschnitt(stringResource(R.string.hdr_formats)) }
                handyAppEinstellungen(p, hdrOptionen, viewModel::aendern)
            }
            if (mpv) {
                item(key = "t-mpv") { HandyAbschnitt(stringResource(R.string.mpv_options)) }
                handyAppEinstellungen(p, mpvOptionen, viewModel::aendern)
                item(key = "mpvconf") {
                    HandyWertZeile(
                        titel = stringResource(R.string.mpv_conf),
                        wert = stringResource(R.string.handy_settings_mpv_conf_text),
                        onClick = { mpvConfOffen = true },
                    )
                }
            }
            item(key = "t-exp") { HandyAbschnitt(stringResource(R.string.experimental_settings)) }
            item(key = "exp-an") {
                val an = p.experimentalPreferences.enabled
                HandySchalterZeile(
                    titel = stringResource(R.string.handy_settings_experimental_enable),
                    untertitel = stringResource(R.string.handy_settings_experimental_hint),
                    wert = an,
                    onWechsel = { neu ->
                        if (neu) {
                            experimentellFragen = true
                        } else {
                            viewModel.aendern { ExperimentalPreference.Enable.setter(it, false) }
                        }
                    },
                )
            }
            if (p.experimentalPreferences.enabled) {
                handyAppEinstellungen(p, experimentelleOptionen, viewModel::aendern, experimentell = true)
            }
        }
    }
    if (mpvConfOffen) {
        MpvConfDialog(onSchliessen = { mpvConfOffen = false })
    }
    if (experimentellFragen) {
        AlertDialog(
            onDismissRequest = { experimentellFragen = false },
            title = { Text(stringResource(R.string.confirm_enable_experimental_title)) },
            text = { Text(stringResource(R.string.confirm_enable_experimental_body)) },
            confirmButton = {
                TextButton(onClick = {
                    experimentellFragen = false
                    viewModel.aendern { ExperimentalPreference.Enable.setter(it, true) }
                }) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { experimentellFragen = false }) { Text(stringResource(R.string.handy_cancel)) }
            },
        )
    }
}

/** Edits mpv.conf in the app's files folder, the file Wholphin's MPV player reads. */
@Composable
private fun MpvConfDialog(onSchliessen: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        if (text == null) text = withContext(Dispatchers.IO) { mpvConf(context).let { if (it.exists()) it.readText() else "" } }
    }
    AlertDialog(
        onDismissRequest = onSchliessen,
        title = { Text(stringResource(R.string.mpv_conf)) },
        text = {
            val t = text
            if (t == null) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                OutlinedTextField(
                    value = t,
                    onValueChange = { text = it },
                    minLines = 6,
                    maxLines = 14,
                    keyboardOptions =
                        KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Ascii,
                        ),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = text != null,
                onClick = {
                    val neu = text ?: return@TextButton
                    scope.launch(ExceptionHandler(autoToast = true)) {
                        withContext(Dispatchers.IO) { mpvConf(context).writeText(neu) }
                        onSchliessen()
                    }
                },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onSchliessen) { Text(stringResource(R.string.handy_cancel)) } },
    )
}

private fun mpvConf(context: Context) = File(context.filesDir, "mpv.conf")

// ---------------------------------------------------------------- Account & security

/** Quick Connect, profile protection, sign-in and media management. */
@Serializable
data object HandyKontoEinstellungenZiel : HandyZiel.EigeneSeite {
    @Composable
    override fun Inhalt() {
        HandyKontoSeite()
    }
}

@Composable
private fun HandyKontoSeite(
    viewModel: HandyAppEinstellungenViewModel = hiltViewModel(),
    kontoViewModel: PreferencesViewModel = hiltViewModel(),
) {
    val prefs by viewModel.prefs.collectAsState()
    val benutzer by kontoViewModel.currentUser.collectAsState()
    var quickConnectOffen by rememberSaveable { mutableStateOf(false) }
    var schutzOffen by rememberSaveable { mutableStateOf(false) }
    var pinOffen by rememberSaveable { mutableStateOf(false) }
    val schutz = profilSchutz(benutzer?.hasPin == true, benutzer?.requireLogin == true)
    val schutzTexte =
        listOf(
            stringResource(R.string.none),
            stringResource(R.string.require_pin_code),
            stringResource(R.string.require_login),
        )

    HandyEinstellungenRahmen(stringResource(R.string.handy_settings_account)) {
        item(key = "wer") {
            benutzer?.let { HandyHinweis(stringResource(R.string.handy_settings_signed_in_as, it.name ?: "")) }
        }
        item(key = "t-geraete") { HandyAbschnitt(stringResource(R.string.handy_settings_other_devices)) }
        item(key = "qc") {
            HandyWertZeile(
                titel = stringResource(R.string.quick_connect),
                wert = stringResource(R.string.quick_connect_summary),
                onClick = {
                    kontoViewModel.resetQuickConnectStatus()
                    quickConnectOffen = true
                },
                aktiv = benutzer != null,
            )
        }
        item(key = "t-schutz") { HandyAbschnitt(stringResource(R.string.handy_settings_this_device)) }
        item(key = "schutz") {
            HandyWertZeile(
                titel = stringResource(R.string.profile_protection),
                wert = schutzTexte[schutz],
                onClick = { schutzOffen = true },
                aktiv = benutzer != null,
            )
        }
        val p = prefs
        if (p != null) {
            item(key = "auto") { HandyEinstellung(AppPreference.SignInAuto, p, viewModel::aendern) }
            item(key = "medien") {
                HandyEinstellung(AppPreference.ManageMedia, p, viewModel::aendern)
                HandyHinweis(stringResource(R.string.handy_settings_manage_media_hint))
            }
        }
    }

    if (schutzOffen) {
        HandyWahlDialog(
            titel = stringResource(R.string.profile_protection),
            texte = schutzTexte,
            gewaehlt = schutz,
            onWahl = { wahl ->
                schutzOffen = false
                val user = benutzer ?: return@HandyWahlDialog
                when (wahl) {
                    SCHUTZ_KEINER -> kontoViewModel.removeLoginAndPin(user)
                    SCHUTZ_PIN -> pinOffen = true
                    SCHUTZ_ANMELDUNG -> kontoViewModel.setRequireLogin(user)
                }
            },
            onSchliessen = { schutzOffen = false },
        )
    }
    if (pinOffen) {
        HandyPinSetzenDialog(
            onFertig = { pin ->
                pinOffen = false
                benutzer?.let { kontoViewModel.setPin(it, pin) }
            },
            onSchliessen = { pinOffen = false },
        )
    }
    if (quickConnectOffen) {
        QuickConnectDialog(kontoViewModel, onSchliessen = {
            kontoViewModel.resetQuickConnectStatus()
            quickConnectOffen = false
        })
    }
}

const val SCHUTZ_KEINER = 0
const val SCHUTZ_PIN = 1
const val SCHUTZ_ANMELDUNG = 2

/** Index of the profile protection choice, as on the TV: login wins over a PIN. */
fun profilSchutz(
    hatPin: Boolean,
    anmeldungNoetig: Boolean,
): Int =
    when {
        anmeldungNoetig -> SCHUTZ_ANMELDUNG
        hatPin -> SCHUTZ_PIN
        else -> SCHUTZ_KEINER
    }

/** A Quick Connect code is six digits (Wholphin's QuickConnectDialog checks the same). */
fun quickConnectCodeGueltig(code: String): Boolean {
    val c = code.trim()
    return c.length == 6 && c.all { it.isDigit() }
}

@Composable
private fun QuickConnectDialog(
    viewModel: PreferencesViewModel,
    onSchliessen: () -> Unit,
) {
    val context = LocalContext.current
    val status by viewModel.quickConnectStatus.collectAsState()
    var code by rememberSaveable { mutableStateOf("") }
    var falsch by remember { mutableStateOf(false) }
    val erfolg = stringResource(R.string.quick_connect_success)
    LaunchedEffect(status) {
        if (status == LoadingState.Success) {
            android.widget.Toast
                .makeText(context, erfolg, android.widget.Toast.LENGTH_SHORT)
                .show()
            onSchliessen()
        }
    }
    val laeuft = status == LoadingState.Loading
    fun senden() {
        if (quickConnectCodeGueltig(code)) {
            falsch = false
            viewModel.authorizeQuickConnect(code.trim())
        } else {
            falsch = true
        }
    }
    AlertDialog(
        onDismissRequest = onSchliessen,
        title = { Text(stringResource(R.string.quick_connect)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.handy_settings_quick_connect_hint))
                OutlinedTextField(
                    value = code,
                    onValueChange = {
                        code = it.filter { c -> c.isDigit() }.take(6)
                        falsch = false
                    },
                    label = { Text(stringResource(R.string.quick_connect_code)) },
                    singleLine = true,
                    enabled = !laeuft,
                    isError = falsch,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { senden() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (falsch) {
                    Text(stringResource(R.string.quick_connect_code_error), color = MaterialTheme.colorScheme.error)
                }
                (status as? LoadingState.Error)?.let {
                    Text(stringResource(R.string.handy_settings_quick_connect_failed), color = MaterialTheme.colorScheme.error)
                    HandyFehlerDetail(it.localizedMessage)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !laeuft, onClick = { senden() }) {
                if (laeuft) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.handy_settings_authorize))
                }
            }
        },
        dismissButton = { TextButton(onClick = onSchliessen) { Text(stringResource(R.string.handy_cancel)) } },
    )
}

// ---------------------------------------------------------------- Storage

/** Image cache: size and clearing. */
@Serializable
data object HandySpeicherEinstellungenZiel : HandyZiel.EigeneSeite {
    @Composable
    override fun Inhalt() {
        HandySpeicherSeite()
    }
}

/** Megabytes, rounded down, for the cache line. */
fun megabyte(bytes: Long): Long = (bytes / AppPreference.MEGA_BIT).coerceAtLeast(0)

@Composable
private fun HandySpeicherSeite(viewModel: HandyAppEinstellungenViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs by viewModel.prefs.collectAsState()
    var belegt by remember { mutableLongStateOf(-1L) }
    var neuZaehlen by remember { mutableStateOf(0) }
    LaunchedEffect(neuZaehlen) {
        belegt =
            withContext(Dispatchers.IO) {
                SingletonImageLoader.get(context).diskCache?.size ?: 0L
            }
    }
    HandyEinstellungenRahmen(stringResource(R.string.handy_settings_storage)) {
        val p = prefs
        if (p != null) {
            item(key = "groesse") {
                HandyEinstellung(AppPreference.ImageDiskCacheSize, p, viewModel::aendern)
                HandyHinweis(stringResource(R.string.handy_settings_cache_restart))
            }
        }
        item(key = "leeren") {
            HandyWertZeile(
                titel = stringResource(R.string.clear_image_cache),
                wert = if (belegt < 0) null else stringResource(R.string.handy_settings_cache_used, megabyte(belegt)),
                onClick = {
                    scope.launch(ExceptionHandler(autoToast = true)) {
                        withContext(Dispatchers.IO) {
                            SingletonImageLoader.get(context).let {
                                it.memoryCache?.clear()
                                it.diskCache?.clear()
                            }
                        }
                        neuZaehlen++
                    }
                },
            )
        }
    }
}

// ---------------------------------------------------------------- About

@HiltViewModel
class HandyUeberViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        serverRepository: ServerRepository,
        private val serverReportService: ServerReportService,
        private val chiliUpdate: ChiliUpdate,
    ) : ViewModel() {
        fun updatePruefen() = chiliUpdate.manuell()

        val server: StateFlow<String?> =
            serverRepository.currentServerFlow
                .map { s -> s?.let { listOfNotNull(it.name ?: it.url, it.serverVersion?.toString()).joinToString(" · ") } }
                .stateIn(viewModelScope, SharingStarted.Eagerly, null)

        /** Sends the app log to the current Jellyfin server (Wholphin's "Send app logs"). */
        fun protokollSenden() {
            viewModelScope.launchIO(ExceptionHandler(autoToast = true)) { serverReportService.sendAppLogs() }
        }
    }

/** Version, server, licenses, logs. */
@Serializable
data object HandyUeberEinstellungenZiel : HandyZiel.EigeneSeite {
    @Composable
    override fun Inhalt() {
        HandyUeberSeite()
    }
}

@Composable
private fun HandyUeberSeite(
    viewModel: HandyAppEinstellungenViewModel = hiltViewModel(),
    ueber: HandyUeberViewModel = hiltViewModel(),
) {
    val navigator = handyNavigator()
    val prefs by viewModel.prefs.collectAsState()
    val server by ueber.server.collectAsState()
    var sendenFragen by rememberSaveable { mutableStateOf(false) }
    HandyEinstellungenRahmen(stringResource(R.string.handy_settings_about)) {
        item(key = "version") {
            HandyWertZeile(
                titel = stringResource(R.string.installed_version),
                wert = "ChiliFin $chiliVersionLabel",
                onClick = null,
            )
        }
        item(key = "update") {
            HandyWertZeile(
                titel = stringResource(R.string.chili_update_check),
                wert = null,
                onClick = { ueber.updatePruefen() },
            )
        }
        item(key = "server") {
            HandyWertZeile(titel = stringResource(R.string.handy_settings_server), wert = server, onClick = null)
        }
        item(key = "lizenzen") {
            HandyWertZeile(
                titel = stringResource(R.string.license_info),
                wert = stringResource(R.string.handy_settings_licenses_text),
                onClick = { navigator.hinzufuegen(HandyLizenzenZiel) },
            )
        }
        item(key = "t-fehler") { HandyAbschnitt(stringResource(R.string.handy_settings_troubleshooting)) }
        item(key = "feedback") {
            val activity = LocalActivity.current
            HandyWertZeile(
                titel = stringResource(R.string.chili_feedback_title),
                wert = stringResource(R.string.chili_feedback_settings_summary),
                onClick = { activity?.let { ChiliFeedback.oeffnen(it) } },
            )
        }
        item(key = "logs") {
            HandyWertZeile(
                titel = stringResource(R.string.send_app_logs),
                wert = stringResource(R.string.send_app_logs_summary),
                onClick = { sendenFragen = true },
            )
        }
        val p = prefs
        if (p != null) {
            item(key = "ausfuehrlich") {
                HandyEinstellung<AppPreferences>(AppPreference.DebugLogging, p, viewModel::aendern)
            }
        }
    }
    if (sendenFragen) {
        AlertDialog(
            onDismissRequest = { sendenFragen = false },
            title = { Text(stringResource(R.string.send_app_logs)) },
            text = { Text(stringResource(R.string.handy_settings_send_logs_text)) },
            confirmButton = {
                TextButton(onClick = {
                    sendenFragen = false
                    ueber.protokollSenden()
                }) { Text(stringResource(R.string.handy_settings_send)) }
            },
            dismissButton = { TextButton(onClick = { sendenFragen = false }) { Text(stringResource(R.string.handy_cancel)) } },
        )
    }
}

/** Open-source licenses (Wholphin's AboutLibraries list, Material 3 version). */
@Serializable
data object HandyLizenzenZiel : HandyZiel.EigeneSeite {
    @Composable
    override fun Inhalt() {
        val navigator = handyNavigator()
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = { HandyKopf(stringResource(R.string.license_info), onZurueck = { navigator.zurueck() }) },
        ) { innen ->
            LicenseInfo(Modifier.fillMaxSize().padding(innen))
        }
    }
}
