package app.chilifin.shared.offline

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OfflineRulesTest {
    private val hour = 36_000_000_000L

    @Test
    fun `progress follows Jellyfin's resume thresholds`() {
        assertEquals(0L to false, OfflineRules.evaluate(hour / 25, hour)) // 4 %
        assertEquals(hour / 2 to false, OfflineRules.evaluate(hour / 2, hour))
        assertEquals(0L to true, OfflineRules.evaluate(hour * 91 / 100, hour))
        // The end of a file that is too short does not mark the title watched.
        assertEquals(hour / 2 to false, OfflineRules.evaluate(hour / 2, hour, ended = true))
        assertEquals(0L to true, OfflineRules.evaluate(5, null, ended = true))
    }

    @Test
    fun `a short look at a watched title changes nothing`() {
        val watched = ProgressPoint("x", 0, played = true, at = 10, pending = false)
        assertNull(OfflineRules.nextPoint(watched, "x", 0, played = false, now = 20, mono = null))
        val next = OfflineRules.nextPoint(watched, "x", 100, played = false, now = 5, mono = null)!!
        // Later than the previous state even if the wall clock went back.
        assertEquals(11, next.at)
        assertTrue(next.pending)
    }

    @Test
    fun `last write wins and a newer server state is never overwritten`() {
        assertEquals(OfflineRules.SyncDecision.TAKE_SERVER, OfflineRules.syncDecision(100, pending = true, serverAt = 101))
        assertEquals(OfflineRules.SyncDecision.SEND, OfflineRules.syncDecision(100, pending = true, serverAt = 100))
        assertEquals(OfflineRules.SyncDecision.SEND, OfflineRules.syncDecision(100, pending = true, serverAt = null))
        assertEquals(OfflineRules.SyncDecision.NOTHING, OfflineRules.syncDecision(100, pending = false, serverAt = 50))
    }

    @Test
    fun `pending changes are dated on the server clock within the same run`() {
        val point = ProgressPoint("x", 1, false, at = 1_000_000, pending = true, mono = MonoStamp("run", 5_000))
        // Ten minutes later on the monotonic clock the server says 2_000_000 + 600_000.
        val sample = OfflineRules.ServerClockSample(MonoStamp("run", 605_000), 2_600_000)
        assertEquals(2_000_000, OfflineRules.syncTime(point, sample))
        // Another run (restart) or a small difference keeps the wall clock.
        assertEquals(1_000_000, OfflineRules.syncTime(point, sample.copy(local = MonoStamp("other", 605_000))))
        assertEquals(1_000_000, OfflineRules.syncTime(point, OfflineRules.ServerClockSample(MonoStamp("run", 605_000), 1_603_000)))
    }

    @Test
    fun `smaller must cover the runtime`() {
        val runtime = 10 * 60 * 10_000_000L
        assertTrue(OfflineRules.smallerComplete(590_000, runtime))
        assertFalse(OfflineRules.smallerComplete(580_000, runtime))
        assertFalse(OfflineRules.smallerComplete(null, runtime))
        // An unreadable conversion is never complete, a readable one without a known runtime is.
        assertFalse(OfflineRules.smallerComplete(null, null))
        assertTrue(OfflineRules.smallerComplete(1_000, null))
    }

    @Test
    fun `sizes and space`() {
        // One hour at the target bitrate plus TS overhead.
        assertTrue(kotlin.math.abs(OfflineRules.smallerBytes(hour, null)!! - 1_868_256_000) <= 1)
        // A source below the target keeps its bitrate.
        assertTrue(kotlin.math.abs(OfflineRules.smallerBytes(hour, 2_000_000)!! - 936_000_000) <= 1)
        assertFalse(OfflineRules.smallerSaves(1_000, 950))
        assertTrue(OfflineRules.enoughSpace(OfflineRules.RESERVE_BYTES + 10, 10))
        assertFalse(OfflineRules.enoughSpace(OfflineRules.RESERVE_BYTES + 9, 10))
    }

    @Test
    fun `only missing or failed downloads may be replaced`() {
        val e = OfflineEntry("a", "b", OfflineKind.MOVIE, "n", OfflineVariant.ORIGINAL)
        assertTrue(OfflineRules.mayReplace(null))
        assertTrue(OfflineRules.mayReplace(e.copy(state = OfflineState.FAILED)))
        OfflineState.entries.filter { it != OfflineState.FAILED }.forEach { assertFalse(OfflineRules.mayReplace(e.copy(state = it)), it.name) }
    }

    @Test
    fun `paths never come from the server`() {
        val a = OfflinePaths.accountFolder("server-1:11111111-1111-1111-1111-111111111111")
        assertEquals(32, a.length)
        assertTrue(a.all { it in '0'..'9' || it in 'a'..'f' })
        assertNotEquals(a, OfflinePaths.accountFolder("server-2:11111111-1111-1111-1111-111111111111"))
        assertEquals(a, OfflinePaths.accountFolder("server-1:11111111-1111-1111-1111-111111111111"))

        val dir = Path.of("/tmp/x")
        listOf("../a", "..", ".", "a/b", "a\\b", "C:x", "", "a\u0000").forEach { name ->
            assertFailsWith<IllegalArgumentException>(name) { OfflinePaths.inside(dir, name) }
        }
        assertEquals(dir.resolve("video.mkv"), OfflinePaths.inside(dir, "video.mkv"))

        assertEquals("mkv", OfflinePaths.videoExtension("mkv", OfflineVariant.ORIGINAL))
        assertEquals("mp4", OfflinePaths.videoExtension("mov,mp4,m4a", OfflineVariant.ORIGINAL))
        assertEquals("bin", OfflinePaths.videoExtension("../../etc", OfflineVariant.ORIGINAL))
        assertEquals("ts", OfflinePaths.videoExtension("mkv", OfflineVariant.SMALLER))
        assertFailsWith<IllegalArgumentException> { OfflinePaths.subtitleFile(1, "exe") }

        assertTrue(OfflinePaths.isUuid("77777777777777777777777777777701"))
        assertTrue(OfflinePaths.isUuid("55555555-5555-5555-5555-555555555501"))
        assertFalse(OfflinePaths.isUuid("../55555555-5555-5555-5555-55555555550"))
    }

    @Test
    fun `the authorization only goes to the server's own address`() {
        val base = "https://media.example.org:8920"
        assertTrue(OfflineUrls.sameOrigin("https://media.example.org:8920/Items/x/Download", base))
        assertTrue(OfflineUrls.sameOrigin("http://h/Items", "http://h:80/"))
        assertFalse(OfflineUrls.sameOrigin("https://other.example.org:8920/Items", base))
        assertFalse(OfflineUrls.sameOrigin("http://media.example.org:8920/Items", base))
        assertFalse(OfflineUrls.sameOrigin("https://media.example.org/Items", base))
        assertFalse(OfflineUrls.sameOrigin("https://user@media.example.org:8920/Items", base))
        assertFalse(OfflineUrls.sameOrigin("file:///etc/passwd", base))
        assertEquals(1000L, OfflineUrls.contentRangeTotal("bytes */1000"))
        assertEquals(100L, OfflineUrls.contentRangeStart("bytes 100-999/1000"))
    }

    @Test
    fun `MPEG-TS duration from the program clock`() {
        fun packet(pid: Int, pcr90k: Long): ByteArray {
            val p = ByteArray(188) { 0xff.toByte() }
            p[0] = 0x47
            p[1] = ((pid shr 8) and 0x1f).toByte()
            p[2] = (pid and 0xff).toByte()
            p[3] = 0x20 // adaptation field only
            p[4] = 7
            p[5] = 0x10 // PCR flag
            p[6] = (pcr90k shr 25).toByte()
            p[7] = (pcr90k shr 17).toByte()
            p[8] = (pcr90k shr 9).toByte()
            p[9] = (pcr90k shr 1).toByte()
            p[10] = ((pcr90k and 1) shl 7).toByte()
            return p
        }
        val head = packet(256, 90_000) + packet(256, 180_000) + packet(256, 270_000)
        val tail = byteArrayOf(1, 2, 3) + packet(256, 90_000 + 90_000 * 600) + packet(300, 1) + packet(256, 90_000 + 90_000 * 601)
        assertEquals(601_000, TsDuration.millis(head, tail))
        assertNull(TsDuration.millis(ByteArray(1000), tail))
    }
}
