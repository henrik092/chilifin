package app.chilifin.desktop.mpv

import com.sun.jna.Memory
import com.sun.jna.Pointer
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals

/** Subtitle offset and fit/fill reach mpv as plain properties, without libmpv or a renderer. */
class MpvPlayerOptionsTest {
    @Test
    fun `subtitle offset is sent in seconds with three decimals and ignores non-finite values`() {
        val native = PropertyRecorder()
        MpvPlayer(lib = native.lib).use { player ->
            player.setSubtitleDelay(0.3)
            player.setSubtitleDelay(-1.25)
            player.setSubtitleDelay(-0.0)
            player.setSubtitleDelay(Double.NaN)
            player.setSubtitleDelay(Double.NEGATIVE_INFINITY)
            assertEquals(listOf("0.300", "-1.250", "0.000"), native.sets("sub-delay"))
        }
    }

    @Test
    fun `fit and fill switch panscan and never touch the aspect ratio`() {
        val native = PropertyRecorder()
        MpvPlayer(lib = native.lib).use { player ->
            player.setVideoFill(true)
            player.setVideoFill(false)
            assertEquals(listOf("1.0", "0.0"), native.sets("panscan"))
            assertEquals(emptyList(), native.sets("keepaspect"))
            assertEquals(emptyList(), native.sets("video-aspect-override"))
        }
    }

    @Test
    fun `nothing reaches mpv after shutdown began`() {
        val native = PropertyRecorder()
        MpvPlayer(lib = native.lib).use { player ->
            player.beginShutdown()
            player.setSubtitleDelay(2.0)
            player.setVideoFill(true)
            assertEquals(emptyList(), native.sets("sub-delay"))
            assertEquals(emptyList(), native.sets("panscan"))
        }
    }
}

/** Minimal libmpv stand-in that records `mpv_set_property_string` calls. */
private class PropertyRecorder {
    private val setCalls = CopyOnWriteArrayList<Pair<String, String>>()
    private val events = LinkedBlockingQueue<Memory>()
    private val none = Memory(32).apply {
        clear()
        MpvEvent(this).apply { event_id = LibMpv.EVENT_NONE; write() }
    }

    fun sets(name: String): List<String> = setCalls.filter { it.first == name }.map { it.second }

    val lib: LibMpv = Proxy.newProxyInstance(LibMpv::class.java.classLoader, arrayOf(LibMpv::class.java)) { _, method, args ->
        when (method.name) {
            "mpv_create" -> Pointer(1)
            "mpv_wait_event" -> events.poll(100, TimeUnit.MILLISECONDS) ?: none
            "mpv_wakeup" -> { events.offer(none); null }
            "mpv_set_property_string" -> { setCalls += (args[1] as String) to (args[2] as String); 0 }
            "mpv_error_string" -> "test error"
            else -> if (method.returnType == Int::class.javaPrimitiveType) 0 else null
        }
    } as LibMpv
}
