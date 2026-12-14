package app.chilifin.shared.offline

import app.chilifin.shared.FakeApiClient
import app.chilifin.shared.Ids
import app.chilifin.shared.auth.Session
import app.chilifin.shared.store.StoredServer
import app.chilifin.shared.store.StoredUser
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.Collections

const val SOURCE_ID = "77777777777777777777777777777701"
const val TOKEN = "secret-token-123"

/** One request the downloader made. */
data class MediaRequest(val url: String, val headers: Map<String, String>)

/**
 * Serves byte arrays by URL path, with Range and If-Range like Jellyfin's static file answers.
 * [failAfter] makes the next answer for a path break after that many bytes (a lost connection).
 */
class FakeFetcher : MediaFetcher {
    val files = Collections.synchronizedMap(mutableMapOf<String, ByteArray>())
    val etags = Collections.synchronizedMap(mutableMapOf<String, String>())
    val status = Collections.synchronizedMap(mutableMapOf<String, Int>())
    val failAfter = Collections.synchronizedMap(mutableMapOf<String, Long>())
    val requests: MutableList<MediaRequest> = Collections.synchronizedList(mutableListOf())

    /** Blocks the body of [path] until [release] is completed. */
    @Volatile var gate: Pair<String, java.util.concurrent.CountDownLatch>? = null

    private fun key(url: String) = java.net.URI(url).path

    override suspend fun open(url: String, headers: Map<String, String>): MediaResponse {
        requests += MediaRequest(url, headers)
        val path = key(url)
        status[path]?.let { code -> return response(code, emptyMap(), ByteArray(0)) }
        val data = files[path] ?: return response(404, emptyMap(), ByteArray(0))
        val etag = etags[path] ?: "\"v1\""
        val range = headers["Range"]?.removePrefix("bytes=")?.substringBefore('-')?.toLongOrNull()
        val ifRange = headers["If-Range"]
        val partial = range != null && (ifRange == null || ifRange == etag)
        if (partial && range!! >= data.size) {
            return response(416, mapOf("Content-Range" to "bytes */${data.size}"), ByteArray(0))
        }
        val from = if (partial) range!!.toInt() else 0
        val body = data.copyOfRange(from, data.size)
        val h = mutableMapOf("Content-Length" to body.size.toString(), "ETag" to etag)
        if (partial) h["Content-Range"] = "bytes $from-${data.size - 1}/${data.size}"
        val stream: InputStream = failAfter.remove(path)?.let { limit -> Breaking(body, limit) } ?: ByteArrayInputStream(body)
        val g = gate
        val gated = if (g != null && g.first == path) Gated(stream, g.second) else stream
        return response(if (partial) 206 else 200, h, gated)
    }

    private fun response(code: Int, headers: Map<String, String>, body: ByteArray) = response(code, headers, ByteArrayInputStream(body))

    private fun response(code: Int, headers: Map<String, String>, body: InputStream) = object : MediaResponse {
        override val status = code
        override fun header(name: String) = headers.entries.firstOrNull { it.key.equals(name, true) }?.value
        override val body = body
        override fun close() = body.close()
    }

    private class Breaking(data: ByteArray, private val limit: Long) : InputStream() {
        private val inner = ByteArrayInputStream(data)
        private var read = 0L
        override fun read(): Int = throw UnsupportedOperationException()
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (read >= limit) throw IOException("connection reset")
            val n = inner.read(b, off, minOf(len.toLong(), limit - read).toInt())
            if (n > 0) read += n
            return n
        }
    }

    /** Waits for the latch before the first byte; closing ends the wait with an error. */
    private class Gated(private val inner: InputStream, private val latch: java.util.concurrent.CountDownLatch) : InputStream() {
        @Volatile private var closed = false
        override fun read(): Int = throw UnsupportedOperationException()
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            while (!latch.await(20, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                if (closed) throw IOException("closed")
            }
            return inner.read(b, off, len)
        }
        override fun close() {
            closed = true
            inner.close()
        }
    }
}

class FakeClock(var now: Long = 1_800_000_000_000L, var run: String = "run-1", var elapsed: Long = 1_000) : OfflineClock {
    override fun nowMs() = now
    override fun mono() = MonoStamp(run, elapsed)
}

object OfflineFixtures {
    const val SECOND_USER = "11111111-1111-1111-1111-111111111112"

    fun session(api: FakeApiClient, user: String = Ids.USER, server: String = "server-1") =
        Session(StoredServer(server, "Test server", api.baseUrl!!), StoredUser(user, "tester"), api)

