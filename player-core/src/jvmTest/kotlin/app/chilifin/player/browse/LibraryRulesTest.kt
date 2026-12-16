package app.chilifin.player.browse

import app.chilifin.player.usesVideoThumbnail
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Run by Android and desktop. The browser checks the same scenario file through the JS exports. */
class LibraryRulesTest {
    @Test
    fun `only standalone video items replace poster cards with thumbnails`() {
        assertTrue(usesVideoThumbnail("Video"))
        assertTrue(usesVideoThumbnail("VIDEO"))
        assertFalse(usesVideoThumbnail("MOVIE"))
        assertFalse(usesVideoThumbnail("Episode"))
        assertFalse(usesVideoThumbnail(null))
    }

    private val cases = Json.parseToJsonElement(
        requireNotNull(javaClass.getResourceAsStream("/library-scenarios.json")).bufferedReader().use { it.readText() },
    ).jsonObject

    /** JSON values as JavaScript would hand them over: numbers, strings, booleans, null, lists. */
    private fun raw(e: JsonElement?): Any? = when {
        e == null || e is JsonNull -> null
        e is JsonArray -> e.map { raw(it) }
        e is JsonPrimitive && e.isString -> e.content
        e is JsonPrimitive -> e.booleanOrNull ?: e.intOrNull ?: e.doubleOrNull
        else -> error("unexpected $e")
    }

    private fun input(case: JsonObject) = LibraryFilter.of(case.getValue("input").jsonObject.mapValues { raw(it.value) })
    private fun strings(e: JsonElement?) = e!!.jsonArray.map { it.jsonPrimitive.content }

    @Test
    fun `offered sorts, types and filters per library type`() {
        for (c in cases.getValue("lists").jsonArray.map { it.jsonObject }) {
            val scope = LibraryScope.of(c.getValue("scope").jsonPrimitive.content)
            val kind = c.getValue("kind").jsonPrimitive.content
            assertEquals(c.toString(), strings(c["sorts"]), LibraryRules.sorts(scope, kind))
            assertEquals(c.toString(), strings(c["kinds"]), LibraryRules.kinds(scope))
            assertEquals(c.toString(), strings(c["fields"]), LibraryRules.fields(scope, kind))
        }
    }

    @Test
    fun `stored filters are cleaned like in the browser`() {
        for (c in cases.getValue("clean").jsonArray.map { it.jsonObject }) {
            val scope = LibraryScope.of(c.getValue("scope").jsonPrimitive.content)
            val cleaned = LibraryRules.clean(input(c), scope).toMap()
            for ((key, value) in c.getValue("expect").jsonObject) assertEquals("${c["name"]}: $key", raw(value), cleaned[key])
        }
    }

    @Test
    fun `items queries match the browser`() {
        for (c in cases.getValue("requests").jsonArray.map { it.jsonObject }) {
            val scope = LibraryScope.of(c.getValue("scope").jsonPrimitive.content)
            val searching = c.getValue("searching").jsonPrimitive.booleanOrNull!!
            val actual = LibraryRules.request(input(c), scope, searching).parameters()
                .mapValues { (_, v) -> if (v is Double && v % 1.0 == 0.0) v.toInt() else v }
            assertEquals(c["name"].toString(), c.getValue("expect").jsonObject.mapValues { raw(it.value) }, actual)
        }
    }

    @Test
    fun `the scope key is the collection type and anything unknown is a folder`() {
        assertEquals(LibraryScope.SHOWS, LibraryScope.of("TvShows"))
        assertEquals(LibraryScope.FAVORITES, LibraryScope.of("favorites"))
        listOf(null, "", "folders", "books", "photos", "livetv", "unknown").forEach {
            assertEquals(it.toString(), LibraryScope.FOLDER, LibraryScope.of(it))
        }
    }

    @Test
    fun `stored values round-trip under the web field names`() {
        val filter = LibraryFilter(sort = "Runtime", descending = true, kind = "Movie", favorite = true, year = "2001", letter = "B")
        assertEquals(filter, LibraryFilter.of(filter.toMap()))
        assertEquals(
            listOf("sort", "desc", "kind", "watched", "favorite", "genre", "tag", "year", "rating", "quality", "audio", "subtitle", "letter"),
            filter.toMap().keys.toList(),
        )
        // Broken storage never throws.
        assertEquals(LibraryFilter(), LibraryFilter.of(mapOf("sort" to listOf(1), "desc" to 3, "year" to 1.5, "kind" to null)))
    }

