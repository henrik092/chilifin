package app.chilifin.shared

import app.chilifin.shared.model.toMediaItem
import app.chilifin.shared.playback.DeviceProfiles
import app.chilifin.shared.playback.PlaybackException
import app.chilifin.shared.playback.PlaybackService
import app.chilifin.shared.store.PlaybackSettings
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.api.client.util.ApiSerializer
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.CodecType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.ProfileConditionType
import org.jellyfin.sdk.model.api.ProfileConditionValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The PC's resolution limit: device setting, device profile and the server's answer. */
class ResolutionLimitTest {
    private val movie = ApiSerializer.decodeResponseBody<BaseItemDto>(Fixtures.movie).toMediaItem()

    /** The fixture source with a 4K picture; [direct] and [transcodingUrl] as the server answers. */
    private fun answer(direct: Boolean, transcodingUrl: Boolean, transcodable: Boolean = true, height: Int? = 2160): String {
        var json = if (transcodingUrl) Fixtures.playbackInfoTranscode else Fixtures.playbackInfoDirect
        json = json.replace(Regex("\"SupportsDirectStream\":(true|false),\"SupportsDirectPlay\":(true|false)"),
            "\"SupportsDirectStream\":$direct,\"SupportsDirectPlay\":$direct")
        if (!transcodable) json = json.replace("\"SupportsTranscoding\":true", "\"SupportsTranscoding\":false")
        if (height != null) json = json.replace("\"Codec\":\"h264\"", "\"Codec\":\"h264\",\"Width\":3840,\"Height\":$height")
        return json
    }

    private fun api(vararg answers: String) = FakeApiClient().apply {
        var next = 0
        routes["POST /Items/{itemId}/PlaybackInfo"] = { answers[minOf(next++, answers.lastIndex)] }
        routes["GET /MediaSegments/{itemId}"] = Fixtures.segments
    }

    private fun bodies(a: FakeApiClient) = a.callsTo("/Items/{itemId}/PlaybackInfo").map { it.body!! }

    @Test
    fun `the stored limit is one of the shared choices and keeps its key`() {
        assertEquals(0, PlaybackSettings().maxHeight)
        assertEquals(1080, PlaybackSettings(maxResolution = 1080).normalized().maxResolution)
        assertEquals(0, PlaybackSettings(maxResolution = 1000).normalized().maxResolution, "not a choice: no limit")
        assertEquals(0, PlaybackSettings(maxResolution = -1).maxHeight)
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val text = json.encodeToString(PlaybackSettings.serializer(), PlaybackSettings(maxResolution = 2160))
        assertTrue("\"maxResolution\":2160" in text, text)
        assertEquals(0, json.decodeFromString(PlaybackSettings.serializer(), "{}").maxResolution, "older files have no limit")
    }

    @Test
    fun `the device profile carries the height for every codec and the transcode`() {
        val profile = DeviceProfiles.mpv(maxHeight = 1080)
        val codec = profile.codecProfiles.single()
        assertEquals(CodecType.VIDEO, codec.type)
        assertEquals(null, codec.codec, "applies to every codec")
        val condition = codec.conditions.single()
        assertEquals(ProfileConditionType.LESS_THAN_EQUAL, condition.condition)
        assertEquals(ProfileConditionValue.HEIGHT, condition.property)
        assertEquals("1080", condition.value)
        assertFalse(condition.isRequired, "an unknown height still fits")
        assertEquals(codec.conditions, profile.transcodingProfiles.single().conditions)

        assertTrue(DeviceProfiles.mpv().codecProfiles.isEmpty())
        assertTrue(DeviceProfiles.mpv(maxHeight = 1000).transcodingProfiles.single().conditions.isEmpty(), "not a choice")
    }

    @Test
    fun `a taller original is transcoded when the server can, with the chosen tracks and version`() = runTest {
        val a = api(answer(direct = true, transcodingUrl = true))
        val plan = PlaybackService(testSession(a)).prepare(movie, audioIndex = 1, mediaSourceId = "src1", maxHeight = 1080)
        val body = bodies(a).single()
        assertTrue("\"Property\":\"Height\"" in body && "\"Value\":\"1080\"" in body, body)
        assertTrue("\"AudioStreamIndex\":1" in body && "\"MediaSourceId\":\"src1\"" in body, body)
        assertEquals(PlayMethod.TRANSCODE, plan.playMethod)
        assertEquals(1, plan.audioIndex)
        assertEquals("src1", plan.mediaSourceId)
        assertEquals(1080, plan.maxHeight)
    }

    @Test
    fun `without a transcode or a known height the original plays`() = runTest {
        val noTranscode = api(answer(direct = true, transcodingUrl = false, transcodable = false))
        assertEquals(PlayMethod.DIRECT_PLAY, PlaybackService(testSession(noTranscode)).prepare(movie, maxHeight = 1080).playMethod)

        val unknown = api(answer(direct = true, transcodingUrl = true, height = null))
        assertEquals(PlayMethod.DIRECT_PLAY, PlaybackService(testSession(unknown)).prepare(movie, maxHeight = 1080).playMethod)

        val fits = api(answer(direct = true, transcodingUrl = true, height = 1080))
        assertEquals(PlayMethod.DIRECT_PLAY, PlaybackService(testSession(fits)).prepare(movie, maxHeight = 1080).playMethod)

        val none = api(answer(direct = true, transcodingUrl = true))
        val plan = PlaybackService(testSession(none)).prepare(movie)
        assertEquals(PlayMethod.DIRECT_PLAY, plan.playMethod)
        assertFalse("\"Property\":\"Height\"" in bodies(none).single(), "no limit, no condition")
        assertEquals(0, plan.maxHeight)
    }

    @Test
    fun `an account that cannot transcode gets the original instead of an error`() = runTest {
        val a = api(answer(direct = false, transcodingUrl = false, transcodable = false), answer(direct = true, transcodingUrl = false, transcodable = false))
        val plan = PlaybackService(testSession(a)).prepare(movie, subtitleIndex = 4, mediaSourceId = "src1", maxHeight = 720)
        val (first, second) = bodies(a)
        assertTrue("\"Value\":\"720\"" in first, first)
        assertFalse("\"Property\":\"Height\"" in second, "asked again without the limit: $second")
        assertTrue("\"MediaSourceId\":\"src1\"" in second && "\"SubtitleStreamIndex\":4" in second, second)
        assertEquals(PlayMethod.DIRECT_PLAY, plan.playMethod)
        assertEquals(0, plan.maxHeight, "the limit was not applied")

        // A forced transcode (the fallback) is never turned into the original.
        val forced = api(answer(direct = false, transcodingUrl = false, transcodable = false))
        assertFailsWith<PlaybackException> { PlaybackService(testSession(forced)).prepare(movie, transcode = true, maxHeight = 720) }
        assertEquals(1, bodies(forced).size)
    }
}
