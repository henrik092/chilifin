package com.github.damontecres.wholphin.ui.chili

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.pressKey
import androidx.core.os.LocaleListCompat
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.SetupLanguage
import com.github.damontecres.wholphin.data.applyProfileLanguage
import com.github.damontecres.wholphin.data.setupLanguage
import com.github.damontecres.wholphin.services.AppUpgradeHandler
import com.github.damontecres.wholphin.test.user
import com.github.damontecres.wholphin.ui.performClickEnter
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.configure
import com.github.damontecres.wholphin.util.reset
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class SetupLanguageTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `device variants prefer the matching script or region and unknown languages use English`() {
        val tags = appLanguageTags(context)
        assertEquals(tags.distinct(), tags)
        for (tag in tags) assertEquals(tag, suggestedLanguage(tags, Locale.forLanguageTag(tag)))
        assertEquals("pt-BR", suggestedLanguage(tags, Locale.forLanguageTag("pt-BR")))
        assertEquals("pt", suggestedLanguage(tags, Locale.forLanguageTag("pt-PT")))
        assertEquals("zh-TW", suggestedLanguage(tags, Locale.forLanguageTag("zh-Hant-HK")))
        assertEquals("zh-CN", suggestedLanguage(tags, Locale.forLanguageTag("zh-Hans-SG")))
        assertEquals("nb-NO", suggestedLanguage(tags, Locale.forLanguageTag("nb")))
        assertEquals("nb-NO", suggestedLanguage(tags, Locale.forLanguageTag("no-NO")))
        assertEquals("he", suggestedLanguage(tags, Locale.forLanguageTag("iw-IL")))
        assertEquals("id", suggestedLanguage(tags, Locale.forLanguageTag("in-ID")))
        assertEquals("en", suggestedLanguage(tags, Locale.forLanguageTag("zz")))
    }

    @Test
    fun `every setup choice has packaged translations for both Android interfaces`() {
        val tags = appLanguageTags(context)
        for (tag in tags) {
            val config = Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
            val localized = context.createConfigurationContext(config)
            val heading = localized.getString(R.string.chili_choose_language)
            assertTrue(tag, heading.isNotBlank())
            assertTrue(tag, localized.getString(R.string.chili_continue).isNotBlank())
            if (!tag.startsWith("en")) {
                assertNotEquals(tag, "Choose your language", heading)
                assertNotEquals(tag, "Which Jellyfin server do you want to connect to?", localized.getString(R.string.handy_which_server))
                assertNotEquals(tag, "Enter Server IP or URL", localized.getString(R.string.enter_server_url))
            }
        }
    }

    @Test
    fun `first run waits for confirmation and restores the language even before adding a server`() =
        runTest {
            WholphinDispatchers.configure(StandardTestDispatcher(testScheduler))
            try {
                assertFalse(SetupLanguage().prepare(context, false, null))
                assertNull(setupLanguage(context))
                val setup = SetupLanguage()
                assertFalse(setup.prepare(context, false, null))
                assertEquals(SetupLanguage.Phase.CHOOSING, setup.phase.value)
                assertFalse(setup.prepare(context, false, null))
                assertTrue(setup.prepare(context, false, "fr"))
                assertFalse(setup.prepare(context, false, "de"))
                assertEquals("fr", setupLanguage(context))
                assertEquals("Saison 2", context.uiString(R.string.season_number, 2))
                assertEquals("fr", AppCompatDelegate.getApplicationLocales().toLanguageTags())
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
                assertTrue(SetupLanguage().prepare(context, false, null))
                assertEquals("fr", AppCompatDelegate.getApplicationLocales().toLanguageTags())
                val profile = user(UUID.randomUUID())
                applyProfileLanguage(context, profile.copy(uiLanguage = "de"))
                assertTrue(SetupLanguage().prepare(context, true, null))
                assertEquals("de", AppCompatDelegate.getApplicationLocales().toLanguageTags())
                assertEquals("Anmeldung fehlgeschlagen", context.uiString(R.string.chili_sign_in_failed))
                applyProfileLanguage(context, profile)
                assertTrue(AppCompatDelegate.getApplicationLocales().isEmpty)
                applyProfileLanguage(context, null)
                assertEquals("fr", AppCompatDelegate.getApplicationLocales().toLanguageTags())
            } finally {
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
                WholphinDispatchers.reset()
            }
        }

    @Test
    fun `upgrade without a new setup preference preserves the system default`() =
        runTest {
            PreferenceManager.getDefaultSharedPreferences(context).edit()
                .putString(AppUpgradeHandler.VERSION_NAME_CURRENT_KEY, "1.1.2")
                .commit()
            val setup = SetupLanguage()
            assertTrue(setup.prepare(context, false, null))
            assertEquals(SetupLanguage.Phase.READY, setup.phase.value)
            assertNull(setupLanguage(context))
        }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30], qualifiers = "de-rDE-w960dp-h540dp")
class FirstLanguageScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @OptIn(ExperimentalTestApi::class)
    fun `TV remote starts on device language and can choose another one`() {
        var choice: String? = null
        compose.setContent { FirstLanguageScreen(false) { choice = it } }
        compose.onNodeWithText("Deutsch").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNode(isFocused()).performClickEnter()
        compose.runOnIdle {
            assertNotNull(choice)
            assertNotEquals("de", choice)
        }
    }

    @Test
    fun `phone previews and confirms a different language`() {
        var choice: String? = null
        compose.setContent { FirstLanguageScreen(true) { choice = it } }
        compose.onNodeWithText("Deutsch").assertIsSelected()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("English"))
        compose.onNodeWithText("English").performClick().assertIsSelected()
        compose.onNodeWithText("Choose your language").assertIsDisplayed()
        compose.runOnIdle { assertNull(choice) }
        compose.onNodeWithText("Continue").performClick()
        compose.runOnIdle { assertEquals("en", choice) }
    }
}
