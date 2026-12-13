package com.github.damontecres.wholphin.ui.chili

// ChiliFin: own test for feedback, self-update and shake detection, not from Wholphin.

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONArray
import org.json.JSONObject
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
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
        assertEquals("Build 2090", r.versionLabel)
        assertEquals("chilifin-2090-phone-arm64-v8a.apk", r.apkName)
        assertEquals("abcchilifin-2090-phone-arm64-v8a.apk", r.sha256)
        assertEquals("https://x/SHA256SUMS", r.sha256SummenUrl)
    }

    @Test
    fun `only show a release title matching the actual build`() {
        fun label(build: Int): String {
            val json = release("chilifin-2090", *alle).replaceFirst("{", """{"name":"ChiliFin 1.2.3 (Build $build)",""")
            return waehleRelease(json, listOf("arm64-v8a"))!!.versionLabel
        }
        assertEquals("1.2.3 (Build 2090)", label(2090))
        assertEquals("Build 2090", label(2091))
    }

    @Test
    fun `TV uses a stable official APK for its ABI and never the phone APK`() {
        val base = "https://github.com/henrik092/chilifin/releases/download/chilifin-2090/"
        val json = release("chilifin-2090", *alle)
            .replaceFirst("{", """{"draft":false,"prerelease":false,""")
            .replace("https://x/", base)
            .replace(Regex("sha256:abc[^\"]+"), "sha256:" + "a".repeat(64))
        fun tv(data: String, abi: String = "armeabi-v7a") = waehleRelease(data, listOf(abi), tv = true)
        assertEquals(alle[0], tv(json)?.apkName)
        for (primary in listOf("arm64-v8a", "x86_64")) {
            assertEquals(alle[2], waehleRelease(json, listOf(primary, "armeabi-v7a"), tv = true)?.apkName)
        }
        assertNull(tv(json.replace(alle[2], "other.apk"), "arm64-v8a"))
        assertNull(tv(json.replaceFirst("false", "true")))
        assertNull(tv(json.replace("prerelease\":false", "prerelease\":true")))
        assertNull(tv(json.replace(base, "https://example.invalid/")))
        assertNull(tv(json.replace("sha256:", "sha256:bad")))
        val fallback = json.replace("sha256:", "other:")
        assertEquals(base + "SHA256SUMS", tv(fallback)?.sha256SummenUrl)
        assertNull(tv(fallback.replace(base + "SHA256SUMS", "https://example.invalid/sums")))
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
    @Test
    fun `reports redact Jellyfin URL tokens and preserve useful URL parameters`() {
        val input = "url=https://example.invalid/Audio/id/universal?ApiKey=old-secret&codec=aac\n" +
            "image?api_key=image-secret&width=100\nsocket?access_token=socket-secret"
        val output = berichtBereinigen(input)
        listOf("old-secret", "image-secret", "socket-secret").forEach { assertTrue(!output.contains(it)) }
        assertTrue(output.contains("?ApiKey=[REDACTED]&codec=aac"))
        assertTrue(output.contains("&width=100"))
    }

    @Test
    fun `reports redact authorization headers and standalone current tokens`() {
        val input = "Authorization: MediaBrowser Client=\"ChiliFin\", Token=\"old-secret\"\n" +
            "X-Emby-Token: header-secret\nAuthorization: Bearer bearer-secret\n" +
            "Authorization: Basic basic-secret\nexception: active-secret"
        val output = berichtBereinigen(input, "active-secret")
        listOf("old-secret", "header-secret", "bearer-secret", "basic-secret", "active-secret").forEach {
            assertTrue(!output.contains(it))
        }
        assertTrue(output.contains("Client=\"ChiliFin\""))
        assertTrue(output.contains("Token=\"[REDACTED]\""))
    }

    @Test
    fun `report redaction keeps ordinary diagnostics without an active token`() {
        val input = "Playback error: item=123, codec=hevc\nFrame dropped at 01:23\nSeek token: 5"
        assertEquals(input, berichtBereinigen(input))
        assertEquals(input, berichtBereinigen(input, ""))
    }

    @Test
    fun `reports redact JSON and encoded credentials while preserving value delimiters`() {
        val cases = listOf(
            """{"AccessToken":"secret"}""" to """{"AccessToken":"[REDACTED]"}""",
            """"api_key": "secret"""" to """"api_key": "[REDACTED]"""",
            """"Token" : "secret"""" to """"Token" : "[REDACTED]"""",
            "api_key%3Dsecret%26codec%3Dhevc" to "api_key%3D[REDACTED]%26codec%3Dhevc",
            "video%3Fapi_key%3Dsecret%26codec%3Dhevc" to "video%3Fapi_key%3D[REDACTED]%26codec%3Dhevc",
            "video%3Fcodec%3Dhevc%26api_key%3Dsecret" to "video%3Fcodec%3Dhevc%26api_key%3D[REDACTED]",
            "video%3Fapi_key%3Dfirst%26access_token%3Dsecond" to "video%3Fapi_key%3D[REDACTED]%26access_token%3D[REDACTED]",
            "api_key%3d%22secret%22" to "api_key%3d%22[REDACTED]%22",
            "X-Api-Key: secret" to "X-Api-Key: [REDACTED]",
            "ApiKey=secret)" to "ApiKey=[REDACTED])",
            "Token=secret;Other=1" to "Token=[REDACTED];Other=1",
            "Authorization: Bearer secret);Other=1" to "Authorization: Bearer [REDACTED]);Other=1",
        )
        cases.forEach { (input, expected) -> assertEquals(expected, berichtBereinigen(input)) }
    }


}

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [30])
class ChiliCrashPrivacyTest {
    @Test
    fun `crash redaction preserves nested JSON and removes credential values`() {
        val original = JSONObject()
            .put("LOGCAT", "url=https://example.invalid/video?ApiKey=url-secret&codec=hevc")
            .put("SHARED_PREFERENCES", JSONObject().put("accessToken", "old-secret").put("password", "password-secret").put("X-Api-Key", "seerr-secret"))
            .put("CUSTOM_DATA", JSONArray().put(JSONObject().put("Authorization", "Bearer header-secret")).put("active-secret").put(42).put(JSONObject.NULL))
        val clean = berichtWertBereinigen(original, "active-secret") as JSONObject
        val serialized = clean.toString()
        listOf("url-secret", "old-secret", "password-secret", "seerr-secret", "header-secret", "active-secret").forEach {
            assertTrue(!serialized.contains(it))
        }
        val parsed = JSONObject(serialized)
        assertTrue(parsed.getString("LOGCAT").contains("&codec=hevc"))
        assertEquals("[REDACTED]", parsed.getJSONObject("SHARED_PREFERENCES").getString("accessToken"))
        assertEquals(42, parsed.getJSONArray("CUSTOM_DATA").getInt(2))
        assertTrue(parsed.getJSONArray("CUSTOM_DATA").isNull(3))
        assertEquals("old-secret", original.getJSONObject("SHARED_PREFERENCES").getString("accessToken"))
    }
}
