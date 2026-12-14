package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI, not from Wholphin.
// Controls of the phone player (streaming and offline), design "A · Klar" chosen by Henrik on
// 2026-12-09 (docs/decisions.md): same places as before (bottom left, nothing in the middle of the
// picture), play/pause in the accent color, times at both ends of the time bar, audio and subtitles
// as small labels with the current language. In portrait the controls sit right above and below
// the picture instead of at the screen edges.

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import app.chilifin.shared.theme.PlayerTheme
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.TrackIndex
import com.github.damontecres.wholphin.ui.playback.SimpleMediaStream
import com.github.damontecres.wholphin.ui.playback.overlay.offsetByPercent
import com.github.damontecres.wholphin.util.languageName
import kotlin.time.Duration

/** Which popup keeps the controls visible. */
internal enum class Menue { TON, UNTERTITEL, TEMPO }

private val TempoBreite = 56.dp

// The segment button uses the measured vertical bounds of the lower controls.
internal val UntereSteuerungOben = HorizontalAlignmentLine(::minOf)
internal val UntereSteuerungUnten = HorizontalAlignmentLine(::maxOf)

/**
 * Where the picture is, for placing the controls in portrait: [verhaeltnis] width/height of the
 * video (null = not known yet, 16:9 is assumed), [fuellt] true if the picture fills the screen
 * (zoom "fill"), then the controls go to the screen edges as before.
 */
internal data class BildLage(
    val verhaeltnis: Float?,
    val fuellt: Boolean,
)

/**
 * Short name of a track for the label on the button: the language, else the stream's title.
 * [sprache] is the ISO code from the server, [titel] the stream's own title.
 */
internal fun spurKurzName(
    sprache: String?,
    titel: String?,
    sprachName: (String) -> String? = { code -> languageName(code).takeIf { it.isNotBlank() && !it.equals(code, ignoreCase = true) } },
): String? {
    val code = sprache?.trim()?.takeIf { it.isNotEmpty() && !it.equals("und", ignoreCase = true) }
    val name = code?.let(sprachName)?.replaceFirstChar { it.uppercaseChar() }
    return name ?: titel?.trim()?.takeIf { it.isNotEmpty() }
}

/**
 * Text on the audio or subtitle label: [name] if known, else the start of the track's display
 * title (the offline player writes "Japanisch · AAC 2.0", so the part before " · ").
 */
internal fun spurAufschrift(
    name: String?,
    spuren: List<SimpleMediaStream>,
    gewaehlt: Int?,
): String? {
    if (name != null) return name
    val spur = spuren.firstOrNull { it.index == gewaehlt } ?: return null
    return spur.displayTitle.substringBefore(" · ").trim().takeIf { it.isNotEmpty() }
}

/** [Steuerung] with a fixed position and drag state. */
@Composable
internal fun Steuerung(
    player: Player,
    anzeige: SpielerAnzeige,
    tempo: SpielerTempo,
    zeigePlay: Boolean,
    puffert: Boolean,
    position: Long,
    dauer: Long,
    quer: Boolean,
    bild: BildLage,
    spruenge: SpielerSpruenge,
    ziehenAnteil: Float?,
    kapitel: List<Long>,
    vorschau: @Composable (positionMs: Long) -> Unit,
    menue: Menue?,
    onMenue: (Menue?) -> Unit,
    onMehr: (() -> Unit)?,
    onPlayPause: () -> Unit,
    onSprung: (Boolean) -> Unit,
    onZiehen: (Float) -> Unit,
    onZiehenFertig: () -> Unit,
    onTon: (Int) -> Unit,
    onUntertitel: (Int) -> Unit,
    onNaechste: () -> Unit,
    onVorherige: () -> Unit,
    onWarteschlange: (() -> Unit)?,
    onZurueck: () -> Unit,
    onVollbild: (Boolean) -> Unit,
) {
    Steuerung(
        player = player,
        anzeige = anzeige,
        tempo = tempo,
        zeigePlay = zeigePlay,
        puffert = puffert,
        position = { position },
        dauer = dauer,
        quer = quer,
        bild = bild,
        spruenge = spruenge,
        ziehenAnteil = { ziehenAnteil },
        kapitel = kapitel,
        vorschau = vorschau,
        menue = menue,
        onMenue = onMenue,
        onMehr = onMehr,
        onPlayPause = onPlayPause,
        onSprung = onSprung,
        onZiehen = onZiehen,
        onZiehenFertig = onZiehenFertig,
        onTon = onTon,
        onUntertitel = onUntertitel,
        onNaechste = onNaechste,
        onVorherige = onVorherige,
        onWarteschlange = onWarteschlange,
        onZurueck = onZurueck,
        onVollbild = onVollbild,
    )
}

