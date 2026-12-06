package com.github.damontecres.wholphin.ui.handy

// chillfin: eigene Datei für die Handy-Oberfläche (Phase 2), nicht aus Wholphin.
// Bausteine, die mehrere Handy-Seiten nutzen.

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.ui.LocalImageUrlService
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.extensions.ticks
import kotlin.time.Duration

/**
 * Querformat-Bild: bei Folgen das Bild der Folge, sonst Thumb oder Hintergrund. Items with
 * neither (e.g. home videos, folders) fall back to their primary image instead of staying empty.
 */
@Composable
fun breitesBild(
    item: BaseItem,
    breite: Int = 480,
): String? {
    val urls = LocalImageUrlService.current
    return remember(item, breite) {
        if (item.type == BaseItemKind.EPISODE) {
            urls.getItemImageUrl(item, ImageType.PRIMARY, fillWidth = breite, useSeriesForPrimary = false)
        } else if (hatBreitesBild(item)) {
            urls.getItemImageUrl(item, ImageType.THUMB, fillWidth = breite)
        } else {
            urls.getItemImageUrl(item, ImageType.PRIMARY, fillWidth = breite)
        }
    }
}

/** true if Wholphin's THUMB lookup finds an image: own thumb, own backdrop or a season's parent thumb. */
private fun hatBreitesBild(item: BaseItem): Boolean {
    val d = item.data
    return d.imageTags?.containsKey(ImageType.THUMB) == true ||
        !d.backdropImageTags.isNullOrEmpty() ||
        (item.type == BaseItemKind.SEASON && d.parentThumbItemId != null)
}

/** Hochformat-Bild (Poster). */
@Composable
fun posterBild(
    item: BaseItem,
    breite: Int = 300,
): String? {
    val urls = LocalImageUrlService.current
    return remember(item, breite) { urls.getItemImageUrl(item, ImageType.PRIMARY, fillWidth = breite) }
}

/** „S1 · F3 · noch 14 min“ bei Folgen, „2019 · 112 min“ sonst. */
@Composable
fun folgenText(item: BaseItem): String? {
    val d = item.data
    val teile = mutableListOf<String>()
    if (item.type == BaseItemKind.EPISODE) {
        d.parentIndexNumber?.let { teile.add(stringResource(R.string.handy_season_short, it)) }
        d.indexNumber?.let { teile.add(stringResource(R.string.handy_episode_short, it)) }
    } else {
        d.productionYear?.let { teile.add(it.toString()) }
    }
    val rest = item.timeRemainingOrRuntime
    if (rest != null && rest > Duration.ZERO) {
        val min = rest.inWholeMinutes.coerceAtLeast(1).toInt()
        teile.add(
            if (item.playbackPosition > Duration.ZERO) {
                stringResource(R.string.handy_minutes_left, min)
            } else {
                stringResource(R.string.handy_duration_minutes, min)
            },
        )
    }
    return teile.joinToString(" · ").ifBlank { null }
}

/** Gesehener Anteil zwischen 0 und 1, null wenn nicht angefangen. */
fun fortschritt(item: BaseItem): Float? =
    item.data.userData
        ?.playedPercentage
        ?.toFloat()
        ?.div(100f)
        ?.takeIf { it > 0f }

/** Laufzeit als „1 h 52 min“ oder „24 min“. */
@Composable
fun dauerText(dauer: Duration?): String? {
    if (dauer == null || dauer <= Duration.ZERO) return null
    val minuten = dauer.inWholeMinutes.coerceAtLeast(1).toInt()
    val h = minuten / 60
    val m = minuten % 60
    return when {
        h == 0 -> stringResource(R.string.handy_duration_minutes, m)
        m == 0 -> stringResource(R.string.handy_duration_hours, h)
        else -> stringResource(R.string.handy_duration_hours_minutes, h, m)
    }
}

fun laufzeit(item: BaseItem): Duration? = item.data.runTimeTicks?.ticks

/** Restzeit eines angefangenen Titels, sonst null. */
fun restzeit(item: BaseItem): Duration? {
    if (item.playbackPosition <= Duration.ZERO) return null
    val gesamt = laufzeit(item) ?: return null
    return (gesamt - item.playbackPosition).takeIf { it > Duration.ZERO }
}

/** Kopfzeile mit Zurück-Pfeil für Unterseiten. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HandyKopf(
    titel: String,
    onZurueck: () -> Unit,
) {
    TopAppBar(
        title = { Text(titel, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold) },
        navigationIcon = {
            IconButton(onClick = onZurueck) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.handy_back))
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
    )
}

/** Fehlertext mit „Nochmal versuchen“. */
@Composable
fun HandyFehler(
    text: String,
    onNochmal: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        if (onNochmal != null) {
            Spacer(Modifier.height(16.dp))
            Button(onClick = onNochmal) { Text(stringResource(R.string.handy_try_again)) }
        }
    }
}

/** Fortschrittsbalken in Akzentfarbe ohne Endpunkt. */
@Composable
fun HandyFortschritt(
    wert: Float,
    modifier: Modifier = Modifier,
    spur: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    LinearProgressIndicator(
        progress = { wert },
        modifier = modifier.height(3.dp).clip(CircleShape),
        trackColor = spur,
        drawStopIndicator = {},
    )
}

/**
 * Kachel mit Bild und Titel für Raster und Reihen. [item] null zeigt einen Platzhalter, solange
 * die Seite der Liste noch lädt.
 */
@Composable
fun HandyKachel(
    item: BaseItem?,
    breit: Boolean,
    onClick: (BaseItem) -> Unit,
    modifier: Modifier = Modifier,
    untertitel: String? = null,
) {
    val bild =
        when {
            item == null -> null
            breit -> breitesBild(item)
            else -> posterBild(item)
        }
    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(if (breit) 16f / 9f else 2f / 3f)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .then(if (item != null) Modifier.clickable { onClick(item) } else Modifier),
        ) {
            if (item != null) {
                AsyncImage(
                    model = bild,
                    contentDescription = item.title ?: item.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                fortschritt(item)?.let {
                    HandyFortschritt(
                        it,
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(6.dp),
                        spur = Color.Black.copy(alpha = 0.5f),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            item?.let { it.title ?: it.name } ?: "",
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (untertitel != null) {
            Text(
                untertitel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
