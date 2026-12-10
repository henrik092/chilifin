package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Building blocks of the Seerr pages: tile and row for Seerr items, status labels, opening an
// item, and a change counter so lists reload after a request.

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.DiscoverItem
import com.github.damontecres.wholphin.data.model.SeerrAvailability
import com.github.damontecres.wholphin.data.model.SeerrItemType
import com.github.damontecres.wholphin.util.DataLoadingState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Grows by one after a request was sent or cancelled on the phone, so the Discover rows and the
 * requests page reload their status badges.
 */
@Singleton
class HandySeerrAenderungen
    @Inject
    constructor() {
        private val _zaehler = MutableStateFlow(0L)
        val zaehler: StateFlow<Long> = _zaehler

        fun geaendert() {
            _zaehler.value += 1
        }
    }

/** Opens a Seerr item: people show their credits, movies and series the Seerr detail page. */
fun HandyNavigator.seerrOeffnen(item: DiscoverItem) {
    when (item.type) {
        SeerrItemType.PERSON -> hinzufuegen(HandySeerrPersonZiel(item.id, item.title, neueNr()))
        SeerrItemType.MOVIE, SeerrItemType.TV -> hinzufuegen(HandySeerrDetailZiel(item, neueNr()))
        SeerrItemType.UNKNOWN -> {}
    }
}

/** Short label of a Seerr status; null for "not requested". */
@StringRes
fun seerrStatusText(verfuegbarkeit: SeerrAvailability): Int? =
    when (verfuegbarkeit) {
        SeerrAvailability.UNKNOWN -> null
        SeerrAvailability.PENDING -> R.string.handy_discover_status_pending
        SeerrAvailability.PROCESSING -> R.string.handy_discover_status_processing
        SeerrAvailability.PARTIALLY_AVAILABLE -> R.string.handy_discover_status_partial
        SeerrAvailability.AVAILABLE -> R.string.handy_discover_status_available
        SeerrAvailability.BLOCKLISTED -> R.string.handy_discover_status_blocklisted
        SeerrAvailability.DELETED -> R.string.handy_discover_status_deleted
    }

@Composable
private fun statusSymbol(verfuegbarkeit: SeerrAvailability): ImageVector? =
    when (verfuegbarkeit) {
        SeerrAvailability.AVAILABLE, SeerrAvailability.PARTIALLY_AVAILABLE -> Icons.Default.Check
        SeerrAvailability.PENDING, SeerrAvailability.PROCESSING -> ImageVector.vectorResource(R.drawable.handy_schedule)
        SeerrAvailability.BLOCKLISTED, SeerrAvailability.DELETED -> Icons.Default.Close
        SeerrAvailability.UNKNOWN -> null
    }

/** Small round badge on a tile: check = available, clock = requested. */
@Composable
fun SeerrStatusPunkt(
    verfuegbarkeit: SeerrAvailability,
    modifier: Modifier = Modifier,
) {
    val symbol = statusSymbol(verfuegbarkeit) ?: return
    val farbe =
        when (verfuegbarkeit) {
            SeerrAvailability.AVAILABLE -> MaterialTheme.colorScheme.primary
            SeerrAvailability.PARTIALLY_AVAILABLE -> MaterialTheme.colorScheme.secondary
            SeerrAvailability.PENDING, SeerrAvailability.PROCESSING -> MaterialTheme.colorScheme.tertiary
            else -> MaterialTheme.colorScheme.error
        }
    Box(
        modifier
            .size(22.dp)
            .background(farbe, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            symbol,
            contentDescription = seerrStatusText(verfuegbarkeit)?.let { stringResource(it) },
            tint = MaterialTheme.colorScheme.surface,
            modifier = Modifier.size(14.dp),
        )
    }
}

/** Status as a pill with text (detail page, request list). */
@Composable
fun SeerrStatusPille(
    @StringRes text: Int,
    farbe: Color,
    modifier: Modifier = Modifier,
) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.surface,
        modifier =
            modifier
                .background(farbe, HandyChipForm)
                .padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

@Composable
fun seerrStatusFarbe(verfuegbarkeit: SeerrAvailability): Color =
    when (verfuegbarkeit) {
        SeerrAvailability.AVAILABLE -> MaterialTheme.colorScheme.primary
        SeerrAvailability.PARTIALLY_AVAILABLE -> MaterialTheme.colorScheme.secondary
        SeerrAvailability.PENDING, SeerrAvailability.PROCESSING -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.error
    }

/** Poster tile of a Seerr item (movie, series or person) with title, year and status badge. */
@Composable
fun SeerrKachel(
    item: DiscoverItem,
    onClick: (DiscoverItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val bildAnfrage = handyBildAnfrage(mitBildBreite(item.posterUrl, 300), 300, 450)
    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(HandyKachelForm)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .clickable { onClick(item) },
        ) {
            if (bildAnfrage != null) {
                AsyncImage(
                    model = bildAnfrage,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (item.type == SeerrItemType.PERSON) {
                Icon(
                    Icons.Default.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center).size(40.dp),
                )
            }
            SeerrStatusPunkt(item.availability, Modifier.align(Alignment.TopEnd).padding(6.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            item.title ?: "",
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val unter = item.subtitle ?: item.releaseDate?.year?.toString()
        if (unter != null) {
            Text(
                unter,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Row title; with [onMehr] the whole title is tappable and shows an arrow ("show all"). */
@Composable
fun SeerrReihenTitel(
    titel: String,
    onMehr: (() -> Unit)?,
    modifier: Modifier = Modifier,
    sucht: Boolean = false,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier =
            modifier
                .then(if (onMehr != null) Modifier.clickable(onClick = onMehr) else Modifier)
                .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Text(
            titel,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (onMehr != null) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = stringResource(R.string.handy_discover_show_all),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (sucht) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
    }
}

/** Horizontal row of Seerr tiles. */
@Composable
fun SeerrKachelReihe(
    items: List<DiscoverItem>,
    onClick: (DiscoverItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        state = rememberHandyRowState(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier,
    ) {
        // Seerr ids are unique per type only (a movie and a series can share one).
        itemsIndexed(items, key = { i, it -> "${it.type}-${it.id}-$i" }, contentType = { _, _ -> "seerr" }) { _, item ->
            SeerrKachel(item, onClick, Modifier.width(112.dp))
        }
    }
}

/**
 * A row with title in all its states: loading (spinner next to the title), error with retry,
 * empty (hidden), items.
 */
@Composable
fun SeerrReihe(
    titel: String,
    zustand: DataLoadingState<List<DiscoverItem>>,
    onClick: (DiscoverItem) -> Unit,
    onNochmal: () -> Unit,
    onMehr: (() -> Unit)?,
) {
    when (zustand) {
        DataLoadingState.Pending, DataLoadingState.Loading -> {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SeerrReihenTitel(titel, onMehr = null, sucht = true)
                Box(Modifier.fillMaxWidth().height(200.dp))
            }
        }

        is DataLoadingState.Error -> {
            Column(Modifier.padding(horizontal = 16.dp)) {
                SeerrReihenTitel(titel, onMehr = null, modifier = Modifier.padding(start = 0.dp))
                Text(
                    stringResource(R.string.handy_discover_error_row),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
                HandyFehlerDetail(zustand.localizedMessage)
                TextButton(onClick = onNochmal) { Text(stringResource(R.string.handy_try_again)) }
            }
        }

        is DataLoadingState.Success -> {
            if (zustand.data.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SeerrReihenTitel(titel, onMehr = onMehr)
                    SeerrKachelReihe(zustand.data, onClick)
                }
            }
        }
    }
}
