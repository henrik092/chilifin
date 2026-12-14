package app.chilifin.desktop.ui

import app.chilifin.desktop.ui.screens.SignInCalls
import app.chilifin.desktop.ui.screens.SignInFlow
import app.chilifin.shared.auth.QuickConnectCode
import app.chilifin.shared.auth.ServerInfo
import app.chilifin.shared.auth.Session
import app.chilifin.shared.auth.SignInError
import app.chilifin.shared.store.StoredServer
import app.chilifin.shared.store.StoredUser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The sign-in page runs one step at a time. Cancelling Quick Connect or choosing another server
 * stops the running step, clears its messages, and its late answers sign nobody in.
 */
class SignInFlowTest {
    private val server = ServerInfo("server-1", "Test", "http://jellyfin.test:8096", "12.4.0")
    private val code = QuickConnectCode("123456", "secret", "device-qc")
    private val session = Session(StoredServer("server-1", "Test", "http://jellyfin.test:8096"), StoredUser(TestItems.USER, "tester"), FakeBrowseApi())

    /** Answers held back until the test gives them; every poll takes the next answer from [polls]. */
    private class SlowCalls : SignInCalls {
        val connectAnswer = CompletableDeferred<ServerInfo>()
        val signInAnswer = CompletableDeferred<Session>()
        val startAnswer = CompletableDeferred<QuickConnectCode>()
        val polls = Channel<() -> Session?>(Channel.UNLIMITED)
        var signIns = 0
        var starts = 0
        var pollCount = 0

        override suspend fun connect(address: String) = connectAnswer.await()
        override suspend fun signIn(server: ServerInfo, username: String, password: String): Session {
            signIns++
            return signInAnswer.await()
        }
        override suspend fun startQuickConnect(server: ServerInfo): QuickConnectCode {
            starts++
            return startAnswer.await()
        }
        override suspend fun pollQuickConnect(server: ServerInfo, code: QuickConnectCode): Session? {
            pollCount++
            return polls.receive()()
        }
    }

    private fun CoroutineScope.flow(calls: SignInCalls, signedIn: MutableList<Session>) =
        SignInFlow(this, calls, server, pollMillis = 1).apply {
            describe = { "failed: ${it::class.simpleName}" }
            retryingText = "retrying"
            onSignedIn = { signedIn += it }
        }

    private suspend fun waitUntil(condition: () -> Boolean) = withTimeout(5_000) { while (!condition()) delay(1) }

    /** Gives a stopped step every chance to change something it should not. */
    private suspend fun settle() = delay(30)

    @Test
    fun `cancelling Quick Connect after a temporary failure clears the retry message for good`() = runBlocking {
        val calls = SlowCalls()
        val signedIn = mutableListOf<Session>()
        val flow = flow(calls, signedIn)
        flow.startQuickConnect()
        calls.startAnswer.complete(code)
        calls.polls.send { throw SignInError.Unreachable() }
        waitUntil { flow.error == "retrying" }
        assertSame(code, flow.quickConnect)

        flow.cancelQuickConnect()
        assertNull(flow.error)
        assertFalse(flow.quickConnectOpen)
        assertNull(flow.quickConnect)
        assertFalse(flow.busy)
        calls.polls.send { throw SignInError.Unreachable() }
        calls.polls.send { session }
        settle()
        assertNull(flow.error, "the stopped wait shows nothing any more")
        assertTrue(signedIn.isEmpty())
    }

    @Test
    fun `a slow Quick Connect start blocks the password sign-in and can be cancelled before the code comes`() = runBlocking {
        val calls = SlowCalls()
        val signedIn = mutableListOf<Session>()
        val flow = flow(calls, signedIn)
        flow.startQuickConnect()
        assertTrue(flow.busy)
        assertTrue(flow.quickConnectOpen, "the Quick Connect panel replaces the form right away")
        assertNull(flow.quickConnect)

        flow.signIn("tester", "pw")
        settle()
        assertEquals(0, calls.signIns, "no password sign-in next to Quick Connect")

        flow.cancelQuickConnect()
        assertFalse(flow.busy)
        calls.startAnswer.complete(code)
        settle()
        assertFalse(flow.quickConnectOpen)
        assertNull(flow.quickConnect, "the late code is not shown")
        assertEquals(0, calls.pollCount)

        flow.signIn("tester", "pw")
        waitUntil { calls.signIns == 1 }
        calls.signInAnswer.complete(session)
        waitUntil { !flow.busy }
        assertEquals(listOf(session), signedIn)
    }

    @Test
    fun `another server stops a running password sign-in, its late result signs nobody in`() = runBlocking {
        val calls = SlowCalls()
        val signedIn = mutableListOf<Session>()
        val flow = flow(calls, signedIn)
        flow.signIn("tester", "pw")
        waitUntil { calls.signIns == 1 }
        assertTrue(flow.busy)
        flow.startQuickConnect()
        assertEquals(0, calls.starts, "no Quick Connect next to the password sign-in")
        assertFalse(flow.quickConnectOpen)

        flow.otherServer()
        assertNull(flow.server)
        assertFalse(flow.busy)
        calls.signInAnswer.complete(session)
        settle()
        assertTrue(signedIn.isEmpty())
        assertNull(flow.error)
    }

    @Test
    fun `another server stops a password sign-in whose late failure shows nothing`() = runBlocking {
        val calls = SlowCalls()
        val flow = flow(calls, mutableListOf())
        flow.signIn("tester", "pw")
        waitUntil { calls.signIns == 1 }
        flow.otherServer()
        calls.signInAnswer.completeExceptionally(SignInError.WrongCredentials())
        settle()
        assertNull(flow.error)
        assertFalse(flow.busy)
    }

    @Test
    fun `another server stops the Quick Connect wait`() = runBlocking {
        val calls = SlowCalls()
        val signedIn = mutableListOf<Session>()
        val flow = flow(calls, signedIn)
        flow.startQuickConnect()
        calls.startAnswer.complete(code)
        waitUntil { flow.quickConnect != null }

        flow.otherServer()
        assertFalse(flow.quickConnectOpen)
        assertFalse(flow.busy)
        calls.polls.send { session }
        settle()
        assertTrue(signedIn.isEmpty())
    }

    @Test
    fun `Quick Connect signs in once confirmed and a passing network error disappears`() = runBlocking {
        val calls = SlowCalls()
        val signedIn = mutableListOf<Session>()
        val flow = flow(calls, signedIn)
        flow.startQuickConnect()
        calls.startAnswer.complete(code)
        calls.polls.send { throw SignInError.Unreachable() }
        waitUntil { flow.error == "retrying" }
        calls.polls.send { null }
        waitUntil { flow.error == null }
        calls.polls.send { session }
        waitUntil { !flow.busy }
        assertEquals(listOf(session), signedIn)
    }

    @Test
    fun `an expired code ends Quick Connect with its message and frees the form`() = runBlocking {
        val calls = SlowCalls()
        val flow = flow(calls, mutableListOf())
        flow.startQuickConnect()
        calls.startAnswer.complete(code)
        calls.polls.send { throw SignInError.QuickConnectCodeInvalid() }
        waitUntil { !flow.busy }
        assertEquals("failed: QuickConnectCodeInvalid", flow.error)
        assertFalse(flow.quickConnectOpen)
        assertSame(server, flow.server)
    }
}
