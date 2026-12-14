package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Sort, filter and view choice of a phone grid, kept apart from the TV's saved library display
// info: stored per user and grid in own SharedPreferences ("handy_browse_ansicht"), so the
// phone never reads or changes what the TV saved. The filter types and the value lists come
// from Wholphin (data/filter/ItemFilterBy.kt, FilterOptionCache).

import android.content.Context
import android.content.SharedPreferences
import com.github.damontecres.wholphin.data.filter.CommunityRatingFilter
import com.github.damontecres.wholphin.data.filter.DecadeFilter
import com.github.damontecres.wholphin.data.filter.FavoriteFilter
import com.github.damontecres.wholphin.data.filter.FilterValueOption
import com.github.damontecres.wholphin.data.filter.FilterVideoType
import com.github.damontecres.wholphin.data.filter.GenreFilter
import com.github.damontecres.wholphin.data.filter.ItemFilterBy
import com.github.damontecres.wholphin.data.filter.OfficialRatingFilter
import com.github.damontecres.wholphin.data.filter.PlayedFilter
import com.github.damontecres.wholphin.data.filter.StudioFilter
import com.github.damontecres.wholphin.data.filter.VideoTypeFilter
import com.github.damontecres.wholphin.data.filter.YearFilter
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.ui.data.BoxSetSortOptions
import com.github.damontecres.wholphin.ui.data.EpisodeSortOptions
import com.github.damontecres.wholphin.ui.data.MovieSortOptions
import com.github.damontecres.wholphin.ui.data.SeriesSortOptions
import com.github.damontecres.wholphin.ui.data.SortAndDirection
import com.github.damontecres.wholphin.ui.data.VideoSortOptions
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import timber.log.Timber
import java.util.UUID

/** What the phone shows in a grid: sort, the user's filter and grid or list. */
@Serializable
data class HandyAnsicht(
    val sort: ItemSortBy = ItemSortBy.SORT_NAME,
    val richtung: SortOrder = SortOrder.ASCENDING,
    /** Only the fields the user can change (see [nurNutzerFilter]); the page's own base filter is not stored. */
    val filter: GetItemsFilter = GetItemsFilter(),
    val liste: Boolean = false,
) {
    val sortUndRichtung get() = SortAndDirection(sort, richtung)
}

private val ansichtJson = Json { ignoreUnknownKeys = true }

/** Key of a stored view: per user, grid (library, collection, genre ...) and area (tab). */
fun ansichtSchluessel(
    benutzer: UUID?,
    id: String,
    bereich: String,
): String = "${benutzer ?: "kein"}/$id/$bereich"

fun ansichtZuText(ansicht: HandyAnsicht): String = ansichtJson.encodeToString(HandyAnsicht.serializer(), ansicht)

/** null if [text] is missing or cannot be read (e.g. written by an older version). */
fun ansichtAusText(text: String?): HandyAnsicht? =
    text?.let {
        try {
            ansichtJson.decodeFromString(HandyAnsicht.serializer(), it)
        } catch (ex: Exception) { // not a coroutine: JSON decoding
            Timber.w(ex, "ChiliFin: stored grid view unreadable")
            null
        }
    }

/** Phone-only store of the grid views (SharedPreferences, small). */
class HandyAnsichtSpeicher(
    private val prefs: SharedPreferences,
) {
    fun lesen(schluessel: String): HandyAnsicht? = ansichtAusText(prefs.getString(schluessel, null))

    fun schreiben(
        schluessel: String,
        ansicht: HandyAnsicht,
    ) {
        prefs.edit().putString(schluessel, ansichtZuText(ansicht)).apply()
    }

    companion object {
        @Volatile
        private var instanz: HandyAnsichtSpeicher? = null

        fun von(context: Context): HandyAnsichtSpeicher =
            instanz ?: synchronized(this) {
                instanz ?: HandyAnsichtSpeicher(
                    context.applicationContext.getSharedPreferences("handy_browse_ansicht", Context.MODE_PRIVATE),
                ).also { instanz = it }
            }
    }
}

/**
 * The stored view of a grid as it may be used: a sort this grid does not offer (anymore) falls
 * back to the grid's default sort, while the stored filter and grid/list choice stay (as the
 * shared LibraryRules.clean resets only the sort). Nothing stored: [standard].
 */
fun bereinigteAnsicht(
    gespeichert: HandyAnsicht?,
    sortOptionen: List<ItemSortBy>,
    standard: HandyAnsicht,
): HandyAnsicht =
    when {
        gespeichert == null -> standard
        sortOptionen.isEmpty() || gespeichert.sort in sortOptionen -> gespeichert
        else -> gespeichert.copy(sort = standard.sort, richtung = standard.richtung)
    }

/** Only the values of [optionen] from [filter]; everything else (types, a genre page's genre) stays out. */
fun nurNutzerFilter(
    filter: GetItemsFilter,
    optionen: List<ItemFilterBy<*>>,
): GetItemsFilter {
    var neu = GetItemsFilter()
    optionen.forEach { neu = it.setzeWert(it.get(filter), neu) }
    return neu
}

