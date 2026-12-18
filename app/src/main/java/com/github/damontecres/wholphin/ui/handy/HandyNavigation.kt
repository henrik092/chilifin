@file:UseSerializers(UUIDSerializer::class)

package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (phase 2), not from Wholphin.
// Pages and back stack inside the signed-in app (below SetupDestination.AppContent).

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation3.runtime.NavKey
import app.chilifin.player.MediaVersions
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ChosenStreams
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.GetItemsFilter
import com.github.damontecres.wholphin.preferences.PlayerBackend
import com.github.damontecres.wholphin.ui.data.SortAndDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.serializer.UUIDSerializer
import java.util.UUID
import kotlin.random.Random

/**
 * Use the same timeline while dragging and after release. Navigation 3's predictive
 * default removes a still-opaque page at 70% scale. Reveal the previous page early,
 * then fade the outgoing one as it shrinks to the center. NavDisplay owns cancellation.
 */
internal fun handyZurueckUebergang(): ContentTransform =
    ContentTransform(
        targetContentEnter = fadeIn(tween(160)),
        initialContentExit =
            scaleOut(
                animationSpec = tween(320, easing = CubicBezierEasing(0.4f, 0.05f, 0.6f, 1f)),
                targetScale = 0f,
            ) + fadeOut(tween(durationMillis = 160, delayMillis = 160)),
    )

/**
 * A page of the phone UI. Pages that can be on the stack more than once carry a random
 * number [nr], so that two entries for the same item do not share the same key.
 */
@Serializable
sealed interface HandyZiel : NavKey {
    /**
     * A page that lives in its own file and draws itself (feature-parity work, see
     * docs/plan.md). New pages implement this instead of adding a branch to `Seite` in HandyApp.
     * Subtypes must be in this package (sealed hierarchy).
     */
    sealed interface EigeneSeite : HandyZiel {
        /** The page without its random number, for comparing destinations (double taps). */
        fun ohneNr(): HandyZiel = this

        @Composable
        fun Inhalt()
    }

    /** A full-screen player page: no bar. Only PausedVideo may be restored. */
    sealed interface SpielerZiel : HandyZiel

    @Serializable
    data object Start : HandyZiel

    @Serializable
    data object Suche : HandyZiel

    @Serializable
    data object Bibliotheken : HandyZiel

    /** Grid of all items of a library, collection or folder. */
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

    /** Series page; with season and episode when it is opened from an episode. */
    @Serializable
    data class Serie(
        val id: UUID,
        val staffelId: UUID?,
        val staffelNummer: Int?,
        val folgeId: UUID?,
        val folgeNummer: Int?,
        val nr: Long,
    ) : HandyZiel

    /**
     * Player for a movie or an episode, starting at [positionMs] (0 = from the start).
     * [fortsetzen]: the position is the item's resume position as the page knew it; the player
     * asks the server for the current one right before it starts (the page may be older than the
     * last stop report). [zufall]: shuffle, from a remote "Play" command.
     */
    @Serializable
    data class Abspielen(
        val id: UUID,
        val positionMs: Long,
        val nr: Long,
        val fortsetzen: Boolean = false,
        val zufall: Boolean = false,
        /** "Play with": force a server transcode. */
        val transkodieren: Boolean = false,
        /** "Play with": this player instead of the one from the settings; null = setting. */
        val backend: PlayerBackend? = null,
        val exact: Boolean = false,
        val queueIds: List<UUID> = emptyList(),
        val queueIndex: Int = 0,
    ) : SpielerZiel

    /** Settings of the phone (quality per network). */
    @Serializable
    data object Einstellungen : HandyZiel

    /** Downloads tab (step 2.7). */
    @Serializable
    data object Downloads : HandyZiel

    /**
     * Offline player for a downloaded item. [serverPositionMs] and [serverAm] are the server's
     * resume position and last playback (epoch ms) when the item was opened online; the newer of
     * server and local position wins.
     */
    @Serializable
    data class OfflineAbspielen(
        val id: UUID,
        val serverPositionMs: Long?,
        val serverAm: Long?,
        val nr: Long,
        val resumeMs: Long? = null,
        val fileIdentity: String? = null,
        val startTracks: OfflineStartTracks? = null,
    ) : SpielerZiel

