package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Building blocks of the settings pages: rows, dialogs and a renderer for Wholphin's
// AppPreference definitions (preferences/AppPreference.kt), so the phone uses the same keys,
// defaults and value lists as the TV.

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.datastore.core.DataStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.preferences.AppChoicePreference
import com.github.damontecres.wholphin.preferences.AppPreference
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.AppSliderPreference
import com.github.damontecres.wholphin.preferences.AppSwitchPreference
import com.github.damontecres.wholphin.preferences.PlayerBackend
import com.github.damontecres.wholphin.preferences.updatePlaybackPreferences
import com.github.damontecres.wholphin.ui.chili.uiString
import com.github.damontecres.wholphin.ui.launchIO
import com.github.damontecres.wholphin.ui.showToast
import com.github.damontecres.wholphin.ui.preferences.PreferenceValidation
import com.github.damontecres.wholphin.util.ExceptionHandler
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import timber.log.Timber
import javax.inject.Inject
import kotlin.math.roundToLong

/** Reads and writes Wholphin's app preferences (per device) for the phone settings pages. */
@HiltViewModel
class HandyAppEinstellungenViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val datenspeicher: DataStore<AppPreferences>,
    ) : ViewModel() {
        val prefs: StateFlow<AppPreferences?> =
            datenspeicher.data.stateIn(viewModelScope, SharingStarted.Eagerly, null)

        fun aendern(block: (AppPreferences) -> AppPreferences) {
            viewModelScope.launchIO(ExceptionHandler(autoToast = true)) { datenspeicher.updateData(block) }
        }

        /**
         * Sets the player. MPV needs the native library (tools/zusatzbausteine-bauen.sh); without it
         * ExoPlayer stays, as on the TV (PreferencesContent).
         */
        fun backendSetzen(backend: PlayerBackend) {
            viewModelScope.launchIO(ExceptionHandler(autoToast = true)) {
                val ziel =
                    if (backend == PlayerBackend.EXO_PLAYER || mpvVorhanden()) {
                        backend
                    } else {
                        showToastMain(context.uiString(R.string.handy_settings_mpv_missing))
                        PlayerBackend.EXO_PLAYER
                    }
                datenspeicher.updateData { it.updatePlaybackPreferences { playerBackend = ziel } }
            }
        }

        private fun mpvVorhanden(): Boolean =
            try {
                System.loadLibrary("mpv")
                System.loadLibrary("player")
                true
            } catch (ex: UnsatisfiedLinkError) {
                Timber.w(ex, "chillfin: libmpv missing")
                false
            }

        private suspend fun showToastMain(text: String) = showToast(context, text, Toast.LENGTH_LONG)
    }

/** Number of in-between steps for a Material slider from [min] to [max] in steps of [intervall]. */
fun schiebeSchritte(
    min: Long,
    max: Long,
    intervall: Int,
): Int {
    if (intervall <= 0 || max <= min) return 0
    return (((max - min) / intervall).toInt() - 1).coerceAtLeast(0)
}

/** Snaps a slider position to the nearest allowed value. */
fun aufRaster(
    wert: Float,
    min: Long,
    max: Long,
    intervall: Int,
): Long {
    if (intervall <= 0) return wert.roundToLong().coerceIn(min, max)
    val schritte = ((wert - min) / intervall).roundToLong()
    return (min + schritte * intervall).coerceIn(min, max)
}

/** The indices of a choice list that are offered, in order. */
fun sichtbareWahl(
    anzahl: Int,
    erlaubt: (Int) -> Boolean,
): List<Int> = (0 until anzahl).filter(erlaubt)

/**
 * Players the phone offers: not "external player", which Wholphin's PlaybackViewModel cannot
 * run (the phone player is built on it).
 */
fun handyBackendErlaubt(index: Int): Boolean {
    val backend = PlayerBackend.forNumber(index) ?: return false
    return backend != PlayerBackend.EXTERNAL_PLAYER
}

/** Page frame: top bar with back arrow and a lazy list. */
@Composable
fun HandyEinstellungenRahmen(
    titel: String,
    inhalt: LazyListScope.() -> Unit,
) {
    val navigator = handyNavigator()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { HandyKopf(titel, onZurueck = { navigator.zurueck() }) },
    ) { innen ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innen),
            contentPadding = PaddingValues(bottom = 24.dp),
            content = inhalt,
        )
    }
}

