package com.github.damontecres.wholphin.ui.handy

import android.app.Application
import android.content.Context
import app.chilifin.shared.remote.RemoteTarget
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.preferences.AppPreferences
import com.github.damontecres.wholphin.preferences.UserPreferences
import com.github.damontecres.wholphin.preferences.updatePlaybackPreferences
import com.github.damontecres.wholphin.services.HandyFernStarts
import com.github.damontecres.wholphin.services.TICKS_PRO_MS
import com.github.damontecres.wholphin.services.UserPreferencesService
import com.github.damontecres.wholphin.ui.successResponse
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.configure
import com.github.damontecres.wholphin.util.reset
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.api.operations.SessionApi
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.PlayCommand
import org.jellyfin.sdk.model.api.PlaybackOrder
import org.jellyfin.sdk.model.api.PlayerStateInfo
import org.jellyfin.sdk.model.api.PlaystateCommand
import org.jellyfin.sdk.model.api.RepeatMode
import org.jellyfin.sdk.model.api.SessionInfoDto
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.LocalDateTime
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class HandyFernsteuerungViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val context = mockk<Context>()
    private val api = mockk<ApiClient>()
    private val sessions = mockk<SessionApi>()
    private val repository = mockk<ServerRepository>()
    private val preferences = mockk<UserPreferencesService>()
    private val local = AppPreferences.getDefaultInstance().updatePlaybackPreferences {
        skipBackMs = 15_000
        skipForwardMs = 30_000
    }
    private val prefs = MutableStateFlow(UserPreferences(local, null))
    private val user = JellyfinUser(id = UUID.randomUUID(), name = "Test", serverId = UUID.randomUUID(), accessToken = null)
    private val a = RemoteTarget("session-a", "a", "TV A")
    private val b = RemoteTarget("session-b", "b", "TV B")
    private val time = LocalDateTime.of(2026, 12, 13, 12, 0)
    private val requests = mutableListOf<CompletableDeferred<List<SessionInfoDto>>>()
    private val commands = mutableListOf<SentCommand>()

    private data class SentCommand(
        val sessionId: String,
        val command: PlaystateCommand,
        val ticks: Long?,
        val reply: CompletableDeferred<Unit> = CompletableDeferred(),
    )

    @Before
    fun setUp() {
        WholphinDispatchers.configure(dispatcher)
        every { api.sessionApi } returns sessions
        every { api.deviceInfo } returns DeviceInfo("phone", "Test phone")
        every { preferences.flow } returns prefs
        every { repository.currentUser } returns user
        coEvery { sessions.getSessions(controllableByUserId = user.id) } coAnswers {
            val reply = CompletableDeferred<List<SessionInfoDto>>()
            requests.add(reply)
            // The caller can cancel while a success or failure is still on its way.
            withContext(NonCancellable) { successResponse(reply.await()) }
        }
        coEvery { sessions.sendPlaystateCommand(any(), any(), any()) } coAnswers {
            val command = SentCommand(firstArg(), secondArg(), thirdArg())
            commands.add(command)
            successResponse(command.reply.await())
        }
    }

    @After
    fun tearDown() {
        WholphinDispatchers.reset()
    }

    private fun viewModel() = HandyFernsteuerungViewModel(context, api, repository, HandyFernStarts(), preferences)

    private fun session(
        target: RemoteTarget,
        title: String,
        position: Long,
        paused: Boolean = true,
    ) = SessionInfoDto(
        id = target.sessionId,
        deviceId = target.deviceId,
        userId = user.id,
        playableMediaTypes = listOf(MediaType.VIDEO),
        lastActivityDate = time,
        lastPlaybackCheckIn = time,
        nowPlayingItem = BaseItemDto(id = UUID.randomUUID(), name = title, type = BaseItemKind.MOVIE),
        playState = PlayerStateInfo(
            positionTicks = position * TICKS_PRO_MS,
            isPaused = paused,
            canSeek = true,
            isMuted = false,
            repeatMode = RepeatMode.REPEAT_NONE,
            playbackOrder = PlaybackOrder.DEFAULT,
        ),
        isActive = true,
        supportsMediaControl = true,
        supportsRemoteControl = true,
        hasCustomDeviceName = false,
        supportedCommands = emptyList(),
    )

    private fun HandyFernsteuerungViewModel.assertStatus(title: String, expectedPosition: Long) {
        val status = checkNotNull(anzeige.value)
        assertTrue(status.erreichbar)
        assertTrue(status.pausiert)
        assertEquals(title, status.item?.name)
        assertEquals(expectedPosition, position())
    }

    @Test
    fun `remote buttons use the same local fallback and live account settings as the video`() =
        runTest(dispatcher) {
            val model = viewModel()
            assertEquals(15, sprungZahl(model.steps.first().zurueck))
            assertEquals(30, sprungZahl(model.steps.first().vor))
            prefs.value = UserPreferences(local, null, mapOf("forward" to "40", "back" to "20"))
            val steps = model.steps.first()
            assertEquals(40, sprungZahl(steps.vor))
            assertEquals(20, sprungZahl(steps.zurueck))
            model.waehlen(a)
            backgroundScope.launch { model.statusVerfolgen() }
            runCurrent()
            requests.single().complete(listOf(session(a, "Current", 15_000)))
            runCurrent()
            model.springen(steps.vor.inWholeMilliseconds)
            model.springen(-steps.zurueck.inWholeMilliseconds)
            runCurrent()
            assertEquals(55_000L * TICKS_PRO_MS, commands.single().ticks)
            commands.single().reply.complete(Unit)
            runCurrent()
            assertEquals(35_000L * TICKS_PRO_MS, commands.last().ticks)
            commands.last().reply.complete(Unit)
            runCurrent()
            requests.last().complete(listOf(session(a, "Current", 35_000)))
            runCurrent()
        }

    @Test
    fun `a newer session on the same device cannot take the selected session's commands`() =
        runTest(dispatcher) {
            val model = viewModel()
            model.waehlen(a)
            backgroundScope.launch { model.statusVerfolgen() }
            runCurrent()
            val original = session(a, "Current", 15_000)
            val another = original.copy(id = "new", lastActivityDate = time.plusSeconds(5))
            requests.single().complete(listOf(original, another))
            runCurrent()
            model.stoppen()
            runCurrent()
            assertEquals(a.sessionId, commands.single().sessionId)
            commands.single().reply.complete(Unit)
            runCurrent()
            requests.last().complete(listOf(another, original.copy(userId = UUID.randomUUID())))
            runCurrent()
            assertTrue(model.anzeige.value?.erreichbar == false)
            assertEquals(1, commands.size)
        }

    @Test
    fun `parallel polls share one request and old replies cannot publish after A B A`() =
        runTest(dispatcher) {
            val model = viewModel()
            backgroundScope.launch { model.statusVerfolgen() }
            backgroundScope.launch { model.statusVerfolgen() }
            model.waehlen(a)
            runCurrent()
            assertEquals(1, requests.size)
            model.waehlen(b)
            runCurrent()
            assertEquals(2, requests.size)
            model.waehlen(a)
            runCurrent()
            assertEquals(3, requests.size)

            requests[2].complete(listOf(session(a, "Current", 83_000)))
            runCurrent()
            model.assertStatus("Current", 83_000)
            requests[0].complete(listOf(session(a, "Old", 10_000, paused = false)))
            runCurrent()
            model.assertStatus("Current", 83_000)
            requests[1].completeExceptionally(IOException("Old device failed"))
            runCurrent()
            model.assertStatus("Current", 83_000)
        }

    @Test
    fun `pause and seek are sent in order and get a fresh shared status after completion`() =
        runTest(dispatcher) {
            val model = viewModel()
            val playing = session(a, "Current", 15_000, paused = false)
            model.waehlen(a)
            backgroundScope.launch { model.statusVerfolgen() }
            runCurrent()
            requests.single().complete(listOf(playing))
            runCurrent()
            advanceTimeBy(2_000)
            runCurrent()
            assertEquals(2, requests.size)

            model.pauseUmschalten()
            model.suchen(90_000)
            runCurrent()
            assertEquals(PlaystateCommand.PAUSE, commands.single().command)
            model.assertStatus("Current", 90_000)
            commands[0].reply.complete(Unit)
            runCurrent()
            assertEquals(listOf(PlaystateCommand.PAUSE, PlaystateCommand.SEEK), commands.map { it.command })
            assertEquals(90_000L * TICKS_PRO_MS, commands[1].ticks)
            assertEquals(2, requests.size)
            commands[1].reply.complete(Unit)
            runCurrent()
            assertEquals(3, requests.size)

            val updated =
                playing.copy(playState = playing.playState!!.copy(positionTicks = 90_000L * TICKS_PRO_MS, isPaused = true))
            requests[2].complete(listOf(updated))
            runCurrent()
            // The late pre-command request must not hold up the periodic polls either.
            advanceTimeBy(2_000)
            runCurrent()
            assertEquals(4, requests.size)
            requests[3].complete(listOf(updated))
            runCurrent()
            requests[1].complete(listOf(session(a, "Superseded", 5_000, paused = false)))
            runCurrent()
            model.assertStatus("Current", 90_000)
        }

    @Test
    fun `the new device can receive commands while the old device finishes its queue`() =
        runTest(dispatcher) {
            val model = viewModel()
            model.waehlen(a)
            backgroundScope.launch { model.statusVerfolgen() }
            runCurrent()
            requests.single().complete(listOf(session(a, "A", 15_000)))
            runCurrent()
            model.stoppen()
            model.suchen(30_000)
            runCurrent()

            model.waehlen(b)
            runCurrent()
            requests[1].complete(listOf(session(b, "B", 40_000)))
            runCurrent()
            model.stoppen()
            runCurrent()
            assertEquals(listOf("session-a", "session-b"), commands.map { it.sessionId })
            commands[1].reply.complete(Unit)
            runCurrent()
            requests[2].complete(listOf(session(b, "B updated", 50_000)))
            runCurrent()

            commands[0].reply.completeExceptionally(IOException("Old device command failed"))
            runCurrent()
            // The failed send invalidates the last check for A. Verify A again before its pending seek.
            assertEquals(2, commands.size)
            assertEquals(4, requests.size)
            requests[3].complete(listOf(session(a, "A still here", 15_000)))
            runCurrent()
            assertEquals(listOf("session-a", "session-b", "session-a"), commands.map { it.sessionId })
            assertEquals(listOf(PlaystateCommand.STOP, PlaystateCommand.STOP, PlaystateCommand.SEEK), commands.map { it.command })
            commands[2].reply.complete(Unit)
            runCurrent()

            assertEquals(4, requests.size)
            verify { context wasNot Called }
            model.assertStatus("B updated", 50_000)
        }

    @Test
    fun `play rechecks even a freshly polled target and never redirects after its user changes`() =
        runTest(dispatcher) {
            val model = viewModel()
            val item = BaseItem(BaseItemDto(id = UUID.randomUUID(), name = "Movie", type = BaseItemKind.MOVIE))
            model.waehlen(a)
            backgroundScope.launch { model.statusVerfolgen() }
            runCurrent()
            val selected = session(a, "A", 15_000)
            requests.single().complete(listOf(selected))
            runCurrent()
            assertTrue(model.abspielen(item))
            runCurrent()
            assertEquals(2, requests.size)
            model.waehlen(null)
            runCurrent()
            requests[1].complete(listOf(selected.copy(userId = UUID.randomUUID()), selected.copy(id = "new")))
            runCurrent()
            coVerify(exactly = 0) {
                sessions.play(
                    sessionId = any(),
                    playCommand = PlayCommand.PLAY_NOW,
                    itemIds = listOf(item.id),
                    startPositionTicks = 0L,
                )
            }
            verify { context wasNot Called }
        }

    @Test
    fun `play resolves the originally selected device even when selection changes during lookup`() =
        runTest(dispatcher) {
            val model = viewModel()
            val item = BaseItem(BaseItemDto(id = UUID.randomUUID(), name = "Play on A", type = BaseItemKind.MOVIE))
            coEvery {
                sessions.play(
                    sessionId = "session-a",
                    playCommand = PlayCommand.PLAY_NOW,
                    itemIds = listOf(item.id),
                    startPositionTicks = 0L,
                )
            } returns successResponse(Unit)
            model.waehlen(a)
            assertTrue(model.abspielen(item))
            runCurrent()

            model.waehlen(b)
            backgroundScope.launch { model.statusVerfolgen() }
            runCurrent()
            val current = session(b, "B", 40_000)
            requests[1].complete(listOf(current))
            runCurrent()
            requests[0].complete(listOf(current, session(a, "A", 10_000)))
            runCurrent()

            coVerify(exactly = 1) {
                sessions.play(
                    sessionId = "session-a",
                    playCommand = PlayCommand.PLAY_NOW,
                    itemIds = listOf(item.id),
                    startPositionTicks = 0L,
                )
            }
            assertEquals(2, requests.size)
            verify { context wasNot Called }
            model.assertStatus("B", 40_000)
        }
}
