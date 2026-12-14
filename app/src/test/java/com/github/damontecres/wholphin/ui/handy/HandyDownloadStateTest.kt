package com.github.damontecres.wholphin.ui.handy

import android.app.Application
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createComposeRule
import kotlinx.coroutines.flow.MutableStateFlow
import org.jellyfin.sdk.model.api.BaseItemKind
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class HandyDownloadStateTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `only changes to the observed download update the UI`() {
        val first = download("First").copy(zustand = DownloadZustand.LAEUFT)
        val second = download("Second").copy(zustand = DownloadZustand.LAEUFT)
        val downloads = MutableStateFlow(mapOf(first.itemId to first, second.itemId to second))
        val observed = mutableListOf<HandyDownload?>()
        compose.setContent {
            val entry = downloads.collectDownloadAsState(first.itemId).value
            SideEffect { observed += entry }
        }

        compose.runOnIdle {
            assertEquals(listOf(first), observed)
            downloads.value = mapOf(first.itemId to first.copy(), second.itemId to second.copy(geladenBytes = 20))
        }
        compose.runOnIdle { assertEquals(listOf(first), observed) }

        val progress = first.copy(geladenBytes = 10)
        val failed = progress.copy(zustand = DownloadZustand.FEHLER)
        val finished = first.copy(zustand = DownloadZustand.FERTIG, geladenBytes = 100, gesamtBytes = 100)
        val updates = listOf(progress, failed, null, first, finished, null)
        updates.forEach { entry ->
            compose.runOnIdle {
                val current = downloads.value
                downloads.value = if (entry == null) current - first.itemId else current + (first.itemId to entry)
            }
            compose.runOnIdle { assertEquals(entry, observed.last()) }
        }
        compose.runOnIdle { assertEquals(listOf(first) + updates, observed) }
    }

    @Test
    fun `a changed title starts with its own current download`() {
        val first = download("First")
        val second = download("Second").copy(zustand = DownloadZustand.FERTIG)
        val downloads = MutableStateFlow(mapOf(first.itemId to first, second.itemId to second))
        val selection = mutableStateOf<UUID?>(first.itemId)
        val observed = mutableListOf<Pair<UUID?, HandyDownload?>>()
        compose.setContent {
            val itemId = selection.value
            val snapshot = itemId to downloads.collectDownloadAsState(itemId).value
            SideEffect { observed += snapshot }
        }

        compose.runOnIdle { selection.value = second.itemId }
        compose.runOnIdle { downloads.value = downloads.value - first.itemId }
        compose.runOnIdle { selection.value = first.itemId }
        compose.runOnIdle { selection.value = null }
        compose.runOnIdle {
            assertEquals(listOf(first.itemId to first, second.itemId to second, first.itemId to null, null to null), observed)
        }
    }

    private fun download(title: String) = HandyDownload(
        itemId = UUID.randomUUID(),
        serverId = UUID.randomUUID(),
        userId = UUID.randomUUID(),
        art = DownloadArt.ORIGINAL,
        typ = BaseItemKind.MOVIE,
        titel = title,
        zustand = DownloadZustand.WARTET,
    )
}
