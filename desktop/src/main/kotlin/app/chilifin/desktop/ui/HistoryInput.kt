package app.chilifin.desktop.ui

import androidx.compose.ui.input.key.Key
import java.awt.Toolkit
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent

internal enum class HistoryDirection { BACK, FORWARD }

internal fun historyKey(key: Key, alt: Boolean): HistoryDirection? = when {
    alt && key == Key.DirectionLeft -> HistoryDirection.BACK
    alt && key == Key.DirectionRight -> HistoryDirection.FORWARD
    else -> null
}

// X11 buttons 4/5 are the wheel. AWT removes those two numbers, so horizontal
// scrolling (6/7) becomes 4/5 and the actual side buttons (8/9) become 6/7.
internal fun historyButton(button: Int, x11: Boolean): HistoryDirection? {
    val back = if (x11) 6 else 4
    return when (button) {
        back -> HistoryDirection.BACK
        back + 1 -> HistoryDirection.FORWARD
        else -> null
    }
}

// Compose's pointer buttons omit AWT 6 and 7. Listen only on this window, once per press.
internal class HistoryMouseListener(private val navigate: (HistoryDirection) -> Boolean) : MouseAdapter() {
    private val x11 = Toolkit.getDefaultToolkit().javaClass.name == "sun.awt.X11.XToolkit"

    override fun mousePressed(event: MouseEvent) {
        val direction = historyButton(event.button, x11) ?: return
        if (navigate(direction)) event.consume()
    }
}
