package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Pure logic of the Seerr pages (Discover tab, Seerr detail page, requests, search), kept free of
// Android so it can be unit tested. The button rules come from Wholphin's
// ExpandableDiscoverButtons (GPL-2.0).

import com.github.damontecres.wholphin.api.seerr.infrastructure.ClientException
import com.github.damontecres.wholphin.api.seerr.model.MediaRequest
import com.github.damontecres.wholphin.data.model.DiscoverItem
import com.github.damontecres.wholphin.data.model.RequestStatus
import com.github.damontecres.wholphin.data.model.SeerrAvailability
import com.github.damontecres.wholphin.data.model.SeerrItemType
import com.github.damontecres.wholphin.data.model.SeerrPermission
import com.github.damontecres.wholphin.data.model.hasPermission
import com.github.damontecres.wholphin.services.SeerrUserConfig
import com.github.damontecres.wholphin.ui.search.SearchResult
import com.github.damontecres.wholphin.util.DataLoadingState
import org.jellyfin.sdk.model.api.BaseItemKind

// ---------------------------------------------------------------- Status of a Seerr item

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
