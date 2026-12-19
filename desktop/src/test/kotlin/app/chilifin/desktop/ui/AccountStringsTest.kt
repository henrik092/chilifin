package app.chilifin.desktop.ui

import app.chilifin.desktop.ui.screens.EnglishAccountStrings
import app.chilifin.desktop.ui.screens.GermanAccountStrings
import app.chilifin.desktop.ui.screens.accountStrings
import app.chilifin.desktop.ui.screens.describeAccountError
import app.chilifin.shared.auth.SignInError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AccountStringsTest {
    @Test
    fun `account texts follow the UI language`() {
        assertSame(GermanAccountStrings, accountStrings(GermanStrings))
        assertSame(EnglishAccountStrings, accountStrings(EnglishStrings))
    }

    @Test
    fun `account errors get their own message instead of a generic sign-in failure`() {
        val de = GermanAccountStrings
        assertEquals("Falsche PIN", describeAccountError(SignInError.WrongPin(), GermanStrings, de))
        assertEquals(GermanStrings.wrongCredentials, describeAccountError(SignInError.WrongCredentials(), GermanStrings, de))
        assertEquals(de.accountChanged, describeAccountError(SignInError.AccountChanged(), GermanStrings, de))
        assertEquals(de.codeInvalid, describeAccountError(SignInError.QuickConnectCodeInvalid(), GermanStrings, de))
        assertEquals(GermanStrings.quickConnectDisabled, describeAccountError(SignInError.QuickConnectDisabled(), GermanStrings, de))
        assertEquals(GermanStrings.serverUnreachable, describeAccountError(SignInError.Unreachable(), GermanStrings, de))
        assertEquals("Incorrect PIN", describeAccountError(SignInError.WrongPin(), EnglishStrings, EnglishAccountStrings))
    }

    @Test
    fun `refused sign-ins and failed saves say what happened in both languages`() {
        for ((strings, a) in listOf(GermanStrings to GermanAccountStrings, EnglishStrings to EnglishAccountStrings)) {
            assertEquals(a.accountLocked, describeAccountError(SignInError.AccountLocked(), strings, a))
            assertEquals(a.serverChanged, describeAccountError(SignInError.ServerChanged(), strings, a))
            assertEquals(a.storageFailed, describeAccountError(SignInError.StorageFailed(java.io.IOException("disk full")), strings, a))
        }
        assertEquals("Konnte auf diesem PC nicht speichern. Es wurde nichts geändert.", GermanAccountStrings.storageFailed)
        assertEquals("Could not save on this PC. Nothing was changed.", EnglishAccountStrings.storageFailed)
        assertTrue(GermanAccountStrings.accountsDamaged("/x/accounts.damaged-1.json").endsWith("/x/accounts.damaged-1.json"))
    }
}
