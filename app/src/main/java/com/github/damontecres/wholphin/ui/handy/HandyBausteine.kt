package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (phase 2), not from Wholphin.
// Building blocks used by several phone pages.

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chilifin.player.usesVideoThumbnail
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.ui.LocalImageUrlService
import com.github.damontecres.wholphin.ui.PosterUrl
import com.github.damontecres.wholphin.ui.posterUrl
import com.github.damontecres.wholphin.util.RequestPager
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.extensions.ticks
import kotlin.time.Duration

/**
 * Landscape image: for episodes the episode's image, otherwise thumb or backdrop. Items with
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

/** Portrait image (poster). */
@Composable
fun posterBild(
    item: BaseItem,
    breite: Int = 300,
): String? {
    val urls = LocalImageUrlService.current
    return remember(item, breite) { urls.getItemImageUrl(item, ImageType.PRIMARY, fillWidth = breite) }
}

/**
 * The picture of a 2:3 poster tile (rule: PosterArt.kt): an episode shows the poster of its
 * series, then of its season, then its own still. A [PosterUrl.wide] picture is to be shown whole
 * ([ContentScale.Fit]) instead of cropped.
 */
@Composable
fun posterKachelBild(
    item: BaseItem?,
    breite: Int = 300,
): PosterUrl? {
    val urls = LocalImageUrlService.current
    return remember(item, breite) { item?.let { urls.posterUrl(it, fillWidth = breite) } }
}