/** Section heading inside a settings page. */
@Composable
fun HandyAbschnitt(
    titel: String,
    modifier: Modifier = Modifier,
) {
    Text(
        titel,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
    )
}

/** Small explanatory text below a row or section. */
@Composable
fun HandyHinweis(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/** Row with title and current value; opens something on tap. */
@Composable
fun HandyWertZeile(
    titel: String,
    wert: String?,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    symbol: ImageVector? = null,
    experimentell: Boolean = false,
    aktiv: Boolean = true,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier =
            modifier
                .fillMaxWidth()
                .then(if (onClick != null && aktiv) Modifier.clickable(onClick = onClick) else Modifier)
                .heightIn(min = 64.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        if (symbol != null) {
            Icon(symbol, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(
                titel,
                style = MaterialTheme.typography.bodyLarge,
                color = if (aktiv) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (experimentell) ExperimentellMarke()
            if (!wert.isNullOrBlank()) {
                Text(wert, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Row with a switch. */
@Composable
fun HandySchalterZeile(
    titel: String,
    wert: Boolean,
    onWechsel: (Boolean) -> Unit,
    untertitel: String? = null,
    experimentell: Boolean = false,
    aktiv: Boolean = true,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .toggleable(value = wert, enabled = aktiv, role = Role.Switch, onValueChange = onWechsel)
                .heightIn(min = 64.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                titel,
                style = MaterialTheme.typography.bodyLarge,
                color = if (aktiv) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (experimentell) ExperimentellMarke()
            if (!untertitel.isNullOrBlank()) {
                Text(untertitel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = wert, onCheckedChange = null, enabled = aktiv)
    }
}

@Composable
private fun ExperimentellMarke() {
    Text(
        stringResource(R.string.handy_settings_experimental_tag),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.tertiary,
    )
}

/** Dialog with radio buttons. [titel] list in [indizes] order; [untertitel] optional per index. */
@Composable
fun HandyWahlDialog(
    titel: String,
    texte: List<String>,
    gewaehlt: Int,
    onWahl: (Int) -> Unit,
    onSchliessen: () -> Unit,
    indizes: List<Int> = texte.indices.toList(),
    untertitel: List<String>? = null,
) {
    AlertDialog(
        onDismissRequest = onSchliessen,
        title = { Text(titel) },
        text = {
            // A plain scrolling column: a lazy list inside AlertDialog trips over intrinsic measuring.
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                indizes.forEach { index ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable { onWahl(index) }
                                .padding(vertical = 2.dp),
                    ) {
                        RadioButton(selected = index == gewaehlt, onClick = { onWahl(index) })
                        Column(Modifier.weight(1f)) {
                            Text(texte.getOrElse(index) { "" }, style = MaterialTheme.typography.bodyLarge)
                            untertitel?.getOrNull(index)?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onSchliessen) { Text(stringResource(R.string.handy_cancel)) } },
    )
}

/** Dialog with a slider; [text] formats the value shown above it. */
@Composable
fun HandySchiebeDialog(
    titel: String,
    start: Long,
    min: Long,
    max: Long,
    intervall: Int,
    text: (Long) -> String,
    onFertig: (Long) -> Unit,
    onSchliessen: () -> Unit,
) {
    var position by remember { mutableFloatStateOf(start.coerceIn(min, max).toFloat()) }
    val wert = aufRaster(position, min, max, intervall)
    AlertDialog(
        onDismissRequest = onSchliessen,
        title = { Text(titel) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text(wert), style = MaterialTheme.typography.titleMedium)
                Slider(
                    value = position,
                    onValueChange = { position = it },
                    valueRange = min.toFloat()..max.toFloat(),
                    steps = schiebeSchritte(min, max, intervall),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onFertig(wert) }) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = { TextButton(onClick = onSchliessen) { Text(stringResource(R.string.handy_cancel)) } },
    )
}

/**
 * One of Wholphin's preference definitions as a phone row: switch, choice (radio dialog) or
 * slider (slider dialog). [aendern] receives a function that turns the stored preferences into
 * the new ones, so the caller can write it atomically. Other types are not drawn here.
 */
@Suppress("UNCHECKED_CAST")
@Composable
fun <P> HandyEinstellung(
    pref: AppPreference<P, *>,
    quelle: P,
    aendern: ((P) -> P) -> Unit,
    erlaubt: (Int) -> Boolean = { true },
    experimentell: Boolean = false,
    aktiv: Boolean = true,
    onWahl: ((Any?) -> Unit)? = null,
) {
    val context = LocalContext.current
    val titel = stringResource(pref.title)
    when (pref) {
        is AppSwitchPreference<*> -> {
            val p = pref as AppSwitchPreference<P>
            val wert = p.getter(quelle)
            HandySchalterZeile(
                titel = titel,
                wert = wert,
                untertitel = p.summary(context, wert),
                experimentell = experimentell,
                aktiv = aktiv,
                onWechsel = { neu -> pruefenUndSetzen(context, p.validate(quelle, neu)) { aendern { p.setter(it, neu) } } },
            )
        }

        is AppChoicePreference<*, *> -> {
            val p = pref as AppChoicePreference<P, Any?>
            val wert = p.getter(quelle)
            val texte = stringArrayResource(p.displayValues).toList()
            val untertitel = p.subtitles?.let { stringArrayResource(it).toList() }
            val index = p.valueToIndex(wert)
            var offen by rememberSaveable { mutableStateOf(false) }
            HandyWertZeile(
                titel = titel,
                wert = texte.getOrNull(index),
                onClick = { offen = true },
                experimentell = experimentell,
                aktiv = aktiv,
            )
            if (offen) {
                HandyWahlDialog(
                    titel = titel,
                    texte = texte,
                    untertitel = untertitel,
                    gewaehlt = index,
                    indizes = sichtbareWahl(texte.size, erlaubt),
                    onWahl = { neu ->
                        offen = false
                        val neuerWert = p.indexToValue(neu)
                        if (onWahl != null) {
                            onWahl(neuerWert)
                        } else {
                            pruefenUndSetzen(context, p.validate(quelle, neuerWert)) {
                                aendern { p.setter(it, neuerWert) }
                            }
                        }
                    },
                    onSchliessen = { offen = false },
                )
            }
        }

        is AppSliderPreference<*> -> {
            val p = pref as AppSliderPreference<P>
            val wert = p.getter(quelle)
            var offen by rememberSaveable { mutableStateOf(false) }
            HandyWertZeile(
                titel = titel,
                wert = p.summary(context, wert),
                onClick = { offen = true },
                experimentell = experimentell,
                aktiv = aktiv,
            )
            if (offen) {
                HandySchiebeDialog(
                    titel = titel,
                    start = wert,
                    min = p.min,
                    max = p.max,
                    intervall = p.interval,
                    text = { p.summary(context, it) ?: it.toString() },
                    onFertig = { neu ->
                        offen = false
                        pruefenUndSetzen(context, p.validate(quelle, neu)) { aendern { p.setter(it, neu) } }
                    },
                    onSchliessen = { offen = false },
                )
            }
        }

        else -> {
            Timber.w("chillfin: preference type not drawn on the phone: %s", pref)
        }
    }
}

private fun pruefenUndSetzen(
    context: Context,
    pruefung: PreferenceValidation,
    setzen: () -> Unit,
) {
    when (pruefung) {
        is PreferenceValidation.Invalid -> Toast.makeText(context, pruefung.message, Toast.LENGTH_SHORT).show()
        PreferenceValidation.Valid -> setzen()
    }
}

/**
 * Rows for a list of app preferences, keyed by their title. [aendernFuer] can route single rows
 * elsewhere (account-wide playback settings), the others use [aendern].
 */
fun LazyListScope.handyAppEinstellungen(
    prefs: AppPreferences,
    liste: List<AppPreference<AppPreferences, *>>,
    aendern: ((AppPreferences) -> AppPreferences) -> Unit,
    experimentell: Boolean = false,
    aendernFuer: ((AppPreference<AppPreferences, *>) -> ((AppPreferences) -> AppPreferences) -> Unit)? = null,
) {
    liste.forEach { pref ->
        item(key = "pref-${pref.title}") {
            HandyEinstellung(pref, prefs, aendernFuer?.invoke(pref) ?: aendern, experimentell = experimentell)
        }
    }
}
