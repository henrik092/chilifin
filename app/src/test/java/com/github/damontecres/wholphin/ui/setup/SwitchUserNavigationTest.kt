package com.github.damontecres.wholphin.ui.setup

import android.content.Context
import com.github.damontecres.wholphin.data.CurrentUser
import com.github.damontecres.wholphin.data.JellyfinServerDao
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.services.ImageUrlService
import com.github.damontecres.wholphin.services.NavigationManager
import com.github.damontecres.wholphin.services.SetupDestination
import com.github.damontecres.wholphin.services.SetupNavigationManager
import com.github.damontecres.wholphin.test.server
import com.github.damontecres.wholphin.test.user
import com.github.damontecres.wholphin.ui.successResponse
import com.github.damontecres.wholphin.util.LoadingState
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.configure
import com.github.damontecres.wholphin.util.reset
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.quickConnectApi
import org.jellyfin.sdk.api.client.extensions.userApi
import org.jellyfin.sdk.api.operations.QuickConnectApi
import org.jellyfin.sdk.api.operations.UserApi
import org.jellyfin.sdk.model.api.AuthenticateUserByName
import org.jellyfin.sdk.model.api.AuthenticationResult
import org.jellyfin.sdk.model.api.QuickConnectDto
import org.jellyfin.sdk.model.api.QuickConnectResult
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import java.util.UUID

/**
 * ChiliFin: every way of signing in on the user list must start the app from a fresh home page.
 *
 * Release test 1.0.4: switching from a collection page to a second server with a new sign-in
 * showed the old collection again, loaded from the new server (HTTP 404).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwitchUserNavigationTest {
    private val testDispatcher = StandardTestDispatcher()

    private val context = mockk<Context>(relaxed = true)
    private val jellyfin = mockk<Jellyfin>(relaxed = true)
    private val api = mockk<ApiClient>(relaxed = true)
    private val userApi = mockk<UserApi>()
    private val quickConnectApi = mockk<QuickConnectApi>()
    private val serverRepository = mockk<ServerRepository>()
    private val serverDao = mockk<JellyfinServerDao>(relaxed = true)
    private val navigationManager = mockk<NavigationManager>(relaxed = true)
    private val setupNavigationManager = mockk<SetupNavigationManager>(relaxed = true)
    private val imageUrlService = mockk<ImageUrlService>(relaxed = true)

    private val secondServer = server()
    private val secondUser = user(secondServer.id)
    private val current = CurrentUser(secondServer, secondUser)
    private val authenticationResult =
        AuthenticationResult(null, null, "token", secondServer.id.toString())

    private fun viewModel() =
        SwitchUserViewModel(
            context,
            jellyfin,
            serverRepository,
            serverDao,
            navigationManager,
            setupNavigationManager,
            imageUrlService,
            secondServer,
        )

    @Before
    fun setUp() {
        WholphinDispatchers.configure(testDispatcher)
        every { jellyfin.options } returns mockk(relaxed = true)
        every { jellyfin.createApi(any(), any(), any(), any(), any()) } returns api
        every { api.userApi } returns userApi
        every { api.quickConnectApi } returns quickConnectApi
    }

    @After
    fun tearDown() {
        WholphinDispatchers.reset()
    }

    private fun SwitchUserViewModel.verifyFreshStart() {
        val status = state.value.switchUserState
        if (status is LoadingState.Error) throw AssertionError(status.message, status.exception)
        verifyOrder {
            navigationManager.reloadHome()
            setupNavigationManager.navigateTo(SetupDestination.AppContent(current))
        }
        verify(exactly = 1) { navigationManager.reloadHome() }
    }

    @Test
    fun `password sign-in on another server starts from a fresh home page`() =
        runTest(testDispatcher) {
            coEvery { userApi.authenticateUserByName(any<AuthenticateUserByName>()) } returns
                successResponse(authenticationResult)
            coEvery {
                serverRepository.changeUser(secondServer.url, authenticationResult, null)
            } returns current

            val viewModel = viewModel()
            viewModel.login(secondServer, null, "test-user", "secret")
            advanceUntilIdle()

            viewModel.verifyFreshStart()
        }

    @Test
    fun `Quick Connect sign-in on another server starts from a fresh home page`() =
        runTest(testDispatcher) {
            val secret = UUID.randomUUID().toString()
            coEvery { quickConnectApi.initiateQuickConnect() } returns
                successResponse(
                    QuickConnectResult(true, secret, "123456", "device", "TV", "ChiliFin", "1", LocalDateTime.now()),
                )
            coEvery { userApi.authenticateWithQuickConnect(QuickConnectDto(secret)) } returns
                successResponse(authenticationResult)
            coEvery {
                serverRepository.changeUser(secondServer.url, authenticationResult, null)
            } returns current

            val viewModel = viewModel()
            viewModel.initiateQuickConnect(secondServer, null)
            advanceUntilIdle()

            viewModel.verifyFreshStart()
        }

    @Test
    fun `saved user on another server starts from a fresh home page`() =
        runTest(testDispatcher) {
            coEvery { serverRepository.changeUser(secondServer, secondUser) } returns current

            val viewModel = viewModel()
            viewModel.trySwitchUser(secondUser).await()

            viewModel.verifyFreshStart()
        }
}
