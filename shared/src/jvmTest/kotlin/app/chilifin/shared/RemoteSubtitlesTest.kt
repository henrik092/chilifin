package app.chilifin.shared

import app.chilifin.shared.model.toMediaItem
import app.chilifin.shared.playback.PlaybackPlan
import app.chilifin.shared.playback.PlaybackService
import app.chilifin.shared.playback.RemoteSubtitle
import app.chilifin.shared.playback.RemoteSubtitleService
import app.chilifin.shared.playback.SubtitleLanguages
import app.chilifin.shared.playback.SubtitleNotVisibleException
import app.chilifin.shared.playback.bestFirst
import app.chilifin.shared.playback.externalSubtitleFormat
import app.chilifin.shared.playback.isServerStream
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.util.ApiSerializer
import org.jellyfin.sdk.model.api.BaseItemDto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RemoteSubtitlesTest {
    private val movie = ApiSerializer.decodeResponseBody<BaseItemDto>(Fixtures.movie).toMediaItem()

    private fun stream(type: String, index: Int, extra: String, external: Boolean = false) = """
        {"Type":"$type","Index":$index,"IsInterlaced":false,"IsDefault":false,"IsForced":false,"IsHearingImpaired":false,
         "IsExternal":$external,"IsTextSubtitleStream":${type == "Subtitle"},"SupportsExternalStream":$external,$extra}
    """.trimIndent()

    /** The movie as GET /Items/{id} lists it, with the given streams in its only version "src1". */
    private fun item(vararg streams: String) = """
        {"Name":"Apollo 11","Id":"${Ids.MOVIE}","Type":"Movie","MediaType":"Video","MediaSources":[
          {"Protocol":"File","Id":"src1","Type":"Default","Container":"mkv","IsRemote":false,"ReadAtNativeFramerate":false,
           "IgnoreDts":false,"IgnoreIndex":false,"GenPtsInput":false,"SupportsTranscoding":true,"SupportsDirectStream":true,
           "SupportsDirectPlay":true,"IsInfiniteStream":false,"RequiresOpening":false,"RequiresClosing":false,
           "RequiresLooping":false,"SupportsProbing":true,"TranscodingSubProtocol":"http","HasSegments":false,
           "MediaStreams":[${streams.joinToString(",")}]}]}
    """.trimIndent()

    // The streams of Fixtures.playbackInfoDirect, as the item lists them.
    private val video = stream("Video", 0, "\"Codec\":\"h264\"")
    private fun audio1(i: Int) = stream("Audio", i, "\"Codec\":\"dts\",\"Language\":\"eng\",\"Title\":\"Director's commentary\"")
    private fun audio2(i: Int) = stream("Audio", i, "\"Codec\":\"ac3\",\"Language\":\"ger\"")
    private fun subEng(i: Int) = stream("Subtitle", i, "\"Codec\":\"subrip\",\"Language\":\"eng\"")
    private fun subPgs(i: Int) = stream("Subtitle", i, "\"Codec\":\"PGSSUB\",\"Language\":\"ger\"")
    private fun subFre(i: Int) = stream("Subtitle", i, "\"Codec\":\"srt\",\"Language\":\"fre\",\"Path\":\"/m/apollo.fr.srt\"", external = true)
    private fun subGer(i: Int) = stream("Subtitle", i, "\"Codec\":\"srt\",\"Language\":\"ger\",\"Path\":\"/m/apollo.de.srt\"", external = true)

    private val before = item(video, audio1(1), audio2(2), subEng(3), subPgs(4), subFre(5))

    private fun api() = FakeApiClient().apply {
        routes["POST /Items/{itemId}/PlaybackInfo"] = Fixtures.playbackInfoDirect
        routes["GET /MediaSegments/{itemId}"] = Fixtures.segments
    }

    private suspend fun plan(a: FakeApiClient): PlaybackPlan {
        val p = PlaybackService(testSession(a)).prepare(movie, audioIndex = 1, subtitleIndex = 5)
        a.calls.clear()
        return p
    }

    private val searchAnswer = """[
        {"Id":"low","Name":"Apollo.11.low","ProviderName":"Open Subtitles","ThreeLetterISOLanguageName":"ger","CommunityRating":2.0,"DownloadCount":10},
        {"Name":"no id","ProviderName":"Open Subtitles"},
        {"Id":"hash","Name":"Apollo.11.hash","ProviderName":"Open Subtitles","ThreeLetterISOLanguageName":"ger","IsHashMatch":true,"DownloadCount":1},
        {"Id":"top","Name":"Apollo.11.top","ProviderName":"Open Subtitles","ThreeLetterISOLanguageName":"ger","CommunityRating":9.0,"DownloadCount":5,"MachineTranslated":true}
    ]"""

    @Test
    fun `search asks for the played version in the search code and lists the best first`() = runTest {
        val a = api()
        val p = plan(a)
        a.routes["GET /Items/{itemId}/RemoteSearch/Subtitles/{language}"] = searchAnswer
        val found = RemoteSubtitleService(testSession(a)).search(p, "de")
        assertEquals(listOf("hash", "top", "low"), found.map { it.id }, "results without id are dropped")
        assertTrue(found[1].machineTranslated)
        val call = a.calls.single()
        assertEquals("ger", call.pathParameters["language"])
        // "src1" is no item id of its own, so the title is asked for.
        assertEquals(Ids.MOVIE, call.pathParameters["itemId"].toString())
    }

    @Test
    fun `nothing is sent for downloads and local files`() = runTest {
        val a = api()
        val local = plan(a).copy(url = "/home/user/Downloads/apollo.mkv")
        assertFalse(isServerStream(local, a.baseUrl!!))
        val service = RemoteSubtitleService(testSession(a))
        assertFailsWith<IllegalStateException> { service.search(local, "ger") }
        assertFailsWith<IllegalStateException> { service.download(local, subtitle("x")) }
        assertTrue(a.calls.isEmpty(), "no request for a local plan: ${a.calls}")
        assertFalse(isServerStream(local.copy(url = "http://jellyfin.test:8096.evil/x"), a.baseUrl))
    }

    private fun subtitle(id: String) = RemoteSubtitle(id, null, null, "ger", "srt", null, null, null, null, false, false, false)

    @Test
    fun `download waits for the new subtitle and keeps the current choice when the server renumbers`() = runTest {
        val a = api()
        val p = plan(a)
        var reads = 0
        // The server puts the new external subtitle before the French one and renumbers it.
        val after = item(video, audio1(1), audio2(2), subEng(3), subPgs(4), subGer(5), subFre(6))
        a.routes["GET /Items/{itemId}"] = { if (reads++ < 2) before else after }
        a.routes["POST /Items/{itemId}/RemoteSearch/Subtitles/{subtitleId}"] = 204
        val result = RemoteSubtitleService(testSession(a), pollDelayMs = 10, attempts = 5).download(p, subtitle("top"))

        val post = a.calls.single { it.method == HttpMethod.POST }
        assertEquals("top", post.pathParameters["subtitleId"])
        assertEquals(Ids.MOVIE, post.pathParameters["itemId"].toString())
        assertEquals(5, result.track.index)
        assertEquals("ger", result.track.language)
        assertNull(result.track.mpvId, "an external file is added with sub-add")
        assertEquals("http://jellyfin.test:8096/Videos/${Ids.MOVIE}/src1/Subtitles/5/0/Stream.srt", result.track.externalUrl)
        assertEquals(listOf(3, 4, 5, 6), result.plan.subtitleTracks.map { it.index })
        assertEquals(listOf(1, 2, null, null), result.plan.subtitleTracks.map { it.mpvId }, "embedded mpv ids stay")
        assertEquals("http://jellyfin.test:8096/Videos/${Ids.MOVIE}/src1/Subtitles/6/0/Stream.srt", result.plan.subtitleTracks[3].externalUrl)
        assertEquals(mapOf(1 to 1, 2 to 2, 3 to 3, 4 to 4, 5 to 6), result.indexMap)
        // The French subtitle the viewer had on moved from 5 to 6; audio stays.
        assertEquals(6, result.plan.subtitleIndex)
        assertEquals(1, result.plan.audioIndex)
        assertEquals(p.url, result.plan.url, "the stream itself is not replaced")
        assertEquals(p.playSessionId, result.plan.playSessionId)
    }

    @Test
    fun `a subtitle the server does not list in time is reported`() = runTest {
        val a = api()
        val p = plan(a)
        a.routes["GET /Items/{itemId}"] = before
        a.routes["POST /Items/{itemId}/RemoteSearch/Subtitles/{subtitleId}"] = 204
        assertFailsWith<SubtitleNotVisibleException> {
            RemoteSubtitleService(testSession(a), pollDelayMs = 10, attempts = 3).download(p, subtitle("top"))
        }
        assertEquals(4, a.callsTo("/Items/{itemId}").size, "one read before, three while waiting")
    }

    @Test
    fun `a refused download is an error and nothing is polled`() = runTest {
        val a = api()
        val p = plan(a)
        a.routes["GET /Items/{itemId}"] = before
        a.routes["POST /Items/{itemId}/RemoteSearch/Subtitles/{subtitleId}"] = 403
        assertFailsWith<Exception> { RemoteSubtitleService(testSession(a), pollDelayMs = 10).download(p, subtitle("top")) }
        assertEquals(1, a.callsTo("/Items/{itemId}").size)
    }

    @Test
    fun `permission follows the account policy`() = runTest {
        fun user(admin: Boolean, subtitles: Boolean) = """
            {"Name":"tester","Id":"${Ids.USER}","HasPassword":true,"HasConfiguredPassword":true,"HasConfiguredEasyPassword":false,
             "Policy":{"IsAdministrator":$admin,"IsHidden":true,"EnableCollectionManagement":false,"EnableSubtitleManagement":$subtitles,
              "EnableLyricManagement":false,"IsDisabled":false,"EnableUserPreferenceAccess":true,"EnableRemoteControlOfOtherUsers":false,
              "EnableSharedDeviceControl":false,"EnableRemoteAccess":true,"EnableLiveTvManagement":false,"EnableLiveTvAccess":false,
              "EnableMediaPlayback":true,"EnableAudioPlaybackTranscoding":true,"EnableVideoPlaybackTranscoding":true,
              "EnablePlaybackRemuxing":true,"ForceRemoteSourceTranscoding":false,"EnableContentDeletion":false,
              "EnableContentDownloading":true,"EnableSyncTranscoding":false,"EnableMediaConversion":false,"EnableAllDevices":true,
              "EnableAllChannels":true,"EnableAllFolders":true,"InvalidLoginAttemptCount":0,"LoginAttemptsBeforeLockout":-1,
              "MaxActiveSessions":0,"EnablePublicSharing":false,"RemoteClientBitrateLimit":0,
              "AuthenticationProviderId":"Default","PasswordResetProviderId":"Default","SyncPlayAccess":"CreateAndJoinGroups"}}
        """.trimIndent()
        suspend fun may(admin: Boolean, subtitles: Boolean): Boolean {
            val a = FakeApiClient().apply { routes["GET /Users/Me"] = user(admin, subtitles) }
            return RemoteSubtitleService(testSession(a)).canManage()
        }
        assertFalse(may(admin = false, subtitles = false))
        assertTrue(may(admin = false, subtitles = true))
        assertTrue(may(admin = true, subtitles = false))
    }

    @Test
    fun `language codes become the search codes the web client sends`() {
        assertEquals("ger", SubtitleLanguages.searchCode("de"))
        assertEquals("ger", SubtitleLanguages.searchCode("DEU"))
        assertEquals("fre", SubtitleLanguages.searchCode("fra"))
        assertEquals("eng", SubtitleLanguages.searchCode("eng"))
        assertEquals("tha", SubtitleLanguages.searchCode("tha"), "unknown 3-letter codes pass through")
        assertEquals("tha", SubtitleLanguages.searchCode("th"))
        assertEquals("ice", SubtitleLanguages.searchCode("isl"))
        assertNull(SubtitleLanguages.searchCode("xx"))
        assertNull(SubtitleLanguages.searchCode("any"))
        assertNull(SubtitleLanguages.searchCode("und"))
        assertNull(SubtitleLanguages.searchCode(""))
        assertEquals("ger", SubtitleLanguages.initial("", "deu", "en"))
        assertEquals("eng", SubtitleLanguages.initial("en", "ger", "de"))
        assertEquals("ger", SubtitleLanguages.initial("any", null, "de"))
        assertEquals("por", SubtitleLanguages.initial(null, null, "pt-BR"))
        assertEquals("chi", SubtitleLanguages.initial(null, null, "zh-TW"))
        assertEquals("ger", SubtitleLanguages.initial("de", null, "pt-BR"))
        assertEquals(listOf("tha") + SubtitleLanguages.codes, SubtitleLanguages.choices("tha"))
        assertEquals(SubtitleLanguages.codes, SubtitleLanguages.choices("ger"))
    }

    @Test
    fun `best first and formats`() {
        fun r(id: String, hash: Boolean = false, rating: Float? = null, downloads: Int? = null) =
            RemoteSubtitle(id, null, null, null, null, null, null, rating, downloads, hash, false, false)
        assertEquals(
            listOf("h", "r9", "d100", "none"),
            listOf(r("none"), r("d100", downloads = 100), r("r9", rating = 9f), r("h", hash = true)).bestFirst().map { it.id },
        )
        assertEquals("srt", externalSubtitleFormat("subrip"))
        assertEquals("ass", externalSubtitleFormat("ASS"))
        assertEquals("vtt", externalSubtitleFormat("webvtt"))
        assertEquals("srt", externalSubtitleFormat(null))
    }
}
