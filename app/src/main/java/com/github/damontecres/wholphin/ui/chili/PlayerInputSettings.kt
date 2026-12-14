package com.github.damontecres.wholphin.ui.chili

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.Text
import app.chilifin.player.PlayerPolicy
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.preferences.AppClickablePreference
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.ui.components.DialogItem
import com.github.damontecres.wholphin.ui.components.DialogPopup
import com.github.damontecres.wholphin.ui.components.SelectedLeadingContent
import com.github.damontecres.wholphin.ui.handy.HandyWahlDialog

val PlayerInputSettings = AppClickablePreference<AppPreferences>(title = R.string.chili_shortcuts)

private val letters = ('a'..'z').map { it.toString() }

private fun shortcutTitle(action: String) =
    when (action) {
        "toggle" -> R.string.chili_shortcut_toggle
        "back" -> R.string.chili_shortcut_back
        "forward" -> R.string.chili_shortcut_forward
        "mute" -> R.string.chili_shortcut_mute
        "fullscreen" -> R.string.chili_shortcut_fullscreen
        "skip" -> R.string.chili_shortcut_skip
        "next" -> R.string.chili_shortcut_next
        "previous" -> R.string.chili_shortcut_previous
        else -> R.string.chili_shortcuts
    }

/** All eight bindings can be edited with touch or a D-pad, even without a paired keyboard. */
@Composable
fun ShortcutDialog(television: Boolean, onClose: () -> Unit) {
    val profile = LocalPlaybackProfile.current
    if (!profile.active) return
    val current = profile.values["shortcuts"]?.takeIf { PlayerPolicy.valid("shortcuts", it) }
        ?: PlayerPolicy.DEFAULT_SHORTCUTS
    val actions = PlayerPolicy.shortcutActions
    val titles = actions.map { stringResource(shortcutTitle(it)) }
    var editing by remember { mutableStateOf<Int?>(null) }
    val index = editing
    val selected = if (index == null) -1 else letters.indexOf(current[index].toString())
    val title = if (index == null) stringResource(R.string.chili_shortcuts) else titles[index]
    val choices = if (index == null) {
        titles.mapIndexed { i, label -> "$label   ·   ${current[i].uppercaseChar()}" } + stringResource(R.string.chili_shortcut_reset)
    } else {
        letters.map { letter ->
            val owner = current.indexOf(letter)
            if (owner < 0 || owner == index) letter.uppercase()
            else stringResource(R.string.chili_shortcut_swap, letter.uppercase(), titles[owner])
        }
    }

    fun select(i: Int) {
        when {
            index != null -> {
                profile.select(mapOf("shortcuts" to PlayerPolicy.rebind(current, actions[index], letters[i])))
                editing = null
            }
            i == actions.size -> profile.select(mapOf("shortcuts" to PlayerPolicy.DEFAULT_SHORTCUTS))
            else -> editing = i
        }
    }
    fun close() {
        if (index == null) onClose() else editing = null
    }

    // Recreate the list on drill-down so the selected key, not the action's index, gets focus.
    key(index) {
        if (television) {
            DialogPopup(
                showDialog = true,
                title = title,
                dialogItems = choices.mapIndexed { i, label ->
                    DialogItem(
                        headlineContent = { Text(label) },
                        leadingContent = if (index == null) null else ({ SelectedLeadingContent(i == selected) }),
                        selected = i == selected,
                        onClick = { select(i) },
                    )
                },
                onDismissRequest = ::close,
                dismissOnClick = false,
                waitToLoad = false,
            )
        } else {
            HandyWahlDialog(title, choices, selected, ::select, ::close)
        }
    }
}
