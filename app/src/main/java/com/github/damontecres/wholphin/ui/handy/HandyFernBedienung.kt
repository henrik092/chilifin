package com.github.damontecres.wholphin.ui.handy

// chillfin: own file for the phone UI (phase 2), not from Wholphin.
// Remote control (plan step 2.6): the "Play on TV" button, the sheet to choose a device and
// the small panel above the bottom bar that controls the playback on the chosen device.

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.chilifin.player.usesVideoThumbnail
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.util.DataLoadingState
import kotlinx.coroutines.delay
import kotlin.time.Duration
import org.jellyfin.sdk.model.api.BaseItemKind

/** Access to the remote control from every phone page (provided by [HandyApp]). */
class HandyFern(
    val viewModel: HandyFernsteuerungViewModel,
    val auswahlOeffnen: () -> Unit,
)

val LocalHandyFern = staticCompositionLocalOf<HandyFern?> { null }

/** Round "Play on TV" button for the top bars; turquoise while a device is chosen. */
@Composable
fun FernZielKnopf(modifier: Modifier = Modifier) {
    val fern = LocalHandyFern.current ?: return
    val ziel by fern.viewModel.ziel.collectAsState()
    val aktiv = ziel != null
    IconButton(
        onClick = fern.auswahlOeffnen,
        modifier =
            modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(
                    if (aktiv) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer,
                ),
    ) {
        Icon(
            painterResource(if (aktiv) R.drawable.handy_cast_connected else R.drawable.handy_cast),
            contentDescription = stringResource(R.string.handy_remote_button),
            tint = if (aktiv) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp),
        )
    }
}

/** Sheet "Play on": this phone and every device that can be controlled. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FernZielAuswahl(
    viewModel: HandyFernsteuerungViewModel,
    onSchliessen: () -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.zieleLaden()
            while (true) {
                delay(4_000)
                viewModel.zieleLaden(leise = true)
            }
        }
    }
    val ziele by viewModel.ziele.collectAsState()
    val gewaehlt by viewModel.ziel.collectAsState()
    ModalBottomSheet(
        onDismissRequest = onSchliessen,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            Text(
                stringResource(R.string.handy_remote_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            ZielZeile(
                symbol = R.drawable.handy_smartphone,
                name = stringResource(R.string.handy_remote_this_phone),
                gewaehlt = gewaehlt == null,
            ) {
                viewModel.waehlen(null)
                onSchliessen()
            }
            HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            when (val z = ziele) {
                DataLoadingState.Pending, DataLoadingState.Loading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.handy_remote_searching), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                is DataLoadingState.Error -> {
                    Hinweis(stringResource(R.string.handy_remote_error)) { viewModel.zieleLaden() }
                }

                is DataLoadingState.Success -> {
                    if (z.data.isEmpty()) {
                        Hinweis(stringResource(R.string.handy_remote_none)) { viewModel.zieleLaden() }
                    } else {
                        z.data.forEach { ziel ->
                            ZielZeile(
                                symbol = R.drawable.handy_tv,
                                name = ziel.name,
                                gewaehlt = gewaehlt?.sessionId == ziel.sessionId,
                            ) {
                                viewModel.waehlen(ziel)
                                onSchliessen()
                            }
                        }
                        TextButton(onClick = { viewModel.zieleLaden() }, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text(stringResource(R.string.handy_remote_refresh))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZielZeile(
    symbol: Int,
    name: String,
    gewaehlt: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Icon(
            painterResource(symbol),
            contentDescription = null,
            tint = if (gewaehlt) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            name,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (gewaehlt) FontWeight.Bold else FontWeight.Normal,
            color = if (gewaehlt) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (gewaehlt) Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun Hinweis(
    text: String,
    onNochmal: () -> Unit,
) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = onNochmal, modifier = Modifier.padding(top = 4.dp)) {
            Text(stringResource(R.string.handy_remote_refresh))
        }
    }
}

/**
 * Panel above the bottom bar while a device is chosen: what plays there, play/pause, and when
 * expanded a time bar, the account’s seek steps and stop. Asks the server every 2 s while the app is visible.
 */