/** [basis] with the user's values on top; the base wins where both set a field (as in Wholphin's merge). */
fun mitNutzerFilter(
    basis: GetItemsFilter,
    nutzer: GetItemsFilter,
    optionen: List<ItemFilterBy<*>>,
): GetItemsFilter = basis.merge(nurNutzerFilter(nutzer, optionen))

@Suppress("UNCHECKED_CAST")
fun <T> ItemFilterBy<T>.setzeWert(
    wert: Any?,
    filter: GetItemsFilter,
): GetItemsFilter = set(wert as T?, filter)

/** The value a chip stands for in the filter: rating names, otherwise the option's value. */
fun wertFuerFilter(
    option: ItemFilterBy<*>,
    wert: FilterValueOption,
): Any? = if (option == OfficialRatingFilter) wert.name else wert.value

/** true if [wert] is selected for [option] in [filter]. */
fun istGewaehlt(
    filter: GetItemsFilter,
    option: ItemFilterBy<*>,
    wert: Any?,
): Boolean =
    when (val aktuell = option.get(filter)) {
        null -> false
        is List<*> -> wert in aktuell
        else -> aktuell == wert
    }

/**
 * Taps on a chip: for lists adds or removes [wert] (empty list = no filter), for single values
 * (watched, favorite, minimum rating) sets it or clears it if it was already chosen.
 */
fun umschalten(
    filter: GetItemsFilter,
    option: ItemFilterBy<*>,
    wert: Any?,
): GetItemsFilter =
    if (option.supportMultiple && option != CommunityRatingFilter) {
        val liste = (option.get(filter) as? List<*>).orEmpty()
        val neu = if (wert in liste) liste - wert else liste + wert
        option.setzeWert(neu.ifEmpty { null }, filter)
    } else {
        option.setzeWert(if (option.get(filter) == wert) null else wert, filter)
    }

/** Options with fixed values (no server request needed). */
fun festeWerte(option: ItemFilterBy<*>): List<FilterValueOption>? =
    when (option) {
        PlayedFilter, FavoriteFilter -> listOf(FilterValueOption("true", true), FilterValueOption("false", false))
        CommunityRatingFilter -> (1..9).map { FilterValueOption("$it+", it) }
        VideoTypeFilter -> FilterVideoType.entries.map { FilterValueOption(it.readable, it) }
        else -> null
    }

/** Number of active user filters, for the badge on the filter button. */
fun aktiveFilter(
    filter: GetItemsFilter,
    optionen: List<ItemFilterBy<*>>,
): Int = filter.countFilters(optionen)

/** The letter jump only fits a grid sorted by name from A to Z (the server counts up to a letter). */
fun buchstabenSprungMoeglich(sort: SortAndDirection): Boolean =
    sort.sort == ItemSortBy.SORT_NAME && sort.direction == SortOrder.ASCENDING

/** The letter at height [y] of a letter bar [hoehe] high, or null outside. */
fun buchstabeBei(
    y: Float,
    hoehe: Float,
    buchstaben: String,
): Char? {
    if (hoehe <= 0f || buchstaben.isEmpty() || y < 0f || y > hoehe) return null
    val index = (y / hoehe * buchstaben.length).toInt().coerceIn(0, buchstaben.lastIndex)
    return buchstaben[index]
}

/** Item types a library type shows in its grid (and a genre or studio page scoped to it). */
fun typenFuer(sammlungsTyp: CollectionType?): List<BaseItemKind> =
    when (sammlungsTyp) {
        CollectionType.MOVIES -> listOf(BaseItemKind.MOVIE)
        CollectionType.TVSHOWS -> listOf(BaseItemKind.SERIES)
        CollectionType.BOXSETS -> listOf(BaseItemKind.BOX_SET)
        CollectionType.HOMEVIDEOS -> listOf(BaseItemKind.VIDEO)
        CollectionType.MUSICVIDEOS -> listOf(BaseItemKind.MUSIC_VIDEO)
        else -> listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES)
    }

/** Sort fields as on the TV for a library type (Wholphin's rememberSortOptions without Compose). */
fun sortOptionenFuer(sammlungsTyp: CollectionType?): List<ItemSortBy> =
    when (sammlungsTyp) {
        CollectionType.MOVIES -> MovieSortOptions
        CollectionType.TVSHOWS -> SeriesSortOptions
        CollectionType.BOXSETS -> BoxSetSortOptions
        else -> VideoSortOptions
    }

/** Sort fields for a list of one item type (favorites tabs). */
fun sortOptionenFuerTyp(typ: BaseItemKind): List<ItemSortBy> =
    when (typ) {
        BaseItemKind.MOVIE -> MovieSortOptions
        BaseItemKind.SERIES -> SeriesSortOptions
        BaseItemKind.EPISODE -> EpisodeSortOptions
        BaseItemKind.BOX_SET -> BoxSetSortOptions
        else -> VideoSortOptions
    }

/** The filters that ask the server for their values. */
val serverFilter: Set<ItemFilterBy<*>> = setOf(GenreFilter, StudioFilter, OfficialRatingFilter, YearFilter, DecadeFilter)
