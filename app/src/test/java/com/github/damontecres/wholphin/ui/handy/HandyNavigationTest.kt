package com.github.damontecres.wholphin.ui.handy

import androidx.navigation3.runtime.NavKey
import com.github.damontecres.wholphin.data.ChosenStreams
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.services.StreamChoiceReason
import com.github.damontecres.wholphin.services.StreamChoiceResult
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class HandyNavigationTest {
    @Test
    fun `quick play waits for the file owner's local choice and ignores an earlier response`() = runTest {
        val id = UUID.randomUUID()
        val version = UUID.randomUUID()
        val item = BaseItem(BaseItemDto(id = id, type = BaseItemKind.MOVIE, name = "Two cuts", mediaSourceCount = 2))
        val file = HandyDownload(
            id, UUID.randomUUID(), UUID.randomUUID(), DownloadArt.ORIGINAL, BaseItemKind.MOVIE, "Test",
            mediaSourceId = version.toString(), zustand = DownloadZustand.FERTIG,
        )
        val stack = mutableListOf<NavKey>(HandyZiel.Start)
        val delayed = CompletableDeferred<SavedStart>()
        val saved = SavedStart(version.toString(), OfflineStartTracks(subtitlesOff = true))
        var request = 0
        val navigator = HandyNavigator(
            stack, mockk(), playScope = this,
            savedStart = {
                if (++request == 1) withContext(NonCancellable) { delayed.await() } else saved
            },
        ) { file }
        navigator.abspielen(item)
        testScheduler.runCurrent()
        assertEquals(HandyZiel.Start, stack.last())
        navigator.abspielen(item)
        testScheduler.runCurrent()
        assertEquals(saved.tracks, (stack.last() as HandyZiel.OfflineAbspielen).startTracks)
        navigator.zurueck()
        delayed.complete(SavedStart(UUID.randomUUID().toString()))
        testScheduler.runCurrent()
        assertEquals(listOf(HandyZiel.Start), stack)
        navigator.abspielen(item)
        navigator.hinzufuegen(HandyZiel.Suche)
        testScheduler.runCurrent()
        assertEquals(HandyZiel.Suche, stack.last())

        navigator.zurueck()
        navigator.abspielen(item)
        // The slow read must remain cancelled even when the original page is visible again.
        navigator.reiterWaehlen(HandyReiter.SUCHE)
        navigator.zurueck()
        testScheduler.runCurrent()
        assertEquals(listOf(HandyZiel.Start), stack)
    }

    @Test
    fun `details play the selected cut while Downloads always opens the saved copy`() {
        val id = UUID.randomUUID()
        val extended = UUID.randomUUID().toString()
        val theatrical = UUID.randomUUID().toString()
        val item = BaseItem(BaseItemDto(id = id, type = BaseItemKind.MOVIE, name = "Two cuts", mediaSources = listOf(mockk(), mockk())))
        val file = HandyDownload(
            id, UUID.randomUUID(), UUID.randomUUID(), DownloadArt.ORIGINAL, BaseItemKind.MOVIE, "Two cuts · Extended",
            mediaSourceId = extended.replace("-", ""),
            erstelltAm = 12L,
            zustand = DownloadZustand.FERTIG,
        )
        val stack = mutableListOf<NavKey>(HandyZiel.Start)
        val navigator = HandyNavigator(stack, mockk()) { file }

        fun choice(version: String) = ChosenStreams(
            null, emptyList(), emptyList(), id,
            mockk { every { this@mockk.id } returns version }, null,
            StreamChoiceResult(null, StreamChoiceReason.Unknown),
            StreamChoiceResult(null, StreamChoiceReason.Unknown),
            subtitlesDisabled = true,
        )
        navigator.abspielen(item, choice(theatrical))
        val stream = stack.last() as HandyZiel.Abspielen
        assertEquals(id, stream.id)
        assertTrue(stream.fortsetzen)
        navigator.abspielen(item, choice(extended))
        val detail = stack.last() as HandyZiel.OfflineAbspielen
        assertEquals(file.returnIdentity(), detail.fileIdentity)
        assertEquals(true, detail.startTracks?.subtitlesOff)
        navigator.offlineAbspielen(id)
        val fromDownloads = stack.last() as HandyZiel.OfflineAbspielen
        assertEquals(file.returnIdentity(), fromDownloads.fileIdentity)
        assertNull(fromDownloads.startTracks)

        // An older record without a version must not override a choice between cuts.
        val legacy = file.copy(mediaSourceId = null)
        assertTrue(legacy.matchesSource(extended, 1))
        assertTrue(!legacy.matchesSource(theatrical, 2))
        assertTrue(!file.matchesSource(theatrical, 1))
    }

    @Test
    fun `a pending tab selection cannot pop the editor before confirmation`() {
        val stack = mutableListOf<NavKey>(HandyZiel.Start, HandyZiel.Einstellungen, HandyStartseiteAnpassenZiel)
        val navigator = HandyNavigator(stack, mockk())
        var requestedTab: HandyReiter? = null
        navigator.interceptHomeEditorTabs {
            requestedTab = it
            true
        }

        navigator.reiterWaehlen(HandyReiter.SUCHE)
        assertEquals(HandyReiter.SUCHE, requestedTab)
        assertEquals(listOf(HandyZiel.Start, HandyZiel.Einstellungen, HandyStartseiteAnpassenZiel), stack)

        // Dismissed the dialog, then confirmed a fresh request to return Home.
        requestedTab = null
        navigator.reiterWaehlen(HandyReiter.START)
        assertEquals(HandyReiter.START, requestedTab)
        navigator.leaveHomeEditor(requestedTab)
        assertEquals(listOf(HandyZiel.Start), stack)
    }

    @Test
    fun `Back from a newly opened tab cannot restore the discarded editor`() {
        val stack = mutableListOf<NavKey>(HandyZiel.Start, HandyZiel.Einstellungen, HandyStartseiteAnpassenZiel)
        val navigator = HandyNavigator(stack, mockk())
        var requestedTab: HandyReiter? = null
        navigator.interceptHomeEditorTabs {
            requestedTab = it
            true
        }

        navigator.reiterWaehlen(HandyReiter.SUCHE)
        assertEquals(HandyStartseiteAnpassenZiel, stack.last())

        navigator.leaveHomeEditor(requestedTab)
        assertEquals(HandyZiel.Suche, stack.last())
        navigator.zurueck()
        assertEquals(listOf(HandyZiel.Start, HandyZiel.Einstellungen), stack)
    }

    @Test
    fun `clean editors and other pages use the regular tab switch`() {
        val stack = mutableListOf<NavKey>(HandyZiel.Start, HandyZiel.Einstellungen, HandyStartseiteAnpassenZiel)
        val navigator = HandyNavigator(stack, mockk())
        var requestedTab: HandyReiter? = null
        val unregister = navigator.interceptHomeEditorTabs {
            requestedTab = it
            false
        }

        navigator.reiterWaehlen(HandyReiter.SUCHE)
        assertEquals(HandyReiter.SUCHE, requestedTab)
        assertEquals(HandyZiel.Suche, stack.last())
        requestedTab = null
        navigator.reiterWaehlen(HandyReiter.BIBLIOTHEK)
        assertNull(requestedTab)
        assertEquals(HandyZiel.Bibliotheken, stack.last())

        unregister()
        navigator.zurueck()
        navigator.zurueck()
        navigator.reiterWaehlen(HandyReiter.START)
        assertNull(requestedTab)
        assertEquals(listOf(HandyZiel.Start), stack)
    }
}
