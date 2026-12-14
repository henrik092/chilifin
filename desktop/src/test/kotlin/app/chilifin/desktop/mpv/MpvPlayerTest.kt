package app.chilifin.desktop.mpv

import com.sun.jna.Memory
import com.sun.jna.Pointer
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Exercises the native command boundary without libmpv, a renderer, audio or a display. */
class MpvPlayerTest {
    @Test
    fun `subtitle download suspends without holding the handle lock or selecting a track`() = runBlocking {
        val native = FakeMpv()
        MpvPlayer(lib = native.lib).use { player ->
            val subtitle = async(start = CoroutineStart.UNDISPATCHED) {
                player.addSubtitle("https://media.test/sub.srt", "English", "eng")
            }
            assertFalse(subtitle.isCompleted)
            val command = native.asyncCommands.single()
            assertEquals(listOf("sub-add", "https://media.test/sub.srt", "auto", "English", "eng"), command.second)
            player.setVolume(35.0)
            player.setSubtitleTrack(null)
            native.addSubtitle(7)
            native.reply(command.first)
            assertEquals(7, withTimeout(2000) { subtitle.await() })
            assertEquals("no", native.properties["sid"], "loading must not select over a newer choice")
        }
    }

    @Test
    fun `a renumbered subtitle can reuse an existing URL but must select the new mpv track`() = runBlocking {
        val native = FakeMpv()
        native.addSubtitle(7)
        MpvPlayer(lib = native.lib).use { player ->
            val subtitle = async(start = CoroutineStart.UNDISPATCHED) {
                player.addSubtitle("https://media.test/sub.srt", "German", "ger")
            }
            native.addSubtitle(9)
            native.reply(native.asyncCommands.single().first)
            assertEquals(9, withTimeout(2000) { subtitle.await() })
        }
    }

    @Test
    fun `cancelling a subtitle download aborts the native command`() = runBlocking {
        val native = FakeMpv()
        MpvPlayer(lib = native.lib).use { player ->
            val subtitle = async(start = CoroutineStart.UNDISPATCHED) {
                player.addSubtitle("https://media.test/sub.srt", null, null)
            }
            subtitle.cancelAndJoin()
            assertEquals(listOf(native.asyncCommands.single().first), native.aborted.toList())
        }
    }

    @Test
    fun `a subtitle reply for the previous file is ignored`() = runBlocking {
        val native = FakeMpv()
        MpvPlayer(lib = native.lib).use { player ->
            val subtitle = async(start = CoroutineStart.UNDISPATCHED) {
                player.addSubtitle("https://media.test/sub.srt", null, null)
            }
            player.load("next-episode.mkv")
            native.reply(native.asyncCommands.single().first)
            assertNull(withTimeout(2000) { subtitle.await() })
        }
    }

    @Test
    fun `shutdown pauses and rejects late loads while completing pending downloads`() = runBlocking {
        val native = FakeMpv()
        MpvPlayer(lib = native.lib).use { player ->
            val subtitle = async(start = CoroutineStart.UNDISPATCHED) {
                player.addSubtitle("https://media.test/sub.srt", null, null)
            }
            player.beginShutdown()
            player.load("late-episode.mkv")
            assertEquals("yes", native.properties["pause"])
            assertTrue(native.commands.none { it.firstOrNull() == "loadfile" })
            assertNull(withTimeout(2000) { subtitle.await() })
            assertEquals(listOf(native.asyncCommands.single().first), native.aborted.toList())
        }
    }

    @Test
    fun `relative and absolute seeks request exact targets and ignore non-finite values`() {
        val native = FakeMpv()
        MpvPlayer(lib = native.lib).use { player ->
            player.seekBy(-10.0)
            player.seekBy(30.0)
            player.seekBy(-0.0)
            player.seekTo(42.5)
            player.seekTo(-5.0)
            player.seekBy(Double.NaN)
            player.seekBy(Double.POSITIVE_INFINITY)
            player.seekTo(Double.NaN)
            player.seekTo(Double.NEGATIVE_INFINITY)

            assertEquals(
                listOf(
                    listOf("seek", "-10.000", "relative+exact"),
                    listOf("seek", "30.000", "relative+exact"),
                    listOf("seek", "0.000", "relative+exact"),
                    listOf("seek", "42.500", "absolute+exact"),
                    listOf("seek", "0.000", "absolute+exact"),
                ),
                native.commands.toList(),
            )
        }
    }
}

private class FakeMpv {
    val commands = CopyOnWriteArrayList<List<String>>()
    val asyncCommands = CopyOnWriteArrayList<Pair<Long, List<String>>>()
    val aborted = CopyOnWriteArrayList<Long>()
    val properties = java.util.concurrent.ConcurrentHashMap<String, String>().apply {
        put("track-list/count", "0")
    }

    fun addSubtitle(id: Int) {
        val index = properties.getValue("track-list/count").toInt()
        properties["track-list/$index/type"] = "sub"
        properties["track-list/$index/external-filename"] = "https://media.test/sub.srt"
        properties["track-list/$index/id"] = id.toString()
        properties["track-list/count"] = (index + 1).toString()
    }

    private val events = LinkedBlockingQueue<Memory>()
    private val none = event(LibMpv.EVENT_NONE)
    private var current = none
    // Keep fake native strings alive until mpv_free is called.
    private val strings = mutableMapOf<Pointer, Memory>()

    val lib: LibMpv = Proxy.newProxyInstance(LibMpv::class.java.classLoader, arrayOf(LibMpv::class.java)) { _, method, args ->
        when (method.name) {
            "mpv_create" -> Pointer(1)
            "mpv_wait_event" -> (events.poll(100, TimeUnit.MILLISECONDS) ?: none).also { current = it }
            "mpv_wakeup" -> { events.offer(none); null }
            "mpv_command" -> { commands += (args[1] as Array<*>).map { it as String }; 0 }
            "mpv_command_async" -> { asyncCommands += (args[1] as Long) to (args[2] as Array<*>).map { it as String }; 0 }
            "mpv_abort_async_command" -> { aborted += args[1] as Long; null }
            "mpv_set_property_string" -> { properties[args[1] as String] = args[2] as String; 0 }
            "mpv_get_property_string" -> properties[args[1] as String]?.let { text ->
                Memory(text.toByteArray().size + 1L).also { it.setString(0, text); strings[it] = it }
            }
            "mpv_free" -> { strings.remove(args[0]); null }
            "mpv_error_string" -> "test error"
            else -> if (method.returnType == Int::class.javaPrimitiveType) 0 else null
        }
    } as LibMpv

    fun reply(id: Long) { events.offer(event(LibMpv.EVENT_COMMAND_REPLY, id)) }

    private fun event(kind: Int, id: Long = 0): Memory {
        val memory = Memory(32).apply { clear() }
        MpvEvent(memory).apply {
            event_id = kind
            reply_userdata = id
            write()
        }
        return memory
    }
}
