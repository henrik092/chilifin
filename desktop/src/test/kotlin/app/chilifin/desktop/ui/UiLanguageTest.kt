package app.chilifin.desktop.ui

import app.chilifin.shared.store.AppSettings
import app.chilifin.shared.store.MemorySettingsStore
import app.chilifin.shared.store.PlaybackSettings
import app.chilifin.shared.store.SettingsStore
import app.chilifin.shared.store.StoredAccounts
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class UiLanguageTest {
    private class CountingStore(
        initial: AppSettings? = AppSettings(deviceId = "pc-1"),
        private val failOnSave: Boolean = false,
    ) : SettingsStore {
        private val backing = MemorySettingsStore(settings = initial)
        var saveCount = 0
            private set

        override fun loadSettings(): AppSettings? = backing.loadSettings()

        override fun saveSettings(settings: AppSettings) {
            saveCount++
            if (failOnSave) throw IOException("disk full")
            backing.saveSettings(settings)
        }

        override fun loadToken(): String? = backing.loadToken()
        override fun saveToken(token: String?) = backing.saveToken(token)
        override fun loadAccounts(): StoredAccounts = backing.loadAccounts()
        override fun saveAccounts(accounts: StoredAccounts) = backing.saveAccounts(accounts)
    }

    @Test
    fun `stored values and cli flags parse with safe fallbacks`() {
        assertEquals(UiLanguage.SYSTEM, UiLanguage.fromStored(null))
        assertEquals(UiLanguage.SYSTEM, UiLanguage.fromStored(""))
        assertEquals(UiLanguage.SYSTEM, UiLanguage.fromStored("  "))
        assertEquals(UiLanguage.SYSTEM, UiLanguage.fromStored("xx"))
        assertEquals("fr", UiLanguage.fromStored("fr-CA").storedCode)
        assertEquals("zh-TW", UiLanguage.fromStored("zh-Hant-HK").storedCode)
        assertEquals("zh-CN", UiLanguage.fromStored("zh-Hans").storedCode)
        assertEquals("zh-CN", UiLanguage.fromStored("zh-Hans-HK").storedCode)
        assertEquals("en-GB", UiLanguage.fromStored("en-GB-u-hc-h12").storedCode)
        assertEquals("pt-BR", UiLanguage.fromStored("pt_BR").storedCode)
        assertEquals("pt", UiLanguage.fromStored("pt-PT").storedCode)
        assertEquals("nb-NO", UiLanguage.fromStored("nb").storedCode)
        assertEquals(UiLanguage.GERMAN, UiLanguage.fromStored("de"))
        assertEquals(UiLanguage.GERMAN, UiLanguage.fromStored("DE-AT"))
        assertEquals(UiLanguage.ENGLISH, UiLanguage.fromStored("en"))
        assertEquals(UiLanguage.ENGLISH, UiLanguage.fromStored("en_US"))

        assertNull(UiLanguage.fromCliFlag(null))
        assertNull(UiLanguage.fromCliFlag(""))
        assertNull(UiLanguage.fromCliFlag("   "))
        assertEquals(UiLanguage.GERMAN, UiLanguage.fromCliFlag("de"))
        assertEquals(UiLanguage.GERMAN, UiLanguage.fromCliFlag("de-DE"))
        assertEquals(UiLanguage.ENGLISH, UiLanguage.fromCliFlag("en"))
        assertEquals(UiLanguage.ENGLISH, UiLanguage.fromCliFlag("xx"))
        assertEquals("fr", UiLanguage.fromCliFlag("fr")?.storedCode)
    }

    @Test
    fun `initial read follows saved setting or system default without writing to disk`() {
        val legacyStore = CountingStore(AppSettings(deviceId = "pc-1", uiLanguage = null))
        val germanSystem = DesktopUiLanguage(legacyStore, systemLanguage = { "de" })
        assertEquals(UiLanguage.SYSTEM, germanSystem.saved)
        assertEquals(UiLanguage.SYSTEM, germanSystem.active)
        assertFalse(germanSystem.isOverridden)
        assertFalse(germanSystem.needsSetup)
        assertSame(GermanStrings, germanSystem.strings)
        assertEquals(0, legacyStore.saveCount)

        val englishSystem = DesktopUiLanguage(legacyStore, systemLanguage = { "en" })
        assertSame(EnglishStrings, englishSystem.strings)
        assertEquals(0, legacyStore.saveCount)

        val savedEnglishStore = CountingStore(AppSettings(deviceId = "pc-1", uiLanguage = "en"))
        val savedEnglish = DesktopUiLanguage(savedEnglishStore, systemLanguage = { "de" })
        assertEquals(UiLanguage.ENGLISH, savedEnglish.saved)
        assertSame(EnglishStrings, savedEnglish.strings)
        assertEquals(0, savedEnglishStore.saveCount)
    }

    @Test
    fun `cli lang flag overrides temporarily without overwriting saved setting`() {
        val store = CountingStore(AppSettings(deviceId = "pc-1", uiLanguage = "de"))
        val state = DesktopUiLanguage(
            store = store,
            initialOverride = UiLanguage.fromCliFlag("en"),
            systemLanguage = { "de" },
        )

        assertTrue(state.isOverridden)
        assertEquals(UiLanguage.GERMAN, state.saved)
        assertEquals(UiLanguage.ENGLISH, state.active)
        assertSame(EnglishStrings, state.strings)
        assertEquals(0, store.saveCount)
        assertEquals("de", store.loadSettings()?.uiLanguage)

        // Restarting without --lang still uses the saved language.
        val restarted = DesktopUiLanguage(store = store, initialOverride = null, systemLanguage = { "en" })
        assertFalse(restarted.isOverridden)
        assertEquals(UiLanguage.GERMAN, restarted.active)
        assertSame(GermanStrings, restarted.strings)
    }

    @Test
    fun `selecting a language updates strings immediately, clears cli override, and preserves other settings`() {
        val playback = PlaybackSettings(bitrateMbps = 12, autoPlayNext = false)
        val store = CountingStore(
            AppSettings(
                deviceId = "pc-1",
                volume = 55,
                themes = mapOf("s:u" to "RED"),
                playback = playback,
                uiLanguage = "de",
            ),
        )
        val state = DesktopUiLanguage(
            store = store,
            initialOverride = UiLanguage.ENGLISH,
            systemLanguage = { "en" },
        )

        assertTrue(state.select(UiLanguage.ENGLISH))
        assertFalse(state.isOverridden)
        assertEquals(UiLanguage.ENGLISH, state.saved)
        assertEquals(UiLanguage.ENGLISH, state.active)
        assertSame(EnglishStrings, state.strings)
        assertEquals("en", store.loadSettings()?.uiLanguage)

        assertTrue(state.select(UiLanguage.GERMAN))
        assertEquals(UiLanguage.GERMAN, state.active)
        assertSame(GermanStrings, state.strings)
        assertEquals("de", store.loadSettings()?.uiLanguage)

        assertTrue(state.select(UiLanguage.SYSTEM))
        assertEquals(UiLanguage.SYSTEM, state.active)
        assertSame(EnglishStrings, state.strings)
        val finalSettings = store.loadSettings()!!
        assertNull(finalSettings.uiLanguage)
        assertEquals(55, finalSettings.volume)
        assertEquals(mapOf("s:u" to "RED"), finalSettings.themes)
        assertEquals(playback, finalSettings.playback)
    }

    @Test
    fun `failed save leaves active language and cli override unchanged`() {
        val store = CountingStore(AppSettings(deviceId = "pc-1", uiLanguage = "de"), failOnSave = true)
        val state = DesktopUiLanguage(store, initialOverride = UiLanguage.ENGLISH, systemLanguage = { "de" })

        assertFalse(state.select(UiLanguage.SYSTEM))
        assertTrue(state.isOverridden)
        assertEquals(UiLanguage.GERMAN, state.saved)
        assertEquals(UiLanguage.ENGLISH, state.active)
        assertSame(EnglishStrings, state.strings)
    }

    @Test
    fun `picker uses native names and translates the system option`() {
        val de = uiLanguageStrings(GermanStrings)
        assertEquals("Oberflächensprache", de.heading)
        assertEquals("Systemstandard", de.optionName(UiLanguage.SYSTEM))
        assertEquals("Deutsch", de.optionName(UiLanguage.GERMAN))
        assertEquals("English", de.optionName(UiLanguage.ENGLISH))

        val en = uiLanguageStrings(EnglishStrings)
        assertEquals("Interface language", en.heading)
        assertEquals("System default", en.optionName(UiLanguage.SYSTEM))
        assertEquals("Deutsch", en.optionName(UiLanguage.GERMAN))
        assertEquals("English", en.optionName(UiLanguage.ENGLISH))
    }

    @Test
    fun `every native name and catalog is available and resolves to its own language`() {
        assertTrue(UiLanguage.languages.size > 40)
        assertEquals(UiLanguage.languages.size, UiLanguage.languages.map { it.storedCode }.distinct().size)
        for (language in UiLanguage.languages) {
            assertTrue(language.nativeName.isNotBlank())
            val s = language.resolveStrings()
            assertEquals(language.storedCode, s.code)
            assertTrue(uiLanguageStrings(s).choose.isNotBlank())
            assertTrue(uiLanguageStrings(s).continueLabel.isNotBlank())
            assertTrue(s.signInTo("Server {0} $1").contains("Server {0} $1"), s.code)
            assertEquals("Missing label", language.text("Missing label"))
        }
        assertEquals("Accueil", stringsFor("fr-CA").home)
        assertEquals("Français", UiLanguage.fromStored("fr").nativeName)
        assertSame(EnglishStrings, stringsFor("xx"))
    }

    @Test
    fun `setup is retried after cancellation or write failure and stays local`() {
        val fresh = AppSettings(deviceId = "pc", languageSetupPending = true)
        val store = CountingStore(fresh, failOnSave = true)
        val state = DesktopUiLanguage(store, systemLanguage = { "fr-CA" })
        assertTrue(state.needsSetup)
        assertEquals("fr", state.strings.code)
        assertFalse(state.select(UiLanguage.ENGLISH))
        assertTrue(state.needsSetup)
        assertEquals(fresh, store.loadSettings())
        assertFalse(DesktopUiLanguage(store, initialOverride = UiLanguage.GERMAN).needsSetup)
        assertTrue(DesktopUiLanguage(store).needsSetup)
    }
}
