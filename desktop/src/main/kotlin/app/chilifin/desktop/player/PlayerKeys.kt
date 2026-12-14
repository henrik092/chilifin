package app.chilifin.desktop.player

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import app.chilifin.player.PlayerPolicy

/** Player actions as [PlayerPolicy.keyAction] names them. */
internal object PlayerAction {
    const val TOGGLE = "toggle"
    const val BACK = "back"
    const val FORWARD = "forward"
    const val MUTE = "mute"
    const val FULLSCREEN = "fullscreen"
    const val SKIP = "skip"
    const val NEXT = "next"
    const val NEXT_CHAPTER = "nextChapter"
    const val PREVIOUS_CHAPTER = "previousChapter"
    const val PREVIOUS = "previous"
    const val LOUDER = "louder"
    const val QUIETER = "quieter"
    const val EXIT = "exit"
}

internal data class PlayerKeyActions(
    /** Any key press: shows the controls and counts as the viewer being there. */
    val onActivity: () -> Unit,
    /** One of [PlayerAction]. */
    val onAction: (String) -> Unit,
    /** Ctrl+M, the PC app's own shortcut; not part of the shared bindings. */
    val onMinimize: () -> Unit,
)

private val letters: Map<Key, String> = listOf(
    Key.A, Key.B, Key.C, Key.D, Key.E, Key.F, Key.G, Key.H, Key.I, Key.J, Key.K, Key.L, Key.M,
    Key.N, Key.O, Key.P, Key.Q, Key.R, Key.S, Key.T, Key.U, Key.V, Key.W, Key.X, Key.Y, Key.Z,
).zip(('a'..'z').map(Char::toString)).toMap()

/** The key name as the browser reports it (`KeyboardEvent.key`), which the shared policy expects. */
internal fun webKeyName(key: Key): String? = letters[key] ?: when (key) {
    Key.Spacebar -> " "
    Key.DirectionLeft -> "ArrowLeft"
    Key.DirectionRight -> "ArrowRight"
    Key.DirectionUp -> "ArrowUp"
    Key.DirectionDown -> "ArrowDown"
    Key.Escape -> "Escape"
    Key.Backspace -> "Backspace"
    Key.PageDown -> "PageDown"
    Key.PageUp -> "PageUp"
    Key.MediaPlayPause -> "MediaPlayPause"
    Key.MediaNext -> "MediaTrackNext"
    Key.MediaPrevious -> "MediaTrackPrevious"
    Key.MediaRewind -> "MediaRewind"
    Key.MediaFastForward -> "MediaFastForward"
    else -> null
}

/** The letter key for a shortcut letter, for editing shortcuts. */
internal fun letterOf(key: Key): String? = letters[key]

/** Keys an open menu needs for itself (moving, choosing, closing). */
private val menuKeys = setOf(
    Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
    Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.Escape, Key.Tab, Key.Backspace, Key.PageDown, Key.PageUp,
)

/**
 * Turns key events of the player page into actions with the shared rules: the account's letter
 * bindings, fixed arrows, Space, Esc and media keys, held keys repeat seeking and volume but never
 * toggles, keys with Ctrl/Alt/Meta are not letter shortcuts. An open menu keeps its keys.
 * One instance per player page; [reset] when the window loses the focus, because the release of
 * a key held at that moment never arrives.
 */
internal class PlayerKeyRouter {
    private val held = mutableSetOf<Key>()

    fun reset() = held.clear()

    fun handle(
        type: KeyEventType,
        key: Key,
        actions: PlayerKeyActions,
        shortcuts: String,
        ctrl: Boolean = false,
        alt: Boolean = false,
        meta: Boolean = false,
        menuOpen: Boolean = false,
        shift: Boolean = false,
    ): Boolean {
        if (type == KeyEventType.KeyUp) {
            held.remove(key)
            return false
        }
        if (type != KeyEventType.KeyDown) return false
        val repeat = !held.add(key)
        actions.onActivity()
        if (key == Key.M && ctrl && !alt && !meta) {
            if (!repeat) actions.onMinimize()
            return true
        }
        if (menuOpen && key in menuKeys) return false
        val name = webKeyName(key) ?: return false
        val modified = ctrl || alt || meta || (shift && (key == Key.PageDown || key == Key.PageUp))
        val action = PlayerPolicy.keyAction(name, shortcuts, repeat = repeat, modified = modified)
        if (action != null) {
            actions.onAction(action)
            return true
        }
        // A held toggle (play/pause, mute, fullscreen, ...) is swallowed instead of reaching the page.
        return repeat && PlayerPolicy.keyAction(name, shortcuts, repeat = false, modified = modified) != null
    }
}