@Composable
fun FernBedienung(
    viewModel: HandyFernsteuerungViewModel,
    modifier: Modifier = Modifier,
) {
    val lebenszyklus = LocalLifecycleOwner.current
    LaunchedEffect(viewModel, lebenszyklus) {
        lebenszyklus.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.statusVerfolgen()
        }
    }

    val ziel by viewModel.ziel.collectAsState()
    val z = ziel ?: return
    val steps by viewModel.steps.collectAsState(SpielerSpruenge.STANDARD)
    val anzeige by viewModel.anzeige.collectAsState()
    var offen by rememberSaveable { mutableStateOf(false) }

    // The shown position runs on between two server updates.
    var position by remember(viewModel, z.sessionId) { mutableLongStateOf(viewModel.position()) }
    LaunchedEffect(viewModel, z.sessionId, lebenszyklus) {
        lebenszyklus.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                position = viewModel.position()
                delay(250)
            }
        }
    }

    val a = anzeige
    val item = a?.item
    val dauer = a?.dauerMs?.takeIf { it > 0 }
    val laeuft = a?.erreichbar == true && item != null
    val titel =
        when {
            a == null -> stringResource(R.string.handy_remote_searching)
            !a.erreichbar -> stringResource(R.string.handy_remote_not_reachable)
            item == null -> stringResource(R.string.handy_remote_nothing_playing)
            item.type == BaseItemKind.EPISODE -> item.data.seriesName ?: item.name ?: ""
            else -> item.name ?: ""
        }
    // Second line: "S1 · E3 · on <device>", so the device name stays visible.
    val d = item?.takeIf { it.type == BaseItemKind.EPISODE }?.data
    val staffel = d?.parentIndexNumber
    val folge = d?.indexNumber
    val nummer =
        if (staffel != null && folge != null) stringResource(R.string.handy_season_episode_short, staffel, folge) else null
    val untertitel = listOfNotNull(nummer, stringResource(R.string.handy_remote_on, z.name)).joinToString(" · ")

    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .animateContentSize(),
    ) {
        if (laeuft && dauer != null) {
            LinearProgressIndicator(
                progress = { (position.toFloat() / dauer).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                drawStopIndicator = {},
                gapSize = 0.dp,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable { offen = !offen }
                    .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        ) {
            val wide = usesVideoThumbnail(item?.type?.name)
            Box(
                Modifier
                    .width(if (wide) 64.dp else 32.dp)
                    .aspectRatio(if (wide) 16f / 9f else 2f / 3f)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                if (item != null) {
                    val bild = if (wide) breitesBild(item, 240) else posterBild(item.copy(useSeriesForPrimary = true), 120)
                    AsyncImage(
                        model = bild,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                } else {
                    Icon(
                        painterResource(R.drawable.handy_tv),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    titel,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    untertitel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (laeuft) {
                IconButton(onClick = { viewModel.pauseUmschalten() }) {
                    Icon(
                        painterResource(if (a.pausiert) R.drawable.baseline_play_arrow_24 else R.drawable.baseline_pause_24),
                        contentDescription = stringResource(R.string.handy_play_pause),
                    )
                }
            }
            Icon(
                if (offen) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                contentDescription = stringResource(if (offen) R.string.handy_remote_collapse else R.string.handy_remote_expand),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 8.dp),
            )
        }
        if (offen) {
            if (laeuft && dauer != null) {
                // Read in the time bar only, so the 250 ms tick does not recompose the whole panel.
                ZeitLeiste({ position }, dauer, onSuchen = { viewModel.suchen(it) })
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                ) {
                    FernSprung(vor = false, steps.zurueck) { viewModel.springen(-steps.zurueck.inWholeMilliseconds) }
                    IconButton(onClick = { viewModel.pauseUmschalten() }, modifier = Modifier.size(56.dp)) {
                        Icon(
                            painterResource(if (a.pausiert) R.drawable.baseline_play_arrow_24 else R.drawable.baseline_pause_24),
                            contentDescription = stringResource(R.string.handy_play_pause),
                            modifier = Modifier.size(40.dp),
                        )
                    }
                    FernSprung(vor = true, steps.vor) { viewModel.springen(steps.vor.inWholeMilliseconds) }
                    IconButton(onClick = { viewModel.stoppen() }, modifier = Modifier.size(56.dp)) {
                        Icon(
                            painterResource(R.drawable.baseline_stop_24),
                            contentDescription = stringResource(R.string.handy_remote_stop),
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }
            }
            TextButton(
                onClick = { viewModel.waehlen(null) },
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 4.dp),
            ) {
                Icon(painterResource(R.drawable.handy_smartphone), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.handy_remote_disconnect))
            }
        }
    }
}

/** Time bar: while dragging it shows the dragged position, on release the target seeks there. */
@Composable
private fun ZeitLeiste(
    liesPosition: () -> Long,
    dauer: Long,
    onSuchen: (Long) -> Unit,
) {
    val position = liesPosition()
    var ziehen by remember { mutableStateOf(false) }
    var gezogen by remember { mutableFloatStateOf(0f) }
    val wert = if (ziehen) gezogen else (position.toFloat() / dauer).coerceIn(0f, 1f)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Slider(
            value = wert,
            onValueChange = {
                ziehen = true
                gezogen = it
            },
            onValueChangeFinished = {
                ziehen = false
                onSuchen((gezogen * dauer).toLong())
            },
        )
        Row(Modifier.fillMaxWidth()) {
            val gezeigt = if (ziehen) (gezogen * dauer).toLong() else position
            Text(zeitText(gezeigt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(
                "−" + zeitText(dauer - gezeigt),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FernSprung(
    vor: Boolean,
    step: Duration,
    onClick: () -> Unit,
) {
    val seconds = sprungZahl(step)
    IconButton(onClick = onClick, modifier = Modifier.size(56.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painterResource(R.drawable.handy_replay),
                contentDescription =
                    stringResource(if (vor) R.string.handy_player_seek_forward else R.string.handy_player_seek_back, seconds),
                modifier = Modifier.size(36.dp).graphicsLayer(scaleX = if (vor) -1f else 1f),
            )
            Text(
                seconds.toString(),
                fontSize = if (seconds >= 100) 7.sp else 9.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