    fun user(download: Boolean = true, transcode: Boolean = true) = """
        {"Name":"tester","Id":"${Ids.USER}","HasPassword":true,"HasConfiguredPassword":true,"HasConfiguredEasyPassword":false,
         "Policy":{"IsAdministrator":false,"IsHidden":true,"EnableCollectionManagement":false,"EnableSubtitleManagement":false,
         "EnableLyricManagement":false,"IsDisabled":false,"EnableUserPreferenceAccess":true,"EnableRemoteControlOfOtherUsers":false,
         "EnableSharedDeviceControl":false,"EnableRemoteAccess":true,"EnableLiveTvManagement":false,"EnableLiveTvAccess":false,
         "EnableMediaPlayback":true,"EnableAudioPlaybackTranscoding":true,"EnableVideoPlaybackTranscoding":$transcode,
         "EnablePlaybackRemuxing":true,"ForceRemoteSourceTranscoding":false,"EnableContentDeletion":false,
         "EnableContentDownloading":$download,"EnableSyncTranscoding":true,"EnableMediaConversion":true,
         "EnableAllDevices":true,"EnableAllChannels":true,"EnableAllFolders":true,"InvalidLoginAttemptCount":0,
         "LoginAttemptsBeforeLockout":-1,"MaxActiveSessions":0,"EnablePublicSharing":false,"RemoteClientBitrateLimit":0,
         "AuthenticationProviderId":"a","PasswordResetProviderId":"p","SyncPlayAccess":"None"}}
    """.trimIndent()

    private fun stream(type: String, index: Int, extra: String) = """
        {"Type":"$type","Index":$index,"IsInterlaced":false,"IsDefault":false,"IsForced":false,"IsHearingImpaired":false,
         "IsExternal":false,"IsTextSubtitleStream":false,"SupportsExternalStream":false,$extra}
    """.trimIndent()

    fun source(size: Long, container: String = "mkv", runTicks: Long = 14_400_000_000) = """
        {"Protocol":"File","Id":"$SOURCE_ID","Type":"Default","Container":"$container","Size":$size,"Bitrate":8000000,
         "IsRemote":false,"ReadAtNativeFramerate":false,"IgnoreDts":false,"IgnoreIndex":false,"GenPtsInput":false,
         "SupportsTranscoding":true,"SupportsDirectStream":true,"SupportsDirectPlay":true,"IsInfiniteStream":false,
         "RequiresOpening":false,"RequiresClosing":false,"RequiresLooping":false,"SupportsProbing":true,
         "TranscodingSubProtocol":"http","HasSegments":false,"RunTimeTicks":$runTicks,"DefaultAudioStreamIndex":2,
         "MediaStreams":[
           ${stream("Video", 0, "\"Codec\":\"h264\"")},
           ${stream("Audio", 1, "\"Codec\":\"dts\",\"Language\":\"eng\"")},
           {"Type":"Audio","Index":2,"Codec":"ac3","Language":"ger","IsInterlaced":false,"IsDefault":true,"IsForced":false,
            "IsHearingImpaired":false,"IsExternal":false,"IsTextSubtitleStream":false,"SupportsExternalStream":false},
           ${stream("Subtitle", 3, "\"Codec\":\"PGSSUB\",\"Language\":\"ger\"")},
           {"Type":"Subtitle","Index":4,"Codec":"subrip","Language":"eng","IsInterlaced":false,"IsDefault":false,"IsForced":false,
            "IsHearingImpaired":false,"IsExternal":true,"IsTextSubtitleStream":true,"SupportsExternalStream":true}
         ]}
    """.trimIndent()

    fun item(
        id: String,
        type: String = "Movie",
        size: Long = 1000,
        canDownload: Boolean = true,
        index: Int? = null,
        seasonId: String? = null,
        container: String = "mkv",
    ) = """
        {"Name":"Title ${id.takeLast(2)}","Id":"$id","Type":"$type","RunTimeTicks":14400000000,"CanDownload":$canDownload,
         "LocationType":"FileSystem","ProductionYear":2019,"Overview":"Text",
         ${if (type == "Episode") "\"SeriesId\":\"${Ids.SERIES}\",\"SeriesName\":\"Test Show\",\"SeasonId\":\"${seasonId ?: Ids.SEASON1}\",\"SeasonName\":\"Season 1\",\"ParentIndexNumber\":1,\"IndexNumber\":${index ?: 1}," else ""}
         "MediaSources":[${source(size, container)}]}
    """.trimIndent()

    fun episodes(vararg items: String) = """{"Items":[${items.joinToString(",")}],"TotalRecordCount":${items.size},"StartIndex":0}"""

    fun bytes(n: Int, seed: Int = 7): ByteArray = ByteArray(n) { ((it * 31 + seed) and 0xff).toByte() }

    fun downloadPath(id: String) = "/Items/$id/Download"
    fun imagePath(id: String) = "/Items/$id/Images/Primary"
    fun subtitlePath(id: String, index: Int, format: String) = "/Videos/$id/$SOURCE_ID/Subtitles/$index/Stream.$format"
    fun streamPath(id: String) = "/Videos/$id/stream.ts"

    /** Every regular file below [dir] as text, to check that no secret was written anywhere. */
    fun allText(dir: Path): String = Files.walk(dir).use { paths ->
        paths.filter { Files.isRegularFile(it) }.map { String(Files.readAllBytes(it), Charsets.ISO_8859_1) }.toList().joinToString("\n")
    }
}
