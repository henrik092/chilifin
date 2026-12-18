package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Building blocks of the detail pages (movie, series, episode, person): action buttons, rows for
// cast, trailers, chapters, extras and similar items, genre/studio chips, ratings and the choice of
// version, audio and subtitles before playback.

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.chilifin.player.usesVideoThumbnail
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ChosenStreams
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.Chapter
import com.github.damontecres.wholphin.data.model.LocalTrailer
import com.github.damontecres.wholphin.data.model.Person
import com.github.damontecres.wholphin.data.model.RemoteTrailer
import com.github.damontecres.wholphin.data.model.Trailer
import com.github.damontecres.wholphin.ui.cards.rememberChapterImageModel
import com.github.damontecres.wholphin.util.BlockingList
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.NameGuidPair
import org.jellyfin.sdk.model.api.PersonKind
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import timber.log.Timber
import java.util.Locale
import java.util.UUID
import kotlin.time.Duration

private val rot = Color(0xFFE53935)

/** Heading above a row of a detail page. */
@Composable
fun DetailUeberschrift(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = modifier.padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 8.dp),
    )
}

/** Round buttons below the play button: watched, favorite and "more" (opens the item menu). */
@Composable
fun DetailKnoepfe(
    item: BaseItem,
    onGesehen: () -> Unit,
    onFavorit: () -> Unit,
    onMehr: () -> Unit,
    modifier: Modifier = Modifier,
    zusatz: @Composable () -> Unit = {},
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        val farben = IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
        FilledTonalIconButton(onClick = onGesehen, colors = farben) {
            if (item.played) {
                Icon(Icons.Default.CheckCircle, contentDescription = stringResource(R.string.mark_unwatched), tint = MaterialTheme.colorScheme.primary)
            } else {
                Icon(Icons.Default.CheckCircle, contentDescription = stringResource(R.string.mark_watched))
            }
        }
        FilledTonalIconButton(onClick = onFavorit, colors = farben) {
            if (item.favorite) {
                Icon(Icons.Default.Favorite, contentDescription = stringResource(R.string.remove_favorite), tint = rot)
            } else {
                Icon(Icons.Default.FavoriteBorder, contentDescription = stringResource(R.string.add_favorite))
            }
        }
        zusatz()
        FilledTonalIconButton(onClick = onMehr, colors = farben) {
            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.handy_details_more))
        }
    }
}

/** "★ 7.8 · 87 % · FSK 12" from community rating, critic rating and age rating; null if none. */
fun bewertungText(
    gemeinschaft: Float?,
    kritiker: Float?,
    freigabe: String?,
): String? =
    listOfNotNull(
        gemeinschaft?.takeIf { it > 0f }?.let { "★ " + String.format(Locale.ROOT, "%.1f", it) },
        kritiker?.takeIf { it > 0f }?.let { "${it.toInt()} %" },
        freigabeKurz(freigabe),
    ).joinToString(" · ").ifBlank { null }

/**
 * Short parental rating for display. Some servers store several ratings in one field
 * ("DE:FSK 12 / DE:FSK-12 / DE:12"); this keeps the first one and drops the country prefix,
 * so the line shows "FSK 12".
 */
fun freigabeKurz(freigabe: String?): String? =
    freigabe
        ?.split(" / ")
        ?.firstOrNull()
        ?.trim()
        ?.replace(Regex("^[A-Za-z]{2}:"), "")
        ?.trim()
        ?.takeIf { it.isNotBlank() }

/** Names of the people of a kind (e.g. directors), without duplicates, in order. */
fun namenVon(
    personen: List<Person>,
    art: PersonKind,
): List<String> = personen.filter { it.type == art }.mapNotNull { it.name?.takeIf(String::isNotBlank) }.distinct()

/** Ratings, tagline, director and writers below the description. */
@Composable
fun DetailFakten(
    item: BaseItem,
    personen: List<Person>,
    modifier: Modifier = Modifier,
) {
    val d = item.data
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        d.taglines?.firstOrNull()?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
        val regie = remember(personen) { namenVon(personen, PersonKind.DIRECTOR) }
        val buch = remember(personen) { namenVon(personen, PersonKind.WRITER) }
        if (regie.isNotEmpty()) FaktZeile(stringResource(R.string.director), regie.joinToString(", "))
        if (buch.isNotEmpty()) FaktZeile(stringResource(R.string.writer), buch.joinToString(", "))
    }
}

