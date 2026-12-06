package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Item menu (bottom sheet) for long press and "more" buttons. STUB: filled in by the
// "details and actions" lane.

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HandyAktionenBlatt(
    anfrage: HandyAktionsAnfrage,
    onSchliessen: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onSchliessen) {
        Text(anfrage.item.title ?: anfrage.item.name ?: "")
    }
}
