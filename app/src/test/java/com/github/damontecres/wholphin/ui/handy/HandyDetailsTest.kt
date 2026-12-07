package com.github.damontecres.wholphin.ui.handy

// chillfin: own test for the phone detail pages and the item menu (lane "details"), not from Wholphin.

import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ExtrasItem
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.HomeRowConfig
import com.github.damontecres.wholphin.data.model.Person
import com.github.damontecres.wholphin.data.model.TrackIndex
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ExtraType
import org.jellyfin.sdk.model.api.MediaProtocol
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaSourceType
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PersonKind
import org.jellyfin.sdk.model.api.VideoRangeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.UUID
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class HandyDetailsTest {
    private fun lage(
        typ: BaseItemKind,
        angefangen: Boolean = false,
        gesehen: Boolean = false,
        hatSerie: Boolean = false,
        hatStaffel: Boolean = false,
        hatMedien: Boolean = false,
        quellen: Int = 0,
        audio: Int = 0,
        untertitel: Int = 0,
        wahl: Boolean = false,
        loeschbar: Boolean = false,
        ausWeiterschauen: Boolean = false,
        ausNaechste: Boolean = false,
        herunterladbar: Boolean = false,
    ) = HandyAktionsLage(
        typ,
        angefangen,
        gesehen,
        hatSerie,
        hatStaffel,
        hatMedien,
        quellen,
        audio,
        untertitel,
        wahl,
        loeschbar,
        ausWeiterschauen,
        ausNaechste,
        herunterladbar,
    )

    @Test
    fun `new movie offers play, not resume or from the start`() {
        val a = aktionenFuer(lage(BaseItemKind.MOVIE, hatMedien = true, quellen = 1, audio = 1))
        assertEquals(HandyAktion.ABSPIELEN, a.first())
        assertFalse(HandyAktion.FORTSETZEN in a)
        assertFalse(HandyAktion.VON_ANFANG in a)
        assertTrue(HandyAktion.ABSPIELEN_MIT in a)
        assertTrue(HandyAktion.MEDIENINFO in a)
        assertTrue(HandyAktion.BERICHT in a)
        // One version, one audio track, no subtitles: nothing to choose
        assertFalse(HandyAktion.VERSION in a)
        assertFalse(HandyAktion.AUDIO in a)
        assertFalse(HandyAktion.UNTERTITEL in a)
        assertFalse(HandyAktion.ZUFALL in a)
        assertFalse(HandyAktion.LOESCHEN in a)
    }

    @Test
    fun `started episode offers resume and from the start, series and season`() {
        val a =
            aktionenFuer(
                lage(BaseItemKind.EPISODE, angefangen = true, hatSerie = true, hatStaffel = true, hatMedien = true, quellen = 2, audio = 2, untertitel = 1),
            )
        assertEquals(listOf(HandyAktion.FORTSETZEN, HandyAktion.VON_ANFANG), a.take(2))
        assertFalse(HandyAktion.ABSPIELEN in a)
        assertTrue(HandyAktion.ZUR_SERIE in a)
        assertTrue(HandyAktion.ZUR_STAFFEL in a)
        assertTrue(HandyAktion.VERSION in a)
        assertTrue(HandyAktion.AUDIO in a)
        assertTrue(HandyAktion.UNTERTITEL in a)
        // Not opened from the home page
        assertFalse(HandyAktion.AUS_WEITERSCHAUEN in a)
        assertFalse(HandyAktion.AUS_NAECHSTE in a)
    }

    @Test
    fun `series plays as a queue and shuffles, has no media entries`() {
        val a = aktionenFuer(lage(BaseItemKind.SERIES))
        assertEquals(listOf(HandyAktion.ABSPIELEN, HandyAktion.ZUFALL), a.take(2))
        assertFalse(HandyAktion.ABSPIELEN_MIT in a)
        assertFalse(HandyAktion.MEDIENINFO in a)
        assertTrue(HandyAktion.GESEHEN in a)
        assertTrue(HandyAktion.FAVORIT in a)
        assertTrue(HandyAktion.PLAYLIST in a)
        assertFalse(HandyAktion.ZUR_SERIE in a)
    }

    @Test
    fun `season links to its series and can be downloaded`() {
        val a = aktionenFuer(lage(BaseItemKind.SEASON, hatSerie = true, herunterladbar = true))
        assertTrue(HandyAktion.ZUR_SERIE in a)
        assertFalse(HandyAktion.ZUR_STAFFEL in a)
        assertTrue(HandyAktion.DOWNLOAD in a)
        assertTrue(HandyAktion.ZUFALL in a)
    }

    @Test
    fun `person only gets favorite, genre nothing with user data`() {
        assertEquals(listOf(HandyAktion.FAVORIT), aktionenFuer(lage(BaseItemKind.PERSON)))
        assertEquals(emptyList<HandyAktion>(), aktionenFuer(lage(BaseItemKind.GENRE)))
    }

    @Test
    fun `playlist cannot be added to a playlist`() {
        val a = aktionenFuer(lage(BaseItemKind.PLAYLIST))
        assertFalse(HandyAktion.PLAYLIST in a)
        assertTrue(HandyAktion.ZUFALL in a)
    }

    @Test
    fun `continue watching entries only from the home page and only when they apply`() {
        // Combined row: both entries
        val angefangen =
            aktionenFuer(lage(BaseItemKind.EPISODE, angefangen = true, hatSerie = true, ausWeiterschauen = true, ausNaechste = true))
        assertTrue(HandyAktion.AUS_WEITERSCHAUEN in angefangen)
        assertTrue(HandyAktion.AUS_NAECHSTE in angefangen)
        // Next up: not started, so nothing to remove from "continue watching"
        val naechste = aktionenFuer(lage(BaseItemKind.EPISODE, hatSerie = true, ausWeiterschauen = true, ausNaechste = true))
        assertFalse(HandyAktion.AUS_WEITERSCHAUEN in naechste)
        assertTrue(HandyAktion.AUS_NAECHSTE in naechste)
        // A movie is never in "next up"
        val film = aktionenFuer(lage(BaseItemKind.MOVIE, angefangen = true, ausWeiterschauen = true, ausNaechste = true))
        assertTrue(HandyAktion.AUS_WEITERSCHAUEN in film)
        assertFalse(HandyAktion.AUS_NAECHSTE in film)
    }

    @Test
    fun `continue watching and next up rows offer only their own removal, as the TV`() {
        val weiter = HandyWeiterZeile.von(HomeRowConfig.ContinueWatching())
        val nurWeiter =
            aktionenFuer(
                lage(BaseItemKind.EPISODE, angefangen = true, hatSerie = true, ausWeiterschauen = weiter.weiterschauen, ausNaechste = weiter.naechste),
            )
        assertTrue(HandyAktion.AUS_WEITERSCHAUEN in nurWeiter)
        assertFalse(HandyAktion.AUS_NAECHSTE in nurWeiter)
        val naechste = HandyWeiterZeile.von(HomeRowConfig.NextUp())
        val nurNaechste =
            aktionenFuer(
                lage(BaseItemKind.EPISODE, angefangen = true, hatSerie = true, ausWeiterschauen = naechste.weiterschauen, ausNaechste = naechste.naechste),
            )
        assertFalse(HandyAktion.AUS_WEITERSCHAUEN in nurNaechste)
        assertTrue(HandyAktion.AUS_NAECHSTE in nurNaechste)
        assertEquals(HandyWeiterZeile.BEIDE, HandyWeiterZeile.von(HomeRowConfig.ContinueWatchingCombined()))
        assertEquals(HandyWeiterZeile.KEINE, HandyWeiterZeile.von(null))
    }

    @Test
    fun `delete comes last and clear choices only when something is saved`() {
        val a = aktionenFuer(lage(BaseItemKind.MOVIE, hatMedien = true, quellen = 1, loeschbar = true, wahl = true))
        assertEquals(HandyAktion.LOESCHEN, a.last())
        assertTrue(HandyAktion.WAHL_LOESCHEN in a)
        // Without media sources (e.g. a tile before the full item is loaded) no track entries
        val ohne = aktionenFuer(lage(BaseItemKind.MOVIE, wahl = true))
        assertFalse(HandyAktion.WAHL_LOESCHEN in ohne)
        assertFalse(HandyAktion.MEDIENINFO in ohne)
    }

    private fun stream(
        index: Int,
        typ: MediaStreamType,
        sprache: String? = null,
        codec: String? = null,
        standard: Boolean = false,
        erzwungen: Boolean = false,
    ) = MediaStream(
        index = index,
        type = typ,
        language = sprache,
        codec = codec,
        isDefault = standard,
        isForced = erzwungen,
        isExternal = false,
        isInterlaced = false,
        isTextSubtitleStream = typ == MediaStreamType.SUBTITLE,
        supportsExternalStream = false,
        isHearingImpaired = false,
    )

    private fun quelle(
        id: String?,
        streams: List<MediaStream>,
        name: String? = null,
    ) = MediaSourceInfo(
        protocol = MediaProtocol.FILE,
        id = id,
        type = MediaSourceType.DEFAULT,
        name = name,
        container = "mkv",
        size = 1_073_741_824L,
        bitrate = 8_000_000,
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
        transcodingSubProtocol = org.jellyfin.sdk.model.api.MediaStreamProtocol.HLS,
        hasSegments = false,
    )

    @Test
    fun `subtitle choice starts with none and only forced, marks the stream in use`() {
        val q =
            quelle(
                "a",
                listOf(
                    stream(0, MediaStreamType.VIDEO),
                    stream(1, MediaStreamType.AUDIO, "eng"),
                    stream(2, MediaStreamType.SUBTITLE, "ger"),
                    stream(3, MediaStreamType.SUBTITLE, "eng"),
                ),
            )
        val optionen = spurOptionen(q, MediaStreamType.SUBTITLE, 3)
        assertEquals(listOf(TrackIndex.DISABLED.toString(), TrackIndex.ONLY_FORCED.toString(), "2", "3"), optionen.map { it.wert })
        assertEquals(listOf(false, false, false, true), optionen.map { it.gewaehlt })
        assertEquals(R.string.none, optionen[0].festerText)
        // No subtitle in use: "None" is marked
        assertTrue(spurOptionen(q, MediaStreamType.SUBTITLE, null).first().gewaehlt)
        // Audio has no "None"
        assertEquals(listOf("1"), spurOptionen(q, MediaStreamType.AUDIO, 1).map { it.wert })
        assertEquals(2, spurAnzahl(q, MediaStreamType.SUBTITLE))
        assertEquals(0, spurAnzahl(null, MediaStreamType.AUDIO))
    }

    @Test
    fun `versions without an id are left out, the chosen one is marked`() {
        val id = UUID.randomUUID()
        val quellen = listOf(quelle(id.toString(), emptyList(), "4K"), quelle(UUID.randomUUID().toString(), emptyList(), "1080p"), quelle(null, emptyList()))
        val optionen = versionOptionen(quellen, id)
        assertEquals(2, optionen.size)
        assertEquals(listOf(true, false), optionen.map { it.gewaehlt })
        assertTrue(versionOptionen(quellen, null).none { it.gewaehlt })
    }

    @Test
    fun `media information has general, video, numbered audio and subtitle blocks`() {
        val q =
            quelle(
                "a",
                listOf(
                    stream(0, MediaStreamType.VIDEO, codec = "hevc").copy(width = 3840, height = 2160, videoRangeType = VideoRangeType.HDR10),
                    stream(1, MediaStreamType.AUDIO, "eng", "eac3", standard = true).copy(channels = 6),
                    stream(2, MediaStreamType.AUDIO, "ger", "aac"),
                    stream(3, MediaStreamType.SUBTITLE, "ger", "srt", erzwungen = true),
                ),
            )
        val info = medienInfo(q, "yes", "no")
        assertEquals(listOf(R.string.general, R.string.video, R.string.audio, R.string.audio, R.string.subtitle), info.map { it.titel })
        assertEquals(listOf(null, null, 1, 2, null), info.map { it.nummer })
        val allgemein = info[0].zeilen.associate { it.label to it.wert }
        assertEquals("mkv", allgemein[R.string.container])
        assertEquals("1.00 GiB".replace('.', java.text.DecimalFormatSymbols.getInstance().decimalSeparator), allgemein[R.string.file_size])
        val video = info[1].zeilen.associate { it.label to it.wert }
        assertEquals("HEVC", video[R.string.codec])
        assertEquals("3840x2160", video[R.string.resolution])
        assertEquals("HDR10", video[R.string.video_range_type])
        val ton = info[2].zeilen.associate { it.label to it.wert }
        assertEquals("EAC3", ton[R.string.codec])
        assertEquals("6", ton[R.string.channels])
        assertEquals("yes", ton[R.string.default_track])
        assertEquals("yes", info[4].zeilen.associate { it.label to it.wert }[R.string.forced_track])
    }

    @Test
    fun `ratings line skips what is missing`() {
        assertEquals("★ 7.8 · 87 % · FSK-12", bewertungText(7.84f, 87f, "FSK-12"))
        assertEquals("FSK-12", bewertungText(null, 0f, "FSK-12"))
        assertNull(bewertungText(null, null, " "))
    }

    @Test
    fun `age rating keeps the first entry without country prefix`() {
        assertEquals("FSK 12", freigabeKurz("DE:FSK 12 / DE:FSK-12 / DE:12"))
        assertEquals("PG-13", freigabeKurz("PG-13"))
        assertEquals("TV-MA", freigabeKurz("US:TV-MA"))
        assertNull(freigabeKurz(" "))
        assertNull(freigabeKurz(null))
        assertEquals("★ 7.8 · FSK 12", bewertungText(7.84f, null, "DE:FSK 12 / DE:FSK-12"))
    }

    @Test
    fun `names of directors without duplicates`() {
        fun p(
            name: String?,
            art: PersonKind,
        ) = Person(UUID.randomUUID(), name, null, art, null, false)
        val personen = listOf(p("A", PersonKind.DIRECTOR), p("B", PersonKind.ACTOR), p("A", PersonKind.DIRECTOR), p(" ", PersonKind.DIRECTOR), p("C", PersonKind.WRITER))
        assertEquals(listOf("A"), namenVon(personen, PersonKind.DIRECTOR))
        assertEquals(listOf("C"), namenVon(personen, PersonKind.WRITER))
    }

    @Test
    fun `chapter times`() {
        assertEquals("0:00", zeitText(0.seconds))
        assertEquals("12:40", zeitText(12.minutes + 40.seconds))
        assertEquals("1:02:05", zeitText(62.minutes + 5.seconds))
    }

    @Test
    fun `age of a person`() {
        val heute = LocalDate.of(2026, 12, 6)
        assertEquals(56, alterInJahren(LocalDate.of(1970, 5, 3), heute))
        assertEquals(55, alterInJahren(LocalDate.of(1970, 12, 7), heute))
        assertNull(alterInJahren(null, heute))
        assertNull(alterInJahren(LocalDate.of(2030, 1, 1), heute))
    }

    @Test
    fun `grouped extras become one tile each with the group as kind`() {
        val id = UUID.randomUUID()
        fun item(name: String) = BaseItem(BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.VIDEO, name = name))
        val einzeln = ExtrasItem.Single(id, ExtraType.FEATURETTE, item("Making of"), null, "Making of", "Featurette")
        val gruppe =
            ExtrasItem.Group(id, ExtraType.DELETED_SCENE, listOf(item("Scene 1"), item("Scene 2")), null, "Deleted scenes", "2 items", false, null)
        val flach = extrasFlach(listOf(einzeln, gruppe))
        assertEquals(listOf("Making of", "Scene 1", "Scene 2"), flach.map { it.titel })
        assertEquals(listOf("Featurette", "Deleted scenes", "Deleted scenes"), flach.map { it.art })
    }
}