    /**
     * Plays the children of [id] (series, season, playlist, collection, library) as a queue,
     * starting at [startIndex]; [zufall] = shuffled. [filter] and [sortierung]: the grid's active
     * filter and sort, as the TV passes them (used for collections, libraries and playlists).
     * Drawn by `HandySpielerListe`.
     */
    @Serializable
    data class AbspielenListe(
        val id: UUID,
        val startIndex: Int?,
        val zufall: Boolean,
        val nr: Long,
        val filter: GetItemsFilter = GetItemsFilter(),
        val sortierung: SortAndDirection? = null,
    ) : SpielerZiel
}

/** The tabs of the bottom bar. */
enum class HandyReiter(
    @param:StringRes val titel: Int,
    val wurzel: HandyZiel,
) {
    START(R.string.handy_tab_home, HandyZiel.Start),
    SUCHE(R.string.handy_tab_search, HandyZiel.Suche),
    BIBLIOTHEK(R.string.handy_tab_library, HandyZiel.Bibliotheken),
    ENTDECKEN(R.string.handy_tab_discover, HandyEntdeckenZiel),
    DOWNLOADS(R.string.handy_tab_downloads, HandyZiel.Downloads),
}

fun neueNr() = Random.nextLong()

// Legacy downloads can lack the version ID. They are safe for an unambiguous single file.
internal fun HandyDownload.matchesSource(selectedSource: String?, sourceCount: Int): Boolean =
    when {
        selectedSource.isNullOrBlank() -> sourceCount <= 1
        mediaSourceId.isNullOrBlank() -> sourceCount <= 1
        else -> MediaVersions.same(mediaSourceId, selectedSource)
    }

/** The same page without its random number [HandyZiel.Raster.nr] etc., for comparing destinations. */
private fun NavKey.ohneNr(): NavKey =
    when (this) {
        is HandyZiel.Raster -> copy(nr = 0)
        is HandyZiel.Film -> copy(nr = 0)
        is HandyZiel.Serie -> copy(nr = 0)
        is HandyZiel.Abspielen -> copy(nr = 0)
        is HandyZiel.OfflineAbspielen -> copy(nr = 0)
        is HandyZiel.AbspielenListe -> copy(nr = 0)
        is HandyZiel.EigeneSeite -> ohneNr()
        else -> this
    }

/**
 * Moves through the phone pages. One single stack for all tabs: Back always goes to the
 * previous page; on the home page (stack with one entry) Back leaves the app.
 */
