package com.github.damontecres.wholphin.ui.handy

// chillfin: own file for the phone UI, not from Wholphin.
// Automatic audio and subtitle choice for downloaded files. Streaming chooses tracks with the
// shared TrackPolicy against the server's stream list; offline the same rules run against the
// streams of the stored version, which the download remembers (OfflineSpurInfo). Media3 track
// groups are mapped back to Jellyfin stream indices: sidecar subtitles by their configuration id,
// tracks inside the file by their order per type (with a language check). Without Android, so it
// can be unit-tested.

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import app.chilifin.player.MediaVersions
import app.chilifin.player.TrackFacts
import app.chilifin.player.TrackPolicy
import app.chilifin.player.TrackWishes
import com.github.damontecres.wholphin.data.ChosenStreams
import com.github.damontecres.wholphin.services.StreamChoiceReason
import kotlinx.serialization.Serializable
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import java.util.UUID

/** One audio or subtitle stream of the downloaded version, as the server described it. No paths or URLs. */
@Serializable
data class OfflineStream(
    /** Jellyfin's stream index in the downloaded version. */
    val index: Int,
    val sprache: String? = null,
    /** The stream's own title, else the server's display title (as TrackPolicyAdapter.facts). */
    val titel: String? = null,
    val standard: Boolean = false,
    val erzwungen: Boolean = false,
    /** A separate file on the server (external subtitle). */
    val extern: Boolean = false,
    val hoergeschaedigt: Boolean = false,
    val kanaele: Int? = null,
)

/**
 * The track facts of the stored version, taken when the download started. Older downloads
 * have none; the player then uses what Media3 reads from the file.
 */
@Serializable
data class OfflineSpurInfo(
    /** Audio streams inside the stored file, by index. "Smaller" keeps only the converted one. */
    val ton: List<OfflineStream> = emptyList(),
    /** All subtitle streams of the version, embedded and external, by index. */
    val untertitel: List<OfflineStream> = emptyList(),
    /** The server's audio choice for this user (DefaultAudioStreamIndex); 0 is a valid index. */
    val standardTon: Int? = null,
    /** The server's subtitle choice for this user; -1 = explicitly off, null = not reported. */
    val standardUntertitel: Int? = null,
    /** Language of the server's audio choice, for the profile's Smart decision. */
    val standardTonSprache: String? = null,
)

/** One Media3 track group, reduced to what the choice needs. [gruppe] is its index in Tracks.groups. */
data class OfflineGruppe(
    val gruppe: Int,
    /** true = audio, false = text. */
    val ton: Boolean,
    /** Format id; for sidecar subtitles the SubtitleConfiguration id (= [OfflineUntertitel.datei]). */
    val id: String? = null,
    val sprache: String? = null,
    val label: String? = null,
    val standard: Boolean = false,
    val erzwungen: Boolean = false,
    val kanaele: Int? = null,
    /** At least one track of the group can be played on this device. */
    val unterstuetzt: Boolean = true,
)

/** The automatic choice as Media3 group indices; [untertitelGruppe] null = subtitles off. */
data class OfflineWahl(
    val tonGruppe: Int?,
    val untertitelGruppe: Int?,
    /** TrackPick.reason of the audio choice, for the log. */
    val tonGrund: String,
)

/** Only explicit choices travel from the detail page to this file. No stream URLs or server paths. */
@Serializable
data class OfflineStartTracks(
    val audio: OfflineStream? = null,
    val subtitle: OfflineStream? = null,
    val subtitlesOff: Boolean = false,
    val forcedOnly: Boolean = false,
)

object OfflineSpurWahl {
    private val StreamChoiceReason.explicit: Boolean
        get() = this is StreamChoiceReason.Item || this is StreamChoiceReason.Season || this is StreamChoiceReason.Series

    fun startTracks(choice: ChosenStreams): OfflineStartTracks? {
        val audio = choice.audioStream.takeIf { it.reason.explicit }?.stream?.let(::stream)
        val subtitle = choice.subtitleStream.takeIf { it.reason.explicit }
        if (audio == null && subtitle == null && !choice.subtitlesDisabled) return null
        return OfflineStartTracks(
            audio = audio,
            subtitle = subtitle?.stream?.let(::stream),
            subtitlesOff = choice.subtitlesDisabled || (subtitle != null && subtitle.stream == null),
        )
    }

