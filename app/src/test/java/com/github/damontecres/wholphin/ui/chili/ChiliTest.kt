package com.github.damontecres.wholphin.ui.chili

// ChiliFin: own test for feedback, self-update and shake detection, not from Wholphin.

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ChiliTest {
    @Test
    fun `log buffer retains the latest 600 entries`() {
        val log = ChiliLogSpeicher()
        repeat(650) { log.hinzufuegen("entry $it") }
        val lines = log.text().lines()
        assertEquals(600, lines.size)
        assertTrue(lines.first().endsWith("entry 50"))
        assertTrue(lines.last().endsWith("entry 649"))
    }

    @Test
    fun `long log messages cannot grow the buffer beyond its text budget`() {
        val log = ChiliLogSpeicher()
        repeat(600) { log.hinzufuegen("x".repeat(100_000)) }
        log.hinzufuegen("latest")
        assertTrue(log.text().length <= ChiliLogSpeicher.MAX_ZEICHEN)
        assertTrue(log.text().contains("[truncated]"))
        assertTrue(log.text().endsWith("latest"))
    }

    @Test
    fun `log writes and snapshots are safe across worker threads`() {
        val log = ChiliLogSpeicher()
        val workers = Executors.newFixedThreadPool(4)
        try {
            val jobs = (1..4).map { worker ->
                workers.submit {
                    repeat(1_000) {
                        log.hinzufuegen("worker $worker entry $it")
                        assertTrue(log.text().length <= ChiliLogSpeicher.MAX_ZEICHEN)
                    }
                }
            }
            jobs.forEach { it.get(30, TimeUnit.SECONDS) }
            assertEquals(600, log.text().lines().size)
            assertTrue(log.text().lines().all { it.matches(Regex("\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\\.\\d{3} worker \\d entry \\d+")) })
        } finally {
            workers.shutdownNow()
        }
    }

    // ------------------------------------------------ self-update

    private fun asset(
        name: String,
        digest: String? = "sha256:abc$name",
    ) = """{"name":"$name","browser_download_url":"https://x/$name"${digest?.let { ",\"digest\":\"$it\"" } ?: ""}}"""

    private fun release(
        tag: String,
        vararg namen: String,
    ) = """{"tag_name":"$tag","assets":[${namen.joinToString(",") { asset(it) }}]}"""

    private val alle =
        arrayOf(
            "chilifin-2090-firetv-armeabi-v7a.apk",
            "chilifin-2090-phone-arm64-v8a.apk",
            "chilifin-2090-universal.apk",
            "SHA256SUMS",
        )

    @Test
    fun `phone with 64-bit ARM gets the phone APK and its digest`() {
        val r = waehleRelease(release("chilifin-2090", *alle), listOf("arm64-v8a", "armeabi-v7a"))!!
        assertEquals(2090, r.versionCode)
        assertEquals("chilifin-2090-phone-arm64-v8a.apk", r.apkName)
        assertEquals("abcchilifin-2090-phone-arm64-v8a.apk", r.sha256)
        assertEquals("https://x/SHA256SUMS", r.sha256SummenUrl)
    }

    @Test
    fun `other devices get the universal APK`() {
        val r = waehleRelease(release("chilifin-2090", *alle), listOf("x86_64"))!!
        assertEquals("chilifin-2090-universal.apk", r.apkName)
    }

    @Test
    fun `releases with another tag pattern or without a fitting APK are ignored`() {
        assertNull(waehleRelease(release("v1.2.0", *alle), listOf("arm64-v8a")))
        assertNull(waehleRelease(release("chilifin-2090", "chilifin-2090-firetv-armeabi-v7a.apk"), listOf("arm64-v8a")))
    }

    @Test
    fun `checksum list finds the line of the APK`() {
        val liste = "111  chilifin-2090-universal.apk\n222 *chilifin-2090-phone-arm64-v8a.apk\n"
        assertEquals("222", summeFuer(liste, "chilifin-2090-phone-arm64-v8a.apk"))
        assertNull(summeFuer(liste, "chilifin-2090-firetv-armeabi-v7a.apk"))
    }

    // ------------------------------------------------ feedback document (read by tools/feedback-holen.py)

    @Test
    fun `the feedback budget counts UTF-8 bytes and keeps the recent log`() {
        val d = feedbackDokument("ChiliFin feedback", null, null, "Grüße", null, "界😀".repeat(MAX_DOKUMENT / 3) + "END")
        assertTrue(d.toByteArray(Charsets.UTF_8).size <= MAX_DOKUMENT)
        assertTrue(d.contains("Grüße"))
        assertTrue(d.endsWith("END"))
        assertTrue(!d.contains('\uFFFD'))
    }

    @Test
    fun `an oversized screenshot is omitted so feedback can still be uploaded`() {
        val d = feedbackDokument("ChiliFin feedback", null, null, "Please fix playback", "A".repeat(MAX_DOKUMENT + 200_000), "last log line")
        assertTrue(d.toByteArray(Charsets.UTF_8).size <= MAX_DOKUMENT)
        assertTrue(d.contains("Please fix playback"))
        assertTrue(!d.contains("=== screenshot"))
        assertTrue(d.endsWith("last log line"))
    }

    @Test
    fun `an oversized message stays within the upload budget without broken Unicode`() {
        val d = feedbackDokument("ChiliFin feedback", null, null, "😀界".repeat(MAX_DOKUMENT / 3), null, "log")
        assertTrue(d.toByteArray(Charsets.UTF_8).size <= MAX_DOKUMENT)
        assertTrue(d.contains("=== message ===\n"))
        assertTrue(d.contains("\n\n=== log ===\n"))
        assertTrue(!d.contains('\uFFFD'))
    }

    @Test
    fun `feedback document has the sections the collector reads`() {
        val d = feedbackDokument("ChiliFin feedback\nmodel=x", "henrik", "Serie(id)", " Zu laut \n", "QUJD", "log line")
        assertTrue(d.startsWith("ChiliFin feedback\n"))
        assertTrue(d.contains("user=henrik\npage=Serie(id)\n"))
        assertTrue(d.contains("=== message ===\nZu laut\n"))
        assertTrue(d.contains("=== screenshot image/jpeg;base64 ===\nQUJD\n"))
        assertTrue(d.endsWith("=== log ===\nlog line"))
    }

    @Test
    fun `a long log is cut from the front so the document stays below the server limit`() {
        val log = "a".repeat(MAX_DOKUMENT) + "END"
        val d = feedbackDokument("ChiliFin feedback", null, null, "x", null, log)
        assertEquals(MAX_DOKUMENT, d.length)
        assertTrue(d.endsWith("END"))
    }

    // ------------------------------------------------ shake

    @Test
    fun `three strong jolts within a second are one shake, then it pauses`() {
        var n = 0
        val e = SchuettelErkenner { n++ }
        e.messwert(1.0f, 0) // normal movement
        e.messwert(3f, 100)
        e.messwert(3f, 400)
        assertEquals(0, n)
        e.messwert(3f, 700)
        assertEquals(1, n)
        // right after a shake: pause
        listOf(900L, 1100L, 1300L).forEach { e.messwert(3f, it) }
        assertEquals(1, n)
        // jolts too far apart do not count
        listOf(5_000L, 6_200L, 7_400L).forEach { e.messwert(3f, it) }
        assertEquals(1, n)
    }
}
