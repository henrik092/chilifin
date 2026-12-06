package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// STUB from the shared contract: player for a queue (HandyZiel.AbspielenListe), lane "player".

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

@Composable
fun HandySpielerListe(ziel: HandyZiel.AbspielenListe) {
    Text(ziel.toString())
}
