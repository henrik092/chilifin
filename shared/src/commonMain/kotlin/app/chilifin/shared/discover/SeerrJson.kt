package app.chilifin.shared.discover

// ChiliFin: tolerant reading of Seerr's JSON into the display models. Seerr answers with TMDB data
// in which almost every field can be missing or null; entries that cannot be shown are skipped
// instead of failing the whole list. Field names follow Seerr's OpenAPI file (app/src/main/seerr).

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/** Seerr sent something that is not the expected JSON. The message never contains the answer itself. */
class SeerrFormatException(what: String) : Exception("Unexpected Seerr answer: $what")

internal object SeerrJson {
    private val json = Json { ignoreUnknownKeys = true; isLenient = false }

    fun parse(body: String, what: String): JsonObject =
        try {
            json.parseToJsonElement(body) as? JsonObject
        } catch (e: IllegalArgumentException) {
            // kotlinx.serialization reports syntax errors as SerializationException (an IllegalArgumentException).
            null
        } ?: throw SeerrFormatException(what)

    fun user(o: JsonObject): SeerrUser {
        val id = o.int("id") ?: throw SeerrFormatException("user")
        val name = o.string("displayName") ?: o.string("username") ?: o.string("jellyfinUsername") ?: "#$id"
        return SeerrUser(id, name, o.int("permissions") ?: 0)
    }

    fun settings(o: JsonObject) = SeerrServerSettings(
        movie4kEnabled = o.bool("movie4kEnabled") ?: false,
        series4kEnabled = o.bool("series4kEnabled") ?: false,
        cacheImages = o.bool("cacheImages") ?: false,
    )

    /** Titles of a list or search; people, collections and broken entries are left out, each title once. */
    fun titles(o: JsonObject, fallbackType: SeerrMediaType? = null): List<SeerrTitle> =
        o.array("results").mapNotNull { (it as? JsonObject)?.let { e -> title(e, fallbackType) } }.distinctBy { it.key }

    fun title(o: JsonObject, fallbackType: SeerrMediaType? = null): SeerrTitle? {
        val type = SeerrMediaType.from(o.string("mediaType")) ?: fallbackType ?: return null
        val id = o.int("id")?.takeIf { it > 0 } ?: return null
        val name = (o.string("title") ?: o.string("name"))?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val media = o.obj("mediaInfo")
        return SeerrTitle(
            id = id,
            type = type,
            title = name,
            year = year(o.string("releaseDate") ?: o.string("firstAirDate")),
            overview = o.string("overview")?.trim()?.takeIf { it.isNotEmpty() },
            availability = SeerrAvailability.from(media?.int("status")),
            posterPath = SeerrImages.checkedPath(o.string("posterPath")),
            backdropPath = SeerrImages.checkedPath(o.string("backdropPath")),
            jellyfinItemId = jellyfinId(media?.string("jellyfinMediaId")),
        )
    }

    fun details(o: JsonObject, type: SeerrMediaType, requestedId: Int): SeerrDetails {
        // The detail answer has no mediaType; the id must be the one asked for.
        val title = title(o, type)?.takeIf { it.id == requestedId && it.type == type }
            ?: throw SeerrFormatException("details")
        val media = o.obj("mediaInfo")
        val mediaSeasons = media?.array("seasons").orEmpty().mapNotNull { it as? JsonObject }
            .mapNotNull { s -> s.int("seasonNumber")?.let { it to s } }.toMap()
        val seasons = if (type == SeerrMediaType.TV) {
            o.array("seasons").mapNotNull { it as? JsonObject }.mapNotNull { s ->
                val number = s.int("seasonNumber")?.takeIf { it > 0 } ?: return@mapNotNull null
                val known = mediaSeasons[number]
                SeerrSeasonInfo(
                    number = number,
                    name = s.string("name"),
                    episodes = s.int("episodeCount"),
                    availability = higher(s.int("status"), known?.int("status")),
                    availability4k = higher(s.int("status4k"), known?.int("status4k")),
                )
            }.distinctBy { it.number }.sortedBy { it.number }
        } else {
            emptyList()
        }
        val requests = media?.array("requests").orEmpty().mapNotNull { it as? JsonObject }.map { r ->
            SeerrExistingRequest(
                status = SeerrRequestStatus.from(r.int("status")),
                is4k = r.bool("is4k") ?: false,
                requestedBy = r.obj("requestedBy")?.int("id"),
                seasons = r.array("seasons").mapNotNull { (it as? JsonObject)?.int("seasonNumber") },
            )
        }
        val runtime = o.int("runtime") ?: o.array("episodeRunTime").firstNotNullOfOrNull { (it as? JsonPrimitive)?.intOrNull }
        return SeerrDetails(
            title = title,
            tagline = o.string("tagline")?.trim()?.takeIf { it.isNotEmpty() },
            genres = o.array("genres").mapNotNull { (it as? JsonObject)?.string("name") }.filter { it.isNotBlank() },
            runtimeMinutes = runtime?.takeIf { it > 0 },
            rating = o.double("voteAverage")?.takeIf { it > 0.0 },
            availability4k = SeerrAvailability.from(media?.int("status4k")),
            seasons = seasons,
            requests = requests,
            jellyfinItemId4k = jellyfinId(media?.string("jellyfinMediaId4k")),
        )
    }

