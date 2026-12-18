package app.chilifin.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * The window's preview handler sees Escape before Compose Desktop sends it to the dialog.
 * Always dismiss the top menu first, including menus opened inside a dialog. Keep the entry
 * until disposal so a second key event in this frame cannot navigate the page underneath.
 */
internal class WindowBack {
    private val overlays = mutableListOf<() -> Unit>()

    val isOpen: Boolean get() = overlays.isNotEmpty()

    fun register(dismiss: () -> Unit): () -> Unit {
        val handler = { dismiss() }
        overlays.add(handler)
        return { overlays.remove(handler) }
    }

    fun dismiss(): Boolean {
        val top = overlays.lastOrNull() ?: return false
        top()
        return true
    }
}

internal val LocalWindowBack = staticCompositionLocalOf<WindowBack?> { null }

@Composable
internal fun DismissOnBack(onDismiss: () -> Unit) {
    val back = LocalWindowBack.current ?: return
    val current = rememberUpdatedState(onDismiss)
    DisposableEffect(back) {
        val unregister = back.register { current.value() }
        onDispose { unregister() }
    }
}
