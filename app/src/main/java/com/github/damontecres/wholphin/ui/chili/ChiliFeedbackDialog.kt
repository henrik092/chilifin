package com.github.damontecres.wholphin.ui.chili

// ChiliFin: own file, not from Wholphin.
// The feedback dialog (TV and phone) and the shake gesture that opens it on the phone.

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.ui.chili.uiString
import com.github.damontecres.wholphin.ui.components.BasicDialog
import com.github.damontecres.wholphin.ui.components.EditTextBox
import com.github.damontecres.wholphin.ui.handy.HandyThema
import com.github.damontecres.wholphin.ui.showToast
import com.github.damontecres.wholphin.util.WholphinDispatchers
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import kotlin.math.sqrt
import androidx.compose.material3.MaterialTheme as M3Theme
import androidx.compose.material3.Text as M3Text
import androidx.tv.material3.MaterialTheme as TvTheme
import androidx.tv.material3.Text as TvText

@HiltViewModel
class ChiliFeedbackViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val sender: ChiliFeedbackSender,
    ) : ViewModel() {
        private val sendetFlow = MutableStateFlow(false)
        val sendet: StateFlow<Boolean> = sendetFlow.asStateFlow()

        private val fehlerFlow = MutableStateFlow(false)
        val fehler: StateFlow<Boolean> = fehlerFlow.asStateFlow()

        fun senden(
            anfrage: ChiliFeedback.Anfrage,
            text: String,
            mitBild: Boolean,
        ) {
            if (sendetFlow.value) return
            sendetFlow.value = true
            fehlerFlow.value = false
            viewModelScope.launch(WholphinDispatchers.IO) {
                try {
                    sender.senden(text, anfrage.bild.takeIf { mitBild }, anfrage.seite)
                    ChiliFeedback.schliessen()
                    showToast(context, context.uiString(R.string.chili_feedback_sent))
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    Timber.w(ex, "ChiliFin feedback could not be sent")
                    fehlerFlow.value = true
                } finally {
                    sendetFlow.value = false
                }
            }
        }

        fun zuruecksetzen() {
            fehlerFlow.value = false
        }
    }

/** Shows the feedback dialog while [ChiliFeedback.offen] is set. Placed once at the root. */
@Composable
fun ChiliFeedbackHost(
    handy: Boolean,
    viewModel: ChiliFeedbackViewModel = hiltViewModel(),
) {
    val anfrage by ChiliFeedback.offen.collectAsState()
    val sendet by viewModel.sendet.collectAsState()
    val fehler by viewModel.fehler.collectAsState()
    if (handy) {
        val activity = LocalActivity.current
        if (activity != null) SchuettelnErkennen { ChiliFeedback.oeffnen(activity) }
    }
    val aktuell = anfrage ?: return
    // A new request starts with an empty text and no old error.
    var text by remember(aktuell) { mutableStateOf("") }
    var mitBild by remember(aktuell) { mutableStateOf(aktuell.bild != null) }
    LaunchedEffect(aktuell) { viewModel.zuruecksetzen() }
    val abbrechen = { if (!sendet) ChiliFeedback.schliessen() }
    val senden = { viewModel.senden(aktuell, text, mitBild) }
    if (handy) {
        HandyThema {
            HandyDialog(aktuell, text, { text = it }, mitBild, { mitBild = it }, sendet, fehler, senden, abbrechen)
        }
    } else {
        TvDialog(aktuell, text, { text = it }, sendet, fehler, senden, abbrechen)
    }
}

