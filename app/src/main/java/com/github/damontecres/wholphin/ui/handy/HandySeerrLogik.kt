package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Pure logic of the Seerr pages (Discover tab, Seerr detail page, requests, search), kept free of
// Android so it can be unit tested. serienStaffeln and serienVerfuegbarkeit are ported from
// Wholphin's DiscoverSeriesViewModel (GPL-2.0), the button rules from ExpandableDiscoverButtons.

import com.github.damontecres.wholphin.api.seerr.infrastructure.ClientException
import com.github.damontecres.wholphin.api.seerr.model.MediaRequest
import com.github.damontecres.wholphin.api.seerr.model.TvDetails
import com.github.damontecres.wholphin.data.model.DiscoverItem
import com.github.damontecres.wholphin.data.model.RequestStatus
import com.github.damontecres.wholphin.data.model.SeerrAvailability
import com.github.damontecres.wholphin.data.model.SeerrItemType
import com.github.damontecres.wholphin.data.model.SeerrPermission
import com.github.damontecres.wholphin.data.model.hasPermission
import com.github.damontecres.wholphin.services.SeerrUserConfig
import com.github.damontecres.wholphin.ui.detail.discover.RequestSeason
import com.github.damontecres.wholphin.ui.detail.discover.SeerrProfile
import com.github.damontecres.wholphin.ui.detail.discover.SeerrRequestData
import com.github.damontecres.wholphin.ui.detail.discover.SeerrRootFolder
import com.github.damontecres.wholphin.ui.search.SearchResult
import com.github.damontecres.wholphin.util.DataLoadingState
import org.jellyfin.sdk.model.api.BaseItemKind

// ---------------------------------------------------------------- Status of a Seerr item

/**
 * Status of each season of [tv] for normal ([is4k] = false) or 4K requests, exactly as Wholphin's
 * DiscoverSeriesViewModel.updateSeasonStatus computes it. [userId] = the Seerr user (own pending
 * or declined requests stay editable).
 */
fun serienStaffeln(
    tv: TvDetails,
    is4k: Boolean,
    userId: Int?,
): List<RequestSeason> {
    val status = mutableMapOf<Int, RequestStatus>()
    val verfuegbarkeit = mutableMapOf<Int, SeerrAvailability>()
    val bearbeitbar = mutableMapOf<Int, Boolean>()
    tv.seasons?.forEach { staffel ->
        staffel.seasonNumber?.let { nr ->
            status[nr] = RequestStatus.UNKNOWN
            verfuegbarkeit[nr] =
                SeerrAvailability.from(if (is4k) staffel.status4k else staffel.status) ?: SeerrAvailability.UNKNOWN
        }
    }
    tv.mediaInfo?.seasons?.forEach { staffel ->
        staffel.seasonNumber?.let { nr ->
            val neu = SeerrAvailability.from(if (is4k) staffel.status4k else staffel.status) ?: SeerrAvailability.UNKNOWN
            if (neu > verfuegbarkeit.getOrDefault(nr, SeerrAvailability.UNKNOWN)) verfuegbarkeit[nr] = neu
        }
    }
    tv.mediaInfo
        ?.requests
        ?.filter { (it.is4k ?: false) == is4k }
        ?.forEach { anfrage ->
            anfrage.seasons?.forEach { staffel ->
                val nr = staffel.seasonNumber ?: return@forEach
                val bisher = status[nr]
                // The season's status in a request; the request itself says whether it is 4K.
                val neu = RequestStatus.from(staffel.status)
                if (bisher == null || neu.status > bisher.status) status[nr] = neu
                bearbeitbar[nr] = userId != null && userId == anfrage.requestedBy?.id &&
                    (anfrage.status == RequestStatus.PENDING.status || anfrage.status == RequestStatus.DECLINED.status)
            }
        }
    return status.mapNotNull { (nr, st) ->
        tv.seasons?.firstOrNull { it.seasonNumber == nr }?.let { staffel ->
            val v =
                when (st) {
                    RequestStatus.PENDING -> SeerrAvailability.PENDING
                    RequestStatus.APPROVED -> SeerrAvailability.PROCESSING
                    RequestStatus.DECLINED, RequestStatus.FAILURE -> SeerrAvailability.UNKNOWN
                    RequestStatus.UNKNOWN, RequestStatus.COMPLETED -> verfuegbarkeit.getOrDefault(nr, SeerrAvailability.UNKNOWN)
                }
            val standardBearbeitbar =
                v != SeerrAvailability.AVAILABLE &&
                    v != SeerrAvailability.PARTIALLY_AVAILABLE &&
                    v != SeerrAvailability.PROCESSING &&
                    v != SeerrAvailability.BLOCKLISTED
            RequestSeason(
                season = staffel,
                status = st,
                availability = v,
                editable = bearbeitbar.getOrDefault(nr, standardBearbeitbar),
            )
        }
    }.sortedBy { it.season.seasonNumber }
}

