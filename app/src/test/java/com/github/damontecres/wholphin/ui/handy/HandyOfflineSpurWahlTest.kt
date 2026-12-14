package com.github.damontecres.wholphin.ui.handy

// chillfin: own test for the phone UI, not from Wholphin.
// The offline track choice with the shared TrackPolicy. The main case is a test movie version
// from server 12.4.0: external German SRT (index 0, unmarked) and English SRT (1) next to the
// file, video (2), English audio (3, the server's audio choice) and German audio (4); the server
// chose audio 3 and subtitle 0 for the account.

import androidx.media3.common.MimeTypes
import app.chilifin.player.TrackWishes
import com.github.damontecres.wholphin.data.ChosenStreams
import com.github.damontecres.wholphin.data.model.ActivationFlag
import com.github.damontecres.wholphin.data.model.ItemPlayback
import com.github.damontecres.wholphin.data.model.SeriesTrackChoice
import com.github.damontecres.wholphin.data.model.SeriesTrackChoiceType
import com.github.damontecres.wholphin.data.model.TrackIndex
import com.github.damontecres.wholphin.services.StreamChoiceReason
import com.github.damontecres.wholphin.services.StreamChoiceResult
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaProtocol
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaSourceType
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamProtocol
import org.jellyfin.sdk.model.api.MediaStreamType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class HandyOfflineSpurWahlTest {
    private fun stream(
        index: Int,
        typ: MediaStreamType,
        sprache: String? = null,
        extern: Boolean = false,
        standard: Boolean = false,
        erzwungen: Boolean = false,
        titel: String? = null,
        codec: String? = null,
    ) = MediaStream(
        index = index,
        type = typ,
        language = sprache,
        codec = codec,
        title = titel,
        isDefault = standard,
        isForced = erzwungen,
        isExternal = extern,
        isInterlaced = false,
        isTextSubtitleStream = typ == MediaStreamType.SUBTITLE,
        supportsExternalStream = extern,
        isHearingImpaired = false,
    )

    private fun quelle(
        streams: List<MediaStream>,
        standardTon: Int?,
        standardUt: Int?,
    ) = MediaSourceInfo(
        protocol = MediaProtocol.FILE,
        id = "extended",
        type = MediaSourceType.DEFAULT,
        container = "mkv",
        defaultAudioStreamIndex = standardTon,
        defaultSubtitleStreamIndex = standardUt,
        isRemote = false,
        readAtNativeFramerate = false,
        ignoreDts = false,
        ignoreIndex = false,
        genPtsInput = false,
        supportsTranscoding = true,
        supportsDirectStream = true,
        supportsDirectPlay = true,
        isInfiniteStream = false,
        requiresOpening = false,
        requiresClosing = false,
        requiresLooping = false,
        supportsProbing = true,
        mediaStreams = streams,
        transcodingSubProtocol = MediaStreamProtocol.HLS,
        hasSegments = false,
    )

    /** The test movie with two versions, version "Extended". */
    private fun extended(
        standardTon: Int? = 3,
        standardUt: Int? = 0,
    ) = quelle(
        listOf(
            stream(0, MediaStreamType.SUBTITLE, "ger", extern = true, codec = "subrip"),
            stream(1, MediaStreamType.SUBTITLE, "eng", extern = true, codec = "subrip"),
            stream(2, MediaStreamType.VIDEO),
            stream(3, MediaStreamType.AUDIO, "eng", standard = true),
            stream(4, MediaStreamType.AUDIO, "ger"),
        ),
        standardTon,
        standardUt,
    )

    private fun sidecar(
        index: Int,
        sprache: String,
        mitIndex: Boolean = true,
        extern: Boolean? = true,
    ) = OfflineUntertitel(
        datei = "untertitel-$index.srt",
        mimeTyp = MimeTypes.APPLICATION_SUBRIP,
        sprache = sprache,
        titel = sprache,
        index = if (mitIndex) index else null,
        extern = if (mitIndex) extern else null,
    )

    private fun download(
        art: DownloadArt = DownloadArt.ORIGINAL,
        untertitel: List<OfflineUntertitel> = listOf(sidecar(0, "ger"), sidecar(1, "eng")),
        info: OfflineSpurInfo? = OfflineSpurWahl.info(extended(), art, null),
    ) = HandyDownload(
        itemId = UUID(0, 1),
        serverId = UUID(0, 2),
        userId = UUID(0, 3),
        art = art,
        typ = BaseItemKind.MOVIE,
        titel = "Movie (Extended)",
        untertitel = untertitel,
        spurInfo = info,
    )

    /** Media3's groups of the original file plus both sidecars, as the player lists them. */
    private val originalGruppen =
        listOf(
            OfflineGruppe(1, ton = true, id = "2", sprache = "en", kanaele = 6, standard = true),
            OfflineGruppe(2, ton = true, id = "3", sprache = "de", kanaele = 6),
            OfflineGruppe(3, ton = false, id = "untertitel-0.srt", sprache = "de", label = "ger"),
            OfflineGruppe(4, ton = false, id = "untertitel-1.srt", sprache = "en", label = "eng"),
        )

    // Account wish "fr" is not in the file; subtitles follow the server profile.
    private val missingFrench = TrackWishes(audio = "fr", subtitle = "", subtitles = "auto")

    @Test
    fun `the saved version plays English with the server's German subtitle`() {
        val wahl = OfflineSpurWahl.waehlen(originalGruppen, download(), missingFrench)
        assertEquals(1, wahl.tonGruppe)
        assertEquals("missing", wahl.tonGrund)
        assertEquals(3, wahl.untertitelGruppe)
    }

    @Test
    fun `the film page can request German audio and no subtitles on the saved copy`() {
        val d = download()
        val media = extended()
        val saved = ItemPlayback(userId = 1, itemId = d.itemId, audioIndex = 4, subtitleIndex = TrackIndex.DISABLED)
        val reason = StreamChoiceReason.Item(saved)
        val choice = ChosenStreams(
            saved, emptyList(), emptyList(), d.itemId, media, null,
            StreamChoiceResult(media.mediaStreams!!.single { it.index == 4 }, reason),
            StreamChoiceResult(null, reason),
            subtitlesDisabled = true,
        )
        val selected = OfflineSpurWahl.startTracks(choice)
        assertTrue(OfflineSpurWahl.supports(d, selected))
        val result = OfflineSpurWahl.waehlen(originalGruppen, d, missingFrench, selected)
        assertEquals(2, result.tonGruppe)
        assertNull(result.untertitelGruppe)
        assertEquals("manual", result.tonGrund)
        // The smaller copy contains English only. Keep the requested audio by streaming.
        assertFalse(OfflineSpurWahl.supports(download(DownloadArt.KLEINER), selected))
        val automatic = choice.copy(
            audioStream = StreamChoiceResult(null, StreamChoiceReason.UserPreferences),
            subtitleStream = StreamChoiceResult(null, StreamChoiceReason.UserPreferences),
            subtitlesDisabled = false,
        )
        assertNull(OfflineSpurWahl.startTracks(automatic))
    }

    @Test
    fun `a different numbering after download follows the chosen language and forced flag`() {
        val start = OfflineStartTracks(audio = OfflineStream(3, "deu"), subtitle = OfflineStream(0, "eng", extern = true))
        val d = download()
        assertTrue(OfflineSpurWahl.supports(d, start))
        val actual = OfflineSpurWahl.waehlen(originalGruppen, d, missingFrench, start)
        assertEquals(2, actual.tonGruppe)
        assertEquals(4, actual.untertitelGruppe)
        assertFalse(OfflineSpurWahl.supports(d.copy(untertitel = listOf(sidecar(0, "ger"))), start))
        assertFalse(OfflineSpurWahl.supports(d, start.copy(subtitle = start.subtitle!!.copy(erzwungen = true))))
    }

    @Test
    fun `the file owner's saved choices apply to quick play and never cross versions`() {
        val version = UUID.randomUUID()
        val file = download().copy(mediaSourceId = version.toString().replace("-", ""))
        val item = ItemPlayback(
            userId = 1, itemId = file.itemId, sourceId = version,
            audioIndex = 4, subtitleIndex = TrackIndex.DISABLED,
        )
        val selected = file.savedStart(item, emptyList(), emptyList())
        assertFalse(selected.missing)
        assertEquals(version.toString(), selected.sourceId)
        assertEquals(4, selected.tracks?.audio?.index)
        assertEquals(true, selected.tracks?.subtitlesOff)
        val other = file.savedStart(item.copy(sourceId = UUID.randomUUID()), emptyList(), emptyList())
        assertTrue(other.missing)
        assertNull(other.tracks)
        assertTrue(file.savedStart(item.copy(audioIndex = 8), emptyList(), emptyList()).missing)
    }

    @Test
    fun `a series choice follows the language in the copy and only forced excludes dialogue`() {
        val file = download()
        val audio = SeriesTrackChoice(
            userId = 1, parentId = UUID.randomUUID(), type = SeriesTrackChoiceType.AUDIO, language = "de",
        )
        val text = audio.copy(type = SeriesTrackChoiceType.SUBTITLE, activation = ActivationFlag.ONLY_FORCED)
        val selected = file.savedStart(null, listOf(audio), listOf(text))
        val result = OfflineSpurWahl.waehlen(originalGruppen, file, missingFrench, selected.tracks)
        assertEquals(2, result.tonGruppe)
        assertNull(result.untertitelGruppe)
    }

    @Test
    fun `sidecar ids with a merging prefix still match`() {
        val gruppen = originalGruppen.map { if (it.id?.startsWith("untertitel") == true) it.copy(id = "1:${it.id}") else it }
        assertEquals(3, OfflineSpurWahl.waehlen(gruppen, download(), missingFrench).untertitelGruppe)
    }

    @Test
    fun `server index zero is a subtitle and minus one is off`() {
        val aus = download(info = OfflineSpurWahl.info(extended(standardUt = -1), DownloadArt.ORIGINAL, null))
        assertNull(OfflineSpurWahl.waehlen(originalGruppen, aus, missingFrench).untertitelGruppe)
        val englisch = download(info = OfflineSpurWahl.info(extended(standardUt = 1), DownloadArt.ORIGINAL, null))
        assertEquals(4, OfflineSpurWahl.waehlen(originalGruppen, englisch, missingFrench).untertitelGruppe)
    }

    @Test
    fun `explicit off wins over the server's subtitle`() {
        val wahl = OfflineSpurWahl.waehlen(originalGruppen, download(), missingFrench.copy(subtitles = "off"))
        assertNull(wahl.untertitelGruppe)
        assertEquals(1, wahl.tonGruppe)
    }

    @Test
    fun `smart shows German for English audio and nothing for German audio`() {
        val smart = TrackWishes(audio = "en", subtitle = "de", subtitles = "smart")
        assertEquals(3, OfflineSpurWahl.waehlen(originalGruppen, download(), smart).untertitelGruppe)
        val deutsch = OfflineSpurWahl.waehlen(originalGruppen, download(), smart.copy(audio = "de"))
        assertEquals(2, deutsch.tonGruppe)
        assertNull(deutsch.untertitelGruppe)
    }

    @Test
    fun `server audio default without a wish`() {
        val wahl = OfflineSpurWahl.waehlen(originalGruppen, download(), TrackWishes(audio = "", subtitles = "auto"))
        assertEquals(1, wahl.tonGruppe)
        assertEquals("server", wahl.tonGrund)
    }

    @Test
    fun `an unsupported audio group is never chosen`() {
        val gruppen = originalGruppen.map { if (it.gruppe == 1) it.copy(unterstuetzt = false) else it }
        assertEquals(2, OfflineSpurWahl.waehlen(gruppen, download(), missingFrench).tonGruppe)
    }

    @Test
    fun `a legacy original learns the saved audio from its matching details without another download`() {
        val source = extended().copy(size = 2_500L)
        val old = download(
            untertitel = listOf(sidecar(0, "ger", mitIndex = false), sidecar(1, "eng", mitIndex = false)),
            info = null,
        ).copy(mediaSourceId = source.id, zustand = DownloadZustand.FERTIG, geladenBytes = 2_500L)
        val item = BaseItemDto(id = old.itemId, type = BaseItemKind.MOVIE, mediaSources = listOf(source))
        val data = OfflineSpurWahl.originalInfo(old, item, old.serverId, old.userId)
        val ready = old.copy(spurInfo = requireNotNull(data))
        val choice = ItemPlayback(userId = 3, itemId = old.itemId, audioIndex = 4, subtitleIndex = TrackIndex.DISABLED)
        val selected = ready.savedStart(choice, emptyList(), emptyList())
        val result = OfflineSpurWahl.waehlen(originalGruppen, ready, missingFrench, selected.tracks)
        assertEquals(2, result.tonGruppe)
        assertNull(result.untertitelGruppe)
        assertNull(OfflineSpurWahl.originalInfo(ready, item, old.serverId, old.userId))
        assertNull(OfflineSpurWahl.originalInfo(old, item, old.serverId, UUID.randomUUID()))
        assertNull(OfflineSpurWahl.originalInfo(old, item, UUID.randomUUID(), old.userId))
        assertNull(OfflineSpurWahl.originalInfo(old.copy(art = DownloadArt.KLEINER), item, old.serverId, old.userId))
        assertNull(OfflineSpurWahl.originalInfo(old.copy(geladenBytes = 2_501L), item, old.serverId, old.userId))
        val other = source.copy(id = "another")
        for (changed in listOf(
            listOf(other),
            listOf(source, other),
            listOf(source.copy(mediaStreams = source.mediaStreams.orEmpty().filterNot { it.index == 0 })),
        )) {
            assertNull(OfflineSpurWahl.originalInfo(old, item.copy(mediaSources = changed), old.serverId, old.userId))
        }
    }

    @Test
    fun `older download without track facts uses the file and the sidecar names`() {
        val alt = download(untertitel = listOf(sidecar(0, "ger", mitIndex = false), sidecar(1, "eng", mitIndex = false)), info = null)
        assertEquals(0, OfflineSpurWahl.index(alt.untertitel[0]))
        // Server choice unknown: "auto" falls back to the "default" mode, the SRTs are unmarked.
        val auto = OfflineSpurWahl.waehlen(originalGruppen, alt, TrackWishes(audio = "en", subtitles = "auto"))
        assertEquals(1, auto.tonGruppe)
        assertNull(auto.untertitelGruppe)
        val immer = OfflineSpurWahl.waehlen(originalGruppen, alt, TrackWishes(audio = "en", subtitle = "de", subtitles = "always"))
        assertEquals(3, immer.untertitelGruppe)
    }

    @Test
    fun `smaller keeps only the converted audio and ignores captions`() {
        val info = OfflineSpurWahl.info(extended(), DownloadArt.KLEINER, 4)
        assertEquals(listOf(4), info.ton.map { it.index })
        assertEquals("eng", info.standardTonSprache)
        val d = download(art = DownloadArt.KLEINER, info = info)
        val gruppen =
            listOf(
                OfflineGruppe(1, ton = true, id = "257", sprache = "de", kanaele = 2),
                // Closed captions from the H.264 stream, not a server subtitle.
                OfflineGruppe(2, ton = false, id = "256/cc1", sprache = null),
                OfflineGruppe(3, ton = false, id = "untertitel-0.srt", sprache = "de"),
                OfflineGruppe(4, ton = false, id = "untertitel-1.srt", sprache = "en"),
            )
        val wahl = OfflineSpurWahl.waehlen(gruppen, d, missingFrench)
        assertEquals(1, wahl.tonGruppe)
        assertEquals(3, wahl.untertitelGruppe)
        val immer = OfflineSpurWahl.waehlen(gruppen, d, TrackWishes(audio = "de", subtitle = "", subtitles = "always"))
        assertEquals(3, immer.untertitelGruppe)
    }

    @Test
    fun `smaller without a valid track converts the server's default`() {
        assertEquals(listOf(3), OfflineSpurWahl.info(extended(), DownloadArt.KLEINER, 99).ton.map { it.index })
        assertEquals(listOf(3, 4), OfflineSpurWahl.info(extended(), DownloadArt.ORIGINAL, 4).ton.map { it.index })
    }

    @Test
    fun `embedded subtitles map in file order and skip streams Media3 does not list`() {
        val streams =
            listOf(
                stream(0, MediaStreamType.VIDEO),
                stream(1, MediaStreamType.AUDIO, "jpn", standard = true),
                stream(2, MediaStreamType.SUBTITLE, "ger", titel = "Signs & Songs", codec = "ass"),
                stream(3, MediaStreamType.SUBTITLE, "ger", titel = "Full", codec = "ass"),
                stream(4, MediaStreamType.SUBTITLE, "eng", codec = "mov_text"),
                stream(5, MediaStreamType.SUBTITLE, "eng", titel = "Full", codec = "ass"),
            )
        val info = OfflineSpurWahl.info(quelle(streams, 1, -1), DownloadArt.ORIGINAL, null)
        val d = download(untertitel = emptyList(), info = info)
        val gruppen =
            listOf(
                OfflineGruppe(1, ton = true, id = "2", sprache = "ja"),
                OfflineGruppe(2, ton = false, id = "3", sprache = "de", label = "Signs & Songs"),
                OfflineGruppe(3, ton = false, id = "4", sprache = "de", label = "Full"),
                // Stream 4 (mov_text) is missing in Media3's list.
                OfflineGruppe(4, ton = false, id = "6", sprache = "en", label = "Full"),
            )
        val zuordnung = OfflineSpurWahl.zuordnen(gruppen.filter { !it.ton }, info.untertitel)
        assertEquals(listOf(2, 3, 5), listOf(2, 3, 4).map { zuordnung.getValue(it).index })
        // Anime in Japanese with German subtitles: Smart shows the full German track, not the signs.
        val smart = OfflineSpurWahl.waehlen(gruppen, d, TrackWishes(audio = "ja", subtitle = "de", subtitles = "smart"))
        assertEquals(3, smart.untertitelGruppe)
        // The server's "off" stays off in "auto".
        assertNull(OfflineSpurWahl.waehlen(gruppen, d, TrackWishes(audio = "ja", subtitles = "auto")).untertitelGruppe)
    }

    @Test
    fun `waits for every sidecar before choosing`() {
        val d = download()
        val sidecars = d.untertitel.map { it.datei }
        assertFalse(OfflineSpurWahl.vollstaendig(emptyList(), d, sidecars))
        assertFalse(OfflineSpurWahl.vollstaendig(originalGruppen.take(3), d, sidecars))
        assertTrue(OfflineSpurWahl.vollstaendig(originalGruppen, d, sidecars))
        assertFalse(OfflineSpurWahl.vollstaendig(originalGruppen.filter { !it.ton }, d, sidecars))
    }

    @Test
    fun `older JSON records still load and new fields survive a round trip`() {
        val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = false
            }
        val alt =
            json.decodeFromString<HandyDownload>(
                """{"itemId":"00000000-0000-0000-0000-000000000001","serverId":"00000000-0000-0000-0000-000000000002",""" +
                    """"userId":"00000000-0000-0000-0000-000000000003","art":"ORIGINAL","typ":"Movie","titel":"X",""" +
                    """"untertitel":[{"datei":"untertitel-0.srt","mimeTyp":"application/x-subrip"}]}""",
            )
        assertNull(alt.spurInfo)
        assertNull(alt.untertitel.single().index)
        val neu = download()
        val text = json.encodeToString(HandyDownload.serializer(), neu)
        assertFalse("no URLs or file paths", text.contains("http") || text.contains("file:") || text.contains("/data/"))
        assertEquals(neu, json.decodeFromString<HandyDownload>(text))
    }
}