@Composable
private fun HandyDialog(
    anfrage: ChiliFeedback.Anfrage,
    text: String,
    onText: (String) -> Unit,
    mitBild: Boolean,
    onMitBild: (Boolean) -> Unit,
    sendet: Boolean,
    fehler: Boolean,
    senden: () -> Unit,
    abbrechen: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = abbrechen,
        title = { M3Text(stringResource(R.string.chili_feedback_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = onText,
                    placeholder = { M3Text(stringResource(R.string.chili_feedback_hint)) },
                    minLines = 3,
                    maxLines = 6,
                    enabled = !sendet,
                    modifier = Modifier.fillMaxWidth(),
                )
                anfrage.bild?.let { bild ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = mitBild, onCheckedChange = onMitBild, enabled = !sendet)
                        M3Text(stringResource(R.string.chili_feedback_screenshot), Modifier.weight(1f))
                        Image(
                            bitmap = bild.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.width(72.dp).heightIn(max = 128.dp),
                        )
                    }
                }
                if (fehler) {
                    M3Text(stringResource(R.string.chili_feedback_failed), color = M3Theme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            if (sendet) {
                CircularProgressIndicator(Modifier.padding(8.dp))
            } else {
                TextButton(onClick = senden, enabled = text.isNotBlank()) {
                    M3Text(stringResource(R.string.chili_feedback_send))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = abbrechen, enabled = !sendet) { M3Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun TvDialog(
    anfrage: ChiliFeedback.Anfrage,
    text: String,
    onText: (String) -> Unit,
    sendet: Boolean,
    fehler: Boolean,
    senden: () -> Unit,
    abbrechen: () -> Unit,
) {
    val fokus = remember { FocusRequester() }
    BasicDialog(
        onDismissRequest = abbrechen,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.width(560.dp).padding(24.dp),
        ) {
            TvText(
                stringResource(R.string.chili_feedback_title),
                style = TvTheme.typography.titleLarge,
                color = TvTheme.colorScheme.onSurface,
            )
            TvText(
                stringResource(R.string.chili_feedback_tv_hint),
                color = TvTheme.colorScheme.onSurfaceVariant,
            )
            val fokusVerwalter = LocalFocusManager.current
            val kannSenden = !sendet && text.isNotBlank()
            EditTextBox(
                value = text,
                onValueChange = onText,
                enabled = !sendet,
                height = 48.dp,
                // ✓ on the TV keyboard sends, as in Wholphin's text dialogs
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (kannSenden) senden() }, onDone = { if (kannSenden) senden() }),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .focusRequester(fokus)
                        // D-pad down leaves the text field for the buttons (the field keeps it otherwise)
                        .onPreviewKeyEvent {
                            if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown) {
                                fokusVerwalter.moveFocus(FocusDirection.Down)
                            } else {
                                false
                            }
                        },
            )
            anfrage.bild?.let { bild ->
                Image(
                    bitmap = bild.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.heightIn(max = 140.dp),
                )
            }
            if (fehler) {
                TvText(stringResource(R.string.chili_feedback_failed), color = TvTheme.colorScheme.error)
            }
            // Inside the dialog window, so the text field exists when focus is requested
            LaunchedEffect(Unit) {
                try {
                    fokus.requestFocus()
                } catch (ex: IllegalStateException) {
                    Timber.d(ex, "feedback: focus not ready")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                com.github.damontecres.wholphin.ui.components.TextButton(
                    stringRes = R.string.cancel,
                    onClick = abbrechen,
                    enabled = !sendet,
                )
                com.github.damontecres.wholphin.ui.components.TextButton(
                    stringRes = if (sendet) R.string.chili_feedback_sending else R.string.chili_feedback_send,
                    onClick = senden,
                    enabled = kannSenden,
                )
            }
        }
    }
}

/**
 * Phone: shaking the device firmly (three strong jolts within a second) calls [onSchuetteln].
 * Listens only while the app is in the foreground.
 *
 * The readings arrive on their own thread, in batches where the sensor allows it: measured on a
 * Galaxy S23 Ultra, the accelerometer otherwise woke the main thread 15 times a second for as
 * long as the app was open, also during playback. The detector works on the readings' own
 * timestamps, so a batch gives the same result; only the shake itself goes to the main thread.
 */
@Composable
private fun SchuettelnErkennen(onSchuetteln: () -> Unit) {
    val context = LocalContext.current
    val aktuell by rememberUpdatedState(onSchuetteln)
    LifecycleResumeEffect(Unit) {
        val sensoren = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sensoren?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val haupt = Handler(Looper.getMainLooper())
        // Written and read on the main thread only: a shake reported just before the pause is dropped.
        var aktiv = true
        val erkenner = SchuettelErkenner { haupt.post { if (aktiv) aktuell() } }
        val zuhoerer =
            object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    val x = event.values[0]
                    val y = event.values[1]
                    val z = event.values[2]
                    erkenner.messwert(sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH, event.timestamp / 1_000_000)
                }

                override fun onAccuracyChanged(
                    sensor: Sensor?,
                    accuracy: Int,
                ) = Unit
            }
        val faden = if (sensor != null) HandlerThread("chili-shake").apply { start() } else null
        if (sensor != null && faden != null) {
            sensoren.registerListener(
                zuhoerer,
                sensor,
                SensorManager.SENSOR_DELAY_UI,
                MELDE_VERZUG_US,
                Handler(faden.looper),
            )
        }
        onPauseOrDispose {
            aktiv = false
            sensoren?.unregisterListener(zuhoerer)
            faden?.quitSafely()
        }
    }
}

/** Readings may wait this long in the sensor before they are delivered together. */
private const val MELDE_VERZUG_US = 300_000

/**
 * Counts jolts above [SCHWELLE_G]; three within [FENSTER_MS] (at least [ABSTAND_MS] apart) are a
 * shake. After a shake it waits [PAUSE_MS] before it reacts again.
 */
internal class SchuettelErkenner(
    private val onSchuetteln: () -> Unit,
) {
    private val stoesse = ArrayDeque<Long>()
    private var letzterSchuettelnMs = Long.MIN_VALUE / 2

    fun messwert(
        g: Float,
        zeitMs: Long,
    ) {
        if (g < SCHWELLE_G) return
        if (zeitMs - letzterSchuettelnMs < PAUSE_MS) return
        if (stoesse.isNotEmpty() && zeitMs - stoesse.last() < ABSTAND_MS) return
        stoesse.addLast(zeitMs)
        while (stoesse.isNotEmpty() && zeitMs - stoesse.first() > FENSTER_MS) stoesse.removeFirst()
        if (stoesse.size >= 3) {
            stoesse.clear()
            letzterSchuettelnMs = zeitMs
            onSchuetteln()
        }
    }

    companion object {
        const val SCHWELLE_G = 2.5f
        const val FENSTER_MS = 1_000L
        const val ABSTAND_MS = 120L
        const val PAUSE_MS = 3_000L
    }
}
