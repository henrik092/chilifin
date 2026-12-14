package app.chilifin.desktop.player

import app.chilifin.desktop.mpv.PlaybackState
import app.chilifin.player.ResumePolicy
import app.chilifin.player.ResumeTracker
import app.chilifin.shared.playback.PlayerPrefs
import kotlin.math.roundToLong

/**
 * Play/pause by the viewer (key, media key, click on the picture, button) with the account's
 * "skip back on resume" rule from player-core. Only [toggle] records or uses a pause, so the
 * start, buffering (`paused-for-cache`), reloads for a track change and automatic playback of the
 * next title never skip back. [media] names the loaded title; a pause from another title or a
 * position moved while paused (seek, chapter, segment skip) is dropped by [ResumeTracker].
 * Call from the UI thread.
 */
internal class ViewerPlayPause(
    private val state: () -> PlaybackState,
    private val prefs: () -> PlayerPrefs,
    private val media: () -> String,
    private val setPaused: (Boolean) -> Unit,
    private val seekTo: (Double) -> Unit,
    private val fallbackToggle: () -> Unit,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val tracker = ResumeTracker()

    fun toggle() {
        val s = state()
        if (!s.loaded || s.ended || s.error != null) {
            // Nothing to resume into: keep mpv's own toggle and forget an older pause.
            tracker.cancel()
            fallbackToggle()
            return
        }
        val positionMs = (s.timePos.coerceAtLeast(0.0) * 1_000).roundToLong()
        if (!s.paused) {
            tracker.paused(clock(), positionMs, media())
            setPaused(true)
            return
        }
        val p = prefs()
        val rewind = tracker.resumed(clock(), positionMs, media(), p.resumeBack, p.minPause)
        // Seek first, so the old frame does not play for a moment before the jump.
        if (rewind > 0) seekTo(ResumePolicy.targetMs(positionMs, rewind) / 1_000.0)
        setPaused(false)
    }

    companion object {
        /** Wires the toggle to [controller]'s mpv, settings and current title. */
        fun of(controller: PlayerController) = ViewerPlayPause(
            state = { controller.mpv.state.value },
            prefs = controller.prefs,
            media = { controller.ui.value.let { ui -> ui.item?.id ?: ui.title } },
            setPaused = controller.mpv::setPaused,
            seekTo = controller.mpv::seekTo,
            fallbackToggle = controller.mpv::togglePause,
        )
    }
}