/** "S1 · E3 · 14 min left" for episodes, "2019 · 112 min" otherwise. */
@Composable
fun folgenText(item: BaseItem): String? {
    val d = item.data
    val teile = mutableListOf<String>()
    if (item.type == BaseItemKind.EPISODE) {
        val staffel = d.parentIndexNumber
        val folge = d.indexNumber
        when {
            staffel != null && folge != null -> teile.add(stringResource(R.string.handy_season_episode_short, staffel, folge))
            staffel != null -> teile.add(stringResource(R.string.handy_season_short, staffel))
            folge != null -> teile.add(stringResource(R.string.handy_episode_short, folge))
        }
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

/** Watched share between 0 and 1, null if not started. */
fun fortschritt(item: BaseItem): Float? =
    item.data.userData
        ?.playedPercentage
        ?.toFloat()
        ?.div(100f)
        ?.takeIf { it > 0f }

/** Runtime as "1 h 52 min" or "24 min". */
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

/** Remaining time of a started item, otherwise null. */
fun restzeit(item: BaseItem): Duration? {
    if (item.playbackPosition <= Duration.ZERO) return null
    val gesamt = laufzeit(item) ?: return null
    return (gesamt - item.playbackPosition).takeIf { it > Duration.ZERO }
}

/** Top bar with a back arrow for sub-pages. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HandyKopf(
    titel: String,
    onZurueck: () -> Unit,
    aktionen: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = { Text(titel, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold) },
        navigationIcon = {
            IconButton(onClick = onZurueck) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.handy_back))
            }
        },
        actions = aktionen,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
    )
}

/**
 * Error with "Try again". [text] is an own, translated message; [detail] (e.g. the raw exception
 * text, often English) appears at most as a smaller second line.
 */
@Composable
fun HandyFehler(
    text: String,
    onNochmal: (() -> Unit)?,
    modifier: Modifier = Modifier,
    detail: String? = null,
) {
    Column(
        modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        HandyFehlerDetail(detail, Modifier.padding(top = 6.dp))
        if (onNochmal != null) {
            Spacer(Modifier.height(16.dp))
            Button(onClick = onNochmal) { Text(stringResource(R.string.handy_try_again)) }
        }
    }
}

/** Raw error text as a small, muted line below an own message; nothing if blank. */
@Composable
fun HandyFehlerDetail(
    detail: String?,
    modifier: Modifier = Modifier,
) {
    if (detail.isNullOrBlank()) return
    Text(
        detail,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** Progress bar in the accent color without an end dot (drawn directly to keep tiles light). */
@Composable
fun HandyFortschritt(
    wert: Float,
    modifier: Modifier = Modifier,
    spur: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    val akzent = MaterialTheme.colorScheme.primary
    val anteil = wert.coerceIn(0f, 1f)
    Box(
        modifier
            .progressSemantics(anteil)
            .height(3.dp)
            .drawBehind {
                val radius = CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(color = spur, cornerRadius = radius)
                if (anteil > 0f) {
                    val gefuellt = size.width * anteil
                    val links = if (layoutDirection == LayoutDirection.Rtl) size.width - gefuellt else 0f
                    drawRoundRect(
                        color = akzent,
                        topLeft = Offset(links, 0f),
                        size = Size(gefuellt, size.height),
                        cornerRadius = radius,
                    )
                }
            },
    )
}

/**
 * Tile with image and title for grids and rows. A null [item] shows a placeholder while the
 * list's page is still loading.
 */
@Composable
fun HandyKachel(
    item: BaseItem?,
    breit: Boolean,
    onClick: (BaseItem) -> Unit,
    modifier: Modifier = Modifier,
    untertitel: String? = null,
    /** Shows a small heart on favorites (e.g. outside the favorites page). */
    favoritZeigen: Boolean = false,
    /** Long press; default opens the item menu. */
    onLongClick: ((BaseItem) -> Unit)? = null,
    /** Lines of [untertitel], e.g. two for "S1 · E3 · episode title" below a narrow poster. */
    untertitelZeilen: Int = 1,
) {
    val wide = breit || usesVideoThumbnail(item?.type?.name)
    val poster = if (wide) null else posterKachelBild(item)
    val bild =
        when {
            item == null -> null
            wide -> breitesBild(item)
            else -> poster?.url
        }
    val bildAnfrage =
        if (wide) {
            handyBildAnfrage(bild, 480, 270)
        } else {
            handyBildAnfrage(bild, 300, 450)
        }
    // Long press opens the item menu (HandyAktionen.kt).
    val aktionen = handyAktionen()
    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(if (wide) 16f / 9f else 2f / 3f)
                .clip(HandyKachelForm)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .then(
                    if (item != null) {
                        Modifier.combinedClickable(
                            onClick = { onClick(item) },
                            onLongClick = { onLongClick?.invoke(item) ?: aktionen.oeffnen(item) },
                        )
                    } else {
                        Modifier
                    },
                ),
        ) {
            if (item != null) {
                AsyncImage(
                    model = bildAnfrage,
                    contentDescription = item.title ?: item.name,
                    // Landscape pictures in a poster tile stay whole (PosterArt.kt).
                    contentScale = if (poster?.wide == true || usesVideoThumbnail(item.type.name)) ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                fortschritt(item)?.let {
                    HandyFortschritt(
                        it,
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(6.dp),
                        spur = Color.Black.copy(alpha = 0.5f),
                    )
                }
                KachelMarke(item, Modifier.align(Alignment.TopEnd).padding(6.dp))
                if (favoritZeigen && item.favorite) {
                    Icon(
                        Icons.Default.Favorite,
                        contentDescription = stringResource(R.string.favorites),
                        tint = Color(0xFFE57373),
                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp).size(18.dp),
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
                maxLines = untertitelZeilen,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** What the corner of a tile shows: watched check mark or the number of unwatched episodes. */
sealed interface KachelMarkeArt {
    data object Keine : KachelMarkeArt

    data object Gesehen : KachelMarkeArt

    data class Ungesehen(
        val anzahl: Int,
    ) : KachelMarkeArt
}

/** As on the TV: series, seasons and collections show unwatched counts, everything watched a check mark. */
fun kachelMarke(
    typ: BaseItemKind,
    gesehen: Boolean,
    ungesehen: Int?,
): KachelMarkeArt {
    val mitAnzahl = typ == BaseItemKind.SERIES || typ == BaseItemKind.SEASON || typ == BaseItemKind.BOX_SET
    return when {
        mitAnzahl && (ungesehen ?: 0) > 0 -> KachelMarkeArt.Ungesehen(ungesehen!!)
        gesehen -> KachelMarkeArt.Gesehen
        else -> KachelMarkeArt.Keine
    }
}

fun kachelMarke(item: BaseItem): KachelMarkeArt =
    kachelMarke(item.type, item.played, item.data.userData?.unplayedItemCount)

/** Check mark or count badge in a tile corner. */
@Composable
fun KachelMarke(
    item: BaseItem,
    modifier: Modifier = Modifier,
) {
    when (val marke = kachelMarke(item)) {
        KachelMarkeArt.Keine -> {}

        KachelMarkeArt.Gesehen -> {
            Box(
                modifier
                    .size(22.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = stringResource(R.string.handy_watched),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        is KachelMarkeArt.Ungesehen -> {
            val text = pluralStringResource(R.plurals.handy_browse_unwatched, marke.anzahl, marke.anzahl)
            Box(
                modifier
                    .background(MaterialTheme.colorScheme.primary, HandyMarkeForm)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (marke.anzahl > 99) "99+" else marke.anzahl.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.semantics { contentDescription = text },
                )
            }
        }
    }
}

/**
 * Row for list views: small image, title, [untertitel], watched mark. Tap [onClick], long press
 * opens the item menu. [zusatz] is a further line below [untertitel] (e.g. when it was played).
 * [rechts] adds own buttons at the end (e.g. playlist editing).
 */
@Composable
fun HandyListenZeile(
    item: BaseItem?,
    onClick: (BaseItem) -> Unit,
    modifier: Modifier = Modifier,
    untertitel: String? = null,
    breit: Boolean = false,
    onLongClick: ((BaseItem) -> Unit)? = null,
    zusatz: String? = null,
    rechts: @Composable RowScope.() -> Unit = {},
) {
    val aktionen = handyAktionen()
    val wide = breit || usesVideoThumbnail(item?.type?.name)
    val poster = if (wide) null else posterKachelBild(item, 160)
    val bild =
        when {
            item == null -> null
            wide -> breitesBild(item, 320)
            else -> poster?.url
        }
    val bildAnfrage =
        if (wide) {
            handyBildAnfrage(bild, 320, 180)
        } else {
            handyBildAnfrage(bild, 160, 240)
        }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier =
            modifier
                .fillMaxWidth()
                .clip(HandyKachelForm)
                .then(
                    if (item != null) {
                        Modifier.combinedClickable(
                            onClick = { onClick(item) },
                            onLongClick = { onLongClick?.invoke(item) ?: aktionen.oeffnen(item) },
                        )
                    } else {
                        Modifier
                    },
                ).padding(vertical = 4.dp),
    ) {
        Box(
            Modifier
                .width(if (wide) 112.dp else 56.dp)
                .aspectRatio(if (wide) 16f / 9f else 2f / 3f)
                .clip(HandyKleineForm)
                .background(MaterialTheme.colorScheme.surfaceContainer),
        ) {
            if (item != null) {
                AsyncImage(
                    model = bildAnfrage,
                    contentDescription = null,
                    contentScale = if (poster?.wide == true || usesVideoThumbnail(item.type.name)) ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                fortschritt(item)?.let {
                    HandyFortschritt(
                        it,
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(4.dp),
                        spur = Color.Black.copy(alpha = 0.5f),
                    )
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                item?.let { it.title ?: it.name } ?: "",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (untertitel != null) {
                Text(
                    untertitel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (zusatz != null) {
                Text(
                    zusatz,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (item != null) KachelMarke(item)
        rechts()
    }
}

/**
 * True when the already-loaded start of [items] contains only standalone videos.
 * Caps the scan below [RequestPager]'s prefetch threshold so later pages are not fetched early.
 */
internal fun isVideoOnlyGrid(items: List<BaseItem?>): Boolean {
    if (items.isEmpty()) return false
    val limit =
        if (items is RequestPager<*>) {
            minOf(items.size, (items.pageSize / 2).coerceAtLeast(1), 12)
        } else {
            minOf(items.size, 12)
        }
    var seen = false
    for (i in 0 until limit) {
        val item = items[i] ?: continue
        seen = true
        if (!usesVideoThumbnail(item.type.name)) return false
    }
    return seen
}

/** A visit already refreshes changes made while away. Only later changes need another refresh. */
@Composable
internal fun OnPageVisitOrItemChange(refresh: () -> Unit) {
    val revision by handyAktionen().aenderung.collectAsState()
    LaunchedEffect(revision) { refresh() }
}

/**
 * Runs [aktion] after the item menu changed something ([HandyAktionen.aenderung]), also when
 * the change happened while this page was not visible (the last seen count is saved).
 */
@Composable
fun BeiAenderung(aktion: suspend () -> Unit) {
    val aktionen = handyAktionen()
    val stand by aktionen.aenderung.collectAsState()
    var gesehen by rememberSaveable { mutableLongStateOf(stand) }
    val aktuelleAktion by rememberUpdatedState(aktion)
    LaunchedEffect(stand) {
        if (stand != gesehen) {
            gesehen = stand
            aktuelleAktion()
        }
    }
}
