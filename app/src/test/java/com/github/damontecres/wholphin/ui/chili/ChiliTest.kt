package com.github.damontecres.wholphin.ui.chili

// ChiliFin: own test for feedback, self-update and shake detection, not from Wholphin.

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.FileProvider
import com.github.damontecres.wholphin.BuildConfig
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.configure
import com.github.damontecres.wholphin.util.reset
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

class ChiliTest {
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

/** Exercises the production download/hash/install sequence without a server or Android installer. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [30])
class ChiliUpdateIntegrityTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val context = mockk<Context>(relaxed = true)
    private val requests = mutableListOf<String>()
    private val code = BuildConfig.VERSION_CODE + 100
    private val apkName = "chilifin-$code-universal.apk"
    private lateinit var cache: File
    private lateinit var apkUri: Uri

    @Before
    fun setup() {
        WholphinDispatchers.configure(dispatcher)
        cache = folder.newFolder()
        apkUri = Uri.parse("content://fixture.provider/$apkName")
        every { context.cacheDir } returns cache
        every { context.packageName } returns BuildConfig.APPLICATION_ID
        every { context.getSharedPreferences(any(), any()) } returns mockk<SharedPreferences>(relaxed = true)
        mockkStatic(FileProvider::class)
        every { FileProvider.getUriForFile(context, BuildConfig.APPLICATION_ID + ".provider", any()) } returns apkUri
    }

    @After
    fun tearDown() {
        unmockkStatic(FileProvider::class)
        WholphinDispatchers.reset()
    }

    private fun updater(
        digest: String? = SHA256_ABC,
        sums: String? = null,
    ): ChiliUpdate {
        val digestField = digest?.let { ",\"digest\":\"sha256:$it\"" }.orEmpty()
        val sumsAsset = sums?.let { ",{\"name\":\"SHA256SUMS\",\"browser_download_url\":\"https://example.invalid/SHA256SUMS\"}" }.orEmpty()
        val release = """{"tag_name":"chilifin-$code","assets":[{"name":"$apkName","browser_download_url":"https://example.invalid/app.apk"$digestField}$sumsAsset]}"""
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests.add(request.url.encodedPath)
            val body = when (request.url.encodedPath) {
                "/repos/henrik092/chilifin/releases/latest" -> release
                "/app.apk" -> "abc"
                "/SHA256SUMS" -> requireNotNull(sums)
                else -> error("Unexpected fixture request: ${request.url.encodedPath}")
            }
            // Return synthetic responses directly; never call chain.proceed or open a socket.
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody()).build()
        }.build()
        return ChiliUpdate(context, client, scope)
    }

    private fun offer(updater: ChiliUpdate) {
        updater.manuell()
        scope.testScheduler.advanceUntilIdle()
        assertTrue(updater.zustand.value is ChiliUpdate.Zustand.Angebot)
    }

    private fun downloadedApk() = File(cache, "updates/$apkName")

    @Test
    fun `a verified download hands the checked file to Android with read permission`() = scope.runTest {
        val updater = updater()
        offer(updater)
        updater.installieren()
        testScheduler.advanceUntilIdle()

        assertArrayEquals("abc".toByteArray(), downloadedApk().readBytes())
        verify(exactly = 1) { FileProvider.getUriForFile(context, BuildConfig.APPLICATION_ID + ".provider", downloadedApk()) }
        val intent = slot<Intent>()
        verify(exactly = 1) { context.startActivity(capture(intent)) }
        @Suppress("DEPRECATION")
        assertEquals(Intent.ACTION_INSTALL_PACKAGE, intent.captured.action)
        assertEquals(apkUri, intent.captured.data)
        assertTrue(intent.captured.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertTrue(intent.captured.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        // Keep the offer after handoff so installation can be retried after Android's permission page.
        assertTrue(updater.zustand.value is ChiliUpdate.Zustand.Angebot)
    }

    @Test
    fun `a checksum mismatch deletes the APK and never opens the installer`() = scope.runTest {
        val updater = updater(digest = "0".repeat(64))
        offer(updater)
        updater.installieren()
        testScheduler.advanceUntilIdle()

        assertTrue(updater.zustand.value is ChiliUpdate.Zustand.Fehler)
        assertFalse(downloadedApk().exists())
        verify(exactly = 0) { context.startActivity(any()) }
    }

    @Test
    fun `a missing checksum fails before downloading or opening the installer`() = scope.runTest {
        val updater = updater(digest = null)
        offer(updater)
        updater.installieren()
        testScheduler.advanceUntilIdle()

        assertTrue(updater.zustand.value is ChiliUpdate.Zustand.Fehler)
        assertFalse(requests.contains("/app.apk"))
        assertFalse(downloadedApk().exists())
        verify(exactly = 0) { context.startActivity(any()) }
    }

    @Test
    fun `an absent GitHub digest uses the checksum list before downloading`() = scope.runTest {
        val updater = updater(digest = null, sums = "$SHA256_ABC  $apkName\n")
        offer(updater)
        updater.installieren()
        testScheduler.advanceUntilIdle()

        assertEquals(listOf("/repos/henrik092/chilifin/releases/latest", "/SHA256SUMS", "/app.apk"), requests)
        assertArrayEquals("abc".toByteArray(), downloadedApk().readBytes())
        verify(exactly = 1) { context.startActivity(any()) }
        assertTrue(updater.zustand.value is ChiliUpdate.Zustand.Angebot)
    }

    companion object {
        // Known SHA-256 vector for the three bytes "abc".
        private const val SHA256_ABC = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    }
}
