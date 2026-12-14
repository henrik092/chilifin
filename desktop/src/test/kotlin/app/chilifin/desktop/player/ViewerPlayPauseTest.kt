package app.chilifin.desktop.player

import app.chilifin.desktop.mpv.PlaybackState
import app.chilifin.shared.playback.PlayerPrefs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ViewerPlayPauseTest {
    /** A stand-in for mpv: records seeks and pause changes in order. */
    private class Fake(resumeBack: String, minPause: String) {
        var state = PlaybackState(timePos = 120.0, loaded = true)
        var now = 0L
        var media = "a"
        var prefs = PlayerPrefs.effective(mapOf("resumeBack" to resumeBack, "minPause" to minPause))
        val calls = mutableListOf<String>()
        val toggle = ViewerPlayPause(
            state = { state },
            prefs = { prefs },
            media = { media },
            setPaused = { calls += "pause=$it"; state = state.copy(paused = it) },
            seekTo = { calls += "seek=$it"; state = state.copy(timePos = it) },
            fallbackToggle = { calls += "cycle"; state = state.copy(paused = !state.paused) },
            clock = { now },
        )
    }

    @Test
    fun `a long enough pause skips back once before playback continues`() {
        val f = Fake(resumeBack = "5", minPause = "10")
        f.toggle.toggle()
        f.now = 10_000
        f.toggle.toggle()
        assertEquals(listOf("pause=true", "seek=115.0", "pause=false"), f.calls)
        f.calls.clear()
        f.toggle.toggle()
        f.now += 9_999
        f.toggle.toggle()
        assertEquals(listOf("pause=true", "pause=false"), f.calls, "a shorter pause does not skip")
    }

    @Test
    fun `the start and buffering never skip back`() {
        val f = Fake(resumeBack = "5", minPause = "0")
        // Loading: mpv's own toggle, nothing recorded.
        f.state = PlaybackState(timePos = 300.0, loaded = false, paused = false)
        f.toggle.toggle()
        f.state = f.state.copy(loaded = true)
        f.toggle.toggle()
        assertEquals(listOf("cycle", "pause=false"), f.calls)
        f.calls.clear()
        // Waiting for the network is not a pause: running playback is paused by the viewer.
        f.state = f.state.copy(paused = false, buffering = true)
        f.toggle.toggle()
        assertEquals(listOf("pause=true"), f.calls)
    }

    @Test
    fun `a seek while paused, a new title or the end keeps the position`() {
        val seeked = Fake(resumeBack = "5", minPause = "0")
        seeked.toggle.toggle()
        seeked.state = seeked.state.copy(timePos = 60.0)
        seeked.toggle.toggle()
        assertEquals(listOf("pause=true", "pause=false"), seeked.calls)

        val switched = Fake(resumeBack = "5", minPause = "0")
        switched.toggle.toggle()
        switched.media = "b"
        switched.toggle.toggle()
        assertEquals(listOf("pause=true", "pause=false"), switched.calls)

        val ended = Fake(resumeBack = "5", minPause = "0")
        ended.toggle.toggle()
        ended.state = ended.state.copy(ended = true)
        ended.toggle.toggle()
        ended.state = ended.state.copy(ended = false, paused = true)
        ended.toggle.toggle()
        assertEquals(listOf("pause=true", "cycle", "pause=false"), ended.calls)
    }

    @Test
    fun `skipping back stops at the start and reads the settings at resume time`() {
        val f = Fake(resumeBack = "0", minPause = "0")
        f.state = f.state.copy(timePos = 3.0)
        f.toggle.toggle()
        f.prefs = PlayerPrefs.effective(mapOf("resumeBack" to "10", "minPause" to "0"))
        f.toggle.toggle()
        assertEquals(listOf("pause=true", "seek=0.0", "pause=false"), f.calls)
        assertTrue(!f.state.paused)
    }
}
