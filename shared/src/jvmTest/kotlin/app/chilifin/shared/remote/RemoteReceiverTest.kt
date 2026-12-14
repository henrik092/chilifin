package app.chilifin.shared.remote

import app.chilifin.shared.Ids
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.model.api.PlayCommand
import org.jellyfin.sdk.model.api.PlayMessage
import org.jellyfin.sdk.model.api.PlayRequest
import org.jellyfin.sdk.model.api.PlaystateCommand
import org.jellyfin.sdk.model.api.PlaystateMessage
import org.jellyfin.sdk.model.api.PlaystateRequest
import org.jellyfin.sdk.model.serializer.toUUID
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RemoteReceiverTest {
    private val api = RemoteFakeApi()
    private val caps = "/Sessions/Capabilities"
    private var listed = true

    init {
        api.sessions = { sessionsJson(sessionJson("own", PC_DEVICE, controllable = listed)) }
    }

    private fun TestScope.receiver() =
        RemoteReceiver(remoteSession(api), backgroundScope, now = { testScheduler.currentTime })

    private fun TestScope.collect(r: RemoteReceiver): MutableList<RemoteDecision> {
        val got = mutableListOf<RemoteDecision>()
        backgroundScope.launch { r.events.collect { if (r.isCurrent(it)) got += it.decision } }
        return got
    }

    private fun TestScope.advance(ms: Long) {
        testScheduler.advanceTimeBy(ms)
        runCurrent()
    }

    private fun stop(user: String?) = PlaystateMessage(PlaystateRequest(PlaystateCommand.STOP, null, user), UUID.randomUUID())

    @Test
    fun `off by default - no capabilities, no websocket`() = runTest {
        val r = receiver()
        advance(60_000)
        assertEquals(ReceiverState.OFF, r.state.value)
        assertFalse(r.enabled)
        assertEquals(0, api.socket.started)
        assertTrue(api.calls.isEmpty())
    }

    @Test
    fun `enabled it registers, listens and passes on checked commands in order`() = runTest {
        val r = receiver()
        val got = collect(r)
        r.enable()
        runCurrent()
        val on = api.posts(caps).single()
        assertEquals(true, on.query["supportsMediaControl"])
        assertEquals(2, api.socket.active)
        assertEquals(ReceiverState.CONNECTING, r.state.value)
        advance(3_000)
        assertEquals(ReceiverState.READY, r.state.value)

        api.socket.messages.emit(
            PlayMessage(PlayRequest(listOf(Ids.MOVIE.toUUID()), 0, PlayCommand.PLAY_NOW, Ids.USER.toUUID()), UUID.randomUUID()),
        )
        api.socket.messages.emit(stop(OTHER_USER.replace("-", "")))
        api.socket.messages.emit(stop(Ids.USER.replace("-", "")))
        runCurrent()
        assertEquals(
            listOf(
                RemoteDecision.Accept(RemoteCommand.Play(Ids.MOVIE, 0.0)),
                RemoteDecision.Reject(RemoteRejection.FOREIGN_CONTROLLER),
                RemoteDecision.Accept(RemoteCommand.Stop),
            ),
            got,
        )
    }

    @Test
    fun `disabling closes the websocket, tells the server and drops queued commands`() = runTest {
        val r = receiver()
        r.enable()
        advance(3_000)
        api.socket.messages.emit(stop(null))
        runCurrent()
        r.disable()
        // The command arrived before, but nobody acted on it yet: it no longer counts.
        val got = collect(r)
        runCurrent()
        assertEquals(emptyList(), got)
        assertEquals(0, api.socket.active)
        assertEquals(ReceiverState.OFF, r.state.value)
        val off = api.posts(caps).last()
        assertEquals(false, off.query["supportsMediaControl"])
    }

    @Test
    fun `a quick off and on waits for the SDK to let go of the old connection`() = runTest {
        val r = receiver()
        r.enable()
        advance(3_000)
        r.disable()
        runCurrent()
        r.enable()
        advance(5_000)
        assertEquals(0, api.socket.active, "still within the SDK's 5 s")
        advance(1_000)
        assertEquals(2, api.socket.active)
        assertEquals(listOf(true, false, true), api.posts(caps).map { it.query["supportsMediaControl"] })
    }

    @Test
    fun `a device the server no longer lists registers again and then reconnects`() = runTest {
        val r = receiver()
        r.enable()
        advance(3_000)
        assertEquals(ReceiverState.READY, r.state.value)
        listed = false // e.g. the server restarted and closed the socket cleanly
        advance(30_000)
        assertEquals(ReceiverState.RETRYING, r.state.value)
        assertEquals(2, api.posts(caps).size, "registered again first")
        assertEquals(0, api.socket.active)
        listed = true
        advance(6_000)
        assertEquals(4, api.socket.started)
        advance(3_000)
        assertEquals(ReceiverState.READY, r.state.value)
    }

    @Test
    fun `server errors while checking keep the subscription and retry later`() = runTest {
        val r = receiver()
        r.enable()
        api.answer = { if (it.method == HttpMethod.GET) java.io.IOException("offline") else null }
        advance(3_000)
        assertEquals(ReceiverState.RETRYING, r.state.value)
        assertEquals(2, api.socket.active)
        api.answer = { null }
        advance(30_000)
        assertEquals(ReceiverState.READY, r.state.value)
    }

    @Test
    fun `close ends it for good`() = runTest {
        val r = receiver()
        r.enable()
        advance(3_000)
        r.close()
        r.enable()
        advance(10_000)
        assertFalse(r.enabled)
        assertEquals(0, api.socket.active)
        assertEquals(false, api.posts(caps).last().query["supportsMediaControl"])
    }
}
