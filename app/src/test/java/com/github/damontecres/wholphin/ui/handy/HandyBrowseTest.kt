package com.github.damontecres.wholphin.ui.handy

// chillfin: own test for the phone UI (feature parity, lane "browse"), not from Wholphin.

import com.github.damontecres.wholphin.data.filter.CommunityRatingFilter
import com.github.damontecres.wholphin.data.filter.DefaultForGenresFilterOptions
import com.github.damontecres.wholphin.data.filter.DefaultForStudiosFilterOptions
import com.github.damontecres.wholphin.data.filter.FavoriteFilter
import com.github.damontecres.wholphin.data.filter.FilterValueOption
import com.github.damontecres.wholphin.data.filter.GenreFilter
import com.github.damontecres.wholphin.data.filter.OfficialRatingFilter
import com.github.damontecres.wholphin.data.filter.PlayedFilter
import com.github.damontecres.wholphin.data.filter.YearFilter
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.data.model.GetItemsFilterOverride
import com.github.damontecres.wholphin.data.model.HomeRowConfig
import com.github.damontecres.wholphin.ui.data.MovieSortOptions
import com.github.damontecres.wholphin.ui.data.SeriesSortOptions
import com.github.damontecres.wholphin.ui.data.SortAndDirection
import com.github.damontecres.wholphin.ui.data.VideoSortOptions
import com.github.damontecres.wholphin.ui.main.settings.Library
import com.github.damontecres.wholphin.util.SearchRelevance
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class HandyBrowseTest {
    private val genreA = UUID.fromString("11111111-1111-1111-1111-111111111111")
    private val genreB = UUID.fromString("22222222-2222-2222-2222-222222222222")
    private val nutzer = UUID.fromString("33333333-3333-3333-3333-333333333333")
    private val bib = UUID.fromString("44444444-4444-4444-4444-444444444444")

    // --- stored view -------------------------------------------------------------------------

    @Test
    fun schluessel_trenntBenutzerRasterUndBereich() {
        val a = ansichtSchluessel(nutzer, "abc", "bibliothek")
        assertEquals("$nutzer/abc/bibliothek", a)
        assertNotEquals(a, ansichtSchluessel(nutzer, "abc", "sammlungen"))
        assertNotEquals(a, ansichtSchluessel(UUID.randomUUID(), "abc", "bibliothek"))
        assertEquals("kein/abc/bibliothek", ansichtSchluessel(null, "abc", "bibliothek"))
    }

    @Test
    fun ansicht_ueberstehtSpeichernUndLesen() {
        val ansicht =
            HandyAnsicht(
                sort = ItemSortBy.DATE_CREATED,
                richtung = SortOrder.DESCENDING,
                filter = GetItemsFilter(genres = listOf(genreA), played = false, years = listOf(1999)),
                liste = true,
            )
        assertEquals(ansicht, ansichtAusText(ansichtZuText(ansicht)))
    }

    @Test
    fun ansicht_unlesbarGibtNull() {
        assertNull(ansichtAusText(null))
        assertNull(ansichtAusText("kein json"))
        // Unknown fields from a later version are ignored.
        assertEquals(HandyAnsicht(liste = true), ansichtAusText("""{"liste":true,"neu":1}"""))
    }

    // --- filter mapping ----------------------------------------------------------------------

    @Test
    fun nurNutzerFilter_laesstBasisWeg() {
        val voll =
            GetItemsFilter(
                genres = listOf(genreA),
                includeItemTypes = listOf(BaseItemKind.MOVIE),
                played = true,
                favorite = true,
            )
        // A genre page offers no genre filter: its genre is the base and must not be stored.
        val nur = nurNutzerFilter(voll, DefaultForGenresFilterOptions)
        assertEquals(GetItemsFilter(played = true, favorite = true), nur)
    }

    @Test
    fun mitNutzerFilter_basisGewinnt() {
        val basis = GetItemsFilter(genres = listOf(genreA), includeItemTypes = listOf(BaseItemKind.SERIES))
        val nutzer = GetItemsFilter(genres = listOf(genreB), played = false)
        val ergebnis = mitNutzerFilter(basis, nutzer, DefaultForStudiosFilterOptions)
        assertEquals(listOf(genreA), ergebnis.genres)
        assertEquals(listOf(BaseItemKind.SERIES), ergebnis.includeItemTypes)
        assertEquals(false, ergebnis.played)
    }

    @Test
    fun umschalten_listeFuegtHinzuUndEntferntBisNull() {
        var f = GetItemsFilter()
        f = umschalten(f, GenreFilter, genreA)
        f = umschalten(f, GenreFilter, genreB)
        assertEquals(listOf(genreA, genreB), f.genres)
        f = umschalten(f, GenreFilter, genreA)
        assertEquals(listOf(genreB), f.genres)
        f = umschalten(f, GenreFilter, genreB)
        assertNull(f.genres)
        assertEquals(0, aktiveFilter(f, listOf(GenreFilter)))
    }

    @Test
    fun umschalten_einzelwertSetztUndLoescht() {
        var f = umschalten(GetItemsFilter(), PlayedFilter, false)
        assertEquals(false, f.played)
        f = umschalten(f, PlayedFilter, true)
        assertEquals(true, f.played)
        f = umschalten(f, PlayedFilter, true)
        assertNull(f.played)

        // Community rating is a minimum: one value, not a list.
        var r = umschalten(GetItemsFilter(), CommunityRatingFilter, 7)
        assertEquals(7.0, r.minCommunityRating!!, 0.0)
        r = umschalten(r, CommunityRatingFilter, 8)
        assertEquals(8.0, r.minCommunityRating!!, 0.0)
        r = umschalten(r, CommunityRatingFilter, 8)
        assertNull(r.minCommunityRating)
    }

    @Test
    fun wertFuerFilter_altersfreigabeNimmtDenNamen() {
        assertEquals("FSK-12", wertFuerFilter(OfficialRatingFilter, FilterValueOption("FSK-12", 12)))
        assertEquals(1999, wertFuerFilter(YearFilter, FilterValueOption("1999", 1999)))
        val f = umschalten(GetItemsFilter(), OfficialRatingFilter, "FSK-12")
        assertEquals(listOf("FSK-12"), f.officialRatings)
        assertTrue(istGewaehlt(f, OfficialRatingFilter, "FSK-12"))
        assertFalse(istGewaehlt(f, OfficialRatingFilter, "FSK-16"))
        assertFalse(istGewaehlt(f, FavoriteFilter, true))
    }

    @Test
    fun festeWerte_ohneServer() {
        assertEquals(listOf(true, false), festeWerte(PlayedFilter)!!.map { it.value })
        assertEquals((1..9).toList(), festeWerte(CommunityRatingFilter)!!.map { it.value })
        assertNull(festeWerte(GenreFilter))
    }

    // --- letter jump -------------------------------------------------------------------------

    @Test
    fun buchstabenSprung_nurNachNameAufsteigend() {
        assertTrue(buchstabenSprungMoeglich(SortAndDirection.DEFAULT))
        assertFalse(buchstabenSprungMoeglich(SortAndDirection(ItemSortBy.SORT_NAME, SortOrder.DESCENDING)))
        assertFalse(buchstabenSprungMoeglich(SortAndDirection(ItemSortBy.DATE_CREATED, SortOrder.ASCENDING)))
    }

    @Test
    fun buchstabeBei_teiltDieHoeheGleichmaessig() {
        val b = "#ABC"
        assertEquals('#', buchstabeBei(0f, 400f, b))
        assertEquals('A', buchstabeBei(100f, 400f, b))
        assertEquals('B', buchstabeBei(250f, 400f, b))
        assertEquals('C', buchstabeBei(400f, 400f, b))
        assertNull(buchstabeBei(-1f, 400f, b))
        assertNull(buchstabeBei(401f, 400f, b))
        assertNull(buchstabeBei(10f, 0f, b))
    }

    // --- grid sources ------------------------------------------------------------------------

    @Test
    fun typenUndSortierungJeBibliothek() {
        assertEquals(listOf(BaseItemKind.MOVIE), typenFuer(CollectionType.MOVIES))
        assertEquals(listOf(BaseItemKind.SERIES), typenFuer(CollectionType.TVSHOWS))
        assertEquals(listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES), typenFuer(null))
        assertEquals(MovieSortOptions, sortOptionenFuer(CollectionType.MOVIES))
        assertEquals(SeriesSortOptions, sortOptionenFuer(CollectionType.TVSHOWS))
        assertEquals(VideoSortOptions, sortOptionenFuer(null))
        assertEquals(SeriesSortOptions, sortOptionenFuerTyp(BaseItemKind.SERIES))
    }

    @Test
    fun bibliothekReiterWieAufDemTv() {
        assertEquals(
            listOf(BibliothekReiter.EMPFOHLEN, BibliothekReiter.BIBLIOTHEK, BibliothekReiter.SAMMLUNGEN, BibliothekReiter.GENRES),
            bibliothekReiter(CollectionType.MOVIES),
        )
        assertEquals(
            listOf(BibliothekReiter.EMPFOHLEN, BibliothekReiter.BIBLIOTHEK, BibliothekReiter.GENRES, BibliothekReiter.STUDIOS),
            bibliothekReiter(CollectionType.TVSHOWS),
        )
        assertEquals(listOf(BibliothekReiter.BIBLIOTHEK), bibliothekReiter(CollectionType.HOMEVIDEOS))
        assertEquals(listOf(BibliothekReiter.BIBLIOTHEK), bibliothekReiter(null))
    }

    @Test
    fun bibliothekQuelle_filmeRekursivUndNieTvEinstellungen() {
        val filme = bibliothekQuelle(bib, CollectionType.MOVIES)
        assertTrue(filme.rekursiv)
        assertEquals(listOf(BaseItemKind.MOVIE), filme.basisFilter.includeItemTypes)
        assertEquals("bibliothek", filme.speicherBereich)
        val ordner = bibliothekQuelle(bib, CollectionType.FOLDERS)
        assertFalse(ordner.rekursiv)
        assertNull(ordner.basisFilter.includeItemTypes)
        assertTrue(bibliothekAbspielbar(CollectionType.MOVIES))
        assertFalse(bibliothekAbspielbar(CollectionType.TVSHOWS))
        assertFalse(bibliothekAbspielbar(CollectionType.PLAYLISTS))
    }

    @Test
    fun gefiltertQuelle_mitUndOhneBibliothek() {
        val ohne = gefiltertQuelle(HandyGefiltertZiel(HandyFilterArt.GENRE, genreA, "Drama", CollectionType.TVSHOWS, 1))
        assertEquals("", ohne.itemId)
        assertEquals(listOf(genreA), ohne.basisFilter.genres)
        assertEquals(listOf(BaseItemKind.SERIES), ohne.basisFilter.includeItemTypes)
        assertFalse(GenreFilter in ohne.filterOptionen)
        assertNull(ohne.filterEltern)

        val mit = gefiltertQuelle(HandyGefiltertZiel(HandyFilterArt.STUDIO, genreB, "HBO", null, 1, elternId = bib))
        assertEquals(bib, mit.filterEltern)
        assertEquals(listOf(genreB), mit.basisFilter.studios)
        assertEquals("studios", mit.speicherBereich)
    }

    @Test
    fun favoritenQuelle_personenUeberPersonsEndpunkt() {
        val personen = favoritenQuelle(BaseItemKind.PERSON)
        assertEquals(GetItemsFilterOverride.PERSON, personen.basisFilter.override)
        assertEquals(true, personen.basisFilter.favorite)
        assertTrue(personen.sortOptionen.isEmpty())
        val filme = favoritenQuelle(BaseItemKind.MOVIE)
        assertEquals(listOf(BaseItemKind.MOVIE), filme.basisFilter.includeItemTypes)
        assertFalse(FavoriteFilter in filme.filterOptionen)
        assertNotEquals(personen.name, filme.name)
    }

    // --- tiles, playlist, home -----------------------------------------------------------------

    @Test
    fun kachelMarke_wieAufDemTv() {
        assertEquals(KachelMarkeArt.Ungesehen(3), kachelMarke(BaseItemKind.SERIES, false, 3))
        assertEquals(KachelMarkeArt.Gesehen, kachelMarke(BaseItemKind.SERIES, true, 0))
        assertEquals(KachelMarkeArt.Gesehen, kachelMarke(BaseItemKind.MOVIE, true, null))
        assertEquals(KachelMarkeArt.Keine, kachelMarke(BaseItemKind.MOVIE, false, null))
        // Movies never show a count, even if the server sends one.
        assertEquals(KachelMarkeArt.Keine, kachelMarke(BaseItemKind.MOVIE, false, 2))
    }

    @Test
    fun verschobenerIndex_anDenEndenNull() {
        assertEquals(0, verschobenerIndex(1, true, 3))
        assertEquals(2, verschobenerIndex(1, false, 3))
        assertNull(verschobenerIndex(0, true, 3))
        assertNull(verschobenerIndex(2, false, 3))
        assertNull(verschobenerIndex(5, true, 3))
    }

    @Test
    fun weiterschauenZeilen() {
        assertTrue(istWeiterschauenZeile(HomeRowConfig.NextUp()))
        assertTrue(istWeiterschauenZeile(HomeRowConfig.ContinueWatchingCombined()))
        assertFalse(istWeiterschauenZeile(HomeRowConfig.Genres(bib)))
    }

    @Test
    fun `view all skips user views for continue watching but keeps library specific fields`() =
        runTest {
            val libraries = listOf(Library(bib, "Movies", BaseItemKind.COLLECTION_FOLDER, CollectionType.MOVIES, false))
            var requests = 0
            val load: suspend () -> List<Library> = {
                requests++
                libraries
            }
            for (row in listOf(HomeRowConfig.ContinueWatching(), HomeRowConfig.NextUp(), HomeRowConfig.ContinueWatchingCombined())) {
                assertTrue(librariesForRow(row, load).isEmpty())
            }
            assertEquals(0, requests)
            for (row in listOf(HomeRowConfig.RecentlyAdded(bib), HomeRowConfig.RecentlyReleased(bib), HomeRowConfig.ByParent(bib))) {
                assertEquals(libraries, librariesForRow(row, load))
            }
            assertEquals(3, requests)
        }

    @Test
    fun `ranking scores a group once per hit and preserves server order for ties`() {
        val titles = List(50) { if (it % 2 == 0) "Other title $it" else "Moon $it" }
        val expected = titles.sortedBy { SearchRelevance.score(it, BaseItemKind.MOVIE, "Moon") }
        var calls = 0
        val ranked =
            rankSearchResults(titles) {
                calls++
                SearchRelevance.score(it, BaseItemKind.MOVIE, "Moon")
            }
        assertEquals(expected, ranked)
        assertEquals(50, calls)
    }

    // --- pages survive the saved back stack ----------------------------------------------------

    @Test
    fun seitenLassenSichSpeichern() {
        val genre = HandyGefiltertZiel(HandyFilterArt.GENRE, genreA, "Drama", CollectionType.MOVIES, 5, elternId = bib)
        assertEquals(genre, Json.decodeFromString(HandyGefiltertZiel.serializer(), Json.encodeToString(HandyGefiltertZiel.serializer(), genre)))
        // Pages opened by other lanes without a library still decode (elternId has a default).
        val alt = Json.decodeFromString(HandyGefiltertZiel.serializer(), """{"art":"STUDIO","id":"$genreB","name":"HBO","sammlungsTyp":null,"nr":1}""")
        assertNull(alt.elternId)

        val mehr = HandyZeileMehrZiel("Genres", HomeRowConfig.Genres(bib), 9)
        assertEquals(mehr, Json.decodeFromString(HandyZeileMehrZiel.serializer(), Json.encodeToString(HandyZeileMehrZiel.serializer(), mehr)))
        assertEquals(mehr.copy(nr = 0), mehr.ohneNr())
    }
}
