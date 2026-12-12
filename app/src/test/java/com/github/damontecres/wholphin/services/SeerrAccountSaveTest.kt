package com.github.damontecres.wholphin.services

import com.github.damontecres.wholphin.api.seerr.SeerrApiClient
import com.github.damontecres.wholphin.api.seerr.model.PublicSettings
import com.github.damontecres.wholphin.api.seerr.model.User
import com.github.damontecres.wholphin.data.SeerrServerDao
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.data.model.SeerrAuthMethod
import com.github.damontecres.wholphin.data.model.SeerrServer
import com.github.damontecres.wholphin.data.model.SeerrServerUsers
import com.github.damontecres.wholphin.data.model.SeerrUser
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.util.UUID

class SeerrAccountSaveTest {
    private val firstAccount = jellyfinUser(11)
    private val secondAccount = jellyfinUser(22)
    private var selected = firstAccount
    private val serverRepository =
        mockk<ServerRepository> {
            every { currentUser } answers { selected }
        }
    private val dao = mockk<SeerrServerDao>()
    private val api = mockk<SeerrApi>(relaxUnitFun = true)
    private val repository = SeerrServerRepository(api, dao, serverRepository)
    private val candidateUrl = "https://new-seerr.example"
    private val secondServer = SeerrServer(id = 9, url = "https://second-seerr.example")
    private val secondUser = SeerrUser(secondAccount.rowId, secondServer.id, SeerrAuthMethod.API_KEY, null, null, "key-b")

    @Test
    fun `a switch while validating rejects a subsequent save for the earlier account`() =
        runTest {
            val entered = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            val client = candidateClient {
                entered.complete(Unit)
                finish.await()
                mockk()
            }
            val setup = async { prepare() }
            entered.await()

            val secondClient = mockSecondAccount()
            switchToSecondAccount()
            finish.complete(Unit)

            assertFalse(repository.saveServerForAccount(setup.await()))
            coVerify(exactly = 0) { dao.replaceUserServer(any(), any()) }
            assertSecondAccount(secondClient, client)
        }

    @Test
    fun `failing settings lookup leaves the switched account active and writes no credentials`() =
        runTest {
            val entered = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            val failure = IOException("settings unavailable")
            val client = candidateClient {
                entered.complete(Unit)
                finish.await()
                throw failure
            }
            val setup = launch {
                try {
                    prepare()
                    fail("Settings failure should reach the form")
                } catch (ex: IOException) {
                    assertSame(failure, ex)
                }
            }
            entered.await()

            val secondClient = mockSecondAccount()
            switchToSecondAccount()
            finish.complete(Unit)
            setup.join()

            coVerify(exactly = 0) { dao.replaceUserServer(any(), any()) }
            assertSecondAccount(secondClient, client)
        }

    @Test
    fun `switching during a successful write retains the original owner without activating its client`() =
        runTest {
            val firstWrite = CompletableDeferred<SeerrUser>()
            val finishWrite = CompletableDeferred<Unit>()
            val client = candidateClient()
            val prepared = prepare()
            coEvery { dao.replaceUserServer(any(), any()) } coAnswers {
                firstWrite.complete(secondArg())
                finishWrite.await()
                firstArg<SeerrServer>().copy(id = 12)
            }
            val save = async { repository.saveServerForAccount(prepared) }
            assertEquals(firstAccount.rowId, firstWrite.await().jellyfinUserRowId)

            val secondClient = mockSecondAccount()
            selected = secondAccount
            val switch = launch(start = CoroutineStart.UNDISPATCHED) { switchToSecondAccount() }
            verify(exactly = 0) { api.update("", null) }
            finishWrite.complete(Unit)

            assertTrue(save.await())
            switch.join()
            assertSecondAccount(secondClient, client)
        }

    @Test
    fun `failed database write during a switch cannot clear the new connection`() =
        runTest {
            val entered = CompletableDeferred<Unit>()
            val finishWrite = CompletableDeferred<Unit>()
            val client = candidateClient()
            val prepared = prepare()
            val failure = IOException("database write failed")
            coEvery { dao.replaceUserServer(any(), any()) } coAnswers {
                entered.complete(Unit)
                finishWrite.await()
                throw failure
            }
            val save = launch {
                try {
                    repository.saveServerForAccount(prepared)
                    fail("Database failure should reach the form")
                } catch (ex: IOException) {
                    // Across withContext, stack trace recovery may wrap the original IOException.
                    assertEquals(failure.message, ex.message)
                    assertSame(failure, ex.cause ?: ex)
                }
            }
            entered.await()

            val secondClient = mockSecondAccount()
            selected = secondAccount
            val switch = launch(start = CoroutineStart.UNDISPATCHED) { switchToSecondAccount() }
            verify(exactly = 0) { api.update("", null) }
            finishWrite.complete(Unit)

            save.join()
            switch.join()
            assertSecondAccount(secondClient, client)
        }

    private fun jellyfinUser(rowId: Int) =
        JellyfinUser(
            rowId = rowId,
            id = UUID.randomUUID(),
            serverId = UUID.randomUUID(),
            name = "user-$rowId",
            accessToken = null,
        )

    private suspend fun prepare() =
        repository.prepareServerForAccount(firstAccount.rowId, candidateUrl, SeerrAuthMethod.API_KEY, null, "key-a")

    private fun candidateClient(settings: suspend () -> PublicSettings = { mockk() }): SeerrApiClient =
        mockClient(1, settings).also {
            every { api.newClient(candidateUrl, "key-a") } returns it
        }

    private fun mockSecondAccount(): SeerrApiClient {
        coEvery { dao.getUsersByJellyfinUser(secondAccount.rowId) } returns listOf(secondUser)
        coEvery { dao.getServer(secondServer.id) } returns SeerrServerUsers(secondServer, listOf(secondUser))
        return mockClient(2) { mockk() }.also {
            every { api.newClient(secondServer.url, secondUser.credential) } returns it
        }
    }

    private fun mockClient(
        id: Int,
        settings: suspend () -> PublicSettings,
    ): SeerrApiClient =
        mockk {
            every { usersApi } returns mockk { coEvery { authMeGet() } returns User(id = id) }
            every { settingsApi } returns mockk { coEvery { settingsPublicGet() } coAnswers { settings() } }
        }

    private suspend fun switchToSecondAccount() {
        selected = secondAccount
        repository.clearForAccount(secondAccount.rowId)
        repository.restoreForAccount(secondAccount.rowId, settings = null)
    }

    private fun assertSecondAccount(
        secondClient: SeerrApiClient,
        candidateClient: SeerrApiClient,
    ) {
        val connection = repository.connection.value.connection as SeerrConnectionStatus.Success
        assertEquals(secondUser, connection.current.user)
        assertEquals(2, connection.current.config.id)
        verify(exactly = 1) { api.update("", null) }
        verify(exactly = 1) { api.activate(secondClient) }
        verify(exactly = 0) { api.activate(candidateClient) }
    }
}