    // A server refresh can renumber the tracks after the file was saved. Use an exact
    // match first so two tracks of the same language stay distinguishable.
    private fun OfflineStream.match(candidates: List<TrackFacts>, text: Boolean): Int? {
        val current = candidates.firstOrNull { it.index == index }
        if (current != null &&
            (!text || current.isForced == erzwungen) &&
            (current.language == sprache || TrackPolicy.sameLanguage(current.language, sprache)) &&
            current.title == titel
        ) return index
        return TrackPolicy.follow(candidates, sprache, titel, if (text) erzwungen else null)
    }

    /** A converted copy may contain just one audio track or be missing the selected sidecar. */
    fun supports(d: HandyDownload, tracks: OfflineStartTracks?): Boolean {
        if (tracks == null) return true
        val info = d.spurInfo ?: return true // Older files can only be checked after opening.
        if (tracks.audio != null && tracks.audio.match(info.ton.map(::facts), false) == null) return false
        val subtitle = tracks.subtitle ?: return true
        val saved = d.untertitel.mapNotNull(::index)
        val available = info.untertitel.filter { (!it.extern && d.art == DownloadArt.ORIGINAL) || it.index in saved }
        return subtitle.match(available.map(::facts), true) != null
    }

    internal fun follow(
        tracks: List<OfflineStream>,
        language: String?,
        title: String?,
        forced: Boolean?,
    ): OfflineStream? {
        val pick = TrackPolicy.follow(tracks.map(::facts), language, title, forced)
        return tracks.firstOrNull { it.index == pick }
    }

    /** Indices that cannot be Jellyfin stream indices, for groups without a stored stream. */
    private const val OHNE_INDEX = 1_000_000

    private val sidecarName = Regex("""^untertitel-(\d+)\.[a-z0-9]+$""")

    /**
     * What to remember for [quelle] stored as [art]. "Smaller" converts exactly one audio track:
     * [tonSpur] if valid, else the server's default, else the first one (as the server does).
     */
    fun info(
        quelle: MediaSourceInfo,
        art: DownloadArt,
        tonSpur: Int?,
    ): OfflineSpurInfo {
        val streams = quelle.mediaStreams.orEmpty().sortedBy { it.index }
        val audio = streams.filter { it.type == MediaStreamType.AUDIO && !it.isExternal }
        val ton =
            when (art) {
                DownloadArt.ORIGINAL -> {
                    audio
                }

                DownloadArt.KLEINER -> {
                    val index = gueltigeTonSpur(quelle, tonSpur) ?: gueltigeTonSpur(quelle, quelle.defaultAudioStreamIndex)
                    listOfNotNull(audio.firstOrNull { it.index == index } ?: audio.firstOrNull())
                }
            }
        return OfflineSpurInfo(
            ton = ton.map(::stream),
            untertitel = streams.filter { it.type == MediaStreamType.SUBTITLE }.map(::stream),
            standardTon = quelle.defaultAudioStreamIndex,
            standardUntertitel = quelle.defaultSubtitleStreamIndex,
            standardTonSprache = streams.firstOrNull { it.type == MediaStreamType.AUDIO && it.index == quelle.defaultAudioStreamIndex }?.language,
        )
    }

    private fun stream(s: MediaStream) =
        OfflineStream(
            index = s.index,
            sprache = s.language,
            titel = s.title ?: s.displayTitle,
            standard = s.isDefault,
            erzwungen = s.isForced,
            extern = s.isExternal,
            hoergeschaedigt = s.isHearingImpaired,
            kanaele = s.channels,
        )

    /**
     * Recover stream facts for an older original from an already loaded detail page.
     * Older builds could fetch the main file for a different selected cut. Require
     * an unambiguous length and matching source, including the saved sidecar indices.
     * A conversion cannot be identified this way and keeps its decoder fallback.
     */
    internal fun originalInfo(
        file: HandyDownload,
        item: BaseItemDto,
        serverId: UUID,
        userId: UUID,
    ): OfflineSpurInfo? {
        if (file.spurInfo != null || file.art != DownloadArt.ORIGINAL || file.zustand != DownloadZustand.FERTIG ||
            file.itemId != item.id || file.serverId != serverId || file.userId != userId || file.geladenBytes <= 0
        ) return null
        val sources = item.mediaSources.orEmpty()
        val source = sources.singleOrNull { it.size == file.geladenBytes } ?: return null
        val id = file.mediaSourceId?.takeIf { it.isNotBlank() }
            ?: item.id.toString().takeIf { sources.size == 1 } ?: return null
        if (!MediaVersions.same(source.id, id)) return null
        val fresh = info(source, DownloadArt.ORIGINAL, null)
        if (fresh.ton.isEmpty()) return null
        for (stored in file.untertitel) {
            val text = fresh.untertitel.firstOrNull { it.index == index(stored) && it.extern } ?: return null
            if (text.erzwungen != stored.erzwungen ||
                (text.sprache != stored.sprache && !TrackPolicy.sameLanguage(text.sprache, stored.sprache))
            ) return null
        }
        return fresh
    }