/**
 * Controls of the phone player. [position] and [ziehenAnteil] change with every position tick and
 * drag event; they are read only in the time line, so the rest of the controls do not recompose.
 */
@Composable
internal fun Steuerung(
    player: Player,
    anzeige: SpielerAnzeige,
    tempo: SpielerTempo,
    zeigePlay: Boolean,
    puffert: Boolean,
    position: () -> Long,
    dauer: Long,
    quer: Boolean,
    bild: BildLage,
    spruenge: SpielerSpruenge,
    ziehenAnteil: () -> Float?,
    kapitel: List<Long>,
    vorschau: @Composable (positionMs: Long) -> Unit,
    menue: Menue?,
    onMenue: (Menue?) -> Unit,
    onMehr: (() -> Unit)?,
    onPlayPause: () -> Unit,
    onSprung: (Boolean) -> Unit,
    onZiehen: (Float) -> Unit,
    onZiehenFertig: () -> Unit,
    onTon: (Int) -> Unit,
    onUntertitel: (Int) -> Unit,
    onNaechste: () -> Unit,
    onVorherige: () -> Unit,
    onWarteschlange: (() -> Unit)?,
    onZurueck: () -> Unit,
    onVollbild: (Boolean) -> Unit,
) {
    val titel: @Composable (Modifier) -> Unit = { modifier -> TitelBlock(anzeige, modifier) }
    val spurKnoepfe: @Composable () -> Unit = {
        if (anzeige.tonSpuren.isNotEmpty()) {
            SpurMenue(
                symbol = R.drawable.handy_volume,
                beschreibung = stringResource(R.string.handy_audio_track),
                aufschrift = spurAufschrift(anzeige.tonName, anzeige.tonSpuren, anzeige.tonGewaehlt),
                offen = menue == Menue.TON,
                onOffen = { onMenue(if (it) Menue.TON else null) },
                spuren = anzeige.tonSpuren,
                gewaehlt = anzeige.tonGewaehlt,
                mitAus = false,
                onWahl = onTon,
            )
        }
        if (anzeige.utSpuren.isNotEmpty()) {
            val aus = anzeige.utGewaehlt == null || anzeige.utGewaehlt < 0
            SpurMenue(
                symbol = R.drawable.handy_closed_caption,
                beschreibung = stringResource(R.string.handy_subtitles),
                aufschrift =
                    if (aus) {
                        stringResource(R.string.handy_subtitles_off)
                    } else {
                        spurAufschrift(anzeige.utName, anzeige.utSpuren, anzeige.utGewaehlt)
                    },
                offen = menue == Menue.UNTERTITEL,
                onOffen = { onMenue(if (it) Menue.UNTERTITEL else null) },
                spuren = anzeige.utSpuren,
                gewaehlt = anzeige.utGewaehlt,
                mitAus = true,
                onWahl = onUntertitel,
            )
        }
    }
    val mehrKnopf: @Composable () -> Unit = {
        onMehr?.let { mehr ->
            IconButton(onClick = mehr) {
                Icon(
                    painterResource(R.drawable.handy_more_horiz),
                    contentDescription = stringResource(R.string.handy_player_more),
                    tint = Color.White,
                )
            }
        }
    }
    // The controls no longer recompose with every position tick. Media3 can change the available
    // commands while the duration stays the same, so the time bar follows the player's listener.
    var befehlsStand by remember(player) { mutableIntStateOf(0) }
    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
                    befehlsStand++
                }
            }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    val zeitleiste: @Composable (Modifier) -> Unit = { modifier ->
        val spulbar = befehlsStand.let { player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) }
        ZeitZeile(
            liesPosition = position,
            dauer = dauer,
            liesZiehenAnteil = ziehenAnteil,
            kapitel = kapitel,
            aktiv = dauer > 0 && spulbar,
            vorschau = vorschau,
            onZiehen = onZiehen,
            onZiehenFertig = onZiehenFertig,
            modifier = modifier,
        )
    }
    val mitListe = anzeige.hatVorherige || anzeige.hatNaechste
    val wiedergabeKnoepfe: @Composable (playGroesse: Dp) -> Unit = { playGroesse ->
        if (mitListe) {
            ListenKnopf(
                symbol = R.drawable.baseline_skip_previous_24,
                beschreibung = stringResource(R.string.handy_player_previous),
                aktiv = anzeige.hatVorherige,
                onClick = onVorherige,
            )
        }
        SprungKnopf(vor = false, sprung = spruenge.zurueck, onClick = { onSprung(false) })
        PlayKnopf(zeigePlay = zeigePlay, puffert = puffert, groesse = playGroesse, onClick = onPlayPause)
        SprungKnopf(vor = true, sprung = spruenge.vor, onClick = { onSprung(true) })
        if (mitListe) {
            ListenKnopf(
                symbol = R.drawable.baseline_skip_next_24,
                beschreibung = stringResource(R.string.handy_player_next),
                aktiv = anzeige.hatNaechste,
                onClick = onNaechste,
            )
        }
        TempoKnopf(tempo, offen = menue == Menue.TEMPO, onOffen = { onMenue(if (it) Menue.TEMPO else null) })
    }
    val listeUndVollbild: @Composable () -> Unit = {
        onWarteschlange?.let { liste ->
            IconButton(onClick = liste) {
                Icon(
                    Icons.AutoMirrored.Filled.List,
                    contentDescription = stringResource(R.string.handy_player_queue),
                    tint = Color.White,
                )
            }
        }
        IconButton(onClick = { onVollbild(!quer) }) {
            Icon(
                painterResource(if (quer) R.drawable.handy_fullscreen_exit else R.drawable.handy_fullscreen),
                contentDescription = stringResource(if (quer) R.string.handy_fullscreen_exit else R.string.handy_fullscreen),
                tint = Color.White,
            )
        }
    }

    if (quer) {
        Box(Modifier.fillMaxSize()) {
            // Dark only behind the bars at the top and bottom, so the picture stays clear.
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(110.dp)
                    .background(Brush.verticalGradient(0.55f to Color.Black.copy(alpha = 0.78f), 1f to Color.Transparent)),
            )
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(150.dp)
                    .background(Brush.verticalGradient(0f to Color.Transparent, 0.35f to Color.Black.copy(alpha = 0.78f))),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.align(Alignment.TopStart).fillMaxWidth().padding(4.dp),
                ) {
                    ZurueckKnopf(onZurueck)
                    titel(Modifier.weight(1f))
                    spurKnoepfe()
                    mehrKnopf()
                }
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .layout { messbar, constraints ->
                            val leiste = messbar.measure(constraints)
                            layout(
                                leiste.width,
                                leiste.height,
                                mapOf(UntereSteuerungOben to 0, UntereSteuerungUnten to leiste.height),
                            ) {
                                leiste.place(0, 0)
                            }
                        }
                        .padding(start = 8.dp, end = 8.dp, top = 24.dp, bottom = 4.dp),
                ) {
                    zeitleiste(Modifier.padding(horizontal = 8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        wiedergabeKnoepfe(46.dp)
                        Spacer(Modifier.weight(1f))
                        listeUndVollbild()
                    }
                }
            }
        }
    } else {
        // Portrait: the controls frame the picture (above and below it); a dark scrim keeps them
        // readable when the picture fills the screen.
        val insets = WindowInsets.safeDrawing
        val density = LocalDensity.current
        Layout(
            contents =
                listOf(
                    {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .background(Color.Black.copy(alpha = 0.78f))
                                    .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 8.dp),
                        ) {
                            ZurueckKnopf(onZurueck)
                            titel(Modifier.weight(1f).padding(horizontal = 4.dp))
                            mehrKnopf()
                        }
                    },
                    {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .background(Color.Black.copy(alpha = 0.78f))
                                    .padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
                        ) {
                            zeitleiste(Modifier.padding(horizontal = 8.dp))
                            BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                // Keep Play centered. On narrow phones give up the counterweight and
                                // the gaps first so the next episode remains reachable.
                                val kompakt = mitListe && maxWidth < 340.dp
                                val abstand = if (kompakt) 0.dp else 6.dp
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(abstand, Alignment.CenterHorizontally),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Spacer(Modifier.weight(1f, fill = false).width(TempoBreite))
                                    wiedergabeKnoepfe(if (kompakt) 48.dp else 56.dp)
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 4.dp),
                            ) {
                                // The labels get what queue and fullscreen leave; long names are cut off
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    spurKnoepfe()
                                }
                                listeUndVollbild()
                            }
                        }
                    },
                ),
            modifier = Modifier.fillMaxSize(),
        ) { (obenMess, untenMess), constraints ->
            val breite = constraints.maxWidth
            val hoehe = constraints.maxHeight
            val oben = obenMess.first().measure(constraints.copy(minWidth = breite, minHeight = 0))
            val unten = untenMess.first().measure(constraints.copy(minWidth = breite, minHeight = 0))
            val randOben = insets.getTop(density)
            val randUnten = insets.getBottom(density)
            val bildHoehe =
                if (bild.fuellt) {
                    hoehe
                } else {
                    (breite / (bild.verhaeltnis ?: (16f / 9f))).toInt().coerceAtMost(hoehe)
                }
            val bildOben = (hoehe - bildHoehe) / 2
            val bildUnten = bildOben + bildHoehe
            val yOben = (bildOben - oben.height).coerceAtLeast(randOben)
            val yUnten = bildUnten.coerceAtMost(hoehe - randUnten - unten.height).coerceAtLeast(yOben + oben.height)
            layout(
                breite,
                hoehe,
                mapOf(UntereSteuerungOben to yUnten, UntereSteuerungUnten to yUnten + unten.height),
            ) {
                oben.place(0, yOben)
                unten.place(0, yUnten)
            }
        }
    }
}