    /** Season state: the better of TMDB's season entry and Seerr's own media season. */
    private fun higher(a: Int?, b: Int?): SeerrAvailability {
        val x = SeerrAvailability.from(a)
        val y = SeerrAvailability.from(b)
        return if (y.code > x.code) y else x
    }

    private fun year(date: String?): Int? = date?.takeIf { it.length >= 4 }?.substring(0, 4)?.toIntOrNull()?.takeIf { it in 1800..2999 }

    private val JELLYFIN_ID = Regex("^[0-9a-fA-F]{32}$|^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    /** Only a well-formed Jellyfin id; it is looked up through the Jellyfin SDK of the signed-in account. */
    fun jellyfinId(value: String?): String? = value?.trim()?.takeIf { JELLYFIN_ID.matches(it) }?.replace("-", "")?.lowercase()

    // ------------------------------------------------------------ the server plugin's settings

    /**
     * `GET /wholphin/seerrsettings` of the companion plugin (Android `SeerrPluginSettings`):
     * `{"serverUrl": "...", "login": {"type": "ApiKey", "apiKey": "..."}}` or
     * `{"login": {"type": "Local", "local": {"username": "...", "password": "..."}}}`; `None` or no
     * address means Seerr is not set up for the user.
     */
    fun pluginSettings(o: JsonObject): SeerrLogin? {
        val url = o.string("serverUrl")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val login = o.obj("login") ?: return null
        return when (login.string("type")) {
            "ApiKey" -> login.string("apiKey")?.takeIf { it.isNotBlank() }?.let { SeerrLogin.ApiKey(url, it) }
            "Local" -> login.obj("local")?.let { local ->
                val user = local.string("username")?.takeIf { it.isNotBlank() } ?: return@let null
                SeerrLogin.Local(url, user, local.string("password").orEmpty())
            }
            else -> null
        }
    }

    // ------------------------------------------------------------ small accessors

    private fun JsonObject.value(name: String): JsonPrimitive? = (this[name] as? JsonPrimitive)?.takeIf { it !is JsonNull }
    fun JsonObject.string(name: String): String? = value(name)?.takeIf { it.isString }?.content
    fun JsonObject.int(name: String): Int? = value(name)?.takeIf { !it.isString }?.intOrNull
    private fun JsonObject.double(name: String): Double? = value(name)?.takeIf { !it.isString }?.doubleOrNull
    private fun JsonObject.bool(name: String): Boolean? = value(name)?.takeIf { !it.isString }?.booleanOrNull
    fun JsonObject.obj(name: String): JsonObject? = this[name] as? JsonObject
    private fun JsonObject.array(name: String): List<JsonElement> = (this[name] as? JsonArray).orEmpty()
}

/** Seerr image addresses, as Android's `imageUrlBuilder`: TMDB directly, or Seerr's image proxy when Seerr caches images. */
object SeerrImages {
    private val PATH = Regex("^/[A-Za-z0-9_-]{1,100}\\.(jpg|jpeg|png|webp)$")

    /** Only a plain TMDB file path ("/abc.jpg"); anything else (other hosts, "..", queries) is dropped. */
    fun checkedPath(path: String?): String? = path?.takeIf { PATH.matches(it) }

    enum class Size(internal val segment: String) {
        POSTER("w342"),
        POSTER_LARGE("w500"),
        BACKDROP("w1280"),
    }

    /** null without a path. [seerrBase] is the checked Seerr address without a trailing slash. */
    fun url(path: String?, size: Size, settings: SeerrServerSettings, seerrBase: String): String? {
        val checked = checkedPath(path) ?: return null
        val base = if (settings.cacheImages) "$seerrBase/imageproxy/tmdb" else "https://image.tmdb.org"
        return "$base/t/p/${size.segment}$checked"
    }
}