/**
 * Overall status of a series (Wholphin's DiscoverSeriesViewModel.updateAvailability): Seerr's media
 * status, or while that is unknown, the state of the user's own requests.
 */
fun serienVerfuegbarkeit(
    tv: TvDetails,
    userId: Int?,
): SeerrAvailability {
    val gesamt = SeerrAvailability.from(tv.mediaInfo?.status)
    if (gesamt != null && gesamt != SeerrAvailability.UNKNOWN) return gesamt
    val eigene = tv.mediaInfo?.requests?.filter { userId != null && it.requestedBy?.id == userId }.orEmpty()
    return when {
        eigene.any { RequestStatus.from(it.status) == RequestStatus.PENDING } -> SeerrAvailability.PENDING
        eigene.any { RequestStatus.from(it.status) == RequestStatus.APPROVED } -> SeerrAvailability.PROCESSING
        else -> SeerrAvailability.UNKNOWN
    }
}

/**
 * The request "Cancel request" deletes: the user's own request that is not approved yet, otherwise
 * (users who manage requests) the first one. null = nothing the user may cancel. Wholphin always
 * deletes the first request (a TODO there); with several requests that may be someone else's.
 */
fun abzubrechendeAnfrage(
    nutzer: SeerrUserConfig?,
    anfragen: List<MediaRequest>?,
): MediaRequest? {
    val liste = anfragen.orEmpty()
    if (liste.isEmpty() || nutzer == null) return null
    val eigene =
        liste.firstOrNull {
            it.requestedBy?.id == nutzer.id && RequestStatus.from(it.status) < RequestStatus.APPROVED
        }
    return when {
        eigene != null && nutzer.hasPermission(SeerrPermission.REQUEST) -> eigene
        nutzer.hasPermission(SeerrPermission.MANAGE_REQUESTS) -> liste.first()
        else -> null
    }
}

// ---------------------------------------------------------------- Buttons on the detail page

/** The main button of the Seerr detail page. */
enum class SeerrHauptAktion {
    /** "Request" (enabled). */
    ANFRAGEN,

    /** "Request", but the user may not request this type. */
    ANFRAGEN_GESPERRT,

    /** "Requested" without action (movie). */
    AUSSTEHEND,

    /** "Requested"; tapping opens the season choice to change the request (series, as on the TV). */
    AUSSTEHEND_AENDERN,

    /** "Open in library". */
    OEFFNEN,

    /** Blocklisted: nothing to do. */
    GESPERRT,

    /** Deleted from the library; Wholphin offers no action here either. */
    GELOESCHT,
}

data class SeerrKnoepfe(
    val haupt: SeerrHauptAktion,
    /** Extra "Request" button next to "Open" (partially available series). */
    val zusaetzlichAnfragen: Boolean,
    val abbrechen: Boolean,
)

/** The buttons of the detail page, as in Wholphin's ExpandableDiscoverButtons. */
fun seerrKnoepfe(
    verfuegbarkeit: SeerrAvailability,
    istSerie: Boolean,
    darfAnfragen: Boolean,
    darfAbbrechen: Boolean,
): SeerrKnoepfe {
    val haupt =
        when (verfuegbarkeit) {
            SeerrAvailability.UNKNOWN -> if (darfAnfragen) SeerrHauptAktion.ANFRAGEN else SeerrHauptAktion.ANFRAGEN_GESPERRT
            SeerrAvailability.PENDING, SeerrAvailability.PROCESSING ->
                if (istSerie && darfAnfragen) SeerrHauptAktion.AUSSTEHEND_AENDERN else SeerrHauptAktion.AUSSTEHEND
            SeerrAvailability.PARTIALLY_AVAILABLE, SeerrAvailability.AVAILABLE -> SeerrHauptAktion.OEFFNEN
            SeerrAvailability.BLOCKLISTED -> SeerrHauptAktion.GESPERRT
            SeerrAvailability.DELETED -> SeerrHauptAktion.GELOESCHT
        }
    return SeerrKnoepfe(
        haupt = haupt,
        zusaetzlichAnfragen = verfuegbarkeit == SeerrAvailability.PARTIALLY_AVAILABLE && darfAnfragen,
        abbrechen = darfAbbrechen,
    )
}

// ---------------------------------------------------------------- Request sheet

/** Whether the request starts as a 4K request: only when normal requests are not allowed (Wholphin). */
fun startMit4k(darfNormal: Boolean): Boolean = !darfNormal

/** Season numbers the user can switch on or off. */
fun waehlbareStaffeln(staffeln: List<RequestSeason>): Set<Int> =
    staffeln.filter { it.editable }.mapNotNull { it.season.seasonNumber }.toSet()

