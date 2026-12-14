package app.chilifin.shared.remote

import app.chilifin.shared.Ids
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.model.api.PlayCommand
import org.jellyfin.sdk.model.api.PlayRequest
import org.jellyfin.sdk.model.api.PlaystateCommand
import org.jellyfin.sdk.model.api.PlaystateRequest
import org.jellyfin.sdk.model.api.SessionInfoDto
import org.jellyfin.sdk.model.serializer.toUUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Sender check, command translation and target filtering, without coroutines. */
class RemoteDecisionTest {
    private val me = Ids.USER.toUUID()
    private val other = OTHER_USER.toUUID()
    private val nobody = "00000000-0000-0000-0000-000000000000".toUUID()

    private fun play(
        controller: java.util.UUID = me,
        command: PlayCommand = PlayCommand.PLAY_NOW,
        ids: List<String> = listOf(Ids.EP1, Ids.EP2),
        startIndex: Int? = null,
        ticks: Long? = null,
    ) = PlayRequest(
        itemIds = ids.map { it.toUUID() },
        startPositionTicks = ticks,
        playCommand = command,
        controllingUserId = controller,
        startIndex = startIndex,
    )

    @Test
    fun `play from the same account starts the item at StartIndex with its position`() {
        assertEquals(
            RemoteDecision.Accept(RemoteCommand.Play(Ids.EP2, 12.5)),
            decideRemote(play(startIndex = 1, ticks = 125_000_000), me),
        )
        // No position: from the start; an index out of range is clamped.
        assertEquals(RemoteDecision.Accept(RemoteCommand.Play(Ids.EP2, 0.0)), decideRemote(play(startIndex = 9), me))
    }

    @Test
    fun `play from another account or without sender never starts anything`() {
        assertEquals(RemoteDecision.Reject(RemoteRejection.FOREIGN_CONTROLLER), decideRemote(play(controller = other), me))
        assertEquals(RemoteDecision.Reject(RemoteRejection.UNKNOWN_CONTROLLER), decideRemote(play(controller = nobody), me))
    }

    @Test
    fun `queue commands, shuffle and empty requests are unsupported`() {
        listOf(PlayCommand.PLAY_NEXT, PlayCommand.PLAY_LAST, PlayCommand.PLAY_INSTANT_MIX, PlayCommand.PLAY_SHUFFLE).forEach {
            assertEquals(RemoteDecision.Reject(RemoteRejection.UNSUPPORTED), decideRemote(play(command = it), me), "$it")
        }
        assertEquals(RemoteDecision.Reject(RemoteRejection.UNSUPPORTED), decideRemote(play(ids = emptyList()), me))
    }

    @Test
    fun `playstate commands map to player actions and accept both id forms`() {
        val n = Ids.USER.replace("-", "")
        val cases = mapOf(
            PlaystateCommand.PAUSE to RemoteCommand.Pause,
            PlaystateCommand.UNPAUSE to RemoteCommand.Resume,
            PlaystateCommand.PLAY_PAUSE to RemoteCommand.TogglePause,
            PlaystateCommand.STOP to RemoteCommand.Stop,
            PlaystateCommand.NEXT_TRACK to RemoteCommand.Next,
            PlaystateCommand.PREVIOUS_TRACK to RemoteCommand.Previous,
            PlaystateCommand.REWIND to RemoteCommand.Rewind,
            PlaystateCommand.FAST_FORWARD to RemoteCommand.FastForward,
        )
        cases.forEach { (command, expected) ->
            assertEquals(RemoteDecision.Accept(expected), decideRemote(PlaystateRequest(command, null, n), me), "$command")
            assertEquals(RemoteDecision.Accept(expected), decideRemote(PlaystateRequest(command, null, Ids.USER), me), "$command")
        }
        assertEquals(
            RemoteDecision.Accept(RemoteCommand.Seek(90.0)),
            decideRemote(PlaystateRequest(PlaystateCommand.SEEK, 900_000_000, n.uppercase()), me),
        )
        // A seek without a position cannot be carried out.
        assertEquals(RemoteDecision.Reject(RemoteRejection.UNSUPPORTED), decideRemote(PlaystateRequest(PlaystateCommand.SEEK, null, n), me))
    }

    @Test
    fun `playstate from another account or with an unreadable sender is rejected, without sender accepted`() {
        val foreign = RemoteDecision.Reject(RemoteRejection.FOREIGN_CONTROLLER)
        assertEquals(foreign, decideRemote(PlaystateRequest(PlaystateCommand.STOP, null, OTHER_USER.replace("-", "")), me))
        assertEquals(foreign, decideRemote(PlaystateRequest(PlaystateCommand.STOP, null, "not-a-user"), me))
        val accepted = RemoteDecision.Accept(RemoteCommand.Stop)
        assertEquals(accepted, decideRemote(PlaystateRequest(PlaystateCommand.STOP, null, null), me))
        assertEquals(accepted, decideRemote(PlaystateRequest(PlaystateCommand.STOP, null, ""), me))
        assertEquals(accepted, decideRemote(PlaystateRequest(PlaystateCommand.STOP, null, nobody.toString().replace("-", "")), me))
    }

