package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// STUB from the shared contract: Discover tab (Seerr), lane "discover and search".

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import kotlinx.serialization.Serializable

/** Root of the Discover tab. */
@Serializable
data object HandyEntdeckenZiel : HandyZiel.EigeneSeite {
    @Composable
    override fun Inhalt() {
        Text("Discover")
    }
}

/** Page to set up / change the Seerr server (opened from the settings). */
@Serializable
data object HandySeerrEinrichtenZiel : HandyZiel.EigeneSeite {
    @Composable
    override fun Inhalt() {
        Text("Seerr")
    }
}

/** true while a Seerr server is set up for the signed-in user (shows the Discover tab). */
@Composable
fun rememberSeerrAktiv(): Boolean = false
