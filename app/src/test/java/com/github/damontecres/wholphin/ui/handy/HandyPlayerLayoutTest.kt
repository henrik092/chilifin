package com.github.damontecres.wholphin.ui.handy

import android.app.Application
import android.content.pm.ActivityInfo
import android.media.AudioManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.VideoSize
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.preferences.PlayerBackend
import com.github.damontecres.wholphin.services.ImageUrlService
import com.github.damontecres.wholphin.ui.LocalImageUrlService
import com.github.damontecres.wholphin.ui.playback.EpisodeNextUp
import com.github.damontecres.wholphin.ui.playback.MediaSegmentState
import com.github.damontecres.wholphin.ui.playback.PlaybackState
import com.github.damontecres.wholphin.ui.playback.PlaybackViewModel
import com.github.damontecres.wholphin.ui.playback.PlayerInstance
import com.github.damontecres.wholphin.ui.playback.StillWatching
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaSegmentDto
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "en-w900dp-h950dp-mdpi")
class HandyPlayerLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = "en-w360dp-h640dp-port-mdpi")
    fun `choosing a picture height on the phone closes the sheet and leaves bitrate alone`() {
        var height = 0
        var closes = 0
        compose.setContent {
            MaterialTheme {
                SpielerMehrBlatt(
                    MehrEintraege(
                        tempo = SpielerTempo(1f, true) {},
                        skalierung = null,
                        onSkalierung = {},
                        bitrate = 4_000_000L,
                        onBitrate = { error("Resolution does not change bitrate") },
                        maxHeight = 0,
                        onMaxHeight = { height = it },
                    ),
                    onSchliessen = { closes++ },
                )
            }
        }
        compose.onNodeWithText("Resolution").performScrollTo().performClick()
        compose.onNodeWithText("360p").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(360, height)
            assertEquals(1, closes)
        }
    }

    @Test
    @Config(qualifiers = "en-w900dp-h500dp-land-mdpi")
    fun `dragging the picture previews a relative jump and seeks once on release`() {
        val player = showPlayer()
        val picture = compose.onNodeWithTag("picture")
        picture.performTouchInput {
            down(center)
            moveBy(Offset(128f, 0f))
        }
        compose.onNodeWithText("+20 s").assertIsDisplayed()
        compose.onAllNodesWithText("1:20")[0].assertIsDisplayed()
        verify(exactly = 0) { player.seekTo(any<Long>()) }
        every { player.currentPosition } returns 62_000L
        picture.performTouchInput {
            moveBy(Offset(-64f, 0f))
        }
        compose.onNodeWithText("+10 s").assertIsDisplayed()
        verify(exactly = 0) { player.seekTo(any<Long>()) }
        picture.performTouchInput { up() }
        compose.onNodeWithText("+10 s").assertDoesNotExist()
        verify(exactly = 1) { player.seekTo(70_000L) }
        picture.performTouchInput { swipe(center, center - Offset(128f, 0f)) }
        verify(exactly = 1) { player.seekTo(42_000L) }
        verify(exactly = 2) { player.seekTo(any<Long>()) }
        compose.onNodeWithContentDescription("Playback position").assertIsDisplayed()
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    fun `right swipe shows consecutive five percent steps and reverses without seeking`() {
        lateinit var audio: AudioManager
        val player = showPlayer(onActivity = { audio = it.getSystemService(AudioManager::class.java)!! })
        var gain = 1f
        every { player.volume = any() } answers { gain = firstArg() }
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        val picture = compose.onNodeWithTag("picture")
        picture.performTouchInput {
            down(percentOffset(0.85f, 0.4f))
            moveBy(Offset(0f, -18f)) // Just over the 16 px touch slop on a 360 px player.
        }
        compose.onNodeWithText("5%").assertIsDisplayed()
        picture.performTouchInput { moveBy(Offset(0f, -height / 40f)) }
        compose.onNodeWithText("10%").assertIsDisplayed()
        picture.performTouchInput { moveBy(Offset(0f, height / 40f)) }
        compose.onNodeWithText("5%").assertIsDisplayed()
        picture.performTouchInput { up() }
        compose.onNodeWithText("5%").assertDoesNotExist()
        assertTrue(gain < 1f)
        picture.performKeyInput { pressKey(Key.VolumeUp) }
        assertEquals(1f, gain)
        verify(exactly = 0) { player.seekTo(any<Long>()) }
    }

    @Test
    fun `pinch and cancelled or vertical drags do not seek and taps still work`() {
        var scale: ContentScale? = null
        var interactions = 0
        val player = showPlayer(onInteraction = { interactions++ }) { scale = it }
        val picture = compose.onNodeWithTag("picture")
        picture.performTouchInput {
            down(center)
            moveBy(Offset(64f, 0f))
            cancel()
        }
        compose.onNodeWithText("+10 s").assertDoesNotExist()
        picture.performTouchInput {
            swipe(center, center + Offset(16f, 80f))
        }
        compose.runOnIdle { assertEquals(1, interactions) }
        picture.performTouchInput { swipe(Offset(center.x, 5f), center) }
        compose.runOnIdle { assertEquals(1, interactions) }
        picture.performTouchInput {
            down(0, center)
            moveBy(0, Offset(32f, 0f))
            down(1, center - Offset(32f, 0f))
            moveBy(1, Offset(-48f, 0f))
            up(1)
            up(0)
        }
        compose.runOnIdle { assertEquals(ContentScale.Crop, scale) }
        verify(exactly = 0) { player.seekTo(any<Long>()) }
        picture.performTouchInput { doubleClick(center + Offset(40f, 0f)) }
        verify(exactly = 1) { player.seekTo(70_000L) }
        picture.performTouchInput { click(center) }
        compose.mainClock.advanceTimeBy(1000)
        compose.onNodeWithContentDescription("Playback position").assertDoesNotExist()
        every { player.currentPosition } returns 3_000L
        picture.performTouchInput { swipe(center, center - Offset(64f, 0f)) }
        verify(exactly = 1) { player.seekTo(0L) }
        compose.onNodeWithContentDescription("Playback position").assertDoesNotExist()
    }

    @Test
    fun `the time bar still seeks absolutely and unseekable videos ignore swipes`() {
        val player = showPlayer()
        compose.onNodeWithContentDescription("Playback position").performTouchInput {
            swipe(center, percentOffset(0.75f, 0.5f))
        }
        verify(exactly = 1) { player.seekTo(range(89_000L, 93_000L)) }
        every { player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) } returns false
        compose.onNodeWithTag("picture").performTouchInput { swipe(center, center + Offset(64f, 0f)) }
        verify(exactly = 1) { player.seekTo(any<Long>()) }
    }

    @Test
    @Config(qualifiers = "en-w900dp-h500dp-land-mdpi")
    fun `system back dismisses credits before leaving fullscreen and keeps the video open`() {
        lateinit var activity: ComponentActivity
        val credits = mutableStateOf(true)
        var closed = false
        showPlayer(
            onActivity = { activity = it },
            onBack = { closed = true },
            dismissCredits = { if (credits.value) ({ credits.value = false }) else null },
        )
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle {
            assertTrue(!credits.value)
            assertTrue(!closed)
            activity.onBackPressedDispatcher.onBackPressed()
        }
        compose.runOnIdle {
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT, activity.requestedOrientation)
            assertTrue(!closed)
        }
    }

    @Test
    @Config(qualifiers = "en-w412dp-h850dp-port-mdpi")
    fun `tapping the transport buttons seeks once using the current account steps`() {
        val player = showPlayer(
            jumps = spielerSpruenge(40_000, 20_000, 0),
            portrait = true,
        )
        compose.onNodeWithContentDescription("Forward 40 seconds").assertIsDisplayed().performTouchInput { click(center) }
        verify(exactly = 1) { player.seekTo(100_000L) }
        every { player.currentPosition } returns 100_000L
        compose.onNodeWithContentDescription("Back 20 seconds").assertIsDisplayed().performTouchInput { click(center) }
        verify(exactly = 1) { player.seekTo(80_000L) }
        verify(exactly = 2) { player.seekTo(any<Long>()) }
        verify(exactly = 0) { player.play() }
    }

    private fun showPlayer(
        jumps: SpielerSpruenge = SpielerSpruenge(10.seconds, 10.seconds, null),
        portrait: Boolean = false,
        onInteraction: () -> Unit = {},
        onActivity: (ComponentActivity) -> Unit = {},
        onBack: () -> Unit = {},
        dismissCredits: () -> (() -> Unit)? = { null },
        onZoom: (ContentScale) -> Unit = {},
    ): Player {
        val player = mockk<Player>(relaxed = true)
        every { player.playbackState } returns Player.STATE_READY
        every { player.applicationLooper } returns android.os.Looper.getMainLooper()
        every { player.currentTimeline } returns Timeline.EMPTY
        every { player.currentMediaItem } returns MediaItem.EMPTY
        every { player.videoSize } returns VideoSize(1280, 720)
        every { player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) } returns true
        every { player.currentPosition } returns 60_000L
        every { player.duration } returns 120_000L
        compose.setContent {
            MaterialTheme {
                onActivity(LocalActivity.current as ComponentActivity)
                val size = if (portrait) Modifier.requiredSize(412.dp, 764.dp) else Modifier.requiredSize(760.dp, 360.dp)
                Box(size.testTag("picture")) {
                    SpielerFlaeche(
                        instanz = PlayerInstance(player, PlayerBackend.EXO_PLAYER, null),
                        tempo = rememberSpielerTempo(player, true),
                        anzeige = SpielerAnzeige("Test", null, emptyList(), null, emptyList(), null, false),
                        onTon = {},
                        onUntertitel = {},
                        onNaechste = {},
                        onZurueck = onBack,
                        dismissCredits = dismissCredits(),
                        spruenge = jumps,
                        onInteraktion = onInteraction,
                        untertitel = { _, _ -> },
                        onSkalierung = onZoom,
                    )
                }
            }
        }
        return player
    }

    @Test
    fun `portrait fill keeps skip above controls and seeking across one hour keeps its target`() {
        checkControls(landscape = false)
    }

    @Test
    fun `landscape keeps skip and the seek bar independently operable at large font size`() {
        checkControls(landscape = true)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "de-w780dp-h360dp-land-mdpi")
    fun `German speed heading fits on one line in landscape with larger text`() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.4f)) {
                MaterialTheme {
                    TempoKnopf(SpielerTempo(1f, true) {}, offen = true, onOffen = {})
                }
            }
        }
        assertSingleLine("Wiedergabegeschwindigkeit")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "de-w360dp-h780dp-port-mdpi")
    fun `speed shortcut keeps its decimal separator and multiplication sign at accessibility size`() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 2.5f)) {
                MaterialTheme {
                    TempoKnopf(SpielerTempo(1.75f, true) {}, offen = false, onOffen = {})
                }
            }
        }
        assertSingleLine("1,75×")
    }

    private fun assertSingleLine(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertEquals(1, layout.lineCount)
        assertTrue("$text is clipped", !layout.hasVisualOverflow)
    }

    @Test
    fun `next fits between forward and speed on a compact phone with large text`() {
        checkControls(landscape = false, portraitWidth = 320)
    }

    @Test
    fun `cancelling on a narrow phone prevents the next episode even after the timer expires`() {
        val viewModel = mockk<PlaybackViewModel>(relaxUnitFun = true)
        every { viewModel.nextUpStart() } returns StillWatching.NextUpStart.AUTO_PLAY
        every { viewModel.preferences.appPreferences.playbackPreferences.autoPlayNextDelaySeconds } returns 3L
        val episode = BaseItem(BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.EPISODE, name = "Test"))
        val images = mockk<ImageUrlService>(relaxed = true)
        every { viewModel.state } returns MutableStateFlow(PlaybackState(nextUp = episode))
        val nextUp = EpisodeNextUp()
        var cancelled = 0
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalImageUrlService provides images, LocalDensity provides Density(1f, 1.5f)) {
                MaterialTheme {
                    Box(Modifier.requiredSize(300.dp, 400.dp)) {
                        LaunchedEffect(nextUp) { nextUp.observe(viewModel) }
                        nextUp.card.collectAsState().value?.let {
                            NaechsteFolge(it, viewModel, onDismiss = nextUp::dismiss, onAbbrechen = { cancelled++ })
                        }
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(200)
        compose.onNodeWithText("Starts in 3 s").assertIsDisplayed()
        compose.onNodeWithText("Play now").assertHasClickAction().assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertHasClickAction().assertIsDisplayed().performClick()
        compose.mainClock.advanceTimeBy(4_000)
        assertEquals(1, cancelled)
        verify(exactly = 0) { viewModel.playNextUpAutomatically() }
    }

    private fun checkControls(
        landscape: Boolean,
        portraitWidth: Int = 360,
    ) {
        val player = mockk<Player>()
        every { player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) } returns true
        every { player.addListener(any()) } returns Unit
        every { player.removeListener(any()) } returns Unit
        every { player.setPlaybackSpeed(any()) } returns Unit
        val menu = mutableStateOf<Menue?>(null)
        val canChangeSpeed = mutableStateOf(true)
        val intro = MediaSegmentDto(UUID.randomUUID(), UUID.randomUUID(), MediaSegmentType.INTRO, 0, 60_000_000L)
        val position = mutableLongStateOf(3_599_000L)
        val preview = mutableStateOf<Float?>(null)
        var skipped = 0
        var seek = 0f
        var done = 0
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.4f)) {
                MaterialTheme {
                    Box(Modifier.requiredSize(if (landscape) 780.dp else portraitWidth.dp, if (landscape) 360.dp else 780.dp)) {
                        SteuerungMitSegment(
                            segmentKnopf = {
                                SegmentKnopf(MediaSegmentState(intro, true), 5.seconds, { skipped++ }, {})
                            },
                            steuerungSichtbar = true,
                            popOut = false,
                        ) {
                            Steuerung(
                                player = player,
                                anzeige = SpielerAnzeige("Test", null, emptyList(), null, emptyList(), null, true),
                                tempo = rememberSpielerTempo(player, canChangeSpeed.value),
                                zeigePlay = false,
                                puffert = false,
                                position = position.longValue,
                                dauer = 7_200_000L,
                                quer = landscape,
                                bild = BildLage(16f / 9f, fuellt = true),
                                spruenge = SpielerSpruenge.STANDARD,
                                ziehenAnteil = preview.value,
                                kapitel = emptyList(),
                                vorschau = { Text("Preview") },
                                menue = menu.value,
                                onMenue = { menu.value = it },
                                onMehr = null,
                                onPlayPause = {},
                                onSprung = {},
                                onZiehen = { seek = it },
                                onZiehenFertig = { done++ },
                                onTon = {},
                                onUntertitel = {},
                                onNaechste = {},
                                onVorherige = {},
                                onWarteschlange = null,
                                onZurueck = {},
                                onVollbild = {},
                            )
                        }
                    }
                }
            }
        }
        val skip = compose.onNodeWithText("Skip intro").assertHasClickAction().assertIsDisplayed()
        val bar = compose.onNodeWithContentDescription("Playback position").assertIsDisplayed()
        val speed = compose.onNodeWithContentDescription("Playback Speed").assertHasClickAction().assertIsDisplayed()
        val forward = compose.onNodeWithContentDescription("Forward 30 seconds").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val next = compose.onNodeWithContentDescription("Next").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val bounds = speed.fetchSemanticsNode().boundsInRoot
        assertTrue("Speed target is too small: $bounds", bounds.width >= 48f && bounds.height >= 48f)
        assertTrue("Unexpected button order or overlap: $forward, $next, $bounds", forward.right <= next.left && next.right <= bounds.left)
        assertTrue("Next item target is clipped: $next", next.width >= 44f)
        speed.assertTextEquals("1×").performClick()
        compose.onNodeWithText("1.25×").assertIsDisplayed().performClick()
        speed.assertTextEquals("1.25×")
        verify(exactly = 1) { player.setPlaybackSpeed(1.25f) }
        compose.runOnIdle {
            assertEquals(null, menu.value)
            canChangeSpeed.value = false
        }
        speed.assertIsNotEnabled()
        val button = skip.fetchSemanticsNode().boundsInRoot
        val before = bar.fetchSemanticsNode().boundsInRoot
        assertTrue("Skip target is too small: $button", button.height >= 48f)
        assertTrue("Skip overlaps the controls: $button, $before", button.bottom + 8f <= before.top)
        skip.performClick()
        bar.performSemanticsAction(SemanticsActions.SetProgress) { it(0.75f) }
        compose.runOnIdle {
            assertEquals(1, skipped)
            assertEquals(0.75f, seek, 0f)
            assertEquals(1, done)
            preview.value = 0.5f
            position.longValue = 3_600_000L
        }
        compose.onNodeWithText("1:00:00").assertIsDisplayed()
        assertEquals(before, bar.fetchSemanticsNode().boundsInRoot)
    }
}
