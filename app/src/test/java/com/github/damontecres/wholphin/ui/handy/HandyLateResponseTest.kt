package com.github.damontecres.wholphin.ui.handy

import androidx.lifecycle.ViewModelStore
import com.github.damontecres.wholphin.data.ServerRepository
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.services.SeerrService
import com.github.damontecres.wholphin.services.VerlaufService
import com.github.damontecres.wholphin.ui.search.SearchResult
import com.github.damontecres.wholphin.ui.successQueryResult
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.configure
import com.github.damontecres.wholphin.util.reset
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.operations.ItemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class HandyLateResponseTest {
    private val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()
    private val movie = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE, name = "Moon")

    @Before
    fun setUp() = WholphinDispatchers.configure(dispatcher)

    @After
    fun tearDown() {
        store.clear()
        WholphinDispatchers.reset()
    }

    @Test
    fun `a late search response cannot replace the next query's results`() =
        runTest(dispatcher) {
            val api = mockk<ApiClient>()
            val items = mockk<ItemsApi>()
            every { api.itemsApi } returns items
            coEvery { items.getItems(any<GetItemsRequest>()) } coAnswers {
                if (firstArg<GetItemsRequest>().searchTerm == "old") {
                    withContext(NonCancellable) { delay(100) }
                    successQueryResult()
                } else {
                    successQueryResult(listOf(movie))
                }
            }
            val vm = HandySucheViewModel(api, mockk<SeerrService>())
            store.put("search", vm)
            vm.suchen("old", listOf(movie.type), false)
            runCurrent()
            vm.suchen("Moon", listOf(movie.type), false)
            advanceUntilIdle()
            assertEquals(SearchResult.Success(listOf(BaseItem(movie))), vm.ergebnisse.value[movie.type])
        }

    @Test
    fun `a late history refresh cannot undo a new watched entry`() =
        runTest(dispatcher) {
            val users = mockk<ServerRepository>()
            val userId = UUID.randomUUID()
            every { users.currentUser } returns mockk { every { id } returns userId }
            val service = mockk<VerlaufService>()
            var requests = 0
            coEvery { service.laden(userId) } coAnswers {
                if (++requests == 1) {
                    withContext(NonCancellable) { delay(100) }
                    emptyList()
                } else {
                    listOf(BaseItem(movie))
                }
            }
            val vm = HandyVerlaufViewModel(users, service)
            store.put("history", vm)
            vm.laden(still = true)
            runCurrent()
            vm.laden(still = true)
            advanceUntilIdle()
            assertEquals(VerlaufZustand.Fertig(listOf(BaseItem(movie))), vm.zustand.value)
        }
}
