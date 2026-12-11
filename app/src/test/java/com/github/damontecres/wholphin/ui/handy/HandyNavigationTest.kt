package com.github.damontecres.wholphin.ui.handy

import androidx.navigation3.runtime.NavKey
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HandyNavigationTest {
    @Test
    fun `a pending tab selection cannot pop the editor before confirmation`() {
        val stack = mutableListOf<NavKey>(HandyZiel.Start, HandyZiel.Einstellungen, HandyStartseiteAnpassenZiel)
        val navigator = HandyNavigator(stack, mockk())
        var requestedTab: HandyReiter? = null
        navigator.interceptHomeEditorTabs {
            requestedTab = it
            true
        }

        navigator.reiterWaehlen(HandyReiter.SUCHE)
        assertEquals(HandyReiter.SUCHE, requestedTab)
        assertEquals(listOf(HandyZiel.Start, HandyZiel.Einstellungen, HandyStartseiteAnpassenZiel), stack)

        // Dismissed the dialog, then confirmed a fresh request to return Home.
        requestedTab = null
        navigator.reiterWaehlen(HandyReiter.START)
        assertEquals(HandyReiter.START, requestedTab)
        navigator.leaveHomeEditor(requestedTab)
        assertEquals(listOf(HandyZiel.Start), stack)
    }

    @Test
    fun `Back from a newly opened tab cannot restore the discarded editor`() {
        val stack = mutableListOf<NavKey>(HandyZiel.Start, HandyZiel.Einstellungen, HandyStartseiteAnpassenZiel)
        val navigator = HandyNavigator(stack, mockk())
        var requestedTab: HandyReiter? = null
        navigator.interceptHomeEditorTabs {
            requestedTab = it
            true
        }

        navigator.reiterWaehlen(HandyReiter.SUCHE)
        assertEquals(HandyStartseiteAnpassenZiel, stack.last())

        navigator.leaveHomeEditor(requestedTab)
        assertEquals(HandyZiel.Suche, stack.last())
        navigator.zurueck()
        assertEquals(listOf(HandyZiel.Start, HandyZiel.Einstellungen), stack)
    }

    @Test
    fun `clean editors and other pages use the regular tab switch`() {
        val stack = mutableListOf<NavKey>(HandyZiel.Start, HandyZiel.Einstellungen, HandyStartseiteAnpassenZiel)
        val navigator = HandyNavigator(stack, mockk())
        var requestedTab: HandyReiter? = null
        val unregister = navigator.interceptHomeEditorTabs {
            requestedTab = it
            false
        }

        navigator.reiterWaehlen(HandyReiter.SUCHE)
        assertEquals(HandyReiter.SUCHE, requestedTab)
        assertEquals(HandyZiel.Suche, stack.last())
        requestedTab = null
        navigator.reiterWaehlen(HandyReiter.BIBLIOTHEK)
        assertNull(requestedTab)
        assertEquals(HandyZiel.Bibliotheken, stack.last())

        unregister()
        navigator.zurueck()
        navigator.zurueck()
        navigator.reiterWaehlen(HandyReiter.START)
        assertNull(requestedTab)
        assertEquals(listOf(HandyZiel.Start), stack)
    }
}
