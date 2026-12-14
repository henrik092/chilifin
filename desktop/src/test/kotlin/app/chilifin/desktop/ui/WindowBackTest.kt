package app.chilifin.desktop.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WindowBackTest {
    @Test
    fun `Escape dismisses the menu then the dialog and only then navigates back`() {
        val back = WindowBack()
        val dismissed = mutableListOf<String>()
        val closeDialog = back.register { dismissed.add("dialog") }
        val closeMenu = back.register { dismissed.add("menu") }
        assertTrue(back.dismiss())
        assertEquals(listOf("menu"), dismissed)
        closeMenu()
        assertTrue(back.dismiss())
        closeDialog()
        assertFalse(back.dismiss())
        assertEquals(listOf("menu", "dialog"), dismissed)
    }
}