@Composable
private fun FaktZeile(
    label: String,
    wert: String,
) {
    Row {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(110.dp),
        )
        Text(wert, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

/** Genres and studios as chips; tapping one opens the filtered list (HandyGefiltertZiel). */
@Composable
fun GenreStudioChips(
    genres: List<NameGuidPair>,
    studios: List<NameGuidPair>,
    sammlungsTyp: CollectionType?,
) {
    if (genres.isEmpty() && studios.isEmpty()) return
    val navigator = handyNavigator()
    LazyRow(
        state = rememberHandyRowState(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(genres, key = { "g-${it.id}" }, contentType = { "chip" }) { genre ->
            DetailChip(genre.name ?: "") {
                navigator.hinzufuegen(HandyGefiltertZiel(HandyFilterArt.GENRE, genre.id, genre.name ?: "", sammlungsTyp, neueNr()))
            }
        }
        items(studios, key = { "s-${it.id}" }, contentType = { "chip" }) { studio ->
            DetailChip(studio.name ?: "", zweitrangig = true) {
                navigator.hinzufuegen(HandyGefiltertZiel(HandyFilterArt.STUDIO, studio.id, studio.name ?: "", sammlungsTyp, neueNr()))
            }
        }
    }
}

@Composable
private fun DetailChip(
    text: String,
    zweitrangig: Boolean = false,
    onClick: () -> Unit,
) {
    AssistChip(
        onClick = onClick,
        label = { Text(text, maxLines = 1) },
        shape = RoundedCornerShape(50),
        colors =
            AssistChipDefaults.assistChipColors(
                containerColor = if (zweitrangig) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
                labelColor = MaterialTheme.colorScheme.onSurface,
            ),
        border = if (zweitrangig) AssistChipDefaults.assistChipBorder(true) else null,
    )
}

/** Cast and crew: round pictures with name and role; tap opens the person page. */
@Composable
fun PersonenZeile(personen: List<Person>) {
    if (personen.isEmpty()) return
    val navigator = handyNavigator()
    DetailUeberschrift(stringResource(R.string.cast_and_crew))
    LazyRow(
        state = rememberHandyRowState(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // A person can appear twice (e.g. director and writer); the index keeps the keys unique.
        items(personen.size, key = { "p-${personen[it].id}-$it" }, contentType = { "person" }) { i ->
            val person = personen[i]
            val bildAnfrage = handyBildAnfrage(mitBildBreite(person.imageUrl, 200), 200, 200)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier =
                    Modifier
                        .width(84.dp)
                        .clip(HandyKleineForm)
                        .clickable { navigator.hinzufuegen(HandyPersonZiel(person.id, neueNr())) }
                        .padding(vertical = 4.dp),
            ) {
                Box(
                    Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.Person, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    AsyncImage(
                        model = bildAnfrage,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    person.name ?: "",
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                person.role?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** Opens a trailer: local ones play in the phone player, remote ones (YouTube ...) in another app. */
fun trailerOeffnen(
    context: Context,
    trailer: Trailer,
    navigator: HandyNavigator,
) {
    when (trailer) {
        is LocalTrailer -> {
            navigator.abspielenMit(trailer.baseItem, 0L)
        }

        is RemoteTrailer -> {
            // Only web links: the URL comes from the server's metadata and must not open arbitrary intents.
            val uri = trailer.url.toUri()
            val web = uri.scheme?.lowercase() in setOf("http", "https")
            try {
                if (!web) error("not a web link")
                context.startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
            } catch (ex: Exception) { // not a coroutine: startActivity
                Timber.w(ex, "chillfin: trailer not opened")
                Toast.makeText(context, context.getString(R.string.handy_details_no_app), Toast.LENGTH_SHORT).show()
            }
        }
    }
}

@Composable
fun TrailerZeile(trailer: List<Trailer>) {
    if (trailer.isEmpty()) return
    val navigator = handyNavigator()
    val context = LocalContext.current
    DetailUeberschrift(pluralStringResource(R.plurals.trailers, trailer.size))
    LazyRow(
        state = rememberHandyRowState(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(trailer.size, key = { "t-$it" }, contentType = { "trailer" }) { i ->
            val t = trailer[i]
            val unter =
                when (t) {
                    is RemoteTrailer -> t.subtitle
                    is LocalTrailer -> null
                }
            AssistChip(
                onClick = { trailerOeffnen(context, t, navigator) },
                label = {
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text(t.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(180.dp))
                        unter?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                },
                leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                shape = RoundedCornerShape(12.dp),
                colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                border = null,
            )
        }
    }
}

/** Chapters with their image and start time; tap plays from there. */
@Composable
fun KapitelZeile(
    item: BaseItem,
    kapitel: List<Chapter>,
) {
    if (kapitel.size < 2) return
    val navigator = handyNavigator()
    DetailUeberschrift(stringResource(R.string.chapters))
    LazyRow(
        state = rememberHandyRowState(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        itemsIndexed(kapitel, key = { i, k -> "k-${k.index}-$i" }, contentType = { _, _ -> "kapitel" }) { index, k ->
            val bild = rememberChapterImageModel(k, cardHeight = 90.dp)
            val bildAnfrage = if (bild is String) handyBildAnfrage(bild, 320, 180) else bild
            Column(
                Modifier
                    .width(160.dp)
                    .clip(HandyKleineForm)
                    .clickable { navigator.abspielenMit(item, k.position.inWholeMilliseconds, exact = true) },
            ) {
                PhoneTileArtwork(
                    model = bildAnfrage,
                    kind = BaseItemKind.VIDEO,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    compactFallback = true,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(HandyKleineForm)
                            .background(MaterialTheme.colorScheme.surfaceContainer),
                )
                Text(
                    chapterTitleOrNull(k) ?: stringResource(R.string.handy_home_video_chapter_number, index + 1),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Text(
                    zeitText(k.position),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** "1:02:05" or "12:40". */
fun zeitText(dauer: Duration): String {
    val s = dauer.inWholeSeconds.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sek = s % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sek) else String.format(Locale.ROOT, "%d:%02d", m, sek)
}

/** Extras (featurettes, deleted scenes ...) as wide tiles; tap plays, long press opens the item menu. */
@Composable
fun ExtrasZeile(extras: List<HandyExtra>) {
    if (extras.isEmpty()) return
    val navigator = handyNavigator()
    DetailUeberschrift(stringResource(R.string.handy_details_extras))
    LazyRow(
        state = rememberHandyRowState(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(extras.size, key = { "e-${extras[it].item.id}-$it" }, contentType = { "extra" }) { i ->
            val extra = extras[i]
            HandyKachel(
                item = extra.item,
                breit = true,
                onClick = { navigator.abspielenMit(it, 0L) },
                modifier = Modifier.width(180.dp),
                untertitel = extra.art,
            )
        }
    }
}

/** A row of item tiles (e.g. "More like this"); tap opens, long press opens the item menu. */
@Composable
fun ItemZeile(
    titel: String,
    items: List<BaseItem?>,
    breit: Boolean = false,
) {
    if (items.isEmpty()) return
    val navigator = handyNavigator()
    DetailUeberschrift(titel)
    val istPager = items is BlockingList<*>
    LazyRow(
        state = rememberHandyRowState(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Accessing items[i] loads missing pages of Wholphin's pagers; keep index keys for pagers
        // so placeholders update in place when their page arrives instead of recreating the slot.
        items(
            items.size,
            key = { i -> if (istPager) i else items[i]?.id?.let { "i-$it" } ?: "leer-$i" },
            contentType = { i ->
                if (breit || (!istPager && usesVideoThumbnail(items[i]?.type?.name))) "breit" else "poster"
            },
        ) { i ->
            val item = items[i]
            val wide = breit || usesVideoThumbnail(item?.type?.name)
            HandyKachel(
                item = item,
                breit = wide,
                onClick = { navigator.oeffnen(it) },
                modifier = Modifier.width(if (wide) 180.dp else 110.dp),
                untertitel = item?.let { if (it.type == BaseItemKind.EPISODE) it.name else it.data.productionYear?.toString() },
            )
        }
    }
}

/** Which choice sheet is open. */
private enum class WahlArt { VERSION, AUDIO, UNTERTITEL }

/**
 * Buttons for version, audio and subtitles before playback (only those that offer a choice), with
 * the current choice on them, plus "Clear track choices" when something is saved.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpurWahlKnoepfe(
    item: BaseItem,
    gewaehlt: ChosenStreams?,
    onVersion: (UUID) -> Unit,
    onSpur: (MediaStreamType, Int) -> Unit,
    onZuruecksetzen: () -> Unit,
    modifier: Modifier = Modifier,
    download: HandyDownload? = null,
) {
    val quellen = item.data.mediaSources.orEmpty()
    if (quellen.isEmpty()) return
    val quelle = gewaehlt?.source ?: quellen.first()
    val audio = spurAnzahl(quelle, MediaStreamType.AUDIO)
    val untertitel = spurAnzahl(quelle, MediaStreamType.SUBTITLE)
    if (quellen.size < 2 && audio < 2 && untertitel == 0) return
    var offen by remember { mutableStateOf<WahlArt?>(null) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (quellen.size > 1) {
            WahlKnopf(stringResource(R.string.version), quelle.name ?: "", null) { offen = WahlArt.VERSION }
        }
        if (download?.zustand == DownloadZustand.FERTIG) {
            val notice = when {
                !download.matchesSource(quelle.id, quellen.size) ->
                    stringResource(R.string.handy_download_other_version, download.titel)
                gewaehlt != null && !OfflineSpurWahl.supports(download, OfflineSpurWahl.startTracks(gewaehlt)) ->
                    stringResource(R.string.handy_download_other_track)
                else -> null
            }
            if (notice != null) {
                Text(
                    text = notice,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (audio > 1) {
            WahlKnopf(stringResource(R.string.audio), gewaehltText(gewaehlt, MediaStreamType.AUDIO) ?: "", R.drawable.handy_audiotrack) { offen = WahlArt.AUDIO }
        }
        if (untertitel > 0) {
            WahlKnopf(stringResource(R.string.subtitles), gewaehltText(gewaehlt, MediaStreamType.SUBTITLE) ?: "", R.drawable.handy_subtitles) {
                offen = WahlArt.UNTERTITEL
            }
        }
        if (wahlGespeichert(gewaehlt)) {
            Text(
                stringResource(R.string.clear_track_choices),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onZuruecksetzen).padding(6.dp),
            )
        }
    }
    offen?.let { art ->
        ModalBottomSheet(
            onDismissRequest = { offen = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            val optionen =
                when (art) {
                    WahlArt.VERSION -> versionOptionen(quellen, gewaehlt?.source?.id?.toUUIDOrNull())
                    WahlArt.AUDIO -> spurOptionen(quelle, MediaStreamType.AUDIO, gewaehlt?.audioStream?.stream?.index)
                    WahlArt.UNTERTITEL -> spurOptionen(quelle, MediaStreamType.SUBTITLE, gewaehlt?.subtitleStream?.stream?.index)
                }
            val titel =
                stringResource(
                    R.string.choose_stream,
                    stringResource(
                        when (art) {
                            WahlArt.VERSION -> R.string.version
                            WahlArt.AUDIO -> R.string.audio
                            WahlArt.UNTERTITEL -> R.string.subtitles
                        },
                    ),
                )
            Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                HandyWahlListe(titel, optionen) { wert ->
                    when (art) {
                        WahlArt.VERSION -> wert.toUUIDOrNull()?.let(onVersion)
                        WahlArt.AUDIO -> wert.toIntOrNull()?.let { onSpur(MediaStreamType.AUDIO, it) }
                        WahlArt.UNTERTITEL -> wert.toIntOrNull()?.let { onSpur(MediaStreamType.SUBTITLE, it) }
                    }
                    offen = null
                }
            }
        }
    }
}

@Composable
private fun WahlKnopf(
    art: String,
    wert: String,
    symbol: Int?,
    onClick: () -> Unit,
) {
    OutlinedButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
        if (symbol != null) {
            Icon(painterResource(symbol), contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text("$art: ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(wert, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Long-press helper for list rows that are not HandyKachel (e.g. episode rows). */
@Composable
fun Modifier.mitMenue(
    item: BaseItem?,
    onClick: (BaseItem) -> Unit,
): Modifier {
    val aktionen = handyAktionen()
    return if (item == null) {
        this
    } else {
        combinedClickable(onClick = { onClick(item) }, onLongClick = { aktionen.oeffnen(item) })
    }
}

/**
 * Calls [onAenderung] whenever an item action changed something (handyAktionen().geaendert()), also
 * when that happened while this page was not on screen.
 */
@Composable
fun BeiAenderung(
    schluessel: Any,
    onAenderung: () -> Unit,
) {
    val aktionen = handyAktionen()
    var bekannt by rememberSaveable(schluessel) { mutableLongStateOf(aktionen.aenderung.value) }
    val aktuell by rememberUpdatedState(onAenderung)
    LaunchedEffect(schluessel) {
        aktionen.aenderung.collect { wert ->
            if (wert != bekannt) {
                bekannt = wert
                aktuell()
            }
        }
    }
}
