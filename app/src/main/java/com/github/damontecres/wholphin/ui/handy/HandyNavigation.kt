@file:UseSerializers(UUIDSerializer::class)

package com.github.damontecres.wholphin.ui.handy

// chillfin: eigene Datei für die Handy-Oberfläche (Phase 2), nicht aus Wholphin.
// Seiten und Rückstapel innerhalb der angemeldeten App (unterhalb von SetupDestination.AppContent).

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation3.runtime.NavKey
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.model.BaseItem
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.serializer.UUIDSerializer
import java.util.UUID
import kotlin.random.Random

/**
 * Eine Seite der Handy-Oberfläche. Seiten, die mehrfach im Stapel liegen können, tragen eine
 * Zufallsnummer [nr], damit zwei Einträge für denselben Titel nicht denselben Schlüssel haben.
 */
@Serializable
sealed interface HandyZiel : NavKey {
    @Serializable
    data object Start : HandyZiel

    @Serializable
    data object Suche : HandyZiel

    @Serializable
    data object Bibliotheken : HandyZiel

    /** Raster aller Titel einer Bibliothek, Sammlung oder eines Ordners. */
    @Serializable
    data class Raster(
        val id: UUID,
        val name: String,
        val sammlungsTyp: CollectionType?,
        val nr: Long,
    ) : HandyZiel

    @Serializable
    data class Film(
        val id: UUID,
        val nr: Long,
    ) : HandyZiel

    /** Serienseite; mit Staffel und Folge, wenn sie von einer Folge aus geöffnet wird. */
    @Serializable
    data class Serie(
        val id: UUID,
        val staffelId: UUID?,
        val staffelNummer: Int?,
        val folgeId: UUID?,
        val folgeNummer: Int?,
        val nr: Long,
    ) : HandyZiel
}

/** Die Reiter der Leiste unten. Downloads kommt in Schritt 2.7 dazu. */
enum class HandyReiter(
    @param:StringRes val titel: Int,
    val wurzel: HandyZiel,
) {
    START(R.string.handy_tab_home, HandyZiel.Start),
    SUCHE(R.string.handy_tab_search, HandyZiel.Suche),
    BIBLIOTHEK(R.string.handy_tab_library, HandyZiel.Bibliotheken),
}

private fun neueNr() = Random.nextLong()

/** The same page without its random number [HandyZiel.Raster.nr] etc., for comparing destinations. */
private fun NavKey.ohneNr(): NavKey =
    when (this) {
        is HandyZiel.Raster -> copy(nr = 0)
        is HandyZiel.Film -> copy(nr = 0)
        is HandyZiel.Serie -> copy(nr = 0)
        else -> this
    }

/**
 * Bewegt sich durch die Handy-Seiten. Ein einziger Stapel für alle Reiter: Zurück geht immer
 * zur vorigen Seite, auf der Startseite (Stapel mit einem Eintrag) verlässt Zurück die App.
 */
class HandyNavigator(
    private val stapel: MutableList<NavKey>,
    private val context: Context,
) {
    /** Der Reiter, zu dem die oberste Seite gehört. */
    val aktuellerReiter: HandyReiter
        get() {
            val wurzel = stapel.lastOrNull { ziel -> HandyReiter.entries.any { it.wurzel == ziel } }
            return HandyReiter.entries.firstOrNull { it.wurzel == wurzel } ?: HandyReiter.START
        }

    /** Pushes [ziel], unless the same page is already on top (e.g. after a fast double tap). */
    private fun hinzufuegen(ziel: HandyZiel) {
        if (stapel.lastOrNull()?.ohneNr() == ziel.ohneNr()) return
        stapel.add(ziel)
    }

    fun zurueck() {
        if (stapel.size > 1) stapel.removeAt(stapel.lastIndex)
    }

    /**
     * Reiter wählen: Liegt seine Wurzel schon im Stapel, geht es dorthin zurück, sonst kommt sie
     * oben drauf. Die Startseite bleibt immer ganz unten.
     */
    fun reiterWaehlen(reiter: HandyReiter) {
        val index = stapel.lastIndexOf(reiter.wurzel)
        if (index >= 0) {
            while (stapel.size > index + 1) stapel.removeAt(stapel.lastIndex)
        } else {
            stapel.add(reiter.wurzel)
        }
    }

    fun rasterOeffnen(
        id: UUID,
        name: String,
        sammlungsTyp: CollectionType?,
    ) {
        hinzufuegen(HandyZiel.Raster(id, name, sammlungsTyp, neueNr()))
    }

    /**
     * Öffnet die passende Seite für einen Titel. Folgen und Staffeln öffnen ihre Serie mit der
     * richtigen Staffel. [sammlungsTyp] ist die Art der Bibliothek, aus der ein Ordner kommt.
     */
    fun oeffnen(
        item: BaseItem,
        sammlungsTyp: CollectionType? = null,
    ) {
        val d = item.data
        val ziel: HandyZiel? =
            when (item.type) {
                BaseItemKind.MOVIE,
                BaseItemKind.VIDEO,
                BaseItemKind.MUSIC_VIDEO,
                -> {
                    HandyZiel.Film(item.id, neueNr())
                }

                BaseItemKind.SERIES -> {
                    HandyZiel.Serie(item.id, null, null, null, null, neueNr())
                }

                BaseItemKind.EPISODE -> {
                    val serie = d.seriesId
                    val staffel = d.seasonId
                    if (serie != null && staffel != null) {
                        HandyZiel.Serie(serie, staffel, d.parentIndexNumber, item.id, d.indexNumber, neueNr())
                    } else {
                        // Folge ohne Serie (selten): wie einen Film zeigen
                        HandyZiel.Film(item.id, neueNr())
                    }
                }

                BaseItemKind.SEASON -> {
                    d.seriesId?.let { serie ->
                        HandyZiel.Serie(serie, item.id, d.indexNumber, null, null, neueNr())
                    }
                }

                BaseItemKind.BOX_SET,
                BaseItemKind.FOLDER,
                BaseItemKind.COLLECTION_FOLDER,
                BaseItemKind.USER_VIEW,
                -> {
                    HandyZiel.Raster(
                        item.id,
                        item.name ?: "",
                        d.collectionType ?: sammlungsTyp,
                        neueNr(),
                    )
                }

                else -> {
                    null
                }
            }
        if (ziel != null) {
            hinzufuegen(ziel)
        } else {
            Toast
                .makeText(context, context.getString(R.string.handy_cannot_open), Toast.LENGTH_SHORT)
                .show()
        }
    }

    /**
     * Die eine Stelle, über die alle Abspielen-Knöpfe laufen. Schritt 2.4 ersetzt nur diese
     * Funktion durch den Player.
     */
    fun abspielen(item: BaseItem) {
        val titel =
            if (item.type == BaseItemKind.EPISODE) item.name ?: item.title else item.title ?: item.name
        Toast
            .makeText(
                context,
                context.getString(R.string.handy_play_coming, titel ?: context.getString(R.string.handy_title_fallback)),
                Toast.LENGTH_SHORT,
            ).show()
    }
}

val LocalHandyNavigator =
    staticCompositionLocalOf<HandyNavigator> { error("HandyNavigator missing") }

@Composable
fun handyNavigator(): HandyNavigator = LocalHandyNavigator.current