class HandyNavigator(
    private val stapel: MutableList<NavKey>,
    private val context: Context,
    /** Remote control (step 2.6): starts the item on the chosen device; false = play here. */
    private val fernAbspielen: (BaseItem) -> Boolean = { false },
    private val playScope: CoroutineScope? = null,
    private val savedStart: suspend (HandyDownload) -> SavedStart = { SavedStart() },
    /** The current account's complete, playable copy, if any. */
    private val downloaded: (UUID) -> HandyDownload? = { null },
) {
    internal var videoReturn: PhoneVideoReturn? = null
    private var reading: Job? = null

    internal fun cancelPendingPlay() {
        reading?.cancel()
        reading = null
    }

    internal fun parkVideo(
        source: HandyZiel.SpielerZiel,
        target: HandyZiel.SpielerZiel = source,
        title: String? = null,
    ) {
        if (stapel.lastOrNull() != source) return
        val store = videoReturn ?: return
        val paused = PausedVideo(
            store.owner, System.currentTimeMillis(), title,
            target as? HandyZiel.Abspielen, target as? HandyZiel.OfflineAbspielen, target as? HandyZiel.AbspielenListe,
        )
        store.save(paused)
        stapel[stapel.lastIndex] = paused
    }

    internal fun resumeVideo(video: PausedVideo) {
        if (stapel.lastOrNull() != video) return
        if (videoReturn?.read() != video ||
            video.download?.let { it.fileIdentity == null || downloaded(it.id)?.returnIdentity() != it.fileIdentity } == true
        ) {
            zurueck()
            return
        }
        videoReturn?.clear()
        stapel[stapel.lastIndex] = video.target()
    }

    private var onHomeEditorTabSelection: ((HandyReiter) -> Boolean)? = null

    internal fun interceptHomeEditorTabs(intercept: (HandyReiter) -> Boolean): () -> Unit {
        onHomeEditorTabSelection = intercept
        return {
            if (onHomeEditorTabSelection === intercept) onHomeEditorTabSelection = null
        }
    }

    /** The tab the topmost page belongs to. */
    val aktuellerReiter: HandyReiter
        get() {
            val wurzel = stapel.lastOrNull { ziel -> HandyReiter.entries.any { it.wurzel == ziel } }
            return HandyReiter.entries.firstOrNull { it.wurzel == wurzel } ?: HandyReiter.START
        }

    /** Pushes [ziel], unless the same page is already on top (e.g. after a fast double tap). */
    fun hinzufuegen(ziel: HandyZiel) {
        if (stapel.lastOrNull()?.ohneNr() == ziel.ohneNr()) return
        cancelPendingPlay()
        stapel.add(ziel)
    }

    /** true if the topmost page is the series page of [serienId] (the item menu then hides "Go to series/season"). */
    fun serieOben(serienId: UUID): Boolean = (stapel.lastOrNull() as? HandyZiel.Serie)?.id == serienId

    /** true while only the home page is open (the next back would leave the app). */
    val nurStart: Boolean get() = stapel.size == 1

    fun zurueck() {
        cancelPendingPlay()
        if (stapel.lastOrNull() is PausedVideo) videoReturn?.clear()
        if (stapel.size > 1) stapel.removeAt(stapel.lastIndex)
    }

    /**
     * Selects a tab: if its root is already on the stack, goes back to it, otherwise it is
     * pushed on top. The home page always stays at the very bottom.
     */
    fun reiterWaehlen(reiter: HandyReiter) {
        if (stapel.lastOrNull() == HandyStartseiteAnpassenZiel &&
            onHomeEditorTabSelection?.invoke(reiter) == true
        ) {
            return
        }
        selectTab(reiter)
    }

    /** A confirmed exit removes the editor even when the requested tab is new to the stack. */
    internal fun leaveHomeEditor(tab: HandyReiter?) {
        if (stapel.lastOrNull() != HandyStartseiteAnpassenZiel) return
        zurueck()
        if (tab != null) selectTab(tab)
    }

    private fun selectTab(reiter: HandyReiter) {
        cancelPendingPlay()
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
     * Opens the matching page for an item. Episodes and seasons open their series with the
     * right season. [sammlungsTyp] is the type of library a folder comes from.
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
                        // Episode without a series (rare): show it like a movie
                        HandyZiel.Film(item.id, neueNr())
                    }
                }

                BaseItemKind.SEASON -> {
                    d.seriesId?.let { serie ->
                        HandyZiel.Serie(serie, item.id, d.indexNumber, null, null, neueNr())
                    }
                }

                BaseItemKind.BOX_SET -> {
                    HandySammlungZiel(item.id, neueNr())
                }

                BaseItemKind.PLAYLIST -> {
                    HandyPlaylistZiel(item.id, neueNr())
                }

                BaseItemKind.PERSON -> {
                    HandyPersonZiel(item.id, neueNr())
                }

                BaseItemKind.GENRE,
                BaseItemKind.MUSIC_GENRE,
                -> {
                    HandyGefiltertZiel(HandyFilterArt.GENRE, item.id, item.name ?: "", sammlungsTyp, neueNr())
                }

                BaseItemKind.STUDIO -> {
                    HandyGefiltertZiel(HandyFilterArt.STUDIO, item.id, item.name ?: "", sammlungsTyp, neueNr())
                }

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

                BaseItemKind.PHOTO_ALBUM -> {
                    HandyZiel.Raster(
                        item.id,
                        item.name ?: "",
                        d.collectionType ?: sammlungsTyp ?: CollectionType.HOMEVIDEOS,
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
     * The single place all play buttons go through: opens the player, at the item's resume
     * position if it was started. While a device is chosen for remote control, the item starts
     * there instead.
     */
    fun abspielen(
        item: BaseItem,
        choice: ChosenStreams? = null,
    ) {
        cancelPendingPlay()
        if (fernAbspielen(item)) return
        val file = downloaded(item.id)
        val current = choice?.takeIf { it.itemId == item.id }
        if (file != null && current == null && playScope != null) {
            // Home rows do not carry the full stream list. Read the local choice on tap.
            val page = stapel.lastOrNull()
            reading = playScope.launch {
                val saved = savedStart(file)
                ensureActive()
                reading = null
                if (stapel.lastOrNull() != page || downloaded(item.id)?.returnIdentity() != file.returnIdentity()) return@launch
                playHere(item, file, saved)
            }
        } else {
            playHere(item, file, SavedStart(current?.source?.id, current?.let(OfflineSpurWahl::startTracks)))
        }
    }

    private fun playHere(item: BaseItem, file: HandyDownload?, selected: SavedStart) {
        val tracks = selected.tracks
        if (file != null && !selected.missing &&
            file.matchesSource(selected.sourceId, maxOf(item.data.mediaSources.orEmpty().size, item.data.mediaSourceCount ?: 0)) &&
            OfflineSpurWahl.supports(file, tracks)
        ) {
            val serverAm = item.data.userData?.lastPlayedMs()
            hinzufuegen(
                HandyZiel.OfflineAbspielen(
                    item.id, item.resumeMs, serverAm, neueNr(),
                    fileIdentity = file.returnIdentity(),
                    startTracks = tracks,
                ),
            )
        } else {
            hinzufuegen(HandyZiel.Abspielen(item.id, item.resumeMs, neueNr(), fortsetzen = true))
        }
    }

    /**
     * "Play with" from the item menu: always streams on this phone, at [positionMs], optionally
     * with a forced transcode or another player.
     */
    fun abspielenMit(
        item: BaseItem,
        positionMs: Long,
        transkodieren: Boolean = false,
        backend: PlayerBackend? = null,
        exact: Boolean = false,
    ) {
        hinzufuegen(
            HandyZiel.Abspielen(
                item.id,
                positionMs,
                neueNr(),
                transkodieren = transkodieren,
                backend = backend,
                exact = exact,
            ),
        )
    }

    /**
     * Plays a download from the Downloads tab (local position only). A download of another account
     * or one whose file is missing streams instead.
     */
    fun offlineAbspielen(id: UUID) {
        val file = downloaded(id)
        if (file != null) {
            hinzufuegen(HandyZiel.OfflineAbspielen(id, null, null, neueNr(), fileIdentity = file.returnIdentity()))
        } else {
            hinzufuegen(HandyZiel.Abspielen(id, 0L, neueNr()))
        }
    }

    /**
     * Another device asked this phone to play [id] (Jellyfin's remote "Play" command, step
     * 2.6). Always plays here; a player that is already open is replaced.
     */
    fun vonFernAbspielen(
        id: UUID,
        positionMs: Long,
        zufall: Boolean = false,
    ) {
        cancelPendingPlay()
        videoReturn?.clear()
        stapel.removeAll { it is HandyZiel.SpielerZiel }
        stapel.add(HandyZiel.Abspielen(id, positionMs, neueNr(), zufall = zufall))
    }

    /**
     * Plays the children of [id] as a queue (series, season, playlist, collection), optionally
     * shuffled. Not affected by remote control or downloads.
     */
    fun listeAbspielen(
        id: UUID,
        startIndex: Int? = null,
        zufall: Boolean = false,
        filter: GetItemsFilter = GetItemsFilter(),
        sortierung: SortAndDirection? = null,
    ) {
        hinzufuegen(HandyZiel.AbspielenListe(id, startIndex, zufall, neueNr(), filter, sortierung))
    }

    /** Closes the player [ziel] (back button, end of playback, stop from outside). */
    fun spielerSchliessen(ziel: HandyZiel) {
        if (stapel.lastOrNull() == ziel) {
            zurueck()
        } else {
            stapel.remove(ziel)
        }
    }

    /** The page on top, for the feedback document. */
    fun aktuelleSeite(): String? = stapel.lastOrNull()?.toString()

    fun einstellungenOeffnen() {
        hinzufuegen(HandyZiel.Einstellungen)
    }
}

val LocalHandyNavigator =
    staticCompositionLocalOf<HandyNavigator> { error("HandyNavigator missing") }

@Composable
fun handyNavigator(): HandyNavigator = LocalHandyNavigator.current
