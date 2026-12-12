package com.github.damontecres.wholphin.ui.chili

// ChiliFin: own self-update integration tests, not from Wholphin.

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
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
import java.io.File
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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
    private val packageManager = mockk<PackageManager>()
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
        every { context.packageManager } returns packageManager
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
    fun `F-Droid manages automatic updates and an explicit GitHub check still works`() = scope.runTest {
        val updater = updater()
        for (installer in listOf("org.fdroid.fdroid", "org.fdroid.basic")) {
            every { packageManager.getInstallSourceInfo(BuildConfig.APPLICATION_ID).installingPackageName } returns installer
            assertFalse(updater.automatischFaellig())
        }
        assertTrue(requests.isEmpty())
        offer(updater)
        assertEquals(1, requests.size)
    }

    @Test
    @Config(sdk = [28])
    @Suppress("DEPRECATION")
    fun `older Android also detects the F-Droid installer`() {
        every { packageManager.getInstallerPackageName(BuildConfig.APPLICATION_ID) } returns "org.fdroid.fdroid"
        assertFalse(updater().automatischFaellig())
    }

    @Test
    fun `direct and unknown installs keep checks with a twelve hour cooldown`() {
        val updater = updater()
        val prefs = mockk<SharedPreferences>()
        every { context.getSharedPreferences(any(), any()) } returns prefs
        every { prefs.getLong(any(), 0) } returns 0L
        every { packageManager.getInstallSourceInfo(BuildConfig.APPLICATION_ID).installingPackageName } returns null
        assertTrue(updater.automatischFaellig())
        every { packageManager.getInstallSourceInfo(BuildConfig.APPLICATION_ID).installingPackageName } returns "com.android.packageinstaller"
        assertTrue(updater.automatischFaellig())
        every { prefs.getLong(any(), 0) } returns System.currentTimeMillis()
        assertFalse(updater.automatischFaellig())
    }

    @Test
    fun `a second check cannot replace a download already in progress`() = scope.runTest {
        val updater = updater()
        offer(updater)
        updater.installieren()
        updater.manuell()
        updater.installieren()
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("/repos/henrik092/chilifin/releases/latest", "/app.apk"), requests)
        verify(exactly = 1) { context.startActivity(any()) }
    }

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