    /** Jellyfin index of a stored sidecar subtitle; older downloads only have it in the file name. */
    fun index(u: OfflineUntertitel): Int? = u.index ?: sidecarName.matchEntire(u.datei)?.groupValues?.get(1)?.toIntOrNull()

    private fun istSidecar(
        g: OfflineGruppe,
        datei: String,
    ): Boolean = !g.ton && g.id != null && (g.id == datei || g.id.endsWith(":$datei"))

    /**
     * true once Media3 lists all tracks the choice depends on: every sidecar in [sidecars] (the
     * configurations handed to the MediaItem) and, if the file has audio, an audio group.
     */
    fun vollstaendig(
        gruppen: List<OfflineGruppe>,
        d: HandyDownload,
        sidecars: Collection<String>,
    ): Boolean {
        if (gruppen.isEmpty()) return false
        if (sidecars.any { datei -> gruppen.none { istSidecar(it, datei) } }) return false
        val tonErwartet = d.spurInfo?.ton?.isNotEmpty() ?: false
        return !tonErwartet || gruppen.any { it.ton }
    }

    /** The automatic choice for [gruppen] of [d] with the account [wishes]. */
    fun waehlen(
        gruppen: List<OfflineGruppe>,
        d: HandyDownload,
        wishes: TrackWishes,
        start: OfflineStartTracks? = null,
    ): OfflineWahl {
        val info = d.spurInfo
        val facts = HashMap<Int, TrackFacts>() // group -> facts

        // Sidecar subtitles: by configuration id, facts from the stored stream if known.
        val sidecarGruppen = HashSet<Int>()
        for (u in d.untertitel) {
            val g = gruppen.firstOrNull { istSidecar(it, u.datei) } ?: continue
            sidecarGruppen += g.gruppe
            val index = index(u)
            val gespeichert = index?.let { i -> info?.untertitel?.firstOrNull { it.index == i } }
            facts[g.gruppe] =
                gespeichert?.let(::facts) ?: TrackFacts(
                    index = index ?: (OHNE_INDEX + g.gruppe),
                    language = u.sprache,
                    title = u.titel,
                    isDefault = u.standard,
                    isForced = u.erzwungen,
                    // Older originals only stored external subtitles as own files.
                    isExternal = u.extern ?: (d.art == DownloadArt.ORIGINAL),
                )
        }

        // Tracks inside the file: by order per type.
        val tonGruppen = gruppen.filter { it.ton }
        val textGruppen = gruppen.filter { !it.ton && it.gruppe !in sidecarGruppen }
        val eingebettet = info?.untertitel.orEmpty().filter { !it.extern }
        // A converted file carries no subtitles; text groups there are e.g. closed captions.
        val textListe = if (d.art == DownloadArt.KLEINER) emptyList() else eingebettet
        for ((liste, gespeichert) in listOf(tonGruppen to info?.ton, textGruppen to textListe)) {
            val zugeordnet = if (gespeichert != null) zuordnen(liste, gespeichert) else emptyMap()
            for (g in liste) {
                val s = zugeordnet[g.gruppe]
                when {
                    s != null -> facts[g.gruppe] = facts(s)
                    // Audio stays choosable; an unknown text group (captions) is not a server stream.
                    info == null || g.ton -> facts[g.gruppe] = media3Facts(g)
                }
            }
        }

        val spielbar = gruppen.filter { it.unterstuetzt && it.gruppe in facts }
        val ton = spielbar.filter { it.ton }
        val text = spielbar.filter { !it.ton }
        val tonFacts = ton.map { facts.getValue(it.gruppe) }
        val pick = TrackPolicy.audio(tonFacts, wishes, serverIndex = info?.standardTon)
        val audio = start?.audio?.match(tonFacts, false)
        val tonGruppe = ton.firstOrNull { facts.getValue(it.gruppe).index == (audio ?: pick.index) }
        val audioLanguage = tonGruppe?.let { facts.getValue(it.gruppe).language }
        val textFacts = text.map { facts.getValue(it.gruppe) }
        val utIndex =
            when {
                start?.subtitlesOff == true -> null
                start?.forcedOnly == true -> TrackPolicy.forced(
                    textFacts,
                    wishes.subtitle.takeUnless { it.isBlank() || it == "any" } ?: wishes.profileSubtitle,
                    audioLanguage,
                    anyWithoutLanguage = false,
                )
                start?.subtitle != null -> start.subtitle.match(textFacts, true)
                else -> TrackPolicy.subtitle(
                    textFacts,
                    wishes,
                    audioLanguage = audioLanguage,
                    serverIndex = info?.standardUntertitel,
                    // Zero is a valid stream number, minus one an explicit "off" (as streaming).
                    serverKnown = info?.standardUntertitel != null,
                    serverAudioLanguage = info?.standardTonSprache,
                )
            }
        val utGruppe = utIndex?.let { i -> text.firstOrNull { facts.getValue(it.gruppe).index == i } }
        return OfflineWahl(tonGruppe?.gruppe, utGruppe?.gruppe, if (audio != null) "manual" else pick.reason)
    }

