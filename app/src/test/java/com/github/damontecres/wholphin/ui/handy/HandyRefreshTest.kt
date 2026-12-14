package com.github.damontecres.wholphin.ui.handy

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.github.damontecres.wholphin.data.CurrentUser
import com.github.damontecres.wholphin.data.model.JellyfinServer
import com.github.damontecres.wholphin.data.model.JellyfinUser
import com.github.damontecres.wholphin.services.ImageUrlService
import com.github.damontecres.wholphin.ui.LocalImageUrlService
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class HandyRefreshTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `one refresh per visit includes changes made while away and later changes still refresh`() {
        val actions = HandyAktionen()
        val visible = mutableStateOf(true)
        val requests = mutableListOf<Long>()
        compose.setContent {
            val pages = rememberSaveableStateHolder()
            CompositionLocalProvider(LocalHandyAktionen provides actions) {
                if (visible.value) {
                    pages.SaveableStateProvider("history") {
                        OnPageVisitOrItemChange { requests.add(actions.aenderung.value) }
                    }
                }
            }
        }
        compose.runOnIdle { visible.value = false }
        compose.runOnIdle {
            actions.geaendert()
            actions.geaendert()
            visible.value = true
        }
        compose.runOnIdle { actions.geaendert() }
        compose.runOnIdle { visible.value = false }
        compose.runOnIdle { visible.value = true }
        compose.runOnIdle { assertEquals(listOf(0L, 2L, 3L, 3L), requests) }
    }

    @Test
    fun `queued episodes request their own previews only in the signed-in owners tab`() {
        val server = JellyfinServer(UUID.randomUUID(), "Test", "https://example.invalid", null)
        val user = JellyfinUser(id = UUID.randomUUID(), name = "Test", serverId = server.id, accessToken = null)
        val current = mutableStateOf<CurrentUser?>(null)
        val series = UUID.randomUUID()
        val first = HandyDownload(UUID.randomUUID(), server.id, user.id, DownloadArt.ORIGINAL, BaseItemKind.EPISODE, "One", series)
        val second = first.copy(itemId = UUID.randomUUID(), titel = "Two")
        val downloads = MutableStateFlow(listOf(first, second).associateBy { it.itemId })
        val vm = mockk<HandyDownloadsViewModel>()
        every { vm.alle } returns downloads
        every { vm.platz } returns MutableStateFlow(null)
        every { vm.mobilErlaubt } returns MutableStateFlow(false)
        every { vm.warteGrund() } returns null
        every { vm.dateiVon(any(), null) } returns null
        every { vm.platzZaehlen() } returns Job()
        val urls = mockk<ImageUrlService>()
        every { urls.getItemImageUrl(any<UUID>(), ImageType.PRIMARY, fillWidth = any()) } returns null
        compose.setContent {
            CompositionLocalProvider(LocalImageUrlService provides urls) {
                HandyDownloadsSeite(onAbspielen = {}, current = current.value, viewModel = vm)
            }
        }
        compose.runOnIdle { current.value = CurrentUser(server, user.copy(id = UUID.randomUUID())) }
        compose.runOnIdle { current.value = CurrentUser(server.copy(id = UUID.randomUUID()), user) }
        compose.runOnIdle {
            verify(exactly = 0) { urls.getItemImageUrl(any<UUID>(), ImageType.PRIMARY, fillWidth = any()) }
            current.value = CurrentUser(server, user)
        }
        compose.runOnIdle {
            downloads.value = downloads.value + (first.itemId to first.copy(zustand = DownloadZustand.LAEUFT, geladenBytes = 100))
        }
        compose.runOnIdle {
            for (id in listOf(series, first.itemId, second.itemId)) {
                verify(exactly = 1) { urls.getItemImageUrl(id, ImageType.PRIMARY, fillWidth = any()) }
            }
        }
    }

    @Test
    fun `downloads scan once on entry and resume and on completion or removal but not progress`() {
        val owner =
            object : LifecycleOwner {
                override val lifecycle = LifecycleRegistry(this)
            }
        val movie = HandyDownload(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), DownloadArt.ORIGINAL, BaseItemKind.MOVIE, "Moon")
        val downloads = MutableStateFlow(mapOf(movie.itemId to movie))
        val scans = mutableListOf<Job>()
        val vm = mockk<HandyDownloadsViewModel>()
        every { vm.alle } returns downloads
        every { vm.platz } returns MutableStateFlow(null)
        every { vm.mobilErlaubt } returns MutableStateFlow(false)
        every { vm.warteGrund() } returns null
        every { vm.dateiVon(any(), null) } returns null
        every { vm.platzZaehlen() } answers { Job().also { scans.add(it) } }
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                HandyDownloadsSeite(onAbspielen = {}, viewModel = vm)
            }
        }
        compose.runOnIdle {
            assertEquals(1, scans.size)
            downloads.value = mapOf(movie.itemId to movie.copy(geladenBytes = 100))
        }
        compose.runOnIdle {
            assertEquals(1, scans.size)
            downloads.value = mapOf(movie.itemId to movie.copy(zustand = DownloadZustand.FERTIG))
        }
        compose.runOnIdle {
            assertEquals(2, scans.size)
            assertTrue(scans.first().isCancelled)
            downloads.value = emptyMap()
        }
        compose.runOnIdle {
            assertEquals(3, scans.size)
            owner.lifecycle.currentState = Lifecycle.State.STARTED
            assertTrue(scans.last().isCancelled)
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
        }
        compose.runOnIdle { assertEquals(4, scans.size) }
    }
}
