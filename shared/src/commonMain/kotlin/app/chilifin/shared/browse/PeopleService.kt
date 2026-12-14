package app.chilifin.shared.browse

import app.chilifin.shared.auth.Session
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.model.toMediaItem
import app.chilifin.shared.runCatchingCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.imageApi
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.personsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.BaseItemPerson
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.PersonKind
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.serializer.toUUID

/** What a person did on a title, as far as the UIs tell it apart. */
enum class PersonRole { ACTOR, GUEST_STAR, DIRECTOR, WRITER, PRODUCER, COMPOSER, CREATOR, OTHER }

fun PersonKind?.toPersonRole(): PersonRole = when (this) {
    PersonKind.ACTOR -> PersonRole.ACTOR
    PersonKind.GUEST_STAR -> PersonRole.GUEST_STAR
    PersonKind.DIRECTOR -> PersonRole.DIRECTOR
    PersonKind.WRITER -> PersonRole.WRITER
    PersonKind.PRODUCER -> PersonRole.PRODUCER
    PersonKind.COMPOSER -> PersonRole.COMPOSER
    PersonKind.CREATOR -> PersonRole.CREATOR
    else -> PersonRole.OTHER
}

/** One credit of a person on a title; [character] is the part an actor plays, if known. */
data class Credit(val role: PersonRole, val character: String? = null)

/**
 * A person as a card shows it: on a detail page's cast row (with [credits]) or as a search hit
 * (without). [imageTag] is the tag of the person's primary image, null if there is none.
 */
data class PersonRef(
    val id: String,
    val name: String,
    val imageTag: String? = null,
    val credits: List<Credit> = emptyList(),
)

/**
 * The head of a person page. Dates are ISO dates ("1964-09-02") as the SDK reads them from
 * Jellyfin; [birthPlace] is the first production location, which Jellyfin uses for it.
 */
data class PersonInfo(
    val id: String,
    val name: String,
    val overview: String? = null,
    val birthDate: String? = null,
    val deathDate: String? = null,
    val birthPlace: String? = null,
    val imageTag: String? = null,
    val isFavorite: Boolean = false,
)

/**
 * The titles of a person in the user's libraries. [episodes] holds only episodes of shows that are
 * not in [series] already (guest appearances), so a lead actor's page does not list every episode
 * of their show. The flags say which part could not be loaded, so a page can tell "none" from
 * "failed".
 */
data class PersonCredits(
    val movies: List<MediaItem> = emptyList(),
    val series: List<MediaItem> = emptyList(),
    val episodes: List<MediaItem> = emptyList(),
    val moviesFailed: Boolean = false,
    val seriesFailed: Boolean = false,
    val episodesFailed: Boolean = false,
) {
    val anyFailed: Boolean get() = moviesFailed || seriesFailed || episodesFailed
    val isEmpty: Boolean get() = movies.isEmpty() && series.isEmpty() && episodes.isEmpty()

    companion object {
        fun of(
            movies: Result<List<MediaItem>>,
            series: Result<List<MediaItem>>,
            episodes: Result<List<MediaItem>>,
        ): PersonCredits {
            val shows = series.getOrDefault(emptyList())
            val showIds = shows.mapTo(HashSet()) { it.id }
            return PersonCredits(
                movies = movies.getOrDefault(emptyList()),
                series = shows,
                episodes = episodes.getOrDefault(emptyList()).filter { it.seriesId == null || it.seriesId !in showIds },
                moviesFailed = movies.isFailure,
                seriesFailed = series.isFailure,
                episodesFailed = episodes.isFailure,
            )
        }
    }
}

/**
 * The people of a title, one entry per person in Jellyfin's order (the cast as the metadata lists
 * it, then the crew). A person with several jobs (director and writer) appears once with all
 * credits, so a list keyed by id never holds the same person twice. People without an id cannot
 * be opened and are left out.
 */
fun castOf(people: List<BaseItemPerson>): List<PersonRef> {
    val byId = LinkedHashMap<String, PersonRef>()
    for (p in people) {
        val id = p.id.toString()
        val credit = Credit(p.type.toPersonRole(), p.role?.trim()?.takeIf { it.isNotEmpty() })
        val known = byId[id]
        byId[id] = if (known == null) {
            PersonRef(id, p.name.orEmpty(), p.primaryImageTag, listOf(credit))
        } else {
            known.copy(
                imageTag = known.imageTag ?: p.primaryImageTag,
                credits = if (credit in known.credits) known.credits else known.credits + credit,
            )
        }
    }
    return byId.values.filter { it.name.isNotBlank() }
}

/** ISO date part of a Jellyfin date ("1964-09-02T00:00:00" → "1964-09-02"), null if unusable. */
internal fun isoDate(date: Any?): String? =
    date?.toString()?.take(10)?.takeIf { Regex("""\d{4}-\d{2}-\d{2}""").matches(it) }