    private val json = Json { ignoreUnknownKeys = true }
    private fun sessions(vararg s: String) = json.decodeFromString<List<SessionInfoDto>>(sessionsJson(*s))

    @Test
    fun `only active controllable video sessions of the same account and other devices are targets`() {
        val list = sessions(
            sessionJson("s-tv-old", "tv", name = "Fire TV", lastActivity = "2026-12-13T09:00:00.0000000Z"),
            sessionJson("s-tv", "tv", name = "Fire TV", lastActivity = "2026-12-13T10:00:00.0000000Z"),
            sessionJson("s-web", "web", name = "Firefox", client = "Jellyfin Web"),
            sessionJson("s-own", PC_DEVICE, name = "PC"),
            sessionJson("s-foreign", "tv2", user = OTHER_USER, name = "Other TV"),
            sessionJson("s-dumb", "dlna", controllable = false, name = "DLNA"),
            sessionJson("s-audio", "speaker", video = false, name = "Speaker"),
            sessionJson("s-idle", "old", active = false, name = "Old"),
        )
        val tv = RemoteTarget("s-tv", "tv", "ChiliFin – Fire TV")
        assertEquals(
            // Two sessions that look the same on one device: only the newest is offered.
            listOf(tv, RemoteTarget("s-web", "web", "Jellyfin Web – Firefox")),
            remoteTargets(list, me, PC_DEVICE),
        )
        assertEquals("s-tv", remoteSessionOf(list, tv, me, PC_DEVICE)?.id)
        // The chosen session, not the newest one of its device.
        assertEquals("s-tv-old", remoteSessionOf(list, tv.copy(sessionId = "s-tv-old"), me, PC_DEVICE)?.id)
        assertNull(remoteSessionOf(list, RemoteTarget("s-foreign", "tv2", "Other TV"), me, PC_DEVICE))
        assertNull(remoteSessionOf(list, RemoteTarget("s-own", PC_DEVICE, "PC"), me, PC_DEVICE))
        assertNull(remoteSessionOf(list, tv.copy(deviceId = "web"), me, PC_DEVICE), "same id on another device")
        assertNull(remoteSessionOf(list, tv.copy(sessionId = "gone"), me, PC_DEVICE))
    }

    @Test
    fun `different apps on one device are separate targets`() {
        val list = sessions(
            sessionJson("s-a", "tv", client = "Wholphin", lastActivity = "2026-12-13T11:00:00.0000000Z"),
            sessionJson("s-b", "tv", client = "ChiliFin", lastActivity = "2026-12-13T10:00:00.0000000Z"),
        )
        assertEquals(
            listOf(RemoteTarget("s-b", "tv", "ChiliFin – Fire TV"), RemoteTarget("s-a", "tv", "Wholphin – Fire TV")),
            remoteTargets(list, me, PC_DEVICE),
        )
    }

    @Test
    fun `a session taken over by another account or signed out is no target any more`() {
        val b = RemoteTarget("s-b", "tv", "ChiliFin – Fire TV")
        assertNull(remoteSessionOf(sessions(sessionJson("s-b", "tv", user = OTHER_USER)), b, me, PC_DEVICE))
        assertNull(remoteSessionOf(sessions(sessionJson("s-b", "tv", active = false)), b, me, PC_DEVICE))
        assertNull(remoteSessionOf(sessions(sessionJson("s-b", "tv", user = nobody.toString())), b, me, PC_DEVICE))
        assertNull(remoteSessionOf(sessions(sessionJson("s-b", "tv", controllable = false)), b, me, PC_DEVICE))
    }

    @Test
    fun `target names fall back to what is known`() {
        assertEquals("Phone", remoteTargetName(" ", "Phone"))
        assertEquals("ChiliFin", remoteTargetName("ChiliFin", null))
        assertEquals("?", remoteTargetName(null, ""))
    }

    @Test
    fun `clock runs on while playing, follows own commands and ignores contradicting reports for a while`() {
        val c = RemoteClock()
        c.report("a", 10_000, isPaused = false, runtime = 100_000, now = 0)
        assertEquals(15_000, c.position(5_000))
        c.seeked(50_000, now = 5_000)
        // An old report from before the seek is ignored within the lock.
        c.report("a", 16_000, isPaused = false, runtime = 100_000, now = 6_000)
        assertEquals(51_000, c.position(6_000))
        c.pausedSet(true, now = 7_000)
        assertEquals(52_000, c.position(60_000))
        // A new item resets everything.
        c.report("b", 1_000, isPaused = true, runtime = 2_000, now = 61_000)
        assertEquals(1_000, c.position(70_000))
        // Positions never leave 0..duration.
        c.seeked(99_000, now = 70_000)
        assertEquals(2_000, c.position(70_000))
    }
}