/** Seasons shown switched on but locked: already requested, approved or (partially) available. */
fun vorhandeneStaffeln(staffeln: List<RequestSeason>): Set<Int> =
    staffeln
        .filter {
            !it.editable && (
                it.status == RequestStatus.PENDING ||
                    it.status == RequestStatus.APPROVED ||
                    it.status == RequestStatus.COMPLETED ||
                    it.availability == SeerrAvailability.PARTIALLY_AVAILABLE ||
                    it.availability == SeerrAvailability.AVAILABLE
            )
        }.mapNotNull { it.season.seasonNumber }
        .toSet()

/**
 * Seasons selected when the sheet opens: those of the user's own pending request, so that "Submit"
 * keeps them when the request is changed. Wholphin also preselects pending seasons of other users,
 * which would put them into a new request of this user.
 */
fun anfangsAuswahl(staffeln: List<RequestSeason>): Set<Int> =
    staffeln
        .filter { it.editable && it.status == RequestStatus.PENDING }
        .mapNotNull { it.season.seasonNumber }
        .toSet()

/** "Select all": all selectable seasons on, or off again if they all are on already. */
fun alleUmschalten(
    auswahl: Set<Int>,
    waehlbar: Set<Int>,
): Set<Int> = if (auswahl.containsAll(waehlbar)) auswahl - waehlbar else auswahl + waehlbar

/** Switches one season, only if it is selectable. */
fun staffelUmschalten(
    auswahl: Set<Int>,
    nummer: Int,
    waehlbar: Set<Int>,
): Set<Int> =
    when {
        nummer !in waehlbar -> auswahl
        nummer in auswahl -> auswahl - nummer
        else -> auswahl + nummer
    }

/**
 * What a request sends besides media and seasons. All null = Seerr decides (its default server,
 * profile and folder, including its own rules, e.g. an anime profile and folder for anime). The
 * request sheet starts with "Server default" for profile and folder, so overrides go out only when
 * the user picks one explicitly (decision 2026-12-06, review of step 2.8).
 */
data class SeerrUeberschreibung(
    val serverId: Int?,
    val profilId: Int?,
    val ordner: String?,
)

fun seerrUeberschreibung(
    daten: SeerrRequestData,
    is4k: Boolean,
    profil: SeerrProfile?,
    ordner: SeerrRootFolder?,
): SeerrUeberschreibung =
    SeerrUeberschreibung(
        serverId = anfrageServerId(daten, is4k, profil?.id, ordner?.path),
        profilId = profil?.id,
        ordner = ordner?.path,
    )

/** Radarr/Sonarr server for the request; null lets Seerr choose (no profile or folder chosen). */
fun anfrageServerId(
    daten: SeerrRequestData,
    is4k: Boolean,
    profilId: Int?,
    ordner: String?,
): Int? =
    when {
        profilId == null && ordner == null -> null
        is4k -> daten.server4kId
        else -> daten.serverId
    }

// ---------------------------------------------------------------- My requests

/** What a line on the "Requests" page shows as status. */
enum class AnfrageAnzeige {
    WARTET,
    GENEHMIGT,
    IN_ARBEIT,
    TEILWEISE,
    VERFUEGBAR,
    ABGELEHNT,
    FEHLGESCHLAGEN,
}

/** Status of a request: the request's own state, once approved the state of the media. */
fun anfrageAnzeige(anfrage: MediaRequest): AnfrageAnzeige =
    when (RequestStatus.from(anfrage.status)) {
        RequestStatus.PENDING -> {
            AnfrageAnzeige.WARTET
        }

        RequestStatus.DECLINED -> {
            AnfrageAnzeige.ABGELEHNT
        }

        RequestStatus.FAILURE -> {
            AnfrageAnzeige.FEHLGESCHLAGEN
        }

        RequestStatus.APPROVED, RequestStatus.COMPLETED, RequestStatus.UNKNOWN -> {
            when (SeerrAvailability.from(anfrage.media?.status)) {
                SeerrAvailability.AVAILABLE -> AnfrageAnzeige.VERFUEGBAR
                SeerrAvailability.PARTIALLY_AVAILABLE -> AnfrageAnzeige.TEILWEISE
                SeerrAvailability.PROCESSING -> AnfrageAnzeige.IN_ARBEIT
                else -> if (RequestStatus.from(anfrage.status) == RequestStatus.COMPLETED) AnfrageAnzeige.VERFUEGBAR else AnfrageAnzeige.GENEHMIGT
            }
        }
    }

/** Appends the next page; entries already shown (pages shifted by a new request) are left out. */
fun <T> seiteAnhaengen(
    bisher: List<T>,
    neu: List<T>,
    id: (T) -> Any?,
): List<T> = (bisher + neu).distinctBy(id)

