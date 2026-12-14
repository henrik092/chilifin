package app.chilifin.shared

import app.chilifin.shared.model.toMediaItem
import app.chilifin.shared.playback.PlaybackException
import app.chilifin.shared.playback.PlaybackService
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.util.ApiSerializer
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.PlayMethod
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The server side of the transcoding fallback: the forced request, its answer and the account policy. */
class TranscodeFallbackServiceTest {
    private val movie = ApiSerializer.decodeResponseBody<BaseItemDto>(Fixtures.movie).toMediaItem()

    private fun api(info: String) = FakeApiClient().apply {
        routes["POST /Items/{itemId}/PlaybackInfo"] = info
        routes["GET /MediaSegments/{itemId}"] = Fixtures.segments
    }

    private fun body(a: FakeApiClient) = a.callsTo("/Items/{itemId}/PlaybackInfo").single().body!!

    @Test
    fun `a normal start allows direct play and stream copy`() = runTest {
        val a = api(Fixtures.playbackInfoDirect)
        val plan = PlaybackService(testSession(a)).prepare(movie)
        val body = body(a)
        for (flag in listOf("EnableDirectPlay", "EnableDirectStream", "EnableTranscoding", "AllowVideoStreamCopy", "AllowAudioStreamCopy")) {
            assertTrue(body.contains("\"$flag\":true"), "$flag in $body")
        }
        assertTrue(plan.transcodingAllowed, "the source says SupportsTranscoding")
    }

    @Test
    fun `the fallback asks for a full transcode at the same position and tracks`() = runTest {
        val a = api(Fixtures.playbackInfoTranscode)
        val plan = PlaybackService(testSession(a)).prepare(movie, startSeconds = 600.0, audioIndex = 1, subtitleIndex = 4, maxBitrate = 8_000_000, transcode = true)
        val body = body(a)
        for (flag in listOf("EnableDirectPlay", "EnableDirectStream", "AllowVideoStreamCopy", "AllowAudioStreamCopy")) {
            assertTrue(body.contains("\"$flag\":false"), "$flag in $body")
        }
        assertTrue(body.contains("\"EnableTranscoding\":true"), body)
        assertTrue(body.contains("\"StartTimeTicks\":6000000000"), body)
        assertTrue(body.contains("\"AudioStreamIndex\":1"), body)
        assertTrue(body.contains("\"SubtitleStreamIndex\":4"), body)
        assertTrue(body.contains("\"MaxStreamingBitrate\":8000000"), body)
        assertEquals(PlayMethod.TRANSCODE, plan.playMethod)
        assertEquals(600.0, plan.startSeconds)
        assertEquals(1, plan.audioIndex)
        assertEquals(4, plan.subtitleIndex)
    }

    @Test
    fun `a forced transcode never falls back to the direct URL that just failed`() = runTest {
        val e = assertFailsWith<PlaybackException> {
            PlaybackService(testSession(api(Fixtures.playbackInfoDirect))).prepare(movie, transcode = true)
        }
        assertTrue(e.message!!.contains("transcoding"), e.message)
    }

    @Test
    fun `a source the server cannot transcode is marked`() = runTest {
        val info = Fixtures.playbackInfoDirect.replace("\"SupportsTranscoding\":true", "\"SupportsTranscoding\":false")
        assertFalse(PlaybackService(testSession(api(info))).prepare(movie).transcodingAllowed)
    }

    private fun user(playback: Boolean, videoTranscoding: Boolean) = """
        {"Name":"tester","Id":"${Ids.USER}","HasPassword":true,"HasConfiguredPassword":true,"HasConfiguredEasyPassword":false,
         "Policy":{"IsAdministrator":false,"IsHidden":true,"EnableCollectionManagement":false,"EnableSubtitleManagement":false,
          "EnableLyricManagement":false,"IsDisabled":false,"EnableUserPreferenceAccess":true,"EnableRemoteControlOfOtherUsers":false,
          "EnableSharedDeviceControl":false,"EnableRemoteAccess":true,"EnableLiveTvManagement":false,"EnableLiveTvAccess":false,
          "EnableMediaPlayback":$playback,"EnableAudioPlaybackTranscoding":true,"EnableVideoPlaybackTranscoding":$videoTranscoding,
          "EnablePlaybackRemuxing":true,"ForceRemoteSourceTranscoding":false,"EnableContentDeletion":false,
          "EnableContentDownloading":true,"EnableSyncTranscoding":false,"EnableMediaConversion":false,"EnableAllDevices":true,
          "EnableAllChannels":true,"EnableAllFolders":true,"InvalidLoginAttemptCount":0,"LoginAttemptsBeforeLockout":-1,
          "MaxActiveSessions":0,"EnablePublicSharing":false,"RemoteClientBitrateLimit":0,
          "AuthenticationProviderId":"Default","PasswordResetProviderId":"Default","SyncPlayAccess":"CreateAndJoinGroups"}}
    """.trimIndent()

    @Test
    fun `the account policy decides whether transcoding is allowed`() = runTest {
        suspend fun allowed(answer: Any): Boolean {
            val a = FakeApiClient().apply { routes["GET /Users/Me"] = answer }
            return PlaybackService(testSession(a)).transcodingAllowed()
        }
        assertTrue(allowed(user(playback = true, videoTranscoding = true)))
        assertFalse(allowed(user(playback = true, videoTranscoding = false)), "video transcoding switched off for the account")
        assertFalse(allowed(user(playback = false, videoTranscoding = true)), "no playback at all")
        val noPolicy = """{"Name":"tester","Id":"${Ids.USER}","HasPassword":true,"HasConfiguredPassword":true,"HasConfiguredEasyPassword":false}"""
        assertFalse(allowed(noPolicy), "unknown policy")
        // A signed-out or revoked session fails; the player treats that as "no fallback".
        assertFailsWith<InvalidStatusException> { allowed(401) }
    }
}
