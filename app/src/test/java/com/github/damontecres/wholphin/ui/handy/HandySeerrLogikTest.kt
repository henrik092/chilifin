package com.github.damontecres.wholphin.ui.handy

// chillfin: own test for the phone UI (feature parity), not from Wholphin.

import com.github.damontecres.wholphin.api.seerr.infrastructure.ClientException
import com.github.damontecres.wholphin.api.seerr.model.MediaInfo
import com.github.damontecres.wholphin.api.seerr.model.MediaRequest
import com.github.damontecres.wholphin.api.seerr.model.Season
import com.github.damontecres.wholphin.api.seerr.model.TvDetails
import com.github.damontecres.wholphin.api.seerr.model.User
import com.github.damontecres.wholphin.data.model.DiscoverItem
import com.github.damontecres.wholphin.data.model.RequestStatus
import com.github.damontecres.wholphin.data.model.SeerrAvailability
import com.github.damontecres.wholphin.data.model.SeerrItemType
import com.github.damontecres.wholphin.ui.detail.discover.RequestOverrides
import com.github.damontecres.wholphin.ui.detail.discover.RequestSeason
import com.github.damontecres.wholphin.ui.detail.discover.SeerrProfile
import com.github.damontecres.wholphin.ui.detail.discover.SeerrRequestData
import com.github.damontecres.wholphin.ui.detail.discover.SeerrRootFolder
import com.github.damontecres.wholphin.ui.detail.discover.cancellableRequests
import com.github.damontecres.wholphin.ui.detail.discover.existingSeasons
import com.github.damontecres.wholphin.ui.detail.discover.initialSeasons
import com.github.damontecres.wholphin.ui.detail.discover.overrides
import com.github.damontecres.wholphin.ui.detail.discover.requestSeasons
import com.github.damontecres.wholphin.ui.detail.discover.selectableSeasons
import com.github.damontecres.wholphin.ui.detail.discover.seriesAvailability
import com.github.damontecres.wholphin.ui.search.SearchResult
import com.github.damontecres.wholphin.util.DataLoadingState
import org.jellyfin.sdk.model.api.BaseItemKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HandySeerrLogikTest {
    private val ich = User(id = 7, permissions = 32) // REQUEST
    private val admin = User(id = 1, permissions = 2) // ADMIN
    private val anderer = User(id = 9, permissions = 32)

    private fun anfrage(
        id: Int,
        status: RequestStatus,
        von: User,
        staffeln: List<Pair<Int, RequestStatus>> = emptyList(),
        is4k: Boolean = false,
        medienStatus: SeerrAvailability? = null,
    ) = MediaRequest(
        id = id,
        status = status.status,
        requestedBy = von,
        is4k = is4k,
        type = "tv",
        media = medienStatus?.let { MediaInfo(status = it.status) },
        seasons = staffeln.map { (nr, st) -> Season(seasonNumber = nr, status = st.status) },
    )

    private fun serie(
        staffeln: List<Pair<Int, SeerrAvailability>>,
        anfragen: List<MediaRequest> = emptyList(),
        status: SeerrAvailability? = null,
    ) = TvDetails(
        id = 100,
        seasons = staffeln.map { (nr, v) -> Season(seasonNumber = nr, status = v.status, episodeCount = 10) },
        mediaInfo = MediaInfo(status = status?.status, requests = anfragen),
    )

    private fun staffel(
        nr: Int,
        status: RequestStatus = RequestStatus.UNKNOWN,
        v: SeerrAvailability = SeerrAvailability.UNKNOWN,
        bearbeitbar: Boolean = true,
    ) = RequestSeason(Season(seasonNumber = nr), status, v, bearbeitbar)

    // ------------------------------------------------ season status (ported from Wholphin)

    @Test
    fun `seasons without requests take their availability and are editable unless available`() {
        val tv = serie(listOf(1 to SeerrAvailability.AVAILABLE, 2 to SeerrAvailability.UNKNOWN))
        val s = requestSeasons(tv, is4k = false, userId = 7, showSpecials = false)
        assertEquals(listOf(1, 2), s.map { it.season.seasonNumber })
        assertEquals(SeerrAvailability.AVAILABLE, s[0].availability)
        assertFalse(s[0].editable)
        assertTrue(s[1].editable)
    }

    @Test
    fun `own pending request keeps its seasons editable, others' pending seasons are locked`() {
        val tv =
            serie(
                listOf(1 to SeerrAvailability.UNKNOWN, 2 to SeerrAvailability.UNKNOWN),
                anfragen =
                    listOf(
                        anfrage(1, RequestStatus.PENDING, ich, listOf(1 to RequestStatus.PENDING)),
                        anfrage(2, RequestStatus.PENDING, anderer, listOf(2 to RequestStatus.PENDING)),
                    ),
            )
        val s = requestSeasons(tv, is4k = false, userId = 7, showSpecials = false)
        assertEquals(SeerrAvailability.PENDING, s[0].availability)
        assertTrue(s[0].editable)
        assertEquals(SeerrAvailability.PENDING, s[1].availability)
        assertFalse(s[1].editable)
        // Only the own pending season is preselected; the other one shows as already requested.
        assertEquals(setOf(1), initialSeasons(s))
        assertEquals(setOf(1), selectableSeasons(s))
        assertEquals(setOf(2), existingSeasons(s))
    }

    @Test
    fun `historical declines cannot hide an own pending season or unlock a foreign one`() {
        val declined = anfrage(1, RequestStatus.DECLINED, ich, listOf(1 to RequestStatus.DECLINED))
        val active = anfrage(2, RequestStatus.PENDING, ich, listOf(1 to RequestStatus.PENDING))
        fun choice(request: MediaRequest) =
            requestSeasons(serie(listOf(1 to SeerrAvailability.UNKNOWN), listOf(declined, request)), false, ich.id, false)

        assertEquals(setOf(1), initialSeasons(choice(active)))
        assertTrue(selectableSeasons(choice(active.copy(requestedBy = anderer))).isEmpty())
        val approved = anfrage(3, RequestStatus.APPROVED, anderer, listOf(1 to RequestStatus.APPROVED))
        assertTrue(selectableSeasons(choice(approved)).isEmpty())
        val refused = serie(listOf(1 to SeerrAvailability.UNKNOWN), listOf(declined.copy(requestedBy = anderer)))
        assertEquals(setOf(1), selectableSeasons(requestSeasons(refused, false, ich.id, false)))
    }

    @Test
    fun `approved season counts as processing, 4K requests only count for 4K`() {
        val tv =
            serie(
                listOf(1 to SeerrAvailability.UNKNOWN),
                anfragen = listOf(anfrage(1, RequestStatus.APPROVED, anderer, listOf(1 to RequestStatus.APPROVED), is4k = true)),
            )
        assertEquals(SeerrAvailability.UNKNOWN, requestSeasons(tv, is4k = false, userId = 7, showSpecials = false)[0].availability)
        val vierK = requestSeasons(tv, is4k = true, userId = 7, showSpecials = false)[0]
        assertEquals(SeerrAvailability.PROCESSING, vierK.availability)
        assertFalse(vierK.editable)
    }

    @Test
    fun `completed seasons keep their availability within an approved request and stay locked`() {
        val mixed = listOf(1 to RequestStatus.COMPLETED, 2 to RequestStatus.APPROVED)
        val request = anfrage(1, RequestStatus.APPROVED, anderer, mixed, is4k = true)
        val tracked = Season(seasonNumber = 1, status4k = SeerrAvailability.AVAILABLE.status)
        val tv = serie(listOf(1 to SeerrAvailability.UNKNOWN, 2 to SeerrAvailability.UNKNOWN))
        val details = tv.copy(mediaInfo = MediaInfo(requests = listOf(request), seasons = listOf(tracked)))
        val seasons = requestSeasons(details, is4k = true, userId = ich.id, showSpecials = false)
        assertEquals(SeerrAvailability.AVAILABLE, seasons.first().availability)
        assertEquals(RequestStatus.COMPLETED, seasons.first().status)
        assertEquals(SeerrAvailability.PROCESSING, seasons.last().availability)
        assertEquals(setOf(1, 2), existingSeasons(seasons))
        assertTrue(selectableSeasons(seasons).isEmpty())
        assertEquals(setOf(1, 2), selectableSeasons(requestSeasons(details, false, ich.id, false)))
    }

    @Test
    fun `season 0 only appears when Seerr enables special episodes`() {
        val tv = serie(listOf(0 to SeerrAvailability.UNKNOWN, 1 to SeerrAvailability.UNKNOWN))
        for (is4k in listOf(false, true)) {
            assertEquals(listOf(1), requestSeasons(tv, is4k, ich.id, showSpecials = false).map { it.season.seasonNumber })
            val shown = requestSeasons(tv, is4k, ich.id, showSpecials = true)
            assertEquals(setOf(0, 1), selectableSeasons(shown))
        }
    }

    @Test
    fun `series status falls back to own requests while Seerr says unknown`() {
        val offen = serie(listOf(1 to SeerrAvailability.UNKNOWN), listOf(anfrage(1, RequestStatus.PENDING, ich)))
        assertEquals(SeerrAvailability.PENDING, seriesAvailability(offen, 7))
        // Someone else's request does not change the status for me.
        assertEquals(SeerrAvailability.UNKNOWN, seriesAvailability(offen, 9 + 1))
        val teil = serie(listOf(1 to SeerrAvailability.AVAILABLE), status = SeerrAvailability.PARTIALLY_AVAILABLE)
        assertEquals(SeerrAvailability.PARTIALLY_AVAILABLE, seriesAvailability(teil, 7))
    }

    // ------------------------------------------------ cancel

    @Test
    fun `user cancels the own unapproved request, not someone else's`() {
        val fremd = anfrage(1, RequestStatus.PENDING, anderer)
        val eigen = anfrage(2, RequestStatus.PENDING, ich)
        val uhd = eigen.copy(id = 3, is4k = true)
        assertEquals(listOf(eigen), cancellableRequests(ich, listOf(fremd, eigen)))
        assertEquals(listOf(eigen, uhd), cancellableRequests(ich, listOf(fremd, eigen, uhd)))
        assertEquals(listOf(uhd), cancellableRequests(ich.copy(permissions = 4096), listOf(fremd, uhd)))
        assertTrue(cancellableRequests(ich, listOf(fremd)).isEmpty())
        assertTrue(cancellableRequests(ich, listOf(anfrage(3, RequestStatus.APPROVED, ich))).isEmpty())
        // Even a manager can cancel only a personal, pending request on the phone.
        assertTrue(cancellableRequests(admin, listOf(fremd)).isEmpty())
        assertTrue(cancellableRequests(admin, emptyList()).isEmpty())
    }

    // ------------------------------------------------ buttons

    @Test
    fun `buttons follow Wholphin's discover buttons`() {
        assertEquals(SeerrHauptAktion.ANFRAGEN, seerrKnoepfe(SeerrAvailability.UNKNOWN, false, true, false).haupt)
        assertEquals(SeerrHauptAktion.ANFRAGEN_GESPERRT, seerrKnoepfe(SeerrAvailability.UNKNOWN, false, false, false).haupt)
        assertEquals(SeerrHauptAktion.AUSSTEHEND, seerrKnoepfe(SeerrAvailability.PENDING, false, true, true).haupt)
        assertEquals(SeerrHauptAktion.AUSSTEHEND_AENDERN, seerrKnoepfe(SeerrAvailability.PROCESSING, true, true, false).haupt)
        val teil = seerrKnoepfe(SeerrAvailability.PARTIALLY_AVAILABLE, true, true, true)
        assertEquals(SeerrHauptAktion.OEFFNEN, teil.haupt)
        assertTrue(teil.zusaetzlichAnfragen)
        assertTrue(teil.abbrechen)
        assertFalse(seerrKnoepfe(SeerrAvailability.AVAILABLE, true, true, false).zusaetzlichAnfragen)
        assertEquals(SeerrHauptAktion.GESPERRT, seerrKnoepfe(SeerrAvailability.BLOCKLISTED, false, true, false).haupt)
        assertEquals(SeerrHauptAktion.GELOESCHT, seerrKnoepfe(SeerrAvailability.DELETED, false, true, false).haupt)
    }

    // ------------------------------------------------ request sheet

    @Test
    fun `select all switches only selectable seasons`() {
        val waehlbar = setOf(1, 2, 3)
        assertEquals(setOf(1, 2, 3), alleUmschalten(setOf(1), waehlbar))
        assertEquals(emptySet<Int>(), alleUmschalten(setOf(1, 2, 3), waehlbar))
        assertEquals(setOf(9), alleUmschalten(setOf(1, 2, 3, 9), waehlbar))
    }

    @Test
    fun `a locked season cannot be switched`() {
        assertEquals(setOf(1), staffelUmschalten(setOf(1), 4, setOf(1, 2)))
        assertEquals(setOf(1, 2), staffelUmschalten(setOf(1), 2, setOf(1, 2)))
        assertEquals(emptySet<Int>(), staffelUmschalten(setOf(1), 1, setOf(1, 2)))
    }

    @Test
    fun `available and requested locked seasons show as on`() {
        val s =
            listOf(
                staffel(1, v = SeerrAvailability.AVAILABLE, bearbeitbar = false),
                staffel(2, RequestStatus.APPROVED, SeerrAvailability.PROCESSING, bearbeitbar = false),
                staffel(3),
            )
        assertEquals(setOf(1, 2), existingSeasons(s))
        assertEquals(setOf(3), selectableSeasons(s))
        assertTrue(initialSeasons(s).isEmpty())
    }

    @Test
    fun `4K first only without normal requests`() {
        assertTrue(startMit4k(darfNormal = false))
        assertFalse(startMit4k(darfNormal = true))
    }

    @Test
    fun `server default sends no overrides, an explicit pick does`() {
        val d = SeerrRequestData(serverId = 3, server4kId = 4)
        // Nothing picked ("Server default"): Seerr chooses server, profile and folder itself.
        assertEquals(RequestOverrides(null, null, null), d.overrides(false, null, null))
        assertEquals(RequestOverrides(null, null, null), d.overrides(true, null, null))
        // An explicit profile (even the server's default one) is sent with its server.
        assertEquals(RequestOverrides(3, 2, null), d.overrides(false, SeerrProfile(2, "HD", true).id, null))
        assertEquals(
            RequestOverrides(4, null, "/4k"),
            d.overrides(true, null, SeerrRootFolder(1, "/4k", "", true).path),
        )
    }

    @Test
    fun `server id only when a profile or folder is chosen`() {
        val d = SeerrRequestData(serverId = 3, server4kId = 4)
        assertNull(d.overrides(false, null, null).serverId)
        assertEquals(3, d.overrides(false, 1, null).serverId)
        assertEquals(4, d.overrides(true, null, "/4k").serverId)
    }

    // ------------------------------------------------ requests page

    @Test
    fun `next page leaves out requests already shown`() {
        val bisher = listOf(1, 2, 3)
        assertEquals(listOf(1, 2, 3, 4, 5), seiteAnhaengen(bisher, listOf(3, 4, 5)) { it })
        assertEquals(listOf(1, 2, 3), seiteAnhaengen(bisher, emptyList()) { it })
    }

    @Test
    fun `request status shows the request state, then the media state`() {
        assertEquals(AnfrageAnzeige.WARTET, anfrageAnzeige(anfrage(1, RequestStatus.PENDING, ich)))
        assertEquals(AnfrageAnzeige.ABGELEHNT, anfrageAnzeige(anfrage(1, RequestStatus.DECLINED, ich)))
        assertEquals(AnfrageAnzeige.FEHLGESCHLAGEN, anfrageAnzeige(anfrage(1, RequestStatus.FAILURE, ich)))
        assertEquals(AnfrageAnzeige.GENEHMIGT, anfrageAnzeige(anfrage(1, RequestStatus.APPROVED, ich)))
        assertEquals(
            AnfrageAnzeige.IN_ARBEIT,
            anfrageAnzeige(anfrage(1, RequestStatus.APPROVED, ich, medienStatus = SeerrAvailability.PROCESSING)),
        )
        assertEquals(
            AnfrageAnzeige.VERFUEGBAR,
            anfrageAnzeige(anfrage(1, RequestStatus.APPROVED, ich, medienStatus = SeerrAvailability.AVAILABLE)),
        )
        assertEquals(AnfrageAnzeige.VERFUEGBAR, anfrageAnzeige(anfrage(1, RequestStatus.COMPLETED, ich)))
        assertEquals(
            AnfrageAnzeige.TEILWEISE,
            anfrageAnzeige(anfrage(1, RequestStatus.COMPLETED, ich, medienStatus = SeerrAvailability.PARTIALLY_AVAILABLE)),
        )
    }

    @Test
    fun `only request managers may see all requests`() {
        assertFalse(darfAlleAnfragenSehen(ich))
        assertTrue(darfAlleAnfragenSehen(admin))
        assertTrue(darfAlleAnfragenSehen(User(id = 2, permissions = 16384))) // REQUEST_VIEW
        assertFalse(darfAlleAnfragenSehen(null))
    }

    // ------------------------------------------------ setup

    @Test
    fun `wrong credentials win over unreachable addresses`() {
        assertEquals(
            SeerrVerbindungsFehler.ANMELDUNG,
            verbindungsFehler(listOf(java.io.IOException("timeout"), ClientException("no", 401))),
        )
        assertEquals(SeerrVerbindungsFehler.NICHT_ERREICHBAR, verbindungsFehler(listOf(ClientException("x", 404))))
        assertEquals(SeerrVerbindungsFehler.NICHT_ERREICHBAR, verbindungsFehler(emptyList()))
    }

    // ------------------------------------------------ search

    private fun entdeckt(
        id: Int,
        typ: SeerrItemType,
        v: SeerrAvailability = SeerrAvailability.UNKNOWN,
    ) = DiscoverItem(id, typ, "t$id", null, null, v, null, null, null, null, null)

    @Test
    fun `Seerr search shows movies and shows that are not available yet`() {
        val treffer =
            seerrSuchtreffer(
                listOf(
                    entdeckt(1, SeerrItemType.MOVIE),
                    entdeckt(2, SeerrItemType.PERSON),
                    entdeckt(3, SeerrItemType.TV, SeerrAvailability.AVAILABLE),
                    entdeckt(4, SeerrItemType.TV, SeerrAvailability.PARTIALLY_AVAILABLE),
                    entdeckt(5, SeerrItemType.MOVIE, SeerrAvailability.PENDING),
                ),
            )
        assertEquals(listOf(1, 4, 5), treffer.map { it.id })
    }

    @Test
    fun `search groups need a library, people are always searched`() {
        assertTrue(suchArten(null).isEmpty())
        assertEquals(listOf(BaseItemKind.PERSON), suchArten(emptySet()))
        assertEquals(
            listOf(BaseItemKind.MOVIE, BaseItemKind.PERSON, BaseItemKind.PLAYLIST),
            suchArten(setOf(BaseItemKind.PLAYLIST, BaseItemKind.MOVIE, BaseItemKind.AUDIO)),
        )
    }

    private val geladen = DataLoadingState.Success(emptyList<Any>())

    @Test
    fun `search page state keeps the earlier fixes`() {
        val erfolg = SearchResult.Success(emptyList())
        val treffer = SearchResult.Success(listOf(null, null))
        // Empty field
        assertEquals(SuchAnzeige.AUFFORDERUNG, suchAnzeige(true, geladen, false, emptyList(), false))
        // Libraries not known yet: loading, never "nothing found"
        assertEquals(SuchAnzeige.LADEN, suchAnzeige(false, DataLoadingState.Loading, true, emptyList(), false))
        assertEquals(SuchAnzeige.BIBLIOTHEKEN_FEHLER, suchAnzeige(false, DataLoadingState.Error(Exception()), true, emptyList(), false))
        assertEquals(SuchAnzeige.KEINE_GRUPPEN, suchAnzeige(false, geladen, true, emptyList(), false))
        // Debounce not run yet
        assertEquals(SuchAnzeige.LADEN, suchAnzeige(false, geladen, false, listOf(erfolg), true))
        // Groups without any answer yet
        assertEquals(SuchAnzeige.LADEN, suchAnzeige(false, geladen, false, listOf(erfolg, null), false))
        // Still searching some groups
        assertEquals(SuchAnzeige.ERGEBNISSE, suchAnzeige(false, geladen, false, listOf(erfolg, SearchResult.Searching), false))
        // An error and no hits
        assertEquals(SuchAnzeige.FEHLER, suchAnzeige(false, geladen, false, listOf(erfolg, SearchResult.Error(Exception())), false))
        assertEquals(SuchAnzeige.NICHTS_GEFUNDEN, suchAnzeige(false, geladen, false, listOf(erfolg, erfolg), false))
        // Hits (placeholders count as hits only when not null)
        assertEquals(SuchAnzeige.NICHTS_GEFUNDEN, suchAnzeige(false, geladen, false, listOf(treffer), false))
    }

    @Test
    fun `Seerr hits alone count as results, a Seerr error alone as error`() {
        val leer = SearchResult.Success(emptyList())
        assertEquals(
            SuchAnzeige.ERGEBNISSE,
            suchAnzeige(false, geladen, false, listOf(leer, SearchResult.SuccessSeerr(listOf(entdeckt(1, SeerrItemType.MOVIE)))), false),
        )
        assertEquals(
            SuchAnzeige.NICHTS_GEFUNDEN,
            suchAnzeige(false, geladen, false, listOf(leer, SearchResult.SuccessSeerr(emptyList())), false),
        )
        assertEquals(SuchAnzeige.FEHLER, suchAnzeige(false, geladen, false, listOf(leer, SearchResult.Error(Exception())), false))
    }
}
