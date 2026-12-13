package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own test for the phone settings (feature parity with the TV), not from Wholphin.

import com.github.damontecres.wholphin.data.model.HomePageSettings
import com.github.damontecres.wholphin.data.model.HomeRowConfig
import com.github.damontecres.wholphin.data.model.HomeRowViewOptions
import com.github.damontecres.wholphin.preferences.AppPreference
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.PlayerBackend
import com.github.damontecres.wholphin.preferences.UserProfileSettings
import com.github.damontecres.wholphin.preferences.updatePlaybackPreferences
import com.github.damontecres.wholphin.ui.AspectRatio
import com.github.damontecres.wholphin.ui.main.settings.MoveDirection
import com.github.damontecres.wholphin.ui.preferences.user.PreferredLanguageType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class HandyEinstellungenTest {
    // ------------------------------------------------ slider

    @Test
    fun `manual skips share twelve positions and keep independent defaults and values`() {
        val forward = AppPreference.SkipForward
        val back = AppPreference.SkipBack
        assertEquals(30L, forward.defaultValue)
        assertEquals(10L, back.defaultValue)
        val legacy = AppPreferences.getDefaultInstance().updatePlaybackPreferences {
            skipForwardMs = 300_000
            skipBackMs = 65_000
        }
        for (p in listOf(forward, back)) {
            assertEquals(5L, p.min)
            assertEquals(60L, p.max)
            assertEquals(5, p.interval)
            assertEquals(10, schiebeSchritte(p.min, p.max, p.interval))
            assertEquals(60L, p.getter(legacy))
            for (seconds in 5L..60L step 5) {
                val saved = p.setter(legacy, seconds)
                assertEquals(seconds, p.getter(saved))
                assertEquals(60L, (if (p == forward) back else forward).getter(saved))
            }
        }
    }

    @Test
    fun `slider without room has no steps`() {
        assertEquals(0, schiebeSchritte(5, 5, 1))
        assertEquals(0, schiebeSchritte(0, 10, 0))
        assertEquals(0, schiebeSchritte(0, 1, 1))
    }

    @Test
    fun `slider positions snap to the interval and stay in range`() {
        assertEquals(30L, aufRaster(31.9f, 5, 300, 5))
        assertEquals(35L, aufRaster(32.6f, 5, 300, 5))
        assertEquals(5L, aufRaster(-3f, 5, 300, 5))
        assertEquals(300L, aufRaster(999f, 5, 300, 5))
        assertEquals(7L, aufRaster(7.2f, 0, 10, 0))
    }

    // ------------------------------------------------ choices

    @Test
    fun `phone offers every player except the external one`() {
        val namen = sichtbareWahl(4, ::handyBackendErlaubt).map { PlayerBackend.forNumber(it) }
        assertEquals(listOf(PlayerBackend.EXO_PLAYER, PlayerBackend.MPV, PlayerBackend.PREFER_MPV), namen)
        assertFalse(handyBackendErlaubt(99))
    }

    @Test
    fun `player sections follow the backend`() {
        assertEquals(true to false, spielerBereiche(PlayerBackend.EXO_PLAYER))
        assertEquals(false to true, spielerBereiche(PlayerBackend.MPV))
        assertEquals(true to true, spielerBereiche(PlayerBackend.PREFER_MPV))
    }

    // ------------------------------------------------ account

    @Test
    fun `profile protection prefers login over PIN`() {
        assertEquals(SCHUTZ_KEINER, profilSchutz(hatPin = false, anmeldungNoetig = false))
        assertEquals(SCHUTZ_PIN, profilSchutz(hatPin = true, anmeldungNoetig = false))
        assertEquals(SCHUTZ_ANMELDUNG, profilSchutz(hatPin = true, anmeldungNoetig = true))
    }

    @Test
    fun `quick connect code is six digits`() {
        assertTrue(quickConnectCodeGueltig("123456"))
        assertTrue(quickConnectCodeGueltig(" 123456 "))
        assertFalse(quickConnectCodeGueltig("12345"))
        assertFalse(quickConnectCodeGueltig("12345a"))
        assertFalse(quickConnectCodeGueltig("1234567"))
    }

    @Test
    fun `megabytes are rounded down and never negative`() {
        assertEquals(0L, megabyte(-5))
        assertEquals(1L, megabyte(AppPreference.MEGA_BIT * 3 / 2))
        assertEquals(200L, megabyte(200 * AppPreference.MEGA_BIT))
    }

    // ------------------------------------------------ PIN

    @Test
    fun `keypad adds digits, deletes, and stops at the maximum`() {
        assertEquals("1", pinTaste("", '1'))
        assertEquals("12", pinTaste("1", '2'))
        assertEquals("1", pinTaste("12", PIN_LOESCHEN))
        assertEquals("", pinTaste("", PIN_LOESCHEN))
        assertEquals("12", pinTaste("12", 'U'))
        val voll = "1".repeat(PIN_MAX)
        assertEquals(voll, pinTaste(voll, '3'))
        // A longer stored PIN can be typed up to its own length.
        assertEquals(voll + "3", pinTaste(voll, '3', PIN_MAX + 2))
    }

    @Test
    fun `PIN check works key by key like the TV`() {
        assertEquals(PinErgebnis.WEITER, pinPruefen("12", "1234"))
        assertEquals(PinErgebnis.RICHTIG, pinPruefen("1234", "1234"))
        assertEquals(PinErgebnis.FALSCH, pinPruefen("1235", "1234"))
        // A TV PIN with arrows can never be typed on the keypad
        assertEquals(PinErgebnis.FALSCH, pinPruefen("1234", "12UD"))
    }

    @Test
    fun `new PIN needs four digits`() {
        assertEquals(NeuePin.ZU_KURZ, neuePinPruefen("123"))
        assertEquals(NeuePin.OK, neuePinPruefen("1234"))
    }

    // ------------------------------------------------ languages

    private val sprachen =
        listOf(
            PreferredLanguageType.ServerProfile("German"),
            PreferredLanguageType.AnyLanguage,
            PreferredLanguageType.Divider,
            PreferredLanguageType.Language("deu", "German"),
            PreferredLanguageType.Language("eng", "English"),
            PreferredLanguageType.Language("jpn", "Japanese"),
        )

    @Test
    fun `empty filter keeps all options`() {
        assertEquals(sprachen, sprachenFiltern(sprachen, " "))
    }

    @Test
    fun `filter matches name or code, only real languages`() {
        assertEquals(listOf("eng"), sprachenFiltern(sprachen, "engl").map { (it as PreferredLanguageType.Language).iso })
        assertEquals(listOf("jpn"), sprachenFiltern(sprachen, "JPN").map { (it as PreferredLanguageType.Language).iso })
        assertEquals(listOf("deu"), sprachenFiltern(sprachen, "germ").map { (it as PreferredLanguageType.Language).iso })
    }

    @Test
    fun `language options map to the stored values`() {
        assertEquals(UserProfileSettings.USE_USER_PROFILE, sprachWert(PreferredLanguageType.ServerProfile(null)))
        assertEquals(UserProfileSettings.PREFER_ANY_LANGUAGE, sprachWert(PreferredLanguageType.AnyLanguage))
        assertEquals("deu", sprachWert(PreferredLanguageType.Language("deu", "German")))
        assertNull(sprachWert(PreferredLanguageType.Divider))
    }

    // ------------------------------------------------ home rows

    @Test
    fun `continue watching rows can be combined or split`() {
        assertEquals(WeiterArt.EINZELN, weiterArt(HomeRowConfig.ContinueWatching()))
        assertEquals(WeiterArt.EINZELN, weiterArt(HomeRowConfig.NextUp()))
        assertEquals(WeiterArt.KOMBINIERT, weiterArt(HomeRowConfig.ContinueWatchingCombined()))
        assertEquals(WeiterArt.KEINE, weiterArt(HomeRowConfig.Genres(UUID.randomUUID())))
    }

    @Test
    fun `wide images switch items and episodes separately`() {
        val start = HomeRowViewOptions()
        val breit = mitBreitenBildern(start, folgen = false, breit = true)
        assertEquals(AspectRatio.WIDE, breit.aspectRatio)
        assertEquals(start.episodeAspectRatio, breit.episodeAspectRatio)
        assertTrue(breiteBilder(breit, folgen = false))
        assertFalse(breiteBilder(breit, folgen = true))

        val folgen = mitBreitenBildern(breit, folgen = true, breit = true)
        assertTrue(breiteBilder(folgen, folgen = true))
        assertEquals(AspectRatio.TALL, mitBreitenBildern(folgen, folgen = false, breit = false).aspectRatio)
    }

    @Test
    fun `rows move only inside the list`() {
        assertNull(verschobenNach(0, 3, MoveDirection.UP))
        assertEquals(0, verschobenNach(1, 3, MoveDirection.UP))
        assertEquals(2, verschobenNach(1, 3, MoveDirection.DOWN))
        assertNull(verschobenNach(2, 3, MoveDirection.DOWN))
        assertNull(verschobenNach(5, 3, MoveDirection.UP))
    }

    @Test
    fun `home settings count as saved after a save on the page`() {
        val a = HomePageSettings(listOf(HomeRowConfig.ContinueWatching()), 1)
        val b = HomePageSettings(listOf(HomeRowConfig.NextUp()), 1)
        assertFalse(startseiteUngespeichert(null, b))
        assertFalse(startseiteUngespeichert(b, b))
        assertTrue(startseiteUngespeichert(a, b))
        assertFalse(startseiteUngespeichert(a, a))
        assertTrue(startseiteUngespeichert(b, a))
    }
}