    @Test
    fun `a new sort starts descending except by name`() {
        assertFalse(LibraryRules.descendingByDefault(LibraryRules.NAME))
        (LibraryRules.SORTS - LibraryRules.NAME).forEach { assertTrue(it, LibraryRules.descendingByDefault(it)) }
    }

    @Test
    fun `a host that cannot open every type gets only openable types`() {
        val openable = listOf("Movie", "Series", "Episode", "BoxSet", "Video", "MusicVideo")
        assertEquals(openable, LibraryRules.kinds(LibraryScope.FAVORITES, openable))
        assertEquals(openable, LibraryRules.request(LibraryFilter(), LibraryScope.FAVORITES, openable = openable).includeItemTypes)
        // A plain folder still shows all its children, a filtered one only openable types.
        assertNull(LibraryRules.request(LibraryFilter(), LibraryScope.FOLDER, openable = openable).includeItemTypes)
        assertEquals(openable, LibraryRules.request(LibraryFilter(favorite = true), LibraryScope.FOLDER, openable = openable).includeItemTypes)
        // A stored type the host cannot open is dropped instead of listing nothing.
        assertEquals("", LibraryRules.clean(LibraryFilter(kind = "Person"), LibraryScope.FAVORITES, openable).kind)
        assertEquals(listOf("Movie", "BoxSet"), LibraryRules.request(LibraryFilter(), LibraryScope.MOVIES, openable = openable).includeItemTypes)
    }

    @Test
    fun `every page of one grid sends the same criteria`() {
        val filter = LibraryFilter(sort = "DateCreated", descending = true, genre = "g", letter = "C")
        val first = LibraryRules.request(filter, LibraryScope.MOVIES).parameters()
        repeat(3) { assertEquals(first, LibraryRules.request(filter, LibraryScope.MOVIES).parameters()) }
        assertFalse("paging belongs to the host", first.keys.any { it == "startIndex" || it == "limit" })
    }

    @Test
    fun `options that no longer exist are dropped`() {
        val filter = LibraryFilter(genre = "old", tag = "Anime", audio = "ger", subtitle = "eng")
        val options = LibraryFilterOptions(
            genres = listOf(LibraryOption("new", "Drama")),
            tags = listOf(LibraryOption("Anime", "Anime")),
            audio = listOf(LibraryOption("ger", "German")),
            subtitle = emptyList(),
        )
        assertEquals(filter.copy(genre = "", subtitle = ""), LibraryRules.prune(filter, options))
    }

    @Test
    fun `only a filter beyond the order narrows a folder`() {
        assertFalse(LibraryRules.narrows(LibraryFilter(sort = "PlayCount", descending = true)))
        assertTrue(LibraryRules.narrows(LibraryFilter(letter = "A")))
        assertTrue(LibraryRules.narrows(LibraryFilter(favorite = true)))
    }

    @Test
    fun `years outside the plausible range are ignored`() {
        assertEquals(1999, LibraryRules.year("1999"))
        listOf("", "199", "19999", "1799", "2101", "20a1", "-999").forEach { assertNull(it, LibraryRules.year(it)) }
    }

    @Test
    fun `every sort but name pages stably with name as tie-breaker`() {
        val movies = listOf("Movie")
        assertEquals(
            LibraryOrder(listOf("DateCreated", "SortName"), listOf("Descending", "Ascending")),
            LibraryRules.order("DateCreated", descending = true, types = movies),
        )
        assertEquals(LibraryOrder(listOf("SortName"), listOf("Descending")), LibraryRules.order("SortName", true, movies))
        // Android's later tie-breakers come after name, without repeating a field.
        assertEquals(
            LibraryOrder(listOf("CommunityRating", "SortName", "ProductionYear"), listOf("Descending", "Ascending", "Ascending")),
            LibraryRules.order("CommunityRating", true, movies, thenBy = listOf("ProductionYear", "SortName")),
        )
        assertEquals(
            LibraryOrder(listOf("SortName", "ProductionYear"), listOf("Ascending", "Ascending")),
            LibraryRules.order("SortName", false, movies, thenBy = listOf("ProductionYear")),
        )
        // Sorts only Android offers pass through with the tie-breaker.
        assertEquals(listOf("CriticRating", "SortName"), LibraryRules.order("CriticRating", true, null).sortBy)
    }

