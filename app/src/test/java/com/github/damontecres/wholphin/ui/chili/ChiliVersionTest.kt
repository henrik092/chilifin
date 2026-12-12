package com.github.damontecres.wholphin.ui.chili

import androidx.preference.PreferenceManager
import com.github.damontecres.wholphin.BuildConfig
import com.github.damontecres.wholphin.services.AppUpgradeHandler
import com.github.damontecres.wholphin.util.Version
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [30])
class ChiliVersionTest {
    @Test
    fun `upgrading an existing install keeps Wholphin migration history separate from the public version`() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val old = "1.1.2-0-g92423588"
        prefs.edit().putString("version.current.name", old).putLong("version.current.code", 2153).commit()
        val handler = AppUpgradeHandler(context, mockk(), mockk(), mockk(), mockk(), mockk(), mockk(), mockk())

        assertTrue(handler.needUpgrade())
        handler.run()
        assertFalse(handler.needUpgrade())
        assertEquals(old, prefs.getString("version.previous.name", null))
        assertEquals(BuildConfig.WHOLPHIN_VERSION, prefs.getString("version.current.name", null))
        assertEquals(Version.fromString(BuildConfig.WHOLPHIN_VERSION), handler.currentVersion)
        assertEquals(0, handler.currentVersion.numCommits)
        assertEquals("${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})", chiliVersionLabel)
    }
}
