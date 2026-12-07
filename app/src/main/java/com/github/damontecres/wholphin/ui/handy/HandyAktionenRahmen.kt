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
import com.github.damontecres.wholphin.data.model.HomeRowConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The kind of row the item menu was opened from, as the TV's HomePage decides it: "Continue
 * watching" offers "Remove from continue watching", "Next up" offers "Remove from next up", the
 * combined row both.
 */
enum class HandyWeiterZeile(
    val weiterschauen: Boolean,
    val naechste: Boolean,
) {
    KEINE(false, false),
    WEITERSCHAUEN(true, false),
    NAECHSTE(false, true),
    BEIDE(true, true),
    ;

    companion object {
        fun von(config: HomeRowConfig?): HandyWeiterZeile =
            when (config) {
                is HomeRowConfig.ContinueWatching -> WEITERSCHAUEN
                is HomeRowConfig.NextUp -> NAECHSTE
                is HomeRowConfig.ContinueWatchingCombined -> BEIDE
                else -> KEINE
            }
    }
}

/** What the item menu was opened for; [zeile]: the home row it came from. */
data class HandyAktionsAnfrage(
    val item: BaseItem,
    val zeile: HandyWeiterZeile = HandyWeiterZeile.KEINE,
)

class HandyAktionen {
    var offen: HandyAktionsAnfrage? by mutableStateOf(null)
        private set

    private val _aenderung = MutableStateFlow(0L)

    /** Grows by one after every change an action made to an item (watched, favorite, deleted ...). */
    val aenderung: StateFlow<Long> = _aenderung

    fun oeffnen(
        item: BaseItem,
        zeile: HandyWeiterZeile = HandyWeiterZeile.KEINE,
    ) {
        offen = HandyAktionsAnfrage(item, zeile)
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