/** Whether the user may see the requests of all users (otherwise Seerr only returns their own). */
fun darfAlleAnfragenSehen(nutzer: SeerrUserConfig?): Boolean =
    nutzer.hasPermission(SeerrPermission.REQUEST_VIEW) || nutzer.hasPermission(SeerrPermission.MANAGE_REQUESTS)

// ---------------------------------------------------------------- Setup

/** Why adding a Seerr server failed. */
enum class SeerrVerbindungsFehler {
    UNGUELTIGE_ADRESSE,
    ANMELDUNG,
    NICHT_ERREICHBAR,
}

/**
 * Overall error after trying all URL variants ([createUrls]): wrong credentials win over "not
 * reachable", because then at least one address answered.
 */
fun verbindungsFehler(fehler: Collection<Throwable>): SeerrVerbindungsFehler =
    if (fehler.any { it is ClientException && (it.statusCode == 401 || it.statusCode == 403) }) {
        SeerrVerbindungsFehler.ANMELDUNG
    } else {
        SeerrVerbindungsFehler.NICHT_ERREICHBAR
    }

// ---------------------------------------------------------------- Search

/** Result groups of the search in this order, with their title. */
val suchGruppen: List<BaseItemKind> =
    listOf(
        BaseItemKind.MOVIE,
        BaseItemKind.SERIES,
        BaseItemKind.EPISODE,
        BaseItemKind.PERSON,
        BaseItemKind.BOX_SET,
        BaseItemKind.PLAYLIST,
        BaseItemKind.VIDEO,
        BaseItemKind.MUSIC_VIDEO,
    )

/**
 * Groups to search. [vorhanden] = item types of the user's libraries, null while the libraries are
 * not known (then nothing is searched, so the page cannot say "nothing found" too early). People
 * belong to no library and are always searched (as on the TV).
 */
fun suchArten(vorhanden: Set<BaseItemKind>?): List<BaseItemKind> {
    if (vorhanden == null) return emptyList()
    return suchGruppen.filter { it == BaseItemKind.PERSON || it in vorhanden }
}

/**
 * Seerr results shown in the search: movies and series only (as on the TV), without those already
 * available, which the library search finds anyway.
 */
fun seerrSuchtreffer(treffer: List<DiscoverItem>): List<DiscoverItem> =
    treffer.filter {
        (it.type == SeerrItemType.MOVIE || it.type == SeerrItemType.TV) && it.availability != SeerrAvailability.AVAILABLE
    }

/** What the search page shows. */
enum class SuchAnzeige {
    AUFFORDERUNG,
    BIBLIOTHEKEN_FEHLER,
    KEINE_GRUPPEN,
    LADEN,
    ERGEBNISSE,
    FEHLER,
    NICHTS_GEFUNDEN,
}

private fun SearchResult?.hatTreffer(): Boolean =
    when (this) {
        is SearchResult.Success -> items.any { it != null }
        is SearchResult.SuccessSeerr -> items.isNotEmpty()
        else -> false
    }

private val SearchResult?.fertig: Boolean
    get() = this is SearchResult.Success || this is SearchResult.SuccessSeerr || this is SearchResult.Error

/**
 * Decides the search page's state. [ergebnisse] = one entry per shown group (the Seerr group
 * included while Seerr is active), null if the group has no answer yet. [wartet] = the typed text
 * has not been sent yet (debounce). Keeps the earlier fixes: no "nothing found" while libraries or
 * groups are still unknown, an error instead of "nothing found" when a group failed.
 */
fun suchAnzeige(
    anfrageLeer: Boolean,
    bibliotheken: DataLoadingState<*>,
    gruppenLeer: Boolean,
    ergebnisse: List<SearchResult?>,
    wartet: Boolean,
): SuchAnzeige {
    val sucht = ergebnisse.any { it == SearchResult.Searching }
    return when {
        anfrageLeer -> {
            SuchAnzeige.AUFFORDERUNG
        }

        gruppenLeer -> {
            when (bibliotheken) {
                is DataLoadingState.Error -> SuchAnzeige.BIBLIOTHEKEN_FEHLER
                is DataLoadingState.Success -> SuchAnzeige.KEINE_GRUPPEN
                else -> SuchAnzeige.LADEN
            }
        }

        ergebnisse.any { it.hatTreffer() } -> {
            SuchAnzeige.ERGEBNISSE
        }

        wartet || (!ergebnisse.all { it.fertig } && !sucht) -> {
            SuchAnzeige.LADEN
        }

        sucht -> {
            SuchAnzeige.ERGEBNISSE
        }

        ergebnisse.any { it is SearchResult.Error } -> {
            SuchAnzeige.FEHLER
        }

        else -> {
            SuchAnzeige.NICHTS_GEFUNDEN
        }
    }
}
