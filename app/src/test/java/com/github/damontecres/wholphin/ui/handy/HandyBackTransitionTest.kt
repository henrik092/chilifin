package com.github.damontecres.wholphin.ui.handy

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class HandyBackTransitionTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `outgoing page shrinks past the old cutoff before it is removed`() {
        val pages = mutableStateListOf("home", "detail")
        compose.setContent {
            NavDisplay(
                backStack = pages,
                onBack = { pages.removeLastOrNull() },
                popTransitionSpec = { handyZurueckUebergang() },
                predictivePopTransitionSpec = { handyZurueckUebergang() },
                entryProvider = { key -> NavEntry(key) { Box(Modifier.fillMaxSize().testTag(key)) } },
            )
        }
        val detail = compose.onNodeWithTag("detail")
        val width = detail.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.width
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { pages.removeAt(1) }
        // Navigation 3 also composes the incoming page. Sample the outgoing layer frame
        // by frame instead of assuming this work ends at a particular clock tick.
        val widths = mutableListOf(width)
        for (frame in 1..60) {
            compose.mainClock.advanceTimeByFrame()
            val page = compose.onAllNodesWithTag("detail").fetchSemanticsNodes().singleOrNull() ?: break
            widths += page.boundsInRoot.width
        }
        assertTrue("Page grew on the way out: $widths", widths.zipWithNext().all { (a, b) -> b <= a + 0.01f })
        assertTrue("Missing intermediate frames: $widths", widths.any { it in width * 0.3f..width * 0.7f })
        assertTrue("Page vanished too early: $widths", widths.any { it > 0f && it < width * 0.1f })
        detail.assertDoesNotExist()
        compose.onNodeWithTag("home").assertIsDisplayed()
    }
}