@Composable
private fun TitelBlock(
    anzeige: SpielerAnzeige,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(
            anzeige.titel,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        anzeige.untertitel?.let {
            Text(
                it,
                color = Color.White.copy(alpha = 0.72f),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Position, time bar and remaining time in one line. While the bar is dragged, [vorschau] is drawn
 * above it at the finger, using the same label widths as the time bar.
 */
@Composable
private fun ZeitZeile(
    liesPosition: () -> Long,
    dauer: Long,
    liesZiehenAnteil: () -> Float?,
    kapitel: List<Long>,
    aktiv: Boolean,
    vorschau: @Composable (positionMs: Long) -> Unit,
    onZiehen: (Float) -> Unit,
    onZiehenFertig: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The only place that reads the ticking values: each tick recomposes this line alone.
    val position = liesPosition()
    val ziehenAnteil = liesZiehenAnteil()
    val links = zeitText(if (dauer > 0) position.coerceAtMost(dauer) else position)
    val rechts = "-" + zeitText((dauer - position).coerceAtLeast(0))
    val zeitStil = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")
    val textMesser = rememberTextMeasurer()
    // Tabular digits give every timestamp in the longest format the same width.
    val hoechstwert = if (dauer > 0) dauer else position
    val muster = remember(hoechstwert) { zeitText(hoechstwert) }
    val dichte = LocalDensity.current
    // The widths change only with the longest time format, not with every tick.
    val linksBreite =
        remember(muster, zeitStil, dichte, textMesser) {
            with(dichte) { textMesser.measure(muster, style = zeitStil, maxLines = 1).size.width.toDp() }
        }
    val rechtsBreite =
        remember(muster, zeitStil, dichte, textMesser) {
            with(dichte) { textMesser.measure("-$muster", style = zeitStil, maxLines = 1).size.width.toDp() }
        }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val linksModifier = Modifier.width(linksBreite.coerceAtMost(maxWidth / 3))
        val rechtsModifier = Modifier.width(rechtsBreite.coerceAtMost(maxWidth / 3))
        Column {
            if (ziehenAnteil != null) {
                // Zero height: the preview grows upwards over the picture, so the bar stays under the finger.
                Box(Modifier.fillMaxWidth().height(0.dp).wrapContentHeight(Alignment.Bottom, unbounded = true)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 4.dp)) {
                        Spacer(linksModifier)
                        Box(Modifier.weight(1f)) {
                            Box(Modifier.offsetByPercent(ziehenAnteil.coerceIn(0f, 1f))) { vorschau(position) }
                        }
                        Spacer(rechtsModifier)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    links,
                    color = Color.White,
                    style = zeitStil,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = linksModifier,
                )
                HandySchmalerRegler(
                    anteil = if (dauer > 0) (position.toFloat() / dauer).coerceIn(0f, 1f) else 0f,
                    onZiehen = onZiehen,
                    onZiehenFertig = onZiehenFertig,
                    farbe = MaterialTheme.colorScheme.primary,
                    spurFarbe = Color(PlayerTheme.TRACK),
                    aktiv = aktiv,
                    marken = remember(kapitel, dauer) { kapitelAnteile(kapitel, dauer) },
                    beschriftung = stringResource(R.string.handy_seek_bar),
                    modifier = Modifier.weight(1f),
                )
                Text(
                    rechts,
                    color = Color.White.copy(alpha = 0.8f),
                    style = zeitStil,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = rechtsModifier,
                )
            }
        }
    }
}

/** Play/pause as an accent-colored circle with a spinner while buffering. */
@Composable
private fun PlayKnopf(
    zeigePlay: Boolean,
    puffert: Boolean,
    groesse: Dp,
    onClick: () -> Unit,
) {
    val beschreibung = stringResource(R.string.handy_play_pause)
    val farben = MaterialTheme.colorScheme
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier
                .padding(horizontal = 4.dp)
                .size(groesse)
                .clip(CircleShape)
                .background(farben.primary)
                .clickable(role = Role.Button, onClickLabel = beschreibung, onClick = onClick),
    ) {
        if (puffert) {
            CircularProgressIndicator(Modifier.size(groesse * 0.5f), color = farben.onPrimary, strokeWidth = 2.5.dp)
        } else {
            Icon(
                painterResource(if (zeigePlay) R.drawable.baseline_play_arrow_24 else R.drawable.baseline_pause_24),
                contentDescription = beschreibung,
                tint = farben.onPrimary,
                modifier = Modifier.size(groesse * 0.6f),
            )
        }
    }
}

/** Let labels grow with the system font until they reach the fixed icon or chip bounds. */
@Composable
private fun spielerSchrift(
    normal: TextUnit,
    grenze: Dp,
): TextUnit = with(LocalDensity.current) {
    val maximal = grenze.toSp()
    if (normal > maximal) maximal else normal
}

/** Keep all eight speeds within thumb reach, even in landscape. */
@Composable
internal fun TempoKnopf(
    tempo: SpielerTempo,
    offen: Boolean,
    onOffen: (Boolean) -> Unit,
) {
    val titel = stringResource(R.string.playback_speed)
    val wert = tempoBeschriftung(tempo.wert)
    val status = if (tempo.erlaubt) wert else stringResource(R.string.handy_player_speed_unavailable)
    val farben = MaterialTheme.colorScheme
    Box(contentAlignment = Alignment.Center) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier
                    .size(TempoBreite, 48.dp)
                    .semantics {
                        contentDescription = titel
                        stateDescription = status
                    }
                    .clickable(enabled = tempo.erlaubt, role = Role.Button) { onOffen(true) }
                    .padding(vertical = 8.dp)
                    .background(Color.White.copy(alpha = 0.14f), CircleShape)
                    .padding(horizontal = 4.dp),
        ) {
            TempoText(wert, Color.White.copy(alpha = if (tempo.erlaubt) 1f else 0.45f))
        }
        DropdownMenu(expanded = offen && tempo.erlaubt, onDismissRequest = { onOffen(false) }) {
            Column(Modifier.widthIn(min = 256.dp, max = 360.dp).padding(horizontal = 8.dp).selectableGroup()) {
                BasicText(
                    text = titel,
                    style = MaterialTheme.typography.labelLarge.copy(color = farben.onSurfaceVariant, lineHeight = 1.2.em),
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = spielerSchrift(9.sp, 14.dp), maxFontSize = 14.sp),
                    modifier = Modifier.padding(8.dp),
                )
                SPIELER_GESCHWINDIGKEITEN.chunked(4).forEach { zeile ->
                    Row {
                        zeile.forEach { option ->
                            val aktiv = option == tempo.wert
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .selectable(selected = aktiv, role = Role.RadioButton) {
                                            tempo.onWahl(option)
                                            onOffen(false)
                                        }.padding(3.dp)
                                        .background(if (aktiv) farben.primary else Color.Transparent, CircleShape)
                                        .padding(horizontal = 3.dp),
                            ) {
                                TempoText(tempoBeschriftung(option), if (aktiv) farben.onPrimary else farben.onSurface)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TempoText(
    wert: String,
    farbe: Color,
) {
    BasicText(
        text = wert,
        style = MaterialTheme.typography.labelLarge.copy(color = farbe, fontWeight = FontWeight.SemiBold, lineHeight = 1.2.em),
        maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = spielerSchrift(9.sp, 12.dp), maxFontSize = 15.sp),
    )
}

/** Previous/next item of the queue. */
@Composable
private fun ListenKnopf(
    @DrawableRes symbol: Int,
    beschreibung: String,
    aktiv: Boolean,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = aktiv, modifier = Modifier.size(44.dp)) {
        Icon(
            painterResource(symbol),
            contentDescription = beschreibung,
            tint = Color.White.copy(alpha = if (aktiv) 1f else 0.35f),
            modifier = Modifier.size(26.dp),
        )
    }
}

/** Round arrow with the skip amount in seconds in it; mirrored for forward. */
@Composable
private fun SprungKnopf(
    vor: Boolean,
    sprung: Duration,
    onClick: () -> Unit,
) {
    val zahl = sprungZahl(sprung)
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painterResource(R.drawable.handy_replay),
                contentDescription =
                    stringResource(if (vor) R.string.handy_player_seek_forward else R.string.handy_player_seek_back, zahl),
                tint = Color.White,
                modifier = Modifier.size(32.dp).scale(scaleX = if (vor) -1f else 1f, scaleY = 1f),
            )
            Text(
                zahl.toString(),
                color = Color.White,
                fontSize = if (zahl >= 100) spielerSchrift(7.sp, 8.dp) else spielerSchrift(8.sp, 10.dp),
                lineHeight = 1.em,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/**
 * Audio or subtitle button: a small label with the icon and [aufschrift] (the current language),
 * or only the icon when there is no text. Opens the list of tracks.
 */
@Composable
private fun SpurMenue(
    @DrawableRes symbol: Int,
    beschreibung: String,
    aufschrift: String?,
    offen: Boolean,
    onOffen: (Boolean) -> Unit,
    spuren: List<SimpleMediaStream>,
    gewaehlt: Int?,
    mitAus: Boolean,
    onWahl: (Int) -> Unit,
) {
    Box {
        if (aufschrift == null) {
            IconButton(onClick = { onOffen(true) }) {
                Icon(painterResource(symbol), contentDescription = beschreibung, tint = Color.White)
            }
        } else {
            // 48 dp touch area around a 32 dp label
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier
                        .height(48.dp)
                        .clickable(role = Role.Button, onClickLabel = beschreibung) { onOffen(true) },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier =
                        Modifier
                            .height(32.dp)
                            .widthIn(max = 160.dp)
                            .background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
                            .padding(start = 9.dp, end = 12.dp),
                ) {
                    Icon(painterResource(symbol), contentDescription = beschreibung, tint = Color.White, modifier = Modifier.size(18.dp))
                    Text(
                        aufschrift,
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontSize = spielerSchrift(14.sp, 21.dp),
                        lineHeight = 1.2.em,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        DropdownMenu(expanded = offen, onDismissRequest = { onOffen(false) }) {
            Text(
                beschreibung,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (mitAus) {
                SpurEintrag(
                    text = stringResource(R.string.handy_subtitles_off),
                    zusatz = null,
                    aktiv = gewaehlt == null || gewaehlt < 0,
                ) {
                    onOffen(false)
                    onWahl(TrackIndex.DISABLED)
                }
            }
            spuren.forEach { spur ->
                SpurEintrag(
                    text = spur.displayTitle,
                    zusatz = spur.streamTitle?.takeIf { it != spur.displayTitle },
                    aktiv = gewaehlt == spur.index,
                ) {
                    onOffen(false)
                    onWahl(spur.index)
                }
            }
        }
    }
}

@Composable
private fun SpurEintrag(
    text: String,
    zusatz: String?,
    aktiv: Boolean,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Column {
                Text(text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                zusatz?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        leadingIcon = {
            if (aktiv) {
                Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            } else {
                Box(Modifier.size(24.dp))
            }
        },
        onClick = onClick,
        modifier = Modifier.widthIn(min = 200.dp, max = 360.dp),
    )
}