    /**
     * Maps groups to stored streams in file order. A group takes the next stored stream with a
     * compatible language, preferring one with the same title (Media3's label is the track name
     * in the file); streams Media3 does not list (unsupported codecs) are skipped.
     */
    internal fun zuordnen(
        gruppen: List<OfflineGruppe>,
        gespeichert: List<OfflineStream>,
    ): Map<Int, OfflineStream> {
        val ergebnis = HashMap<Int, OfflineStream>()
        var naechster = 0
        for (g in gruppen) {
            val passend =
                (naechster until gespeichert.size).filter { j ->
                    val s = gespeichert[j].sprache
                    TrackPolicy.isUnknownLanguage(g.sprache) || TrackPolicy.isUnknownLanguage(s) || TrackPolicy.sameLanguage(g.sprache, s)
                }
            val label = g.label?.trim()?.takeIf { it.isNotEmpty() }
            val treffer =
                passend.firstOrNull { j -> label != null && gespeichert[j].titel?.trim().equals(label, ignoreCase = true) }
                    ?: passend.firstOrNull()
                    ?: continue
            ergebnis[g.gruppe] = gespeichert[treffer]
            naechster = treffer + 1
        }
        return ergebnis
    }

    private fun facts(s: OfflineStream) =
        TrackFacts(
            index = s.index,
            language = s.sprache,
            title = s.titel,
            isDefault = s.standard,
            isForced = s.erzwungen,
            isExternal = s.extern,
            isOriginal = null,
            isHearingImpaired = s.hoergeschaedigt,
            channels = s.kanaele,
        )

    private fun media3Facts(g: OfflineGruppe) =
        TrackFacts(
            index = OHNE_INDEX + g.gruppe,
            language = g.sprache,
            title = g.label,
            isDefault = g.standard,
            isForced = g.erzwungen,
            channels = g.kanaele,
        )
}

/** Audio and text groups of [tracks] for [OfflineSpurWahl]; other types are left out. */
@OptIn(UnstableApi::class)
internal fun offlineGruppen(tracks: Tracks): List<OfflineGruppe> =
    tracks.groups.mapIndexedNotNull { index, gruppe ->
        if (gruppe.length == 0) return@mapIndexedNotNull null
        val ton =
            when (gruppe.type) {
                C.TRACK_TYPE_AUDIO -> true
                C.TRACK_TYPE_TEXT -> false
                else -> return@mapIndexedNotNull null
            }
        val format = gruppe.getTrackFormat(0)
        OfflineGruppe(
            gruppe = index,
            ton = ton,
            id = format.id,
            sprache = format.language,
            label = format.label,
            standard = format.selectionFlags and C.SELECTION_FLAG_DEFAULT != 0,
            erzwungen = format.selectionFlags and C.SELECTION_FLAG_FORCED != 0,
            kanaele = format.channelCount.takeIf { it != Format.NO_VALUE },
            unterstuetzt = gruppe.isSupported,
        )
    }
