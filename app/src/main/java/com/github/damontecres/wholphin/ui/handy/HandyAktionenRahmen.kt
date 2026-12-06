package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own file for the phone UI (feature parity with the TV), not from Wholphin.
// Shared frame for the item menu (long press, "more" button): which item is open, and a change
// counter pages can watch to reload after watched/favorite/delete. The sheet itself is
// HandyAktionenBlatt in HandyAktionen.kt.

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.github.damontecres.wholphin.data.model.BaseItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * What the item menu was opened for. [ausWeiterschauen]: opened from "Continue watching" / "Next
 * up" on the home page (offers "Remove from continue watching").
 */
data class HandyAktionsAnfrage(
    val item: BaseItem,
    val ausWeiterschauen: Boolean = false,
)

class HandyAktionen {
    var offen: HandyAktionsAnfrage? by mutableStateOf(null)
        private set

    private val _aenderung = MutableStateFlow(0L)

    /** Grows by one after every change an action made to an item (watched, favorite, deleted ...). */
    val aenderung: StateFlow<Long> = _aenderung

    fun oeffnen(
        item: BaseItem,
        ausWeiterschauen: Boolean = false,
    ) {
        offen = HandyAktionsAnfrage(item, ausWeiterschauen)
    }

    fun schliessen() {
        offen = null
    }

    /** Called by actions after they changed something on the server; pages reload. */
    fun geaendert() {
        _aenderung.value += 1
    }
}

val LocalHandyAktionen = staticCompositionLocalOf<HandyAktionen> { error("HandyAktionen missing") }

@Composable
fun handyAktionen(): HandyAktionen = LocalHandyAktionen.current
