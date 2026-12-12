package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Player for a queue (HandyZiel.AbspielenListe): series, season, playlist, collection, shuffled
// or not. Wholphin's PlaybackViewModel builds the queue from Destination.PlaybackList (as on the
// TV); the page and the controls are the same as for a single item (StreamSpieler in
// HandySpieler.kt), including previous/next and the queue sheet.

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.github.damontecres.wholphin.ui.nav.Destination

@Composable
fun HandySpielerListe(
    ziel: HandyZiel.AbspielenListe,
    startViewModel: HandySpielerStartViewModel = hiltViewModel(),
) {
    // Same as HandySpieler: read the quality limit for the current network once, then start.
    LaunchedEffect(ziel) { startViewModel.vorbereitenListe() }
    val start by startViewModel.start.collectAsState()
    val navigator = handyNavigator()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val wert = start
        if (wert == null) {
            LifecycleEventEffect(Lifecycle.Event.ON_STOP) { navigator.spielerSchliessen(ziel) }
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        } else {
            val destination = remember(ziel, wert) { listenZiel(ziel, wert.limit) }
            StreamSpieler(destination) { navigator.spielerSchliessen(ziel) }
        }
    }
}

/**
 * Wholphin's destination for a queue, with the limit for the current network. `recursive = true`
 * as on the TV's collection pages (Wholphin's PlaylistCreator searches collections recursively
 * anyway).
 */
internal fun listenZiel(
    ziel: HandyZiel.AbspielenListe,
    limit: Long,
): Destination.PlaybackList =
    Destination.PlaybackList(
        itemId = ziel.id,
        startIndex = ziel.startIndex,
        shuffle = ziel.zufall,
        recursive = true,
        filter = ziel.filter,
        sortAndDirection = ziel.sortierung,
        maxBitrate = limit,
    )
