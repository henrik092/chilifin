package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Menus of the phone player: "more" sheet (speed, zoom, subtitle delay, quality, subtitle search,
// chapters, playback info), queue, chapters, playback info, subtitle search, trickplay preview.
// The values and rules come from Wholphin's TV player (PlaybackPage, PlaybackDialog,
// PlaybackConstants, SubtitleDelay, SeekPreviewImage); the trickplay tile drawing follows
// Wholphin's SeekPreviewImage (GPL-2.0), sized for a phone.

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import coil3.compose.AsyncImage
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import app.chilifin.player.PlayerPolicy
import app.chilifin.player.QualityLimits
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.Chapter
import com.github.damontecres.wholphin.data.model.PlaylistItem
import com.github.damontecres.wholphin.preferences.PlayerBackend
import com.github.damontecres.wholphin.preferences.PrefContentScale
import com.github.damontecres.wholphin.preferences.manualSkip
import com.github.damontecres.wholphin.ui.abbreviateNumber
import com.github.damontecres.wholphin.ui.formatBitrate
import com.github.damontecres.wholphin.ui.formatMaxBitrate
import com.github.damontecres.wholphin.ui.playback.AnalyticsState
import com.github.damontecres.wholphin.ui.playback.CurrentPlayback
import com.github.damontecres.wholphin.ui.playback.SubtitleSearchStatus
import com.github.damontecres.wholphin.ui.playback.playbackScaleOptions
import com.github.damontecres.wholphin.ui.playback.playbackSpeedOptions
import com.github.damontecres.wholphin.ui.playback.scale
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.RemoteSubtitleInfo
import org.jellyfin.sdk.model.api.TrickplayInfo
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

// ---------------------------------------------------------------------------------------------
// Pure logic (unit tested in HandySpielerMenuesTest)
// ---------------------------------------------------------------------------------------------

/** Speeds offered, Wholphin's list (0.25 to 2). */
internal val SPIELER_GESCHWINDIGKEITEN: List<Float> = playbackSpeedOptions.map { it.toFloat() }

/** Show the local decimal separator without trailing zeros, e.g. "1×" or "1,25×". */
internal fun geschwindigkeitText(
    wert: Float,
    locale: Locale = Locale.ROOT,
): String = NumberFormat.getNumberInstance(locale).format(wert) + "×"

@Composable
internal fun tempoBeschriftung(wert: Float): String {
    val locale = ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.getDefault()
    return remember(wert, locale) { geschwindigkeitText(wert, locale) }
}

/**
 * The TV's rule: with audio passthrough the speed cannot change (Wholphin issue 164), so it is
 * offered only with MPV or when ExoPlayer decodes the audio itself.
 */
internal fun geschwindigkeitMoeglich(
    backend: PlayerBackend,
    audioDecoder: String?,
): Boolean = backend == PlayerBackend.MPV || audioDecoder != null

/** Picture scale choices, Wholphin's list (Fit, None, Crop, Fill, Fill width, Fill height). */
internal val SPIELER_SKALIERUNGEN: List<Pair<ContentScale, Int>> = playbackScaleOptions.toList()

/** Scale at the start: MPV scales itself (FillBounds), ExoPlayer the global setting as on the TV. */
internal fun startSkalierung(
    backend: PlayerBackend,
    global: PrefContentScale,
): ContentScale = if (backend == PlayerBackend.MPV) ContentScale.FillBounds else global.scale

/** As on the TV: only ExoPlayer's picture can be scaled from the app. */
internal fun skalierungWaehlbar(backend: PlayerBackend): Boolean = backend != PlayerBackend.MPV

/**
 * Pinch on the picture: spreading the fingers fills the screen (Crop), pinching fits the
 * picture again (Fit). [faktor] is the total zoom of the gesture; null = no change.
 */
internal fun skalierungNachZoom(
    faktor: Float,
    aktuell: ContentScale,
): ContentScale? =
    when {
        faktor >= 1.15f && aktuell != ContentScale.Crop -> ContentScale.Crop
        faktor <= 0.87f && aktuell != ContentScale.Fit -> ContentScale.Fit
        else -> null
    }

/** Steps of the subtitle delay, the TV's (50 ms, 250 ms, 1 s). */
internal val UT_VERZOEGERUNG_SCHRITTE: List<Duration> = listOf(50.milliseconds, 250.milliseconds, 1.seconds)

/** "+0.25 s", "−1.05 s", "0.00 s" (hundredths of a second). */
internal fun verzoegerungText(wert: Duration): String {
    val ms = wert.inWholeMilliseconds
    val vorzeichen =
        when {
            ms > 0 -> "+"
            ms < 0 -> "−"
            else -> ""
        }
    val betrag = abs(ms)
    return String.format(Locale.ROOT, "%s%d.%02d s", vorzeichen, betrag / 1000, (betrag % 1000) / 10)
}

/** Button label of a delay step: "+0.05", "−1". */
internal fun schrittText(
    schritt: Duration,
    plus: Boolean,
): String {
    val sekunden = BigDecimal(schritt.inWholeMilliseconds).movePointLeft(3).stripTrailingZeros().toPlainString()
    return (if (plus) "+" else "−") + sekunden
}

/** The session limit shown as one of [handyBitrateWahl]: values at or above "no limit" are [HANDY_UNBEGRENZT]. */
internal fun bitrateWahlAus(maxBitrate: Long): Long = if (maxBitrate <= 0 || maxBitrate >= HANDY_BITRATE_OHNE_LIMIT) HANDY_UNBEGRENZT else maxBitrate

/** What a choice sends to the ViewModel (see decisions.md: "unlimited" is sent as Int.MAX_VALUE). */
internal fun bitrateZumSenden(wahl: Long): Long = if (wahl <= HANDY_UNBEGRENZT) HANDY_BITRATE_OHNE_LIMIT else wahl

/** What the "previous" button does. */
internal enum class ZurueckWahl { VORHERIGE, NEUSTART }

/**
 * As on the TV (PlaybackPage, PlaybackAction.Previous): within the first [schwelleMs] the previous
 * item of the queue plays, later the current item starts again.
 */
internal fun zurueckWahl(
    positionMs: Long,
    schwelleMs: Long,
    hatVorherige: Boolean,
): ZurueckWahl = if (hatVorherige && positionMs < schwelleMs) ZurueckWahl.VORHERIGE else ZurueckWahl.NEUSTART

/** First visible row of the queue list: one item before the current one, so it is not at the very top. */
internal fun warteschlangeErsteZeile(index: Int): Int = (index - 1).coerceAtLeast(0)

/** Skip amounts from Wholphin's playback preferences. */
internal data class SpielerSpruenge(
    val vor: Duration,
    val zurueck: Duration,
    /** Jump back when playback resumes after a pause; null = off. */
    val beimFortsetzen: Duration?,
) {
    companion object {
        val STANDARD = SpielerSpruenge(
            vor = PlayerPolicy.defaults.getValue("forward").toLong().seconds,
            zurueck = PlayerPolicy.defaults.getValue("back").toLong().seconds,
            beimFortsetzen = null,
        )
    }
}

/**
 * From the preference values in ms (0 or less = not set, then 10 s). Wholphin's
 * `skipBackOnResumeSeconds` holds milliseconds despite its name (see preferences/Extensions.kt).
 */
internal fun spielerSpruenge(
    vorMs: Long,
    zurueckMs: Long,
    fortsetzenMs: Long,
): SpielerSpruenge =
    SpielerSpruenge(
        vor = vorMs.milliseconds.manualSkip(),
        zurueck = zurueckMs.milliseconds.manualSkip(),
        beimFortsetzen = if (fortsetzenMs > 0) fortsetzenMs.milliseconds else null,
    )

/** Number shown in the round skip button: whole seconds, at least 1. */
internal fun sprungZahl(sprung: Duration): Int = sprung.inWholeSeconds.toInt().coerceAtLeast(1)

/** Position of a time in the trickplay images: which image, and column/row of the tile in it. */
internal data class TrickplayKachel(
    val bild: Int,
    val spalte: Int,
    val zeile: Int,
)

/** Same arithmetic as Wholphin's SeekPreviewImage/TrickplayPreview. null if the info is unusable. */
internal fun trickplayKachel(
    positionMs: Long,
    intervallMs: Int,
    kachelnBreit: Int,
    kachelnHoch: Int,
): TrickplayKachel? {
    if (intervallMs <= 0 || kachelnBreit <= 0 || kachelnHoch <= 0) return null
    val index = (positionMs.coerceAtLeast(0) / intervallMs).toInt()
    val proBild = kachelnBreit * kachelnHoch
    val inBild = index % proBild
    return TrickplayKachel(index / proBild, inBild % kachelnBreit, inBild / kachelnBreit)
}

/** Chapter marks on the time bar as fractions (0..1); the chapter at 0 and ones past the end are left out. */
internal fun kapitelAnteile(
    positionenMs: List<Long>,
    dauerMs: Long,
): List<Float> =
    if (dauerMs <= 0) {
        emptyList()
    } else {
        positionenMs.filter { it in 1 until dauerMs }.map { it.toFloat() / dauerMs }
    }

/** Index of the chapter that contains [positionMs], -1 before the first one. Positions sorted. */
internal fun aktuellesKapitel(
    positionenMs: List<Long>,
    positionMs: Long,
): Int = positionenMs.indexOfLast { it <= positionMs }

// ---------------------------------------------------------------------------------------------
// "More" sheet
// ---------------------------------------------------------------------------------------------

/**
 * What the "more" sheet offers. A null value (or null callback) means: not offered on this
 * player (e.g. offline there is no quality, no subtitle search, no info).
 */
internal class MehrEintraege(
    val tempo: SpielerTempo,
    /** null = the scale cannot be chosen (MPV). */
    val skalierung: ContentScale?,
    val onSkalierung: (ContentScale) -> Unit,
    /** null = no subtitle delay (only MPV applies it, as on the TV). */
    val verzoegerung: Duration? = null,
    val onVerzoegerung: () -> Unit = {},
    /** Current choice from [handyBitrateWahl]; null = not offered. */
    val bitrate: Long? = null,
    val onBitrate: (Long) -> Unit = {},
    val maxHeight: Int? = null,
    val onMaxHeight: (Int) -> Unit = {},
    /** null = not offered, false = offered but the account may not download subtitles. */
    val untertitelSuche: Boolean? = null,
    val onUntertitelSuche: () -> Unit = {},
    val kapitelAnzahl: Int = 0,
    val onKapitel: () -> Unit = {},
    val onInfo: (() -> Unit)? = null,
)

private enum class MehrSeite { UEBERSICHT, GESCHWINDIGKEIT, SKALIERUNG, QUALITAET, AUFLOESUNG }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SpielerMehrBlatt(
    eintraege: MehrEintraege,
    onSchliessen: () -> Unit,
) {
    var seite by remember { mutableStateOf(MehrSeite.UEBERSICHT) }
    ModalBottomSheet(
        onDismissRequest = onSchliessen,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            when (seite) {
                MehrSeite.UEBERSICHT -> {
                    MehrUebersicht(eintraege, onSeite = { seite = it }, onSchliessen = onSchliessen)
                }

                MehrSeite.GESCHWINDIGKEIT -> {
                    UnterKopf(stringResource(R.string.playback_speed)) { seite = MehrSeite.UEBERSICHT }
                    SPIELER_GESCHWINDIGKEITEN.forEach { wert ->
                        WahlZeile(tempoBeschriftung(wert), aktiv = wert == eintraege.tempo.wert) {
                            eintraege.tempo.onWahl(wert)
                            onSchliessen()
                        }
                    }
                }

                MehrSeite.SKALIERUNG -> {
                    UnterKopf(stringResource(R.string.video_scale)) { seite = MehrSeite.UEBERSICHT }
                    SPIELER_SKALIERUNGEN.forEach { (wert, name) ->
                        WahlZeile(stringResource(name), aktiv = wert == eintraege.skalierung) {
                            eintraege.onSkalierung(wert)
                            onSchliessen()
                        }
                    }
                    Hinweis(stringResource(R.string.handy_player_scale_hint))
                }

                MehrSeite.AUFLOESUNG -> {
                    UnterKopf(stringResource(R.string.resolution)) { seite = MehrSeite.UEBERSICHT }
                    QualityLimits.resolutions.forEach { height ->
                        val label = QualityLimits.limitName(height) ?: stringResource(R.string.no_limit)
                        WahlZeile(label, aktiv = height == eintraege.maxHeight) {
                            if (height != eintraege.maxHeight) eintraege.onMaxHeight(height)
                            onSchliessen()
                        }
                    }
                }

                MehrSeite.QUALITAET -> {
                    UnterKopf(stringResource(R.string.handy_player_quality)) { seite = MehrSeite.UEBERSICHT }
                    Hinweis(stringResource(R.string.handy_player_quality_hint))
                    handyBitrateWahl.forEach { wert ->
                        WahlZeile(bitrateName(wert), aktiv = wert == eintraege.bitrate) {
                            if (wert != eintraege.bitrate) eintraege.onBitrate(wert)
                            onSchliessen()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MehrUebersicht(
    e: MehrEintraege,
    onSeite: (MehrSeite) -> Unit,
    onSchliessen: () -> Unit,
) {
    MenueZeile(
        titel = stringResource(R.string.playback_speed),
        wert =
            if (e.tempo.erlaubt) {
                tempoBeschriftung(e.tempo.wert)
            } else {
                stringResource(R.string.handy_player_speed_unavailable)
            },
        aktiv = e.tempo.erlaubt,
    ) { onSeite(MehrSeite.GESCHWINDIGKEIT) }
    e.skalierung?.let { skalierung ->
        val name = SPIELER_SKALIERUNGEN.firstOrNull { it.first == skalierung }?.second
        MenueZeile(
            titel = stringResource(R.string.video_scale),
            wert = name?.let { stringResource(it) },
        ) { onSeite(MehrSeite.SKALIERUNG) }
    }
    e.verzoegerung?.let { verzoegerung ->
        MenueZeile(
            titel = stringResource(R.string.subtitle_delay),
            wert = verzoegerungText(verzoegerung),
            unterseite = false,
        ) {
            onSchliessen()
            e.onVerzoegerung()
        }
    }
    e.bitrate?.let { bitrate ->
        MenueZeile(
            titel = stringResource(R.string.handy_player_quality),
            wert = bitrateName(bitrate),
        ) { onSeite(MehrSeite.QUALITAET) }
    }
    e.maxHeight?.let { height ->
        MenueZeile(
            titel = stringResource(R.string.resolution),
            wert = QualityLimits.limitName(height) ?: stringResource(R.string.no_limit),
        ) { onSeite(MehrSeite.AUFLOESUNG) }
    }
    e.untertitelSuche?.let { erlaubt ->
        MenueZeile(
            titel = stringResource(R.string.handy_player_subtitle_search),
            wert = if (erlaubt) null else stringResource(R.string.handy_player_subtitle_search_no_permission),
            aktiv = erlaubt,
            unterseite = false,
        ) {
            onSchliessen()
            e.onUntertitelSuche()
        }
    }
    if (e.kapitelAnzahl > 0) {
        MenueZeile(
            titel = stringResource(R.string.chapters),
            wert = pluralStringResource(R.plurals.handy_player_chapters_count, e.kapitelAnzahl, e.kapitelAnzahl),
            unterseite = false,
        ) {
            onSchliessen()
            e.onKapitel()
        }
    }
    e.onInfo?.let { info ->
        MenueZeile(
            titel = stringResource(R.string.handy_player_info),
            wert = null,
            unterseite = false,
        ) {
            onSchliessen()
            info()
        }
    }
}

@Composable
private fun bitrateName(wert: Long): String =
    if (wert <= HANDY_UNBEGRENZT) stringResource(R.string.handy_quality_unlimited) else formatMaxBitrate(wert)

@Composable
private fun MenueZeile(
    titel: String,
    wert: String?,
    aktiv: Boolean = true,
    unterseite: Boolean = true,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(titel) },
        supportingContent = wert?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
        trailingContent =
            if (unterseite && aktiv) {
                { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) }
            } else {
                null
            },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(enabled = aktiv, onClick = onClick),
    )
}

@Composable
private fun UnterKopf(
    titel: String,
    onZurueck: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
        IconButton(onClick = onZurueck) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.handy_back))
        }
        Text(titel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun WahlZeile(
    text: String,
    aktiv: Boolean,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(text) },
        leadingContent = {
            if (aktiv) {
                Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            } else {
                Box(Modifier.size(24.dp))
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun Hinweis(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun BlattTitel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

// ---------------------------------------------------------------------------------------------
// Subtitle delay
// ---------------------------------------------------------------------------------------------

/**
 * Small panel at the top while the subtitle delay is changed, so the subtitles stay visible
 * (the TV hides its controls for the same reason).
 */
@Composable
internal fun UntertitelVerzoegerungLeiste(
    verzoegerung: Duration,
    onAendern: (Duration) -> Unit,
    onSchliessen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
        modifier = modifier.widthIn(max = 480.dp).fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.handy_player_subtitle_delay_value, verzoegerungText(verzoegerung)),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                )
                TextButton(onClick = { onAendern(-verzoegerung) }, enabled = verzoegerung != Duration.ZERO) {
                    Text(stringResource(R.string.reset))
                }
                IconButton(onClick = onSchliessen) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.handy_player_close))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                val knoepfe = UT_VERZOEGERUNG_SCHRITTE.reversed().map { it to false } + UT_VERZOEGERUNG_SCHRITTE.map { it to true }
                knoepfe.forEach { (schritt, plus) ->
                    FilledTonalButton(
                        onClick = { onAendern(if (plus) schritt else -schritt) },
                        contentPadding = PaddingValues(horizontal = 2.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(schrittText(schritt, plus), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Chapters
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KapitelBlatt(
    kapitel: List<Chapter>,
    positionMs: Long,
    onWahl: (Chapter) -> Unit,
    onSchliessen: () -> Unit,
) {
    val positionen = remember(kapitel) { kapitel.map { it.position.inWholeMilliseconds } }
    val aktuell = remember(positionen, positionMs) { aktuellesKapitel(positionen, positionMs) }
    ModalBottomSheet(
        onDismissRequest = onSchliessen,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        BlattTitel(stringResource(R.string.chapters))
        if (kapitel.isEmpty()) {
            Hinweis(stringResource(R.string.handy_player_chapters_none))
        }
        val liste = rememberLazyListState(initialFirstVisibleItemIndex = warteschlangeErsteZeile(aktuell))
        LazyColumn(state = liste, modifier = Modifier.padding(bottom = 16.dp)) {
            itemsIndexed(kapitel, key = { i, k -> "${k.index}-$i" }) { i, k ->
                ListItem(
                    headlineContent = {
                        Text(
                            k.name?.takeIf { it.isNotBlank() } ?: (stringResource(R.string.chapters) + " ${i + 1}"),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = if (i == aktuell) FontWeight.SemiBold else null,
                        )
                    },
                    leadingContent = {
                        Text(
                            zeitText(k.position.inWholeMilliseconds),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (i == aktuell) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.widthIn(min = 56.dp),
                        )
                    },
                    trailingContent =
                        if (i == aktuell) {
                            { Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                        } else {
                            null
                        },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier =
                        Modifier.clickable {
                            onWahl(k)
                            onSchliessen()
                        },
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Queue
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WarteschlangeBlatt(
    eintraege: List<PlaylistItem>,
    aktuell: Int,
    onWahl: (Int) -> Unit,
    onSchliessen: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onSchliessen,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        BlattTitel(stringResource(R.string.handy_player_queue) + " · ${aktuell + 1}/${eintraege.size}")
        val liste = rememberLazyListState(initialFirstVisibleItemIndex = warteschlangeErsteZeile(aktuell))
        LazyColumn(state = liste, modifier = Modifier.padding(bottom = 16.dp)) {
            itemsIndexed(eintraege, key = { i, e -> "$i-${e.id}" }) { i, e ->
                WarteschlangeZeile(e.item, laeuft = i == aktuell) {
                    if (i != aktuell) onWahl(i)
                    onSchliessen()
                }
            }
        }
    }
}

@Composable
private fun WarteschlangeZeile(
    item: BaseItem,
    laeuft: Boolean,
    onClick: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .background(if (laeuft) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
                .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        AsyncImage(
            model = breitesBild(item, 240),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier =
                Modifier
                    .width(112.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer),
        )
        Column(Modifier.weight(1f)) {
            if (laeuft) {
                Text(
                    stringResource(R.string.handy_player_now_playing),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            val d = item.data
            if (item.type == BaseItemKind.EPISODE && d.seriesName != null) {
                Text(
                    d.seriesName!!,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                folgenTitelText(item),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (laeuft) FontWeight.SemiBold else null,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** "S1 · E3 · Name" for episodes, otherwise the name. */
@Composable
internal fun folgenTitelText(item: BaseItem): String {
    val d = item.data
    val nummer =
        if (item.type == BaseItemKind.EPISODE && d.parentIndexNumber != null && d.indexNumber != null) {
            stringResource(R.string.handy_season_episode_short, d.parentIndexNumber!!, d.indexNumber!!)
        } else {
            null
        }
    return listOfNotNull(nummer, item.name).joinToString(" · ")
}

// ---------------------------------------------------------------------------------------------
// Playback info (the TV's debug overlay as a sheet)
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WiedergabeInfoBlatt(
    wiedergabe: CurrentPlayback?,
    analyse: AnalyticsState,
    maxBitrate: Long,
    onSchliessen: () -> Unit,
) {
    val zeilen = wiedergabeInfoZeilen(wiedergabe, analyse, maxBitrate)
    ModalBottomSheet(onDismissRequest = onSchliessen) {
        BlattTitel(stringResource(R.string.handy_player_info))
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            zeilen.forEach { (name, wert) ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(140.dp),
                    )
                    Text(wert, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun wiedergabeInfoZeilen(
    w: CurrentPlayback?,
    analyse: AnalyticsState,
    maxBitrate: Long,
): List<Pair<String, String>> {
    val res = LocalResources.current
    return remember(w, analyse, maxBitrate, res) {
        buildList {
            if (w != null) {
                add(res.getString(R.string.handy_player_info_player) to if (w.backend == PlayerBackend.MPV) "MPV" else "ExoPlayer")
                add(
                    res.getString(R.string.handy_player_info_method) to
                        res.getString(
                            when (w.playMethod) {
                                PlayMethod.DIRECT_PLAY -> R.string.handy_player_info_direct_play
                                PlayMethod.DIRECT_STREAM -> R.string.handy_player_info_direct_stream
                                PlayMethod.TRANSCODE -> R.string.handy_player_info_transcode
                            },
                        ),
                )
                val streams = w.mediaSourceInfo.mediaStreams.orEmpty()
                streams.firstOrNull { it.type == MediaStreamType.VIDEO }?.let { v ->
                    val teile =
                        listOfNotNull(
                            v.codec?.uppercase(),
                            if (v.width != null && v.height != null) "${v.width}×${v.height}" else null,
                            v.videoRangeType.serialName.takeIf { it != "SDR" && it != "Unknown" },
                            v.bitRate?.let { formatBitrate(it) },
                        )
                    add(res.getString(R.string.handy_player_info_video) to teile.joinToString(" · "))
                }
                val ton = streams.firstOrNull { it.type == MediaStreamType.AUDIO && it.index == w.audioIndex } ?: streams.firstOrNull { it.type == MediaStreamType.AUDIO }
                ton?.let { a ->
                    val teile =
                        listOfNotNull(
                            a.codec?.uppercase(),
                            a.channelLayout ?: a.channels?.let { "$it ch" },
                            a.language,
                        )
                    add(res.getString(R.string.handy_player_info_audio) to teile.joinToString(" · "))
                }
                w.mediaSourceInfo.container?.let { add(res.getString(R.string.handy_player_info_container) to it) }
                w.transcodeInfo?.let { t ->
                    if (t.transcodeReasons.isNotEmpty()) {
                        add(res.getString(R.string.handy_player_info_reason) to t.transcodeReasons.joinToString(", ") { it.serialName })
                    }
                    val teile =
                        listOfNotNull(
                            t.videoCodec?.let { c ->
                                if (t.isVideoDirect) res.getString(R.string.handy_player_info_direct, c.uppercase()) else c.uppercase()
                            },
                            t.audioCodec?.let { c ->
                                if (t.isAudioDirect) res.getString(R.string.handy_player_info_direct, c.uppercase()) else c.uppercase()
                            },
                            if (t.width != null && t.height != null) "${t.width}×${t.height}" else null,
                            t.container,
                            t.bitrate?.let { formatBitrate(it) },
                        )
                    add(res.getString(R.string.handy_player_info_stream) to teile.joinToString(" · "))
                }
                if (w.backend == PlayerBackend.EXO_PLAYER) {
                    w.videoDecoder?.let { add(res.getString(R.string.handy_player_info_video_decoder) to it) }
                    w.audioDecoder?.let { add(res.getString(R.string.handy_player_info_audio_decoder) to it) }
                }
            }
            add(res.getString(R.string.handy_player_info_limit) to bitrateNameRes(res, bitrateWahlAus(maxBitrate)))
            add(res.getString(R.string.handy_player_info_bitrate) to analyse.bitrate)
            add(res.getString(R.string.handy_player_info_bandwidth) to analyse.bitrateEstimate)
            add(res.getString(R.string.handy_player_info_dropped) to analyse.droppedFrames.toString())
        }
    }
}

private fun bitrateNameRes(
    res: android.content.res.Resources,
    wert: Long,
): String = if (wert <= HANDY_UNBEGRENZT) res.getString(R.string.handy_quality_unlimited) else formatMaxBitrate(wert)

// ---------------------------------------------------------------------------------------------
// Subtitle search and download (Wholphin's searchForSubtitles / downloadAndSwitchSubtitles)
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UntertitelSucheBlatt(
    status: SubtitleSearchStatus,
    sprache: String,
    onSuchen: (String) -> Unit,
    onLaden: (RemoteSubtitleInfo) -> Unit,
    onSchliessen: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onSchliessen,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        BlattTitel(stringResource(R.string.handy_player_subtitle_search))
        var eingabe by rememberSaveable(sprache) { mutableStateOf(sprache) }
        val beschaeftigt = status == SubtitleSearchStatus.Searching || status == SubtitleSearchStatus.Downloading
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        ) {
            OutlinedTextField(
                value = eingabe,
                onValueChange = { eingabe = it },
                label = { Text(stringResource(R.string.language)) },
                singleLine = true,
                enabled = !beschaeftigt,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSuchen(eingabe.trim()) }),
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { onSuchen(eingabe.trim()) }, enabled = !beschaeftigt && eingabe.isNotBlank()) {
                Icon(Icons.Default.Search, contentDescription = stringResource(R.string.search))
            }
        }
        Box(Modifier.fillMaxWidth().heightIn(min = 160.dp).padding(bottom = 16.dp)) {
            when (status) {
                SubtitleSearchStatus.Inactive -> {}

                SubtitleSearchStatus.Searching, SubtitleSearchStatus.Downloading -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.align(Alignment.Center),
                    ) {
                        CircularProgressIndicator()
                        Text(
                            stringResource(if (status == SubtitleSearchStatus.Searching) R.string.searching else R.string.downloading),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                is SubtitleSearchStatus.Error -> {
                    HandyFehler(
                        stringResource(R.string.handy_player_subtitle_search_error),
                        onNochmal = { onSuchen(eingabe.trim()) },
                        detail = status.message ?: status.ex?.localizedMessage,
                        modifier = Modifier.heightIn(max = 280.dp),
                    )
                }

                is SubtitleSearchStatus.Success -> {
                    if (status.options.isEmpty()) {
                        Text(
                            stringResource(R.string.no_subtitles_found),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.Center).padding(16.dp),
                        )
                    } else {
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                            itemsIndexed(status.options, key = { i, u -> "$i-${u.id}" }) { _, u ->
                                UntertitelTreffer(u) { onLaden(u) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UntertitelTreffer(
    u: RemoteSubtitleInfo,
    onClick: () -> Unit,
) {
    val res = LocalResources.current
    val details =
        remember(u, res) {
            buildList {
                u.providerName?.let(::add)
                u.format?.let(::add)
                if (u.forced == true) add(res.getString(R.string.forced_track))
                if (u.hearingImpaired == true) add(res.getString(R.string.subtitles_hearing_impaired))
                add(res.getQuantityString(R.plurals.downloads, u.downloadCount ?: 0, abbreviateNumber(u.downloadCount ?: 0)))
            }.joinToString(" · ")
        }
    ListItem(
        overlineContent = if (u.isHashMatch == true) ({ Text(stringResource(R.string.hash_matches)) }) else null,
        headlineContent = { Text(u.name ?: "", maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(details, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        trailingContent =
            u.communityRating?.let { wert ->
                {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(String.format(Locale.ROOT, "%.1f", wert), style = MaterialTheme.typography.labelMedium)
                        Icon(Icons.Default.Star, contentDescription = null, tint = Color(0xFFFFC107), modifier = Modifier.size(16.dp))
                    }
                }
            },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

// ---------------------------------------------------------------------------------------------
// Preview while dragging the time bar
// ---------------------------------------------------------------------------------------------

/**
 * Trickplay picture (when the server has trickplay images) and the time, above the time bar while
 * it is dragged. Without trickplay only the time is shown.
 */
@Composable
internal fun SuchVorschau(
    positionMs: Long,
    trickplay: TrickplayInfo?,
    urlFuer: ((Int) -> String?)?,
    modifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier,
    ) {
        if (trickplay != null && urlFuer != null) {
            val kachel = trickplayKachel(positionMs, trickplay.interval, trickplay.tileWidth, trickplay.tileHeight)
            val url = kachel?.let { k -> remember(k.bild) { urlFuer(k.bild) } }
            if (kachel != null && url != null) {
                TrickplayBild(url, kachel, trickplay)
            }
        }
        Text(
            zeitText(positionMs),
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            modifier =
                Modifier
                    .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

/** One tile of a trickplay image (a grid of small pictures), like Wholphin's SeekPreviewImage. */
@Composable
private fun TrickplayBild(
    url: String,
    kachel: TrickplayKachel,
    info: TrickplayInfo,
) {
    if (info.width <= 0 || info.height <= 0) return
    val context = LocalContext.current
    val quer = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    val hoehe = if (quer) 110.dp else 84.dp
    val breite = hoehe * (info.width.toFloat() / info.height)
    val faktor = with(LocalDensity.current) { breite.toPx() / info.width }
    val modell =
        remember(url) {
            ImageRequest
                .Builder(context)
                .data(url)
                .size(coil3.size.Size.ORIGINAL)
                .build()
        }
    val maler = rememberAsyncImagePainter(model = modell, contentScale = ContentScale.None)
    Canvas(
        Modifier
            .height(hoehe)
            .width(breite)
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black)
            .clip(RectangleShape),
    ) {
        with(maler) {
            scale(faktor, faktor, pivot = Offset.Zero) {
                translate(left = -kachel.spalte.toFloat() * info.width, top = -kachel.zeile.toFloat() * info.height) {
                    draw(size = Size(info.width * info.tileWidth.toFloat(), info.height * info.tileHeight.toFloat()))
                }
            }
        }
    }
}