    @Test
    fun `last played follows what the list holds`() {
        val series = LibraryRules.order(LibraryRules.LAST_PLAYED, true, listOf("Series")).sortBy
        assertEquals(listOf(LibraryRules.SERIES_LAST_PLAYED, "SortName"), series)
        assertEquals(series, LibraryRules.order(LibraryRules.SERIES_LAST_PLAYED, true, listOf("Series")).sortBy)
        assertEquals(
            listOf(LibraryRules.LAST_PLAYED, "SortName"),
            LibraryRules.order(LibraryRules.SERIES_LAST_PLAYED, true, listOf("Movie", "Series")).sortBy,
        )
        assertEquals(listOf(LibraryRules.LAST_PLAYED, "SortName"), LibraryRules.order(LibraryRules.LAST_PLAYED, true, listOf("Episode")).sortBy)
        // Unknown types keep the choice: a plain folder of shows may well hold only series.
        assertEquals(listOf(LibraryRules.SERIES_LAST_PLAYED, "SortName"), LibraryRules.order(LibraryRules.SERIES_LAST_PLAYED, true, null).sortBy)
        assertEquals(listOf(LibraryRules.LAST_PLAYED, "SortName"), LibraryRules.order(LibraryRules.LAST_PLAYED, true, emptyList()).sortBy)
    }

    @Test
    fun `random and the list order get no tie-breaker`() {
        assertEquals(LibraryOrder(emptyList(), emptyList()), LibraryRules.order(LibraryRules.LIST_ORDER, false, listOf("BoxSet"), listOf("ProductionYear")))
        assertEquals(LibraryOrder(listOf("Random"), listOf("Ascending")), LibraryRules.order(LibraryRules.RANDOM, false, listOf("Movie"), listOf("ProductionYear")))
    }

    @Test
    fun `the order of a grid request is the shared order`() {
        for ((scope, kind) in listOf(LibraryScope.SHOWS to "", LibraryScope.MOVIES to "", LibraryScope.FAVORITES to "Series", LibraryScope.FOLDER to "")) {
            for (sort in LibraryRules.sorts(scope, kind)) {
                val request = LibraryRules.request(LibraryFilter(sort = sort, descending = true, kind = kind), scope)
                val types = if (kind.isNotEmpty()) listOf(kind) else LibraryRules.defaultTypes(scope)
                val order = LibraryRules.order(sort, true, types)
                assertEquals("$scope $kind $sort", order.sortBy, request.sortBy)
                assertEquals("$scope $kind $sort", order.sortOrder, request.sortOrder)
            }
        }
    }

    @Test
    fun `several resolutions mean any of them`() {
        fun r(vararg q: String) = LibraryRules.resolution(q.toList())
        assertEquals(LibraryResolution(), r())
        assertEquals(LibraryResolution(is4K = true), r("4k"))
        assertEquals(LibraryResolution(isHd = true), r("hd"))
        assertEquals(LibraryResolution(isHd = false), r("SD"))
        // 4K is HD, so 4K or HD is HD; HD or SD is everything.
        assertEquals(LibraryResolution(isHd = true), r("4k", "hd"))
        assertEquals(LibraryResolution(), r("hd", "sd"))
        assertEquals(LibraryResolution(), r("4k", "hd", "sd"))
        // 4K or SD is no single query: rather everything than an empty list.
        assertEquals(LibraryResolution(), r("4k", "sd"))
        assertEquals(LibraryResolution(isHd = true), r("hd", "3d", ""))
        // The single web/PC choice gives the same parameters as the grid request.
        for (q in LibraryRules.QUALITIES) {
            val request = LibraryRules.request(LibraryFilter(quality = q), LibraryScope.MOVIES)
            assertEquals(q, LibraryResolution(request.is4K, request.isHd), r(q))
        }
    }
}
