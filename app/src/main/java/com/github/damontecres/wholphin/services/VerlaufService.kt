package com.github.damontecres.wholphin.services

// ChiliFin: own file, not from Wholphin. The history ("Verlauf", Henrik 2026-12-07): everything
// the user played, also finished titles, the last played first, grouped by day. Used by the
// phone (HandyVerlaufSeite) and the TV (HistoryPage); the PC app has the same query in
// shared/.../BrowseService.history.

import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.ui.SlimItemFields
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VerlaufService
    @Inject
    constructor(
        private val api: ApiClient,
    ) {
        /**
         * Movies, episodes and videos [userId] has played, the last played first, at most [max]
         * items. How the pages are read: [gespieltLesen].
         */
        suspend fun laden(
            userId: UUID,
            max: Int = 200,
            seite: Int = 50,
        ): List<BaseItem> =
            gespieltLesen(
                max = max,
                erste = seite,
                gespielt = { it.userData?.lastPlayedDate != null },
            ) { start, limit ->
                api.itemsApi
                    .getItems(
                        GetItemsRequest(
                            userId = userId,
                            recursive = true,
                            includeItemTypes = VERLAUF_TYPEN,
                            sortBy = listOf(ItemSortBy.DATE_PLAYED),
                            sortOrder = listOf(SortOrder.DESCENDING),
                            startIndex = start,
                            limit = limit,
                            fields = SlimItemFields,
                            enableUserData = true,
                            enableTotalRecordCount = false,
                        ),
                    ).content.items
            }.map { BaseItem(it, useSeriesForPrimary = true) }

        companion object {
            val VERLAUF_TYPEN = listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE, BaseItemKind.VIDEO, BaseItemKind.MUSIC_VIDEO)
        }
    }

/**
 * Reads a list that Jellyfin sorted by the last played date, at most [max] played items.
 * Jellyfin sorts items that were never played behind all others, so reading stops at a short
 * page or at a page that ends with [ENDE_OHNE_DATUM] items without a date. A few items without
 * a date in between (Jellyfin can sort a movie by an alternate version's date) are skipped, not
 * taken as the end.
 *
 * The first request asks for [erste] items, enough for a short history. Every request sorts the
 * whole library on the server and takes about as long for 50 items as for 200 (measured
 * 2026-12-13 on Jellyfin 12.4.0: 170 ms each), so a longer history gets the rest in one more
 * request instead of one per page.
 */
internal suspend fun <T> gespieltLesen(
    max: Int,
    erste: Int,
    gespielt: (T) -> Boolean,
    laden: suspend (start: Int, limit: Int) -> List<T>,
): List<T> {
    val ergebnis = mutableListOf<T>()
    var start = 0
    var limit = erste
    while (ergebnis.size < max) {
        val seite = laden(start, limit)
        ergebnis += seite.filter(gespielt)
        if (seite.size < limit || seite.takeLast(ENDE_OHNE_DATUM).none(gespielt)) break
        start += limit
        limit = maxOf(max - start, erste)
    }
    return ergebnis.take(max)
}

/** This many items without a date at the end of a page mean the played items are over. */
internal const val ENDE_OHNE_DATUM = 10

/** When [item] was last played (local time of the device), null if never. */
fun zuletztGespielt(item: BaseItem): LocalDateTime? = item.data.userData?.lastPlayedDate

/** One day of the history: the items last played on [tag], in the given order. */
data class VerlaufTag<T>(
    val tag: LocalDate,
    val eintraege: List<T>,
)

/** Groups [eintraege] by the day of [zeit], the newest day first; entries without a time are left out. */
fun <T> nachTagGruppieren(
    eintraege: List<T>,
    zeit: (T) -> LocalDateTime?,
): List<VerlaufTag<T>> =
    eintraege
        .mapNotNull { e -> zeit(e)?.let { it.toLocalDate() to e } }
        .groupBy({ it.first }, { it.second })
        .map { (tag, liste) -> VerlaufTag(tag, liste) }
        .sortedByDescending { it.tag }