fun BaseItemDto.toPersonInfo(): PersonInfo = PersonInfo(
    id = id.toString(),
    name = name.orEmpty(),
    overview = overview?.trim()?.takeIf { it.isNotEmpty() },
    birthDate = isoDate(premiereDate),
    deathDate = isoDate(endDate),
    birthPlace = productionLocations?.firstOrNull { it.isNotBlank() }?.trim(),
    imageTag = imageTags?.get(ImageType.PRIMARY),
    isFavorite = userData?.isFavorite ?: false,
)

/**
 * Full years between two ISO dates ("1964-09-02", "2026-12-13" → 62), null if a date is
 * unusable or [until] lies before [birth].
 */
fun ageInYears(birth: String, until: String): Int? {
    fun parts(d: String) = isoDate(d)?.split('-')?.map { it.toInt() }
    val (by, bm, bd) = parts(birth) ?: return null
    val (uy, um, ud) = parts(until) ?: return null
    val age = uy - by - if (um < bm || (um == bm && ud < bd)) 1 else 0
    return age.takeIf { it >= 0 }
}

/** Primary image of a person, scaled by the server to [width] pixels; null without an image. */
fun ApiClient.personImageUrl(personId: String, tag: String?, width: Int = 300): String? =
    tag?.let {
        imageApi.getItemImageUrl(
            itemId = personId.toUUID(),
            imageType = ImageType.PRIMARY,
            fillWidth = width,
            quality = 90,
            tag = it,
        )
    }

/**
 * Cast of a title, person pages and the people search, all as the signed-in user of [session].
 * Every call is made only when a page asks for it; nothing runs at start.
 */
class PeopleService(private val session: Session) {
    private val api get() = session.api
    private val userId get() = session.userId

    /**
     * The cast and crew of a movie or series. Asks only for the people field of this one item, so
     * the answer stays small next to the detail page's own request.
     */
    suspend fun cast(itemId: String): List<PersonRef> {
        val id = itemId.toUUID()
        return api.itemsApi.getItems(
            userId = userId,
            ids = listOf(id),
            fields = listOf(ItemFields.PEOPLE),
            enableUserData = false,
            enableTotalRecordCount = false,
        ).content.items.firstOrNull { it.id == id }?.people.orEmpty().let(::castOf)
    }

    /** Name, photo, life dates, biography and favorite flag of a person. */
    suspend fun person(personId: String): PersonInfo =
        api.userLibraryApi.getItem(itemId = personId.toUUID(), userId = userId).content.toPersonInfo()

    /**
     * Movies, shows and episodes with the person, the newest first, loaded in parallel. Each part
     * fails on its own (see [PersonCredits]).
     */
    suspend fun credits(personId: String, limit: Int = CREDITS_LIMIT): PersonCredits = coroutineScope {
        val movies = async { runCatchingCancellable { titles(personId, BaseItemKind.MOVIE, limit) } }
        val series = async { runCatchingCancellable { titles(personId, BaseItemKind.SERIES, limit) } }
        val episodes = async { runCatchingCancellable { titles(personId, BaseItemKind.EPISODE, limit) } }
        PersonCredits.of(movies.await(), series.await(), episodes.await())
    }

    private suspend fun titles(personId: String, kind: BaseItemKind, limit: Int): List<MediaItem> =
        api.itemsApi.getItems(
            userId = userId,
            personIds = listOf(personId.toUUID()),
            includeItemTypes = listOf(kind),
            recursive = true,
            sortBy = listOf(ItemSortBy.PREMIERE_DATE, ItemSortBy.PRODUCTION_YEAR, ItemSortBy.SORT_NAME),
            sortOrder = listOf(SortOrder.DESCENDING, SortOrder.DESCENDING, SortOrder.ASCENDING),
            limit = limit,
            fields = BrowseService.LIST_FIELDS,
            enableUserData = true,
            enableTotalRecordCount = false,
        ).content.items.map { it.toMediaItem() }

    /** People whose name matches [term], limited to those the user can see in their libraries. */
    suspend fun search(term: String, limit: Int = SEARCH_LIMIT): List<PersonRef> {
        val query = term.trim()
        if (query.isEmpty()) return emptyList()
        return api.personsApi.getPersons(
            searchTerm = query,
            limit = limit,
            userId = userId,
            enableUserData = false,
            enableImageTypes = listOf(ImageType.PRIMARY),
            imageTypeLimit = 1,
        ).content.items.map { PersonRef(it.id.toString(), it.name.orEmpty(), it.imageTags?.get(ImageType.PRIMARY)) }
            .filter { it.name.isNotBlank() }
    }

    companion object {
        const val CREDITS_LIMIT = 100
        const val SEARCH_LIMIT = 24
    }
}
