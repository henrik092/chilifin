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
         * Movies, episodes and videos [userId] has played, the last played first. Jellyfin sorts
         * items that were never played behind all others, so pages are read until one has no
         * played item, at most [max] items. A single item without a date in between (Jellyfin can
         * sort a movie by an alternate version's date) is skipped, not taken as the end.
         */
        suspend fun laden(
            userId: UUID,
            max: Int = 200,
            seite: Int = 50,
            /** The series' poster for episodes, as Wholphin's home rows ([BaseItem] constructor). */
            serieAlsBild: Boolean = true,
        ): List<BaseItem> {
            val ergebnis = mutableListOf<BaseItem>()
            var start = 0
            while (ergebnis.size < max) {
                val dtos =
                    api.itemsApi
                        .getItems(
                            GetItemsRequest(
                                userId = userId,
                                recursive = true,
                                includeItemTypes = VERLAUF_TYPEN,
                                sortBy = listOf(ItemSortBy.DATE_PLAYED),
                                sortOrder = listOf(SortOrder.DESCENDING),
                                startIndex = start,
                                limit = seite,
                                fields = SlimItemFields,
                                enableUserData = true,
                                enableTotalRecordCount = false,
                            ),
                        ).content.items
                val gespielt = dtos.filter { it.userData?.lastPlayedDate != null }
                ergebnis += gespielt.map { BaseItem(it, serieAlsBild) }
                if (gespielt.isEmpty() || dtos.size < seite) break
                start += seite
            }
            return ergebnis.take(max)
        }

        companion object {
            val VERLAUF_TYPEN = listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE, BaseItemKind.VIDEO, BaseItemKind.MUSIC_VIDEO)
        }
    }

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
