package com.github.damontecres.wholphin.ui.handy

// chillfin: own test for the phone player (fixes after the review of step 2.6), not from Wholphin.

import androidx.lifecycle.ViewModelStore
import com.github.damontecres.wholphin.ui.successResponse
import com.github.damontecres.wholphin.util.WholphinDispatchers
import com.github.damontecres.wholphin.util.configure
import com.github.damontecres.wholphin.util.reset
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.operations.ItemsApi
import org.junit.After
import org.junit.Assert.assertEquals
import com.github.damontecres.wholphin.ui.playback.SimpleMediaStream
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HandySpielerTest {
    @Test
    fun verticalDragsUseTheStartingLevelAndRespectBoundsInBothOrientations() {
        for (height in listOf(800, 1600)) {
            assertEquals(75, draggedLevel(50, 1..100, -height / 8f, height))
            assertEquals(1, draggedLevel(50, 1..100, height.toFloat(), height))
            assertEquals(15, draggedLevel(7, 0..15, -height.toFloat(), height))
            assertEquals(4, draggedLevel(7, 0..15, height / 10f, height))
            assertEquals(7, draggedLevel(7, 0..15, 0f, height))
        }
    }

    private val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()
    private val api = mockk<ApiClient>()
    private val items = mockk<ItemsApi>()
    private val qualitaet = mockk<HandyQualitaet>()
    private val id = UUID.randomUUID()
    private val limit = 8_000_000L
    private val cachedPosition = 55_000L

    @Before
    fun setUp() {
        WholphinDispatchers.configure(dispatcher)
        every { api.itemsApi } returns items
        coEvery { qualitaet.limitJetzt() } returns (HandyNetz.MOBIL to limit)
    }

    @After
    fun tearDown() {
        store.clear()
        WholphinDispatchers.reset()
    }

    private fun resume(): HandySpielerStartViewModel =
        HandySpielerStartViewModel(qualitaet, api).also {
            store.put("start", it)
            it.vorbereiten(HandyZiel.Abspielen(id, cachedPosition, nr = 1, fortsetzen = true))
        }

    @Test
    fun `resume uses the cached position when its server lookup times out`() =
        runTest(dispatcher) {
            coEvery { items.getItemUserData(itemId = id) } coAnswers { awaitCancellation() }
            val viewModel = resume()
            runCurrent()
            assertNull(viewModel.start.value)
            advanceTimeBy(3_001)
            runCurrent()
            assertEquals(SpielerStart(limit, cachedPosition), viewModel.start.value)
        }

    @Test
    fun `resume uses the fresh server position when it arrives in time`() =
        runTest(dispatcher) {
            coEvery { items.getItemUserData(itemId = id) } returns successResponse(
                mockk { every { playbackPositionTicks } returns 1_234_000_000L },
            )
            val viewModel = resume()
            runCurrent()
            assertEquals(SpielerStart(limit, 123_400L), viewModel.start.value)
        }

    @Test
    fun `leaving during the resume lookup cancels preparation without a fallback start`() =
        runTest(dispatcher) {
            coEvery { items.getItemUserData(itemId = id) } coAnswers { awaitCancellation() }
            val viewModel = resume()
            runCurrent()
            store.clear()
            advanceTimeBy(3_001)
            runCurrent()
            assertNull(viewModel.start.value)
        }

    @Test
    fun `upright and upside down count as portrait`() {
        listOf(0, 10, 30, 330, 359, 150, 180, 210).forEach { assertTrue("$it", gehaltenWie(it, quer = false)) }
        listOf(0, 180).forEach { assertFalse("$it", gehaltenWie(it, quer = true)) }
    }

    @Test
    fun `on its side counts as landscape`() {
        listOf(60, 90, 120, 240, 270, 300).forEach { assertTrue("$it", gehaltenWie(it, quer = true)) }
        listOf(90, 270).forEach { assertFalse("$it", gehaltenWie(it, quer = false)) }
    }

    @Test
    fun `slanted or unknown counts as neither`() {
        listOf(45, 135, 225, 315).forEach {
            assertFalse("$it", gehaltenWie(it, quer = true))
            assertFalse("$it", gehaltenWie(it, quer = false))
        }
        // OrientationEventListener.ORIENTATION_UNKNOWN (flat on the table)
        assertFalse(gehaltenWie(-1, quer = true))
        assertFalse(gehaltenWie(-1, quer = false))
    }

    @Test
    fun `resume position comes from the server's ticks`() {
        assertEquals(754_000L, fortsetzPosition(7_540_000_000L))
        assertEquals(0L, fortsetzPosition(0L))
        assertEquals(0L, fortsetzPosition(-5L))
    }

    @Test
    fun `track label shows the language, else the stream title`() {
        val namen = mapOf("jpn" to "japanisch")
        assertEquals("Japanisch", spurKurzName("jpn", "Main", namen::get))
        assertEquals("Commentary", spurKurzName("und", "Commentary", namen::get))
        assertEquals("Commentary", spurKurzName(null, " Commentary ", namen::get))
        assertNull(spurKurzName("", null, namen::get))
    }

    @Test
    fun `without a name the label uses the start of the offline display title`() {
        val spuren = listOf(SimpleMediaStream(2, null, "Japanisch · AAC 2.0"), SimpleMediaStream(3, null, "Deutsch · DTS 5.1 · Erzwungen"))
        assertEquals("Deutsch", spurAufschrift(null, spuren, 3))
        assertEquals("Englisch", spurAufschrift("Englisch", spuren, 3))
        assertNull(spurAufschrift(null, spuren, 7))
    }
}
