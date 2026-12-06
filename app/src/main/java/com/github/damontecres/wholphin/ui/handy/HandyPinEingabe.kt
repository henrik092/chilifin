package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// PIN entry with a numeric keypad. Wholphin stores the profile PIN on the device
// (JellyfinUser.pin, set in the settings) and compares it in the app; the TV enters it with the
// D-pad (digits and arrows), the phone with digits only. A PIN with arrows set on a TV can be
// bypassed with "sign in with password", as on the TV ("Login via server").

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.github.damontecres.wholphin.R

/** Longest PIN the keypad takes. */
const val PIN_MAX = 12

/** Shortest PIN that can be set (Wholphin: 4). */
const val PIN_MIN = 4

/** Key of the keypad: a digit, or delete. */
const val PIN_LOESCHEN = '<'

/**
 * Input after pressing [taste]. [hoechstens]: longest input; checking a stored PIN allows its own
 * length (a PIN set on another device may be longer than [PIN_MAX]).
 */
fun pinTaste(
    eingabe: String,
    taste: Char,
    hoechstens: Int = PIN_MAX,
): String =
    when {
        taste == PIN_LOESCHEN -> eingabe.dropLast(1)
        taste.isDigit() && eingabe.length < hoechstens -> eingabe + taste
        else -> eingabe
    }

enum class PinErgebnis { WEITER, RICHTIG, FALSCH }

/**
 * Checks the input against the stored [pin] after each key, like the TV: right as soon as it
 * matches, wrong once it is as long as the PIN without matching.
 */
fun pinPruefen(
    eingabe: String,
    pin: String,
): PinErgebnis =
    when {
        eingabe == pin -> PinErgebnis.RICHTIG
        eingabe.length >= pin.length -> PinErgebnis.FALSCH
        else -> PinErgebnis.WEITER
    }

enum class NeuePin { ZU_KURZ, OK }

fun neuePinPruefen(pin: String): NeuePin = if (pin.length < PIN_MIN) NeuePin.ZU_KURZ else NeuePin.OK

/**
 * Asks for the PIN of [name] before switching to that user. [onRichtig] when it matches;
 * [onPasswort] to sign in with the Jellyfin password instead.
 */
@Composable
fun HandyPinAbfrage(
    name: String,
    pin: String,
    onRichtig: () -> Unit,
    onPasswort: () -> Unit,
    onSchliessen: () -> Unit,
) {
    // Typed digits only in memory (not in the saved-state bundle).
    var eingabe by remember { mutableStateOf("") }
    var falsch by remember { mutableStateOf(false) }
    PinDialog(
        titel = stringResource(R.string.handy_settings_pin_for, name),
        eingabe = eingabe,
        fehler = if (falsch) stringResource(R.string.handy_settings_pin_wrong) else null,
        onTaste = { taste ->
            val neu = pinTaste(eingabe, taste, maxOf(PIN_MAX, pin.length))
            falsch = false
            when (pinPruefen(neu, pin)) {
                PinErgebnis.RICHTIG -> {
                    eingabe = ""
                    onRichtig()
                }

                PinErgebnis.FALSCH -> {
                    eingabe = ""
                    falsch = true
                }

                PinErgebnis.WEITER -> {
                    eingabe = neu
                }
            }
        },
        onFertig = null,
        onSchliessen = onSchliessen,
        unten = {
            TextButton(onClick = onPasswort) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.handy_settings_pin_use_password))
                    Text(
                        stringResource(R.string.will_remove_pin),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
    )
}

/** Sets a new PIN: enter, confirm. [onFertig] gets the PIN. */
@Composable
fun HandyPinSetzenDialog(
    onFertig: (String) -> Unit,
    onSchliessen: () -> Unit,
) {
    // Typed and first PIN only in memory (not in the saved-state bundle).
    var eingabe by remember { mutableStateOf("") }
    var erste by remember { mutableStateOf<String?>(null) }
    var fehler by rememberSaveable { mutableStateOf<Int?>(null) }
    PinDialog(
        titel = stringResource(if (erste == null) R.string.enter_pin else R.string.confirm_pin),
        eingabe = eingabe,
        fehler = fehler?.let { stringResource(it) },
        onTaste = {
            fehler = null
            eingabe = pinTaste(eingabe, it)
        },
        onFertig = {
            val e = erste
            if (e == null) {
                if (neuePinPruefen(eingabe) == NeuePin.ZU_KURZ) {
                    fehler = R.string.pin_too_short
                } else {
                    erste = eingabe
                    eingabe = ""
                }
            } else if (eingabe == e) {
                onFertig(e)
            } else {
                fehler = R.string.handy_settings_pin_mismatch
                erste = null
                eingabe = ""
            }
        },
        onSchliessen = onSchliessen,
    )
}

@Composable
private fun PinDialog(
    titel: String,
    eingabe: String,
    fehler: String?,
    onTaste: (Char) -> Unit,
    onFertig: (() -> Unit)?,
    onSchliessen: () -> Unit,
    unten: @Composable () -> Unit = {},
) {
    Dialog(
        onDismissRequest = onSchliessen,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.padding(16.dp),
        ) {
            BoxWithConstraints(Modifier.padding(20.dp)) {
                // In landscape the keypad goes next to the title so it fits the height.
                val quer = maxHeight < 520.dp && maxWidth > 560.dp
                val kopf: @Composable () -> Unit = {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            titel,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        PinPunkte(eingabe.length)
                        Text(
                            fehler ?: "",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                        )
                        unten()
                        TextButton(onClick = onSchliessen) { Text(stringResource(R.string.handy_cancel)) }
                    }
                }
                if (quer) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.width(240.dp)) { kopf() }
                        Tastenfeld(onTaste, onFertig)
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        kopf()
                        Tastenfeld(onTaste, onFertig)
                    }
                }
            }
        }
    }
}

@Composable
private fun PinPunkte(anzahl: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.height(16.dp)) {
        // At least four places, so an empty entry still shows where the PIN goes.
        repeat(maxOf(PIN_MIN, anzahl)) { i ->
            val voll = i < anzahl
            Box(
                Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .then(
                        if (voll) {
                            Modifier.background(MaterialTheme.colorScheme.primary)
                        } else {
                            Modifier.border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
                        },
                    ),
            )
        }
    }
}

@Composable
private fun Tastenfeld(
    onTaste: (Char) -> Unit,
    onFertig: (() -> Unit)?,
) {
    val zeilen = listOf("123", "456", "789")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        zeilen.forEach { zeile ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                zeile.forEach { ziffer -> Taste(ziffer.toString()) { onTaste(ziffer) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                TextButton(onClick = { onTaste(PIN_LOESCHEN) }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.handy_settings_pin_delete))
                }
            }
            Taste("0") { onTaste('0') }
            Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                if (onFertig != null) {
                    TextButton(onClick = onFertig) { Text(stringResource(android.R.string.ok), fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

@Composable
private fun Taste(
    text: String,
    onClick: () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        shape = CircleShape,
        contentPadding = PaddingValues(0.dp),
        modifier = Modifier.size(64.dp),
    ) {
        Text(text, style = MaterialTheme.typography.headlineSmall)
    }
}
