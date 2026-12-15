package app.chilifin.desktop.ui

import app.chilifin.desktop.player.StartChoice
import app.chilifin.desktop.ui.screens.EXTERNAL
import app.chilifin.desktop.ui.screens.StartSelection
import app.chilifin.desktop.ui.screens.VersionOption
import app.chilifin.desktop.ui.screens.automaticTracks
import app.chilifin.desktop.ui.screens.startChoiceStrings
import app.chilifin.desktop.ui.screens.versionOptions
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.playback.PlaybackService
import app.chilifin.shared.playback.PlayerPrefs
import app.chilifin.shared.playback.StreamTrack
import org.jellyfin.sdk.api.client.util.ApiSerializer
import org.jellyfin.sdk.model.api.MediaSourceInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Choice of version, audio and subtitles on the PC detail page. */
class StartSelectionTest {
    private fun t(index: Int, lang: String?, title: String? = null, forced: Boolean = false) =
        StreamTrack(index, title, lang, "x", null, isDefault = false, isForced = forced, mpvId = index, externalUrl = null)

    private val hd = VersionOption(
        id = "hd", name = "1080p",
        audio = listOf(t(1, "jpn"), t(2, "ger")),
        subtitles = listOf(t(3, "ger", "Signs", forced = true), t(4, "ger", "Full")),
        defaultAudio = 1, defaultSubtitle = null,
    )
    private val uhd = VersionOption(
        id = "uhd", name = null, audio = listOf(t(1, "jpn")), subtitles = listOf(t(2, "ger")),
        defaultAudio = 1, defaultSubtitle = null,
    )
    private val both = listOf(hd, uhd)
    private val movie = MediaItem(id = "m", name = "M", kind = ItemKind.MOVIE)

    @Test
    fun `the first version plays until another one is picked, which resets the tracks`() {
        assertEquals("hd", StartSelection().version(both)?.id)
        val picked = StartSelection(sourceId = "hd", audioIndex = 2, subtitleIndex = 4)
        assertEquals(picked, picked.withVersion("hd"))
        assertEquals(StartSelection(sourceId = "uhd"), picked.withVersion("uhd"))
        assertEquals("uhd", picked.withVersion("uhd").version(both)?.id)
    }

    @Test
    fun `a reload drops parts that no longer exist and keeps off`() {
        assertEquals(StartSelection(), StartSelection(sourceId = "gone", audioIndex = 2).validIn(both))
        assertEquals(StartSelection(subtitleIndex = 4), StartSelection(audioIndex = 9, subtitleIndex = 4).validIn(both))
        val off = StartSelection(sourceId = "uhd", audioIndex = 2, subtitleIndex = PlaybackService.SUBTITLES_OFF)
        assertEquals(StartSelection(sourceId = "uhd", subtitleIndex = PlaybackService.SUBTITLES_OFF), off.validIn(both))
        assertEquals(StartSelection(), StartSelection(audioIndex = 1).validIn(emptyList()))
    }

    @Test
    fun `only explicit parts reach the player`() {
        assertNull(StartSelection().toChoice())
        assertEquals(StartChoice("hd", null, PlaybackService.SUBTITLES_OFF), StartSelection("hd", null, PlaybackService.SUBTITLES_OFF).toChoice())
    }

    @Test
    fun `automatic shows what the player rules will pick`() {
        val smart = PlayerPrefs.effective(mapOf("subtitle" to "de", "subtitles" to "smart"))
        assertEquals(1 to 4, automaticTracks(movie, hd, smart))
        assertEquals(1 to 3, automaticTracks(movie, hd, smart, chosenAudio = 2))
        val picked = StartSelection().withTracks(hd, audio = 2)
        assertEquals(StartChoice("hd", 2, null), picked.validIn(both.reversed()).toChoice())
        val dub = PlayerPrefs.effective(mapOf("audio" to "de", "subtitle" to "de", "subtitles" to "smart"))
        assertEquals(2 to 3, automaticTracks(movie, hd, dub))
        val off = PlayerPrefs.effective(mapOf("subtitle" to "de", "subtitles" to "off"))
        assertEquals(1 to null, automaticTracks(movie, hd, off))
    }

    @Test
    fun `versions keep the player's track numbering and mark separate subtitle files`() {
        val source = ApiSerializer.decodeResponseBody<MediaSourceInfo>(
            """
            {"Protocol":"File","Id":"src1","Name":"Director's cut","Type":"Default","IsRemote":false,
             "Size":123456789,"Container":"mkv","Bitrate":5000000,
             "ReadAtNativeFramerate":false,"IgnoreDts":false,"IgnoreIndex":false,"GenPtsInput":false,
             "SupportsTranscoding":true,"SupportsDirectStream":true,"SupportsDirectPlay":true,
             "IsInfiniteStream":false,"RequiresOpening":false,"RequiresClosing":false,"RequiresLooping":false,
             "SupportsProbing":true,"TranscodingSubProtocol":"http","HasSegments":false,"DefaultAudioStreamIndex":2,"DefaultSubtitleStreamIndex":-1,
             "MediaStreams":[
              ${stream("Audio", 1, "eng", external = false)},
              ${stream("Audio", 2, "ger", external = false)},
              ${stream("Subtitle", 3, "ger", external = false)},
              ${stream("Subtitle", 4, "fre", external = true)}
             ]}
            """.trimIndent(),
        )
        val v = versionOptions(listOf(source, source.copy(id = null)), "http://jellyfin.test").single()
        assertEquals("Director's cut", v.name)
        assertEquals(123456789L, v.sizeBytes)
        assertEquals("mkv", v.details?.container)
        assertEquals(5000000, v.details?.bitrate)
        assertEquals(listOf(1, 2), v.audio.map { it.mpvId })
        assertEquals(2, v.defaultAudio)
        assertNull(v.defaultSubtitle)
        assertEquals(listOf(null, EXTERNAL), v.subtitles.map { it.externalUrl })

        val streams = source.mediaStreams.orEmpty()
        val added = streams.last().copy(language = "ita", index = 1)
        val changed = source.copy(mediaStreams = listOf(added) + streams.map { it.copy(index = it.index + 1) })
        val refreshed = versionOptions(listOf(changed), "http://jellyfin.test")
        val picked = StartSelection().withTracks(v, audio = 2, subtitle = 4)
        assertEquals(StartSelection("src1", 3, 5), picked.validIn(refreshed, v))
        val noFrench = source.copy(mediaStreams = streams.dropLast(1) + added.copy(index = 4))
        assertEquals(StartSelection("src1", 2, null), picked.validIn(versionOptions(listOf(noFrench), ""), v))
        val off = picked.copy(subtitleIndex = PlaybackService.SUBTITLES_OFF)
        assertEquals(PlaybackService.SUBTITLES_OFF, off.validIn(refreshed, v).subtitleIndex)
    }

    @Test
    fun `texts exist in English and German`() {
        assertEquals("Automatic (German)", startChoiceStrings("en").automatic("German"))
        assertEquals("Automatisch", startChoiceStrings("de").automatic(null))
        assertEquals("Untertitel", startChoiceStrings("de").subtitles)
        assertEquals("Version 2", startChoiceStrings("en").versionNumber(2))
    }

    private fun stream(type: String, index: Int, language: String, external: Boolean) = """
        {"Type":"$type","Index":$index,"Codec":"aac","Language":"$language","IsInterlaced":false,"IsDefault":false,
         "IsForced":false,"IsHearingImpaired":false,"IsExternal":$external,"IsTextSubtitleStream":$external,
         "SupportsExternalStream":$external}
    """.trimIndent()
}
