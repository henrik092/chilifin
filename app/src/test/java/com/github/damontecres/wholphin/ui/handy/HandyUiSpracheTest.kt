package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own test for phone UI language selection, not from Wholphin.

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class HandyUiSpracheTest {
    @Test
    fun `language tags normalize cleanly and blank or undetermined tags mean system default`() {
        assertNull(normalisiereSprachTag(null))
        assertNull(normalisiereSprachTag(""))
        assertNull(normalisiereSprachTag("   "))
        assertNull(normalisiereSprachTag("und"))
        assertEquals("de", normalisiereSprachTag("de"))
        assertEquals("en", normalisiereSprachTag(" EN "))
        assertEquals("zh-CN", normalisiereSprachTag("zh_CN"))
        assertEquals("en-GB", normalisiereSprachTag("en-gb"))
    }

    @Test
    fun `selection check handles system default and case-insensitive language tags`() {
        assertTrue(istUiSpracheGewaehlt(null, null))
        assertTrue(istUiSpracheGewaehlt("", null))
        assertFalse(istUiSpracheGewaehlt("de", null))
        assertFalse(istUiSpracheGewaehlt(null, "de"))
        assertTrue(istUiSpracheGewaehlt("de", "DE"))
        assertTrue(istUiSpracheGewaehlt("zh_cn", "zh-CN"))
        assertFalse(istUiSpracheGewaehlt("de", "en"))
    }

    @Test
    fun `available languages put system default first, deduplicate, and include stored tag`() {
        val options =
            verfuegbareUiSprachen(
                tags = listOf("", "und", "en", "de", "DE", "fr", "zh-CN"),
                ausgewaehltTag = "ja",
                anzeigeLocale = Locale.GERMAN,
            )
        assertNull(options.first().tag)
        val tags = options.drop(1).map { it.tag }
        assertEquals(setOf("en", "de", "fr", "zh-CN", "ja"), tags.toSet())
        assertEquals(5, tags.size)

        val german = options.first { it.tag == "de" }
        assertEquals("Deutsch", german.eigenname)
        assertEquals("", german.zusatzname)

        val english = options.first { it.tag == "en" }
        assertEquals("English", english.eigenname)
        assertEquals("Englisch", english.zusatzname)
    }

    @Test
    fun `available languages show English subtitle when UI is English`() {
        val options =
            verfuegbareUiSprachen(
                tags = listOf("de", "en"),
                ausgewaehltTag = null,
                anzeigeLocale = Locale.ENGLISH,
            )
        val german = options.first { it.tag == "de" }
        assertEquals("Deutsch", german.eigenname)
        assertEquals("German", german.zusatzname)

        val english = options.first { it.tag == "en" }
        assertEquals("English", english.eigenname)
        assertEquals("", english.zusatzname)
    }

    @Test
    fun `filter matches native name, localized name, English name, tag, and system default`() {
        val options =
            verfuegbareUiSprachen(
                tags = listOf("de", "en", "fr", "zh-CN"),
                ausgewaehltTag = null,
                anzeigeLocale = Locale.GERMAN,
            )
        assertEquals(options, uiSprachenFiltern(options, "  ", "Systemstandard"))
        assertEquals(listOf("de"), uiSprachenFiltern(options, "German", "Systemstandard").map { it.tag })
        assertEquals(listOf("fr"), uiSprachenFiltern(options, "Franz", "Systemstandard").map { it.tag })
        assertEquals(listOf("zh-CN"), uiSprachenFiltern(options, "zh-cn", "Systemstandard").map { it.tag })
        assertEquals(listOf<String?>(null), uiSprachenFiltern(options, "Systemstandard", "Systemstandard").map { it.tag })
        assertEquals(listOf<String?>(null), uiSprachenFiltern(options, "system default", "Systemstandard").map { it.tag })
    }
}
