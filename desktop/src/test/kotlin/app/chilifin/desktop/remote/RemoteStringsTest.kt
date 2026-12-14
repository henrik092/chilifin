package app.chilifin.desktop.remote

import app.chilifin.desktop.ui.EnglishStrings
import app.chilifin.desktop.ui.GermanStrings
import app.chilifin.shared.model.ItemKind
import app.chilifin.shared.model.MediaItem
import app.chilifin.shared.remote.ReceiverState
import app.chilifin.shared.remote.RemoteCommand
import app.chilifin.shared.remote.RemoteError
import app.chilifin.shared.remote.RemoteRejection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class RemoteStringsTest {
    @Test
    fun `the language follows the app texts`() {
        assertSame(GermanRemoteStrings, remoteStrings(GermanStrings))
        assertSame(EnglishRemoteStrings, remoteStrings(EnglishStrings))
    }

    @Test
    fun `every state, error and result has a text in both languages`() {
        val commands = listOf(
            RemoteCommand.Play("x", 0.0), RemoteCommand.Pause, RemoteCommand.Resume, RemoteCommand.TogglePause,
            RemoteCommand.Stop, RemoteCommand.Seek(1.0), RemoteCommand.Rewind, RemoteCommand.FastForward,
            RemoteCommand.Next, RemoteCommand.Previous,
        )
        val results = RemoteRejection.entries.map { IncomingResult.Rejected(it) } +
            IgnoreReason.entries.map { IncomingResult.Ignored(RemoteCommand.Pause, it) } +
            commands.map { IncomingResult.Done(it) }
        val en = EnglishRemoteStrings
        val de = GermanRemoteStrings
        val pairs = ReceiverState.entries.map { en.receiverState(it) to de.receiverState(it) } +
            RemoteError.entries.map { en.error(it, "TV") to de.error(it, "TV") } +
            results.map { en.incoming(it) to de.incoming(it) } +
            commands.map { en.command(it) to de.command(it) }
        pairs.forEach { (e, d) -> assertTrue(e.isNotBlank() && d.isNotBlank(), "$e / $d") }
        assertTrue(de.receiveHint("anna").contains("anna") && en.receiveHint("anna").contains("anna"))
        assertNotEquals(en.receiveSwitch, de.receiveSwitch)
        assertTrue(en.playOn("Fire TV").contains("Fire TV") && de.playOn("Fire TV").contains("Fire TV"))
    }

    @Test
    fun `positions read like the player's`() {
        assertEquals("0:00", clock(-3.0))
        assertEquals("2:05", clock(125.9))
        assertEquals("1:02:03", clock(3723.0))
    }

    @Test
    fun `a remote start resumes where the item stopped`() {
        val item = MediaItem("m1", "Movie", ItemKind.MOVIE)
        assertEquals(0.0, item.remoteStartSeconds())
        assertEquals(125.5, item.copy(positionTicks = 1_255_000_000).remoteStartSeconds())
    }
}
