package com.github.damontecres.wholphin.ui.handy

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.github.damontecres.wholphin.mpv.MpvPlayer
import kotlin.math.abs
import kotlin.math.roundToLong

internal data class SwipeSeek(val startMs: Long, val targetMs: Long)

// The MPV extension (0.2.4) implements seekTo and marks the window seekable,
// but omits COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM from its command list.
private fun Player.canSwipeSeek(): Boolean =
    isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) || (this is MpvPlayer && isCurrentMediaItemSeekable)

/** Runs inside the tap detector, after child controls have had first refusal on the down event. */
internal fun Modifier.playerDrags(
    player: Player,
    enabled: Boolean,
    levels: PlayerLevels?,
    onLevel: (PlayerLevel?) -> Unit,
    onPreview: (SwipeSeek?) -> Unit,
    onSeek: (Long) -> Unit,
    onZoom: (Float) -> Unit,
): Modifier =
    pointerInput(player, enabled, levels) {
        if (!enabled) return@pointerInput
        // About one millimetre per second. Keep the same sensitivity after rotation.
        val pixelsPerSecond = 6.4.dp.toPx()
        // Android can also deliver the swipe that reveals transient system bars.
        val edge = 40.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown()
            val item = player.currentMediaItem
            val duration = player.duration
            val start = player.currentPosition.coerceIn(0L, duration.coerceAtLeast(0L))
            var horizontal = false
            var vertical = false
            var adjust: ((Float) -> PlayerLevel)? = null
            var pinch = false
            var zoom = 1f
            try {
                do {
                    val event = awaitPointerEvent()
                    if (event.changes.any { it.isConsumed }) return@awaitEachGesture
                    if (event.changes.size > 1) pinch = true
                    if (pinch) {
                        onLevel(null)
                        onPreview(null)
                        zoom *= event.calculateZoom()
                        event.changes.forEach { it.consume() }
                        continue
                    }
                    val change = event.changes.single()
                    val delta = change.position - down.position
                    if (!horizontal && !vertical) {
                        if (delta.getDistance() <= viewConfiguration.touchSlop) continue
                        horizontal = abs(delta.x) > abs(delta.y)
                        vertical = !horizontal
                        if (vertical && down.position.y in edge..(size.height - edge)) {
                            adjust = levels?.begin(
                                player, down.position.x < size.width / 2f, size.height, viewConfiguration.touchSlop,
                            )
                        }
                    }
                    change.consume()
                    if (vertical) {
                        if (change.pressed) onLevel(adjust?.invoke(delta.y))
                        continue
                    }
                    if (duration <= 0 || !player.canSwipeSeek()) continue

                    // Always measure from the original down. Sliding back undoes the preview.
                    val seconds = (delta.x / pixelsPerSecond).roundToLong()
                    val target = (start + seconds * 1000).coerceIn(0L, duration)
                    if (change.pressed) {
                        onPreview(SwipeSeek(start, target))
                    } else if (target != start && player.currentMediaItem == item) {
                        player.seekTo(target)
                        onSeek(target)
                    }
                } while (event.changes.any { it.pressed })
                if (pinch) onZoom(zoom)
            } finally {
                onLevel(null)
                onPreview(null)
            }
        }
    }

@Composable
internal fun SwipeSeekPreview(seek: SwipeSeek, modifier: Modifier = Modifier) {
    val seconds = seek.targetMs / 1000 - seek.startMs / 1000
    val sign = if (seconds > 0) "+" else if (seconds < 0) "−" else ""
    Column(
        modifier = modifier.background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(zeitText(seek.targetMs), color = Color.White, style = MaterialTheme.typography.headlineSmall)
        Text("$sign${abs(seconds)} s", color = Color.White, style = MaterialTheme.typography.titleMedium)
    }
}
