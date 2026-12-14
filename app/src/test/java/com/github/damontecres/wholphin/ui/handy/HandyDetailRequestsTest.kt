package com.github.damontecres.wholphin.ui.handy

// ChiliFin: phone detail requests, including overlapping refreshes after playback.

import androidx.lifecycle.ViewModelStore
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.services.ExtrasService
import com.github.damontecres.wholphin.services.MediaManagementService
import com.github.damontecres.wholphin.services.TrailerService
import com.github.damontecres.wholphin.ui.successQueryResult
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.imageApi
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.operations.ImageApi
import org.jellyfin.sdk.api.operations.ItemsApi
import org.jellyfin.sdk.api.operations.UserLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.BaseItemPerson
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.PersonKind
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class HandyDetailRequestsTest {
    private val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()
    private val api = mockk<ApiClient>()
    private val items = mockk<ItemsApi>()
    private val id = UUID.randomUUID()

    @Before
    fun setUp() {
        WholphinDispatchers.configure(dispatcher)
        every { api.itemsApi } returns items
    }

    @After
    fun tearDown() {
        store.clear()
        WholphinDispatchers.reset()
    }

    @Test
    fun `episode keeps multiple guest roles and their image without fetching favorites even on refresh`() =
        runTest(dispatcher) {
            val guest = BaseItemPerson(id = UUID.randomUUID(), name = "Guest", role = "A", type = PersonKind.GUEST_STAR, primaryImageTag = "tag")
            val episode = BaseItemDto(id = id, type = BaseItemKind.EPISODE, people = listOf(guest, guest.copy(role = "B")))
            val library = mockk<UserLibraryApi>()
            val images = mockk<ImageApi>()
            val management = mockk<MediaManagementService>()
            every { api.userLibraryApi } returns library
            every { api.imageApi } returns images
            every { images.getItemImageUrl(guest.id, ImageType.PRIMARY, tag = "tag") } returns "portrait"
            every { management.deletedItemFlow } returns MutableSharedFlow()
            coEvery { library.getItem(id) } returnsMany listOf(
                successResponse(episode),
                successResponse(episode.copy(people = listOf(guest.copy(role = "C")))),
            )
            val model =
                HandyDetailViewModel(
                    context = mockk(),
                    api = api,
                    serverRepository = mockk(),
                    itemPlaybackRepository = mockk { coEvery { getSelectedTracks(any(), any(), any()) } returns null },
                    userPreferencesService = mockk { coEvery { getCurrent() } returns mockk() },
                    favoriteWatchManager = mockk(),
                    trailerService = mockk(),
                    extrasService = mockk(),
                    mediaManagementService = management,
                    id = id,
                    umfang = HandyDetailUmfang.FOLGE,
                )
            store.put("episode", model)
            runCurrent()
            assertEquals(listOf("A", "B"), model.zustand.value.personen.map { it.role })
            assertEquals(listOf("portrait", "portrait"), model.zustand.value.personen.map { it.imageUrl })
            model.laden(still = true).join()
            assertEquals(listOf("C"), model.zustand.value.personen.map { it.role })
            coVerify(exactly = 2) { library.getItem(id) }
            verify { items wasNot Called }
            coVerify(exactly = 0) { management.canDelete(any()) }
        }

    @Test
    fun `series rows start from the series already fetched and only a refresh fetches it again`() =
        runTest(dispatcher) {
            val series = BaseItemDto(id = id, type = BaseItemKind.SERIES, name = "Show")
            val library = mockk<UserLibraryApi>()
            val management = mockk<MediaManagementService>()
            val extras = mockk<ExtrasService>()
            val trailers = mockk<TrailerService>()
            every { api.userLibraryApi } returns library
            every { management.deletedItemFlow } returns MutableSharedFlow()
            every { trailers.getRemoteTrailers(any()) } returns emptyList()
            coEvery { trailers.getLocalTrailers(any()) } returns emptyList()
            coEvery { extras.getExtras(id) } returns emptyList()
            coEvery { library.getItem(id) } returns successResponse(series.copy(name = "Show (fresh)"))
            val model =
                HandyDetailViewModel(
                    context = mockk(),
                    api = api,
                    serverRepository = mockk(relaxed = true),
                    itemPlaybackRepository = mockk(),
                    userPreferencesService = mockk(),
                    favoriteWatchManager = mockk(),
                    trailerService = trailers,
                    extrasService = extras,
                    mediaManagementService = management,
                    id = id,
                    umfang = HandyDetailUmfang.SERIE,
                )
            store.put("series", model)
            runCurrent()
            assertEquals(null, model.zustand.value.item)

            model.serieUebernehmen(BaseItem(series))
            runCurrent()
            model.serieUebernehmen(BaseItem(series))
            advanceUntilIdle()
            assertEquals("Show", model.zustand.value.item?.name)
            coVerify(exactly = 0) { library.getItem(any(), any()) }
            coVerify(exactly = 1) { extras.getExtras(id) }

            // After an edit the page refreshes quietly; that still asks the server.
            model.laden(still = true).join()
            assertEquals("Show (fresh)", model.zustand.value.item?.name)
            coVerify(exactly = 1) { library.getItem(id) }
        }

    @Test
    fun `late resume replies neither start fallback requests nor replace the newest episode`() =
        runTest(dispatcher) {
            val old = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.EPISODE)
            val latest = old.copy(id = UUID.randomUUID())
            val requests = mutableListOf<GetItemsRequest>()
            coEvery { items.getItems(capture(requests)) } coAnswers {
                val attempt = requests.size
                // Simulate replies already on their way when the server reports newer progress.
                if (attempt < 3) withContext(NonCancellable) { delay(100) }
                when (attempt) {
                    1 -> successQueryResult()
                    2 -> successQueryResult(listOf(old))
                    else -> successQueryResult(listOf(latest))
                }
            }
            val model = HandyNaechsteFolgeViewModel(api)
            store.put("series", model)
            repeat(3) {
                model.laden(id)
                runCurrent()
            }
            assertEquals(latest.id, model.folge.value?.id)
            advanceUntilIdle()
            assertEquals(latest.id, model.folge.value?.id)
            assertEquals(List(3) { listOf(ItemFilter.IS_RESUMABLE) }, requests.map { it.filters })
        }
}
